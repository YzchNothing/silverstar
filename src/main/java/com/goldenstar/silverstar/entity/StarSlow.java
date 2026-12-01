package com.goldenstar.silverstar.entity;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.network.SSNetwork;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 减帧：动作、动画、出伤时间都拉长 {@link #STRETCH} 倍（慢放，不是卡住）。
 * <p>速度 {@code MOVEMENT_SPEED -0.75}（1/4）、重力 {@code ENTITY_GRAVITY -0.9375}（1/16）：
 * 时间是速度/加速度，速度 ×1/4、时间要 ×4，加速度就得 ×1/16；起跳与击退初速再各按 1/4 收，
 * 「位移不变、时间 ×4」对走动、跳跃、坠落、击退都成立。走属性而非每刻回拉位置，
 * 因为玩家移动是客户端预测的，服务端回拉会每刻橡皮筋。</p>
 * <p>动画由客户端逐刻把 {@code attackAnim} 推进 1/(6×4)，6 刻一刀变 24 刻。
 * 出伤在 {@code LivingAttackEvent} 拦下，延后 {@code (STRETCH-1)×已挥出刻数} 重放；
 * 必须拦它而非 {@code LivingHurtEvent}：后者在 {@code actuallyHurt}（void）里，取消只清零伤害，
 * {@code hurt()} 仍返回 true，{@code Mob.doHurtTarget} 照样给击退。</p>
 * <p>不动：受伤扣血、无敌帧（{@link StarDamage} 清）、死亡判定与掉落、药水计时、AI 与寻路。</p>
 * <p>依赖单向：{@link StarDamage} 调 {@code StarSlow.apply}，本类不认识星辰伤害。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public final class StarSlow {

    /** 一次命中持续多久：40 刻 = 2 秒。重复命中只刷新，不叠加。 */
    public static final int DURATION = 40;

    /** 时间轴拉长几倍。4 = 每一帧只推进 1/4。 */
    public static final int STRETCH = 4;

    /** 位移速度修改器（{@code MULTIPLY_TOTAL -0.75} ⇒ 只剩 25%）。 */
    private static final UUID SPEED_UUID = UUID.fromString("5b0a9e2c-3f6d-4a51-9d70-6c1e2b8f4a10");

    /** 重力修改器：{@code MULTIPLY_TOTAL -0.9375} ⇒ 只剩 1/16（比速度多降一档，见类注释）。 */
    private static final UUID GRAVITY_UUID = UUID.fromString("9e4c7a11-2d58-4f0b-8e63-1a7c5d3b9f22");

    /** 服务端：id → 剩余刻数。服务端 tick 稳定，逐刻减一就够。 */
    private static final Map<Integer, Integer> SERVER = new HashMap<>();

    /** 客户端：id → 到期刻（世界 {@code gameTime} 的绝对值）。存剩余刻数时客户端 40 刻会变 20 刻、
     *  泛紫提前半秒消失，因为 {@code ClientTickEvent} 一刻可能被调多次；记到期刻则与调用次数无关。 */
    private static final Map<Integer, Long> CLIENT_UNTIL = new HashMap<>();

    /** 竖直阻尼补齐系数。原版 {@code v.y *= 0.98} 每刻一次；时间 ×4 后应为
     *  {@code 0.98^(1/4) ≈ 0.99496}，每刻再补乘两者之比。不补则重力 1/16 而阻尼原速，顶点矮一截、坠落发飘。 */
    private static final double VERTICAL_DAMPING_FIX = Math.pow(0.98D, 1.0D / STRETCH) / 0.98D;

    /** 空中水平阻尼拉长后的每刻衰减：{@code 0.91^(1/4) ≈ 0.9765}。 */
    private static final double AIR_DRAG = Math.pow(0.91D, 1.0D / STRETCH);

    /** 生物的空中水平阻尼补齐（{@code AIR_DRAG / 0.91}）；玩家走弹道锁定，不用这个。 */
    private static final double AIR_DRAG_FIX = AIR_DRAG / 0.91D;

    /** 玩家离地那一刻的水平初速与起算刻：{@code {vx, vz, startTick}}，弹道锁定用。 */
    private static final Map<Integer, double[]> LAUNCH = new HashMap<>();

    /** 待重放的出伤。服务端线程独占。 */
    private static final List<PendingHit> PENDING = new ArrayList<>();

    /** 重放时的递归标记：重放会再次触发 {@code LivingHurtEvent}，不能又拦一次。 */
    private static boolean replaying;

    private record PendingHit(LivingEntity target, DamageSource source, float amount, long readyAt, LivingEntity attacker) {
    }

    private StarSlow() {
    }

    // ------------------------------------------------------------------ 状态

    /** 服务端：让目标开始减帧，并通知正在看它的玩家。 */
    public static void apply(LivingEntity target, int ticks) {
        if (target.level().isClientSide() || ticks <= 0) {
            return;
        }
        SERVER.put(target.getId(), ticks);
        if (!isExempt(target)) {
            addModifiers(target);
        }
        SSNetwork.sendStarSlow(target, ticks);
    }

    /** 主手拔刀剑的玩家免疫减帧：状态照挂（计时、泛紫、查询都在）但不给效果；每刻对账，换刀当场生效。 */
    public static boolean isExempt(LivingEntity entity) {
        return entity instanceof Player player && player.getMainHandItem().getItem() instanceof ItemSlashBlade;
    }

    /** 客户端：按服务端通知本地变慢；游戏时间由客户端自己取，本类不碰客户端类。 */
    public static void applyClient(int entityId, int ticks, long gameTime) {
        CLIENT_UNTIL.put(entityId, gameTime + Math.max(1, ticks));
    }

    /** 它现在是不是在减帧里（服务端语义；客户端用 {@link #clientRemaining}）。 */
    public static boolean isSlowed(Entity entity) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        Integer left = SERVER.get(entity.getId());
        return left != null && left > 0;
    }

    /** 服务端：还剩几刻；没被挂上时为 0。 */
    public static int remaining(Entity entity) {
        if (entity == null || entity.level().isClientSide()) {
            return 0;
        }
        Integer left = SERVER.get(entity.getId());
        return left == null ? 0 : Math.max(0, left);
    }

    /** 客户端专用：按实体 id 查剩余刻数（泛紫要用它）。 */
    public static int clientRemaining(int entityId, long gameTime) {
        Long until = CLIENT_UNTIL.get(entityId);
        if (until == null) {
            return 0;
        }
        long left = until - gameTime;
        return left <= 0L ? 0 : (int) left;
    }

    /** 客户端专用：当前在减帧的实体 id 集合（顺带把过期的丢掉），只能读。 */
    public static Set<Integer> clientIds(long gameTime) {
        CLIENT_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= gameTime);
        return new HashSet<>(CLIENT_UNTIL.keySet());
    }

    /** 立刻结束某只生物的减帧（死亡、下线、换维度都走这里）。 */
    public static void clear(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        SERVER.remove(entity.getId());
        CLIENT_UNTIL.remove(entity.getId());
        LAUNCH.remove(entity.getId());
        removeModifiers(entity);
        PENDING.removeIf(hit -> hit.attacker() == entity || hit.target() == entity);
    }

    // ------------------------------------------------------------- 属性修改

    private static void addModifiers(LivingEntity entity) {
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SPEED_UUID) == null) {
            speed.addTransientModifier(new AttributeModifier(SPEED_UUID, "silverstar:star_slow_speed",
                    1.0D / STRETCH - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (gravity != null && gravity.getModifier(GRAVITY_UUID) == null) {
            gravity.addTransientModifier(new AttributeModifier(GRAVITY_UUID, "silverstar:star_slow_gravity",
                    1.0D / (STRETCH * STRETCH) - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static void removeModifiers(LivingEntity entity) {
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SPEED_UUID);
        }
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (gravity != null) {
            gravity.removeModifier(GRAVITY_UUID);
        }
    }

    // ------------------------------------------------------------- 空中弹道

    /**
     * 每刻一次：把空气阻尼补回「原版轨迹的 4 倍慢放」，并锁死玩家的空中转向。
     * <p>重力 1/16、初速 1/4，但 {@code 0.98}/{@code 0.91} 是写死的每刻常量，不补轨迹会变形。
     * 玩家空中只走弹道、不吃输入：原版空中用 {@code flyingSpeed}(0.02)，不吃 {@code MOVEMENT_SPEED} 属性，
     * 只能每刻把水平速度写回「离地初速 × 0.9765^刻数」；地面速度已缩到 1/4，落点一致、耗时 4 倍。
     * 只锁玩家（僵尸靠 AI 每刻写速度）；创造飞行、鞘翅、游泳、骑乘、爬梯、藤蔓跳过。</p>
     */
    public static void applyAirPhysics(LivingEntity entity) {
        if (!physicallySlowed(entity) || isExempt(entity)) {
            LAUNCH.remove(entity.getId());
            return;
        }
        boolean airborne = !entity.onGround()
                && !entity.isInWater()
                && !entity.isInLava()
                && !entity.isFallFlying()
                && !entity.isPassenger()
                && !entity.onClimbable();
        if (!airborne) {
            LAUNCH.remove(entity.getId());
            return;
        }
        Vec3 motion = entity.getDeltaMovement();
        if (entity instanceof Player) {
            double[] launch = LAUNCH.get(entity.getId());
            if (launch == null) {
                launch = new double[]{motion.x, motion.z, entity.level().getGameTime()};
                LAUNCH.put(entity.getId(), launch);
            }
            long age = entity.level().getGameTime() - (long) launch[2];
            double decay = Math.pow(AIR_DRAG, age);
            entity.setDeltaMovement(launch[0] * decay, motion.y * VERTICAL_DAMPING_FIX, launch[1] * decay);
        } else {
            entity.setDeltaMovement(motion.x * AIR_DRAG_FIX, motion.y * VERTICAL_DAMPING_FIX,
                    motion.z * AIR_DRAG_FIX);
        }
    }

    // ------------------------------------------------------------- 出伤延后

    /**
     * 被减帧的实体被击退：竖直初速 ÷4，水平初速不动。
     * <p>总位移 ≈ {@code v/(1-0.91)}，与初速成正比；水平砍成 1/4 滑行只剩 1/4，而 0.91 是写死常量，
     * 只能让水平保持满速。竖直不 ÷4 则重力 1/16 会让顶点变 16×，÷4 后
     * {@code (v/4)²/(2·g/16) = v²/(2g)} 仍是原版高度、滞空 4 倍。
     * 原版 {@code knockback()} 水平竖直共用同一 strength，故取消后照它的算法自己设速度。</p>
     */
    @SubscribeEvent
    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        LivingEntity entity = event.getEntity();
        if (!physicallySlowed(entity) || isExempt(entity)) {
            return;
        }
        double strength = event.getStrength();
        // 原版 knockback() 有抗性闸：d1 = 1 - KNOCKBACK_RESISTANCE（铁傀儡 1.0 ⇒ 不退）。取消原版就得自己补，
        // 否则本来纹丝不动的怪会被打飞。
        double scale = 1.0D - entity.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        if (scale <= 0.0D) {
            return;
        }
        Vec3 ratio = new Vec3(event.getRatioX(), 0.0D, event.getRatioZ());
        if (ratio.lengthSqr() < 1.0E-5D) {
            return;
        }
        Vec3 horizontal = ratio.normalize().scale(strength * scale);
        Vec3 motion = entity.getDeltaMovement();
        double vertical = entity.onGround()
                ? Math.min(0.4D, motion.y / 2.0D + strength * scale) / STRETCH
                : motion.y;
        event.setCanceled(true);
        entity.hasImpulse = true;
        entity.setDeltaMovement(motion.x / 2.0D - horizontal.x, vertical, motion.z / 2.0D - horizontal.z);
    }

    /** 被减帧的实体起跳时初速 ×1/4。重力已 ×1/16，初速不缩顶点会变 16 倍；
     *  缩后 {@code (v/4)²/(2·g/16)=v²/(2g)}，顶点回原版、滞空 4 倍，与走路的尺子一致。 */
    @SubscribeEvent
    public static void onLivingJump(LivingEvent.LivingJumpEvent event) {
        LivingEntity entity = event.getEntity();
        if (!physicallySlowed(entity) || isExempt(entity)) {
            return;
        }
        Vec3 motion = entity.getDeltaMovement();
        double factor = 1.0D / STRETCH;
        entity.setDeltaMovement(motion.x * factor, motion.y * factor, motion.z * factor);
    }

    /**
     * 被减帧的实体打出近战伤害时先记下，延后重放。
     * <p>延后 = {@code (STRETCH-1)×已挥出刻数}：原版 6 刻挥砍第 6 刻出伤，即延后 18 刻、落在拉长后的第 24 刻；
     * 第 2 刻出伤只延后 6 刻，始终贴同一动画相位。</p>
     * <p>拦 {@code LivingAttackEvent}（{@code hurt} 偏移 3）：取消后 {@code hurt()} 返回 false，
     * {@code Mob.doHurtTarget}（偏移 136）不会给击退，到点重放再完整走一遍。
     * 拦 {@code LivingHurtEvent} 不行：它在 {@code actuallyHurt}(void) 里，只清零伤害，{@code hurt()} 仍 true。</p>
     * <p>只拦近战（player_attack / mob_attack / mob_attack_no_aggro）；魔法、爆炸、弹射物与自家技能本就瞬发，
     * 一起延后会在 18 刻后集中爆出。</p>
     */
    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        if (replaying || event.getAmount() <= 0.0F) {
            return;
        }
        DamageSource source = event.getSource();
        boolean melee = source.is(DamageTypes.PLAYER_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO);
        if (!melee) {
            return;
        }
        if (!(source.getEntity() instanceof LivingEntity attacker) || !physicallySlowed(attacker) || isExempt(attacker)) {
            return;
        }
        int elapsed = Math.max(0, attacker.swingTime);
        int delay = (STRETCH - 1) * (elapsed > 0 ? elapsed : 6);
        delay = Mth.clamp(delay, 2, 60);
        event.setCanceled(true);
        PENDING.add(new PendingHit(event.getEntity(), event.getSource(), event.getAmount(),
                event.getEntity().level().getGameTime() + delay, attacker));
    }

    private static void flushPending() {
        if (PENDING.isEmpty()) {
            return;
        }
        List<PendingHit> due = new ArrayList<>();
        Iterator<PendingHit> it = PENDING.iterator();
        while (it.hasNext()) {
            PendingHit hit = it.next();
            if (hit.target().level().getGameTime() >= hit.readyAt()) {
                it.remove();
                due.add(hit);
            }
        }
        for (PendingHit hit : due) {
            LivingEntity target = hit.target();
            LivingEntity attacker = hit.attacker();
            // 三道保险：目标已死/换维度、攻击者死了、跑出 4 格 —— 都不补刀，否则隔空掉血。
            // isRemoved() 也要挡：区块卸载后对象还活着、isAlive() 仍 true，补刀等于给幽灵掉血。
            if (target.isRemoved() || attacker.isRemoved() || !target.isAlive() || !attacker.isAlive()) {
                continue;
            }
            if (target.level() != attacker.level() || attacker.distanceToSqr(target) > 16.0D) {
                continue;
            }
            replaying = true;
            try {
                target.invulnerableTime = 0;
                target.hurt(hit.source(), hit.amount());
            } finally {
                replaying = false;
            }
        }
    }

    // ----------------------------------------------------------------- 节拍

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        reconcileModifiers();
        tickDown(SERVER, false);
        flushPending();
    }

    /** 每刻对账修改器：手持拔刀剑当场失效、放下刀当场恢复。只在已挂减帧的实体上做事；
     *  换刀不能在 {@link #apply} 时只判一次。 */
    private static void reconcileModifiers() {
        if (SERVER.isEmpty()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (int id : new HashMap<>(SERVER).keySet()) {
            LivingEntity living = findLiving(server, id);
            if (living == null) {
                continue;
            }
            if (isExempt(living)) {
                removeModifiers(living);
            } else {
                addModifiers(living);
            }
            // 玩家的空中弹道由他自己的客户端算（服务端每刻改写会被客户端顶回来），这里只管生物。
            if (!(living instanceof Player)) {
                applyAirPhysics(living);
            }
        }
    }

    /** 物理上是否受影响：计时表或重力修改器任一在即算。到期那一两刻两者可能错位（服务端已摘、客户端没走完），
     *  以重力修改器兜底，否则「起跳初速是否 ÷4」和「重力是否 1/16」对不上，会蹦得极高。 */
    private static boolean physicallySlowed(LivingEntity entity) {
        return isSlowed(entity) || hasGravityModifier(entity);
    }

    private static boolean hasGravityModifier(LivingEntity entity) {
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        return gravity != null && gravity.getModifier(GRAVITY_UUID) != null;
    }

    /** 找生物：先玩家表，再各维度实体表。玩家走 {@code level.getEntity(id)} 可能拿不到，
     *  漏了修改器到期摘不掉，会一直半飘。 */
    private static LivingEntity findLiving(MinecraftServer server, int id) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.getId() == id) {
                return player;
            }
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof LivingEntity living) {
                return living;
            }
        }
        return null;
    }

    private static void tickDown(Map<Integer, Integer> map, boolean client) {
        if (map.isEmpty()) {
            return;
        }
        List<Integer> expired = new ArrayList<>();
        Iterator<Map.Entry<Integer, Integer>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Integer> entry = it.next();
            int left = entry.getValue() - 1;
            if (left <= 0) {
                it.remove();
                expired.add(entry.getKey());
            } else {
                entry.setValue(left);
            }
        }
        if (!client) {
            for (int id : expired) {
                expireOnServer(id);
            }
        }
    }

    /** 到期时把修改器摘掉；实体已经不在（被卸载/移除）就只丢表项。 */
    private static void expireOnServer(int id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        LivingEntity living = findLiving(server, id);
        if (living == null) {
            return;
        }
        removeModifiers(living);
    }

    /** 客户端：丢掉过期表项。这里不递减任何东西——剩余刻数由「到期刻 − gameTime」算出，
     *  处理器一刻被调一次还是三次都不影响结果。 */
    public static void tickClient(long gameTime) {
        CLIENT_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= gameTime);
    }

    // ----------------------------------------------------------------- 清理

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SERVER.clear();
        CLIENT_UNTIL.clear();
        PENDING.clear();
    }
}
