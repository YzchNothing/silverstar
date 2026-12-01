package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarMeteorEntity;
import com.goldenstar.silverstar.entity.StarShotStats;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 「终幕·星河欲转千帆舞」状态机：谁还活着、还差几刻、冷却到何时。
 * <p>时序（服务端算，客户端只看包）：{@link #DURATION_TICKS} = 60 秒，每 {@link #WAVE_INTERVAL} 刻
 * 落一波星陨；buff 无限时长（duration = -1）、3 级（amplifier = 2），共 16 个正面效果，
 * 不含隐身、发光、漂浮、缓降；每秒回 3 颗心；单次最终伤害钳到 {@link #DAMAGE_CAP}（6 点）；
 * 受伤后 {@link #INVULNERABLE_TICKS}（15 刻）内一切伤害取消，只有 {@code genericKill} 放行。</p>
 * <p>到点或死亡就摘掉我们加的 17 个 buff（只认「无限时长 + 3 级」，不误清玩家自己的药水），
 * 并把血钳回上限，否则 {@code HEALTH_BOOST} 撤掉会出现「血量 40 / 上限 20」。</p>
 * <p>冷却记在刀上（ItemStack NBT）：{@link #COOLDOWN_TICKS} = 666 秒，从施放起算，换人换世界都跟着刀；
 * 换刀、换维度不影响，重启服务器会丢。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ZhongMuState {

    /** 状态持续：60 秒。 */
    public static final int DURATION_TICKS = 1200;

    /** 冷却：6 分 66 秒 = 666 秒。 */
    public static final int COOLDOWN_TICKS = 666 * 20;

    /** 每隔 2 秒落一波星陨。 */
    public static final int WAVE_INTERVAL = 30;

    /** 每波星陨颗数（含两端）。 */
    public static final int MIN_WAVE = 20;
    public static final int MAX_WAVE = 28;

    /** 每秒回血点数（3 颗心）。 */
    public static final float HEAL_PER_SECOND = 6.0F;

    /** 单次受伤的最终伤害上限：6 点（3 颗心）。定死，与玩家最大生命无关。 */
    public static final float DAMAGE_CAP = 6.0F;

    /** 每次受伤后的无敌帧：15 刻。定死，不吃附魔也不吃配置。 */
    public static final int INVULNERABLE_TICKS = 15;

    /** 解锁「终幕」需要的杀敌数。 */
    public static final int REQUIRED_KILLS = 30000;

    /** 解锁「终幕」需要的精炼数。 */
    public static final int REQUIRED_REFINE = 500;

    /** buff 等级：3 级（amplifier 从 0 算，所以是 2）。 */
    private static final int AURA_AMPLIFIER = 2;

    /** 16 个正面效果。刻意排除隐身（看不见自己）、发光（树敌）、漂浮（失控）、缓降（落得慢反而碍事）。 */
    private static final MobEffect[] AURA = {
            MobEffects.MOVEMENT_SPEED,
            MobEffects.DIG_SPEED,
            MobEffects.DAMAGE_BOOST,
            MobEffects.JUMP,
            MobEffects.REGENERATION,
            MobEffects.DAMAGE_RESISTANCE,
            MobEffects.FIRE_RESISTANCE,
            MobEffects.WATER_BREATHING,
            MobEffects.NIGHT_VISION,
            MobEffects.HEALTH_BOOST,
            MobEffects.ABSORPTION,
            MobEffects.SATURATION,
            MobEffects.LUCK,
            MobEffects.CONDUIT_POWER,
            MobEffects.DOLPHINS_GRACE,
            MobEffects.HERO_OF_THE_VILLAGE
    };

    /** 还活着的玩家：UUID → 剩余刻数。 */
    private static final Map<UUID, Integer> REMAINING = new HashMap<>();

    /** 无敌帧：UUID → 免疫到哪一刻（{@code level.getGameTime()} 比较）。 */
    private static final Map<UUID, Long> IMMUNE_UNTIL = new HashMap<>();

    /** 冷却标签：记在刀的 NBT 上，换刀即换另一份冷却，刀易主冷却照跟。 */
    private static final String TAG_READY_AT = "SilverStarZhongMuReady";

    private ZhongMuState() {
    }

    /** 这把刀够不够格放「终幕」：杀敌数 ≥ 3 万 且 精炼数 ≥ 500。 */
    public static boolean isEnhanced(ItemStack blade) {
        return StarShotStats.killCount(blade) >= REQUIRED_KILLS
                && StarShotStats.refine(blade) >= REQUIRED_REFINE;
    }

    /**
     * 这把刀冷却还剩几刻（0 = 就绪）。记的是「可再放的 gameTime」绝对值，而 gameTime 各世界不同：
     * 换世界后该数可能大得离谱，剩余超过一整个冷却就直接当好了，免得刀永远在冷却。
     */
    public static int cooldownTicks(ItemStack blade, long gameTime) {
        if (!blade.hasTag() || !blade.getTag().contains(TAG_READY_AT)) {
            return 0;
        }
        long readyAt = blade.getTag().getLong(TAG_READY_AT);
        long left = readyAt - gameTime;
        if (left > COOLDOWN_TICKS) {
            return 0;
        }
        return left <= 0L ? 0 : (int) left;
    }

    /** 冷却是否已经好了（从没放过算好）。 */
    public static boolean isReady(ItemStack blade, long gameTime) {
        return cooldownTicks(blade, gameTime) <= 0;
    }

    /** 冷却还剩几秒，向上取整（0 = 已就绪）。/star endtime 用它。 */
    public static int cooldownSeconds(ItemStack blade, long gameTime) {
        int ticks = cooldownTicks(blade, gameTime);
        return ticks <= 0 ? 0 : (ticks + 19) / 20;
    }

    /** 冷却清零（{@code /star endtime reset}）：冷却写在刀上，删掉标签即可立刻再放。 */
    public static void resetCooldown(ItemStack blade) {
        if (blade.hasTag()) {
            blade.getTag().remove(TAG_READY_AT);
        }
    }

    /** 这个玩家现在是不是处在终幕状态里。 */
    public static boolean isActive(Player player) {
        return REMAINING.containsKey(player.getUUID());
    }

    /** 开始一段终幕：上 buff、记时长、把冷却写到这把刀上。 */
    public static void start(ServerPlayer player, ItemStack blade) {
        for (MobEffect effect : AURA) {
            player.addEffect(new MobEffectInstance(effect, -1, AURA_AMPLIFIER, false, false, true));
        }
        REMAINING.put(player.getUUID(), DURATION_TICKS);
        blade.getOrCreateTag().putLong(TAG_READY_AT, player.level().getGameTime() + COOLDOWN_TICKS);
    }

    /** 结束一段终幕：摘 buff、钳血、清掉残余无敌帧。冷却不动。 */
    public static void stop(Player player) {
        IMMUNE_UNTIL.remove(player.getUUID());
        if (REMAINING.remove(player.getUUID()) == null) {
            removeAura(player);
            clampHealth(player);
            return;
        }
        removeAura(player);
        clampHealth(player);
    }

    private static void removeAura(Player player) {
        for (MobEffect effect : AURA) {
            MobEffectInstance instance = player.getEffect(effect);
            if (instance != null && instance.getDuration() < 0 && instance.getAmplifier() == AURA_AMPLIFIER) {
                player.removeEffect(effect);
            }
        }
    }

    private static void clampHealth(Player player) {
        float max = player.getMaxHealth();
        if (player.getHealth() > max) {
            player.setHealth(max);
        }
    }

    /** 每刻推进：倒计时、放星陨、到点收工。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || REMAINING.isEmpty()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        // 先快照再动表：stop 里会 remove，边遍历边改会抛 ConcurrentModificationException。
        for (UUID id : new HashMap<>(REMAINING).keySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                REMAINING.remove(id);
                continue;
            }
            int left = REMAINING.getOrDefault(id, 0) - 1;
            if (left <= 0) {
                stop(player);
                continue;
            }
            REMAINING.put(id, left);
            // 每满 1 秒回 3 颗心。
            if (left % 20 == 0) {
                player.heal(HEAL_PER_SECOND);
            }
            if (left % WAVE_INTERVAL == 0) {
                wave(player);
            }
        }
    }

    /** 落一波星陨：数量按 20~28，伤害跟着玩家当前攻击力走。 */
    private static void wave(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        float damage = StarMeteorEntity.damageOf(player);
        int count = MIN_WAVE + player.getRandom().nextInt(MAX_WAVE - MIN_WAVE + 1);
        StarMeteorEntity.rain(level, player, player.position(), damage, count);
    }

    /** 死亡：状态当场结束，buff 一并撤掉。 */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isActive(player)) {
            stop(player);
        }
    }

    /**
     * 无敌帧：受伤后 {@link #INVULNERABLE_TICKS} 刻内，除 {@code genericKill} 外一切伤害来源取消。
     * <p>用事件层计时器而非 {@code invulnerableTime}：那个字段会被某些模组先清零再打（拔刀剑的黑刀），
     * 拦不住。放 HIGHEST，别的监听者都还没跑。</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isActive(player)) {
            return;
        }
        if (event.getSource().is(DamageTypes.GENERIC_KILL)) {
            return;
        }
        Long until = IMMUNE_UNTIL.get(player.getUUID());
        if (until != null && player.level().getGameTime() < until) {
            event.setCanceled(true);
        }
    }

    /**
     * 限伤 + 开无敌帧：最终伤害钳到 {@link #DAMAGE_CAP}，再记 {@link #INVULNERABLE_TICKS} 刻免疫。
     * <p>{@link LivingDamageEvent} 在吸收盾吃完、马上扣血时，钳这里才是真实掉血；LOWEST 等别的减免算完。
     * 钳完立刻上无敌，同 tick 后续伤害在 {@link #onLivingAttack} 被取消，故单次上限即单 tick 上限。</p>
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isActive(player)) {
            return;
        }
        if (event.getAmount() > DAMAGE_CAP) {
            event.setAmount(DAMAGE_CAP);
        }
        IMMUNE_UNTIL.put(player.getUUID(), player.level().getGameTime() + INVULNERABLE_TICKS);
    }

    /** 登录清理：buff 无限时长会写进存档；状态表里没他（如崩服退出）时，残留的 3 级无限 buff 是孤儿，摘掉。 */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !isActive(player)) {
            removeAura(player);
            clampHealth(player);
        }
    }

    /** 关服时清干净，免得静态表留着上一局的 UUID（冷却在刀上，不用管）。 */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        REMAINING.clear();
    }
}
