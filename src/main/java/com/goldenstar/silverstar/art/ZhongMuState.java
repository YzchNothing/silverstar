package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarMeteorEntity;
import com.goldenstar.silverstar.entity.StarShotStats;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 「终幕·星河欲转千帆舞」的状态机：谁还活着、还差几刻、冷却到什么时候。
 *
 * <p>三段时序（都在服务端算，客户端只看包）：</p>
 * <ol>
 *   <li>{@link #DURATION_TICKS} = 60 秒：期间每 {@link #WAVE_INTERVAL} 刻在玩家周围落一波星陨；</li>
 *   <li>buff 是<b>无限时长</b>（duration = -1）、等级 3（amplifier = 2），共 16 个正面效果，
 *       不含隐身、发光、漂浮、缓降——那几个要么等于没放，要么纯粹碍事；</li>
 *   <li>期间每秒回 3 颗心（{@link #HEAL_PER_SECOND}）；</li>
 *   <li>受到伤害在最后一步乘 {@link #DAMAGE_TAKEN_MULTIPLIER}（0.85），即最终伤害 −15%。</li>
 * </ol>
 *
 * <p>时机一到、或玩家死掉，就把我们加上去的那 17 个 buff 逐个摘掉（只认「无限时长 + 3 级」这一种，
 * 免得把玩家自己喝的药水一起清掉），并把血钳回上限——{@code HEALTH_BOOST} 撤掉时上限会掉回来，
 * 不钳的话可能出现「血量 40 / 上限 20」。</p>
 *
 * <p>冷却记在<b>刀</b>身上：{@link #COOLDOWN_TICKS} = 666 秒，从施放那一刻算起，
 * 存在 ItemStack 的 NBT 里，所以换人、换世界都跟着这把刀走。
 * 换刀、换维度都不影响；重启服务器会丢（测试期够用）。</p>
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

    /** 最终伤害乘数：−15%。 */
    public static final float DAMAGE_TAKEN_MULTIPLIER = 0.85F;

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

    /**
     * 冷却记在<b>刀</b>身上（ItemStack 的 NBT），不跟着玩家走：
     * 换刀就换了另一份冷却，刀转到别人手里也是同一个冷却。
     */
    private static final String TAG_READY_AT = "SilverStarZhongMuReady";

    private ZhongMuState() {
    }

    /** 这把刀够不够格放「终幕」：杀敌数 ≥ 3 万 且 精炼数 ≥ 500。 */
    public static boolean isEnhanced(ItemStack blade) {
        return StarShotStats.killCount(blade) >= REQUIRED_KILLS
                && StarShotStats.refine(blade) >= REQUIRED_REFINE;
    }

    /**
     * 这把刀的冷却还剩几刻（0 = 已就绪）。
     *
     * <p>记的是「可以再放的 gameTime」这个绝对值，而 gameTime 是每个世界自己的数。
     * 所以刀被带到另一个世界（或换了存档）时，那个数可能大得离谱——这里加一道保护：
     * 剩余量超过一整个冷却的直接当它已经好了，免得带着一把"永远在冷却"的刀。</p>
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

    /**
     * 把冷却清零（{@code /star endtime reset}）。
     *
     * <p>冷却就写在刀上，所以清掉标签就等于立刻能再放。</p>
     */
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

    /** 结束一段终幕：摘 buff、钳血。冷却不动。 */
    public static void stop(Player player) {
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

    /** 受伤：最终伤害 −15%。放在 LOW 之后不影响别的减免，就是最后乘一下。 */
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof Player player && isActive(player)) {
            event.setAmount(event.getAmount() * DAMAGE_TAKEN_MULTIPLIER);
        }
    }

    /**
     * 上线清理：buff 是无限时长，会被写进玩家存档。如果这次登录时状态表里没有他
     * （比如上次是崩服退出的），那身上残留的 3 级无限 buff 就是孤儿，得摘掉。
     */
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
