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
 * 减帧：被挂上的生物，动作、动画、出伤时间都被拉长 {@link #STRETCH} 倍。
 *
 * <p>这不是「卡住」，是「慢放」。以前那版的做法是取消 {@code LivingTickEvent}、让整只生物每 3 刻
 * 只推进 1 刻，结果连受击红闪、死亡动画、药水计时一起冻住；现在改成每一帧都照常跑，只是
 * <b>每一帧只让它推进 1/4</b>：</p>
 *
 * <ul>
 *   <li><b>动作</b>：{@code MOVEMENT_SPEED} 挂 {@code MULTIPLY_TOTAL = -0.75}（速度 1/4），
 *       Forge 的 {@code ENTITY_GRAVITY} 挂 {@code MULTIPLY_TOTAL = -0.9375}（重力 1/16）。
 *       重力必须比速度多降一档：时间是 {@code 速度 / 加速度}，速度 ×1/4、时间要 ×4，
 *       加速度就得 ×1/16；起跳与击退的初速再各按 1/4 收掉，于是「位移不变、时间 ×4」对
 *       走动、跳跃、坠落、击退全都成立（详见 {@link #onLivingJump} / {@link #onLivingKnockBack}）。
 *       走属性而不是每刻把位置往回拉，是因为玩家移动是客户端预测的，服务端往回拉会每刻橡皮筋。</li>
 *   <li><b>动画</b>：客户端自己维护浮点进度、逐刻把 {@code attackAnim} 往前推 1/(6×4)，
 *       6 刻的一刀变成 24 刻、而且是平滑的慢，不是四刻一跳。</li>
 *   <li><b>出伤时间</b>：它在 {@code LivingAttackEvent} 里把这一下拦下来，延后
 *       {@code (STRETCH - 1) × 已挥出的刻数} 再重放，让伤害落在被拉长后的同一动画相位上。
 *       拦截点必须是 {@code LivingAttackEvent} 而不是 {@code LivingHurtEvent}：后者在
 *       {@code actuallyHurt} 里，那是 {@code void} 方法，取消它只会把伤害清零，
 *       {@code hurt()} 仍然返回 true，于是 {@code Mob.doHurtTarget} 照样把击退给出来——
 *       表现就是「挥臂打了一下，没伤害却把人推开了」。</li>
 * </ul>
 *
 * <p><b>明确不动</b>：受伤与扣血、无敌帧（{@link StarDamage} 本来就会清）、死亡判定与掉落、
 * 药水计时、AI 决策与寻路节奏。它照常锁定你、照常追，只是跑不快、砍得慢。</p>
 *
 * <p>依赖方向是单向的：{@link StarDamage} 调 {@code StarSlow.apply}，本类<b>不认识</b>星辰伤害。
 * 以后想让某个技能单纯减速，直接调本类即可。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public final class StarSlow {

    /** 一次命中持续多久：40 刻 = 2 秒。重复命中只刷新，不叠加。 */
    public static final int DURATION = 40;

    /** 时间轴拉长几倍。4 = 每一帧只推进 1/4。 */
    public static final int STRETCH = 4;

    /** 位移速度修改器（{@code MULTIPLY_TOTAL -0.75} ⇒ 只剩 25%）。 */
    private static final UUID SPEED_UUID = UUID.fromString("5b0a9e2c-3f6d-4a51-9d70-6c1e2b8f4a10");

    /** 重力修改器：{@code MULTIPLY_TOTAL -0.9375} ⇒ 只剩 1/16。（加速度要比速度多降一档，见类注释。） */
    private static final UUID GRAVITY_UUID = UUID.fromString("9e4c7a11-2d58-4f0b-8e63-1a7c5d3b9f22");

    /** 服务端：id → 剩余刻数。服务端 tick 稳定，逐刻减一就够。 */
    private static final Map<Integer, Integer> SERVER = new HashMap<>();

    /**
     * 客户端：id → <b>到期刻</b>（客户端世界 {@code gameTime} 的绝对值）。
     *
     * <p>以前这里是「剩余刻数、每调一次减一」，结果紫光比减帧先消失：这个倒计时挂在
     * {@code ClientTickEvent} 上，而那个处理器一刻会被调不止一次（同样的毛病在挥砍动画上抓过一次），
     * 于是客户端 40 刻变成 20 刻、泛紫提前半秒没了。改成记到期刻之后，被调几次都不影响结果。</p>
     */
    private static final Map<Integer, Long> CLIENT_UNTIL = new HashMap<>();

    /**
     * 竖直阻尼的补齐系数。原版 {@code travel} 末尾是 {@code v.y *= 0.98}，那是「每刻一次」的硬编码；
     * 时间轴拉长 4 倍后应当变成 {@code 0.98^(1/4) ≈ 0.99496}，所以每刻再补乘一次两者之比。
     * 少了这一步，重力压到 1/16 而阻尼还是原速，上升段四成减速来自阻尼——顶点矮一截、坠落还发飘。
     */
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

    /**
     * 手持拔刀剑的玩家「免疫」减帧：状态照挂（计时、泛紫、指令查询都还在），但一点效果都不给。
     *
     * <p>这把刀本来就是星辉自己的东西，被自己的星辰砸中还被减速说不过去。判的是<b>主手现在拿的
     * 是什么</b>，所以战斗中换刀会当场生效／解除——服务端每刻对账，客户端动画层也跟着跳过。</p>
     */
    public static boolean isExempt(LivingEntity entity) {
        return entity instanceof Player player && player.getMainHandItem().getItem() instanceof ItemSlashBlade;
    }

    /**
     * 客户端：收到服务端通知后，本地也按同一套规则变慢。
     *
     * @param gameTime 客户端世界当前的 {@code gameTime}（由客户端自己取，本类不碰客户端类）
     */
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
     * 每刻跑一次：把「时间轴拉长」补齐到空气阻尼上，并且把玩家的空中转向锁死。
     *
     * <p>原版一次跳跃/被击飞，是「重力 + 每刻 0.98 竖直阻尼 + 每刻 0.91 空气阻力」三者一起决定的。
     * 我们已经有重力 1/16、初速 1/4，但 {@code 0.98}/{@code 0.91} 是写死的每刻常量、不随时间轴缩放，
     * 于是轨迹会变形。这里每刻补乘一次差，让它回到「原版轨迹的 4 倍慢放」。</p>
     *
     * <p>玩家额外锁一条：<b>空中只走弹道，不吃输入</b>。原版空中还能用 WASD 修正方向，是因为
     * {@code travel()} 非地面分支用的是 {@code flyingSpeed}(0.02)，它不吃 {@code MOVEMENT_SPEED}
     * 属性——我们缩不到它，只能每刻把水平速度写回「离地那一刻的初速 × 0.9765^刻数」，输入直接被覆盖。
     * 因为地面速度本来就已缩到 1/4，落点距离和原版一致，只是花了 4 倍时间。</p>
     *
     * <p>只锁玩家：僵尸没有「主观转向」，它的 AI 每刻自己写速度，锁了就是破坏 AI。
     * 创造飞行、鞘翅、游泳、骑乘、爬梯、藤蔓全部跳过，只锁真正的「空中那段弹道」。</p>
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
     * 被减帧的实体被击退时：<b>竖直初速 ÷4，水平初速不动</b>。
     *
     * <p>为什么不能把整个击退强度都 ÷4：原版击退是「给一个初速，然后每刻乘空气阻力 0.91」，
     * 总位移 ≈ {@code v / (1 - 0.91)}，跟初速成正比。初速砍到 1/4，滑行距离就只剩 1/4 ——
     * 而那条 0.91 是原版写死的常量，改不了，所以只能从初速这一侧补偿：水平保持满速，
     * 位移就和原版一样（只是衰减花的刻数不变、在世界时间上看着更慢）。</p>
     *
     * <p>竖直方向必须 ÷4：重力已经是 1/16，竖直初速不动的话顶点高度会变成 {@code 16 ×}；
     * 除以 4 之后 {@code (v/4)² / (2·g/16) = v² / (2g)} 仍是原版高度，滞空时间严格 4 倍。</p>
     *
     * <p>原版 {@code knockback()} 里水平和竖直共用同一个 {@code strength}，没法只改一边，
     * 所以这里取消原版、照它的算法自己设一次速度（{@code v.x/2 - dir*h}、竖直
     * {@code min(0.4, v.y/2 + strength)}）。</p>
     */
    @SubscribeEvent
    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        LivingEntity entity = event.getEntity();
        if (!physicallySlowed(entity) || isExempt(entity)) {
            return;
        }
        double strength = event.getStrength();
        // 原版 knockback() 里还有一道抗性闸：d1 = 1 - KNOCKBACK_RESISTANCE，铁傀儡是 1.0 ⇒ 一点都不退。
        // 我们取消原版自己设速度，就必须自己把这道闸补上，否则会把本来纹丝不动的怪打得飞起来。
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

    /**
     * 被减帧的实体起跳时，把初速按 {@code 1 / STRETCH} 收掉。
     *
     * <p>重力被挂成 ×(1/STRETCH²)，而跳跃初速原本不动，顶点高度 {@code h = v² / (2g)}
     * 就会变成原版的 {@code STRETCH²} 倍。初速收成 {@code v / STRETCH} 之后
     * {@code (v/4)² / (2·g/16) = v² / (2g)}，顶点高度回到原版、滞空时间严格变成 4 倍——
     * 和走路的「速度 1/4、时间 4 倍」是同一套尺子。</p>
     */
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
     * 被减帧的实体打出伤害时，这一下先不结算，记下来延后重放。
     *
     * <p>延后量 = {@code (STRETCH - 1) × 它这一刀已经挥出的刻数}。原版 6 刻的挥砍、在第 6 刻出伤，
     * 就是延后 18 刻、在被拉长后的第 24 刻落地；如果它第 2 刻就出伤，只延后 6 刻——始终贴着
     * 「同一动画相位」，而不是死等一个固定值。</p>
     *
     * <p><b>为什么拦 {@code LivingAttackEvent}</b>：这一道在 {@code LivingEntity.hurt} 的偏移 3，
     * 取消之后 {@code hurt()} 直接返回 false，原版那条「打中了就击退」的路径
     * （{@code Mob.doHurtTarget} 偏移 136）不会执行，整下攻击等于没发生；到点重放时再完整走一遍，
     * 伤害和击退就落在同一刻。以前拦 {@code LivingHurtEvent} 时它躲在 {@code actuallyHurt} 里
     * （{@code void} 方法），只把伤害清零、{@code hurt()} 仍返回 true，于是挥臂那一刻白给一次击退。</p>
     *
     * <p>只拦<b>近战</b>（{@code player_attack} / {@code mob_attack} / {@code mob_attack_no_aggro}）。
     * 魔法、爆炸、弹射物、以及我们自己技能的结算不走这里：那些本来就是瞬发的，
     * 一起延后会在 18 刻后突然一次性爆出来（幻境每刻一次的伤害尤其明显）。</p>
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
            // 三道保险：目标已死/已换维度、攻击者死了、跑出 4 格 —— 都不补刀，否则会「隔空掉血」。
            // isRemoved() 也挡上：区块卸载后对象还活着、isAlive() 仍是 true，往里补刀等于给幽灵掉血。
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

    /**
     * 每刻对账属性修改器：手持拔刀剑的玩家要<b>当场</b>失效，放下刀的玩家要<b>当场</b>恢复。
     *
     * <p>只在「减帧还挂着」的实体上做事，所以平时几乎不花时间。拔刀剑判定不能只在
     * {@link #apply} 时做一次——战斗中换刀很常见。</p>
     */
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

    /**
     * 物理上到底受不受影响。
     *
     * <p>只看计时表是不够的：到期那一两刻里，服务端已经摘了修改器、客户端的计时可能还没走完，
     * 或者反过来——计时归零了但重力修改器还在。这两种错位都会让「起跳初速按不按 1/4 算」和
     * 「重力是不是 1/16」对不上，结果就是一次跳得极高、落得极慢的蹦。所以这里以
     * <b>重力修改器是否还在</b>作为兜底判据。</p>
     */
    private static boolean physicallySlowed(LivingEntity entity) {
        return isSlowed(entity) || hasGravityModifier(entity);
    }

    private static boolean hasGravityModifier(LivingEntity entity) {
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        return gravity != null && gravity.getModifier(GRAVITY_UUID) != null;
    }

    /**
     * 找一只生物：先翻玩家表，再翻各维度的实体表。
     *
     * <p>玩家不一定能通过 {@code level.getEntity(id)} 拿到（实体管理器只管世界里的普通实体），
     * 少了这一步，玩家身上的修改器到期就摘不掉——他会一直半飘。</p>
     */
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

    /**
     * 客户端：把已经过期的表项丢掉。
     *
     * <p>这里不递减任何东西——客户端的剩余刻数是由「到期刻 − 当前 gameTime」算出来的，
     * 所以这个处理器一刻被调一次还是三次都不影响结果。</p>
     */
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
