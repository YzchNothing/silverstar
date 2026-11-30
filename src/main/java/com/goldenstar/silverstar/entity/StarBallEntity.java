package com.goldenstar.silverstar.entity;

import com.goldenstar.silverstar.registry.SSEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 星弹：按 {@code [ALT] + [左键]} 打出去的那颗球。
 *
 * <p>来源是秘法涡流的 {@code VanShAttackEntity}（作者 Luoee 已授权，见 mods.toml 署名）。
 * 那边是「元式」武器的远程技能：瞬移到眼前、4 格/刻直线飞行、命中必杀、命中后原地炸开。
 * 这里只搬弹体本身与它的拖尾表现，伤害与速度做成构造参数，方便挂到我们自己的刀上。</p>
 *
 * <p><b>几个必须保持的细节</b>：</p>
 * <ul>
 *   <li>轨迹点只在<b>客户端</b>记录（20 个），服务端不记；渲染直接用这份列表。</li>
 *   <li>速度不是直接给的，每刻把速度重设成「方向 × 2.6」——所谓 4.0 只是初速，
 *       真正巡航速度是 2.6 格/刻。原版就是这么写的，改快了会穿过实体的判定。</li>
 *   <li>命中后不立刻删：进入 40 刻的「消散」阶段，位置冻结、速度清零，
 *       客户端每刻裁掉尾部轨迹点（{@code (1 - 进度) * 20}），于是尾巴像被吸回去。</li>
 * </ul>
 */
public class StarBallEntity extends Projectile {

    /** 消散动画长度（刻）。 */
    private static final int DEATH_DURATION = 40;

    /** 客户端保留多少个轨迹点。 */
    private static final int TRAIL_LENGTH = 20;

    /** 巡航速度：原作把速度钳在这个值，初速只维持一瞬间。 */
    private static final double CRUISE_SPEED = 2.6D;

    /** 锁定半径（以施放瞬间的玩家为圆心）。手动锁定不受这条限制。 */
    private static final double HOMING_RANGE = 10.0D;

    /** 前几刻按准星方向直飞，之后才开始拐。 */
    private static final int STRAIGHT_TICKS = 4;

    /** 每刻最多转多少度。 */
    private static final double MAX_TURN_DEGREES = 40.0D;

    /** 夹角大于这个值就算“在急拐”，速度降到 {@link #TURN_SPEED}。 */
    private static final double SLOW_TURN_DEGREES = 60.0D;

    /** 急拐时的速度（格/刻）。半径 = 1.8 / 0.698 ≈ 2.6 格。 */
    private static final double TURN_SPEED = 1.8D;

    /** 有锁定时速度倍率。 */
    private static final double LOCK_SPEED_BOOST = 1.2D;

    /** 这么近、夹角又不大的时候直接对准，别在目标身边擦过去。 */
    private static final double AIM_ASSIST_RANGE = 3.0D;

    /** 目标死了之后还能继续飞多少刻（3 秒）。 */
    private static final int LOST_FLY_TICKS = 60;

    /**
     * 全程没有目标时能飞多少刻（2.5 秒）。
     *
     * <p>本来是 10 秒，但巡航 2.6 格/刻 = 52 格/秒，10 秒要飞 520 格；
     * 而弹体只同步到 128 格内，玩家两秒多就看不见它了，「10 秒后爆炸」等于炸在视野外。
     * 缩到 2.5 秒 ≈ 130 格，爆点正好压在同步范围的边缘，看得见。</p>
     */
    private static final int FREE_FLY_TICKS = 50;

    /** 无锁定时飞这么远就自己炸（格）：2.6 格/刻大约 15 刻。 */
    private static final double FREE_FLY_DISTANCE = 40.0D;

    /** 默认初速（格/刻）。 */
    public static final double DEFAULT_SPEED = 4.0D;

    private static final EntityDataAccessor<Float> DATA_HITBOX =
            SynchedEntityData.defineId(StarBallEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_DYING =
            SynchedEntityData.defineId(StarBallEntity.class, EntityDataSerializers.BOOLEAN);

    private int lifeTicks;
    /** 咬住的目标实体 id，-1 = 没有目标（直线飞行）。 */
    private int homingTargetId = -1;
    /** 目标中途死了：方向冻结、不再转向、只等寿命耗尽后爆炸。 */
    private boolean targetLost;
    /** 目标死后已经飞了多少刻。 */
    private int lostTicks;
    /** 当前速度上限（格/刻）：有锁定 3.12，直飞 2.6，急拐 1.8。 */
    private double speedLimit = CRUISE_SPEED;
    private int maxLifeTicks = FREE_FLY_TICKS;
    /** 已经飞了多远（格），无锁定弹拿它当寿命。 */
    private double travelled;
    /** 伤害口径，发射那一刻取定（见 {@link StarShotStats}）。 */
    private float playerValue;
    private float bladeValue;
    private int refine;
    private double speed = DEFAULT_SPEED;
    private boolean hasHit;
    private float hitboxSize = 1.5F;
    private int deathTicks;

    /** 轨迹点（仅客户端有意义）。 */
    private final List<Vec3> trailPositions = new ArrayList<>();

    public StarBallEntity(EntityType<? extends StarBallEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.refreshDimensions();
    }

    /**
     * 从射手眼前发一颗。
     *
     * @param level   所在世界
     * @param shooter 射手
     * @param stack   手里那把刀：伤害口径从它身上取（玩家数值 / 拔刀剑数值 / 精炼数）
     * @param damage  保留参数（现在伤害由 {@link StarShotStats} 算，不再吃这个值）
     * @param speed   初速（格/刻）
     */
    public StarBallEntity(Level level, LivingEntity shooter, ItemStack stack, double damage, double speed) {
        this(SSEntities.STAR_BALL.get(), level);
        this.setOwner(shooter);
        // 三个数在发射这一刻取定，之后玩家换装备也不再变（与特效按出生冻结同一套规矩）。
        if (shooter instanceof Player player) {
            this.playerValue = StarShotStats.playerValue(player, stack);
        }
        this.bladeValue = StarShotStats.bladeValue(stack);
        this.refine = StarShotStats.refine(stack);
        this.speed = speed;
        this.moveTo(shooter.getX(), shooter.getEyeY() - 0.1D, shooter.getZ());
    }

    /** 让玩家朝准星方向打一颗（给指令和将来的 SA 用）。 */
    public static StarBallEntity fire(LivingEntity shooter, ItemStack stack, double damage, double speed) {
        Vec3 dir = shooter.getViewVector(1.0F);
        return fireFrom(shooter, stack, shooter.getEyePosition().add(dir.scale(1.0D)), dir, damage, speed);
    }

    /** 从指定位置沿指定方向打一颗（SA 要从刀尖出手，不能从眼睛出手）。 */
    public static StarBallEntity fireFrom(LivingEntity shooter, ItemStack stack, Vec3 origin, Vec3 dir,
                                          double damage, double speed) {
        Level level = shooter.level();
        StarBallEntity ball = new StarBallEntity(level, shooter, stack, damage, speed);
        ball.moveTo(origin.x, origin.y, origin.z);
        ball.shoot(dir.x, dir.y, dir.z, (float) speed, 0.0F);
        ball.setOwner(shooter);
        ball.lockTarget(shooter);
        level.addFreshEntity(ball);
        // 出手音效照抄原作：音量 0.8、音高 0.6~1.0 随机。
        level.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(),
                com.goldenstar.silverstar.registry.SSSounds.STAR_SHOT_SHOOT.get(),
                SoundSource.PLAYERS, 0.8F, 0.6F + level.random.nextFloat() * 0.4F);
        return ball;
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_HITBOX, this.hitboxSize);
        this.entityData.define(DATA_DYING, Boolean.FALSE);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(this.hitboxSize, this.hitboxSize);
    }

    public float getHitboxSize() {
        return this.hitboxSize;
    }

    public void setHitboxSize(float size) {
        this.hitboxSize = size;
        this.entityData.set(DATA_HITBOX, size);
        this.refreshDimensions();
    }

    public boolean isDying() {
        return this.entityData.get(DATA_DYING);
    }

    /** 消散进度 0 → 1，给渲染器做收尾动画。 */
    public float getDeathProgress() {
        return this.isDying() ? Math.min(1.0F, this.deathTicks / (float) DEATH_DURATION) : 0.0F;
    }

    /** 客户端读到的轨迹（拷贝一份，避免渲染中途被 tick 改掉）。 */
    public List<Vec3> getTrailPositions() {
        return new ArrayList<>(this.trailPositions);
    }

    @Override
    public void tick() {
        super.tick();

        if (this.isDying()) {
            this.deathTicks++;
            this.trimDeathTrail();
            if (this.deathTicks >= DEATH_DURATION) {
                this.discard();
            }
            return;
        }

        this.recordTrailPosition();

        if (this.hasHit) {
            this.startDying();
            return;
        }

        this.lifeTicks++;
        if (this.targetLost) {
            this.lostTicks++;
            if (this.lostTicks > LOST_FLY_TICKS) {
                // 目标死了之后还能再飞 3 秒，时间到就自己炸。
                this.detonate();
                return;
            }
        }
        if (this.lifeTicks > this.maxLifeTicks) {
            // 全程没有目标：飞满 2.5 秒（约 130 格）自己炸掉，不留一颗永远飞下去的球。
            this.detonate();
            return;
        }

        if (!this.level().isClientSide) {
            // 先转向，再判命中——否则这一 tick 的线段还是上一 tick 的方向。
            this.steerTowardsTarget();
            // 追着目标飞的时候直接穿墙；目标丢了或本来就没目标就恢复撞方块。
            boolean passBlocks = this.homingTargetId >= 0 && !this.targetLost;
            this.checkCollisions(passBlocks);
            if (this.isRemoved()) {
                // 这一 tick 已经炸掉了，别再往后走（位置、朝向都是给活着的球准备的）。
                return;
            }
        }

        Vec3 motion = this.getDeltaMovement();
        if (!motion.equals(Vec3.ZERO)) {
            // 原作把速度钳在 2.6：初速 4.0 只维持一瞬间，之后匀速巡航。
            Vec3 wanted = motion.scale(10.0D);
            Vec3 used = wanted.lengthSqr() <= this.speedLimit
                    ? wanted
                    : wanted.normalize().scale(this.speedLimit);
            this.setDeltaMovement(used);
            motion = used;
        }

        Vec3 next = this.position().add(motion);
        this.setPos(next.x, next.y, next.z);

        if (!this.level().isClientSide) {
            this.travelled += motion.length();
            // 无锁定弹飞满 40 格就炸；锁定中/刚丢目标的那段不受这条限制。
            if (this.homingTargetId < 0 && !this.targetLost && this.travelled >= FREE_FLY_DISTANCE) {
                this.detonate();
                return;
            }
        }

        if (!motion.equals(Vec3.ZERO)) {
            double flat = motion.horizontalDistance();
            this.setYRot((float) (Mth.atan2(motion.x, motion.z) * (180.0F / (float) Math.PI)));
            this.setXRot((float) (Mth.atan2(motion.y, flat) * (180.0F / (float) Math.PI)));
            this.yRotO = this.getYRot();
            this.xRotO = this.getXRot();
        }

        if (this.level().isClientSide) {
            this.spawnTrailParticles();
        }
    }

    /**
     * 发射瞬间决定咬谁：<b>手动锁定优先</b>，其次才是 10 格内自动挑一个。
     *
     * <p>手动锁定来自拔刀剑自己的锁敌（按住潜行选中目标，存进刀状态里），
     * 不受 10 格限制；但它只在<b>发射这一瞬</b>读一次——之后目标 id 就记在弹幕身上，
     * 玩家松手或换刀都不会让这颗弹幕丢掉目标。</p>
     */
    private void lockTarget(LivingEntity shooter) {
        LivingEntity manual = manualTarget(shooter);
        if (manual != null) {
            this.homingTargetId = manual.getId();
            this.speedLimit = CRUISE_SPEED * LOCK_SPEED_BOOST;
            return;
        }
        double rangeSqr = HOMING_RANGE * HOMING_RANGE;
        LivingEntity best = null;
        double bestDistSqr = rangeSqr;
        AABB box = shooter.getBoundingBox().inflate(HOMING_RANGE);
        for (LivingEntity candidate : shooter.level().getEntitiesOfClass(LivingEntity.class, box)) {
            if (candidate == shooter || !candidate.isAlive() || candidate.isSpectator()) {
                continue;
            }
            double distSqr = candidate.distanceToSqr(shooter.getX(), shooter.getY(), shooter.getZ());
            if (distSqr <= bestDistSqr) {
                bestDistSqr = distSqr;
                best = candidate;
            }
        }
        this.homingTargetId = best == null ? -1 : best.getId();
        this.speedLimit = this.homingTargetId >= 0 ? CRUISE_SPEED * LOCK_SPEED_BOOST : CRUISE_SPEED;
    }

    /** 读玩家手里那把刀当前锁定的目标（潜行选中的那个），没有就返回 null。 */
    private static LivingEntity manualTarget(LivingEntity shooter) {
        ItemStack stack = shooter.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            return null;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        // 注意：不能写成 .map(state -> state.getTargetEntity(...))——没锁定目标时它返回 null，
        // LazyOptional.map 内部是 Optional.of(...)，会直接 NPE（17:19 那次崩溃就是踩在这里）。
        Entity locked = state == null ? null : state.getTargetEntity(shooter.level());
        if (locked instanceof LivingEntity target && target != shooter
                && target.isAlive() && !target.isSpectator() && !target.isRemoved()) {
            return target;
        }
        return null;
    }

    /** 当前咬住的目标；目标没了就返回 null。 */
    private LivingEntity resolveTarget() {
        if (this.homingTargetId < 0) {
            return null;
        }
        Entity entity = this.level().getEntity(this.homingTargetId);
        if (!(entity instanceof LivingEntity living) || !living.isAlive()
                || living.isSpectator() || living.isRemoved()) {
            return null;
        }
        return living;
    }

    /**
     * 目标中途没了：方向就地冻住，速度回到巡航速度，之后不再转向也不再穿墙。
     *
     * <p>方向不主动改——{@code getDeltaMovement()} 原封不动留着，这一 tick 之后
     * 就是一条直线。是否撞墙交给 {@code passBlocks}：这里一置 {@code targetLost}，
     * 下一 tick 的 {@link #tick()} 就会恢复方块碰撞（在方块里的会当场撞爆）。</p>
     */
    private void onTargetLost() {
        if (this.targetLost) {
            return;
        }
        this.targetLost = true;
        this.homingTargetId = -1;
        this.lostTicks = 0;
        this.speedLimit = CRUISE_SPEED;
    }

    /**
     * 每刻把速度方向朝目标掰最多 {@link #MAX_TURN_DEGREES} 度，并按拐弯幅度调速度上限。
     *
     * <p>前 {@link #STRAIGHT_TICKS} 刻按准星方向直飞，让上挑那一刀的方向感还在；
     * 之后才开始拐。转向用「当前方向 × 期望方向」得到的轴做旋转，方向会一直保持单位长度，
     * 速度大小交给 {@link #tick()} 里那段按 {@code speedLimit} 的钳制统一处理。</p>
     */
    private void steerTowardsTarget() {
        if (this.homingTargetId < 0 || this.targetLost || this.lifeTicks < STRAIGHT_TICKS) {
            return;
        }
        LivingEntity target = this.resolveTarget();
        if (target == null) {
            this.onTargetLost();
            return;
        }
        Vec3 current = this.getDeltaMovement();
        if (current.lengthSqr() < 1.0E-6D) {
            return;
        }
        Vec3 wanted = target.getEyePosition().subtract(this.position());
        double distance = wanted.length();
        if (distance < 1.0E-6D) {
            return;
        }
        wanted = wanted.normalize();

        double degrees = Math.toDegrees(
                Math.acos(Mth.clamp(current.normalize().dot(wanted), -1.0D, 1.0D)));
        double cruise = CRUISE_SPEED * LOCK_SPEED_BOOST;

        if (distance <= AIM_ASSIST_RANGE && degrees < 90.0D) {
            // 已经贴到 3 格内：直接对准，别在目标身边擦过去再绕一圈。
            this.setDeltaMovement(wanted.scale(current.length()));
            this.speedLimit = cruise;
            return;
        }
        if (degrees <= MAX_TURN_DEGREES) {
            this.setDeltaMovement(wanted.scale(current.length()));
        } else {
            Vector3f axis = new Vector3f(
                    (float) (current.y * wanted.z - current.z * wanted.y),
                    (float) (current.z * wanted.x - current.x * wanted.z),
                    (float) (current.x * wanted.y - current.y * wanted.x));
            if (axis.lengthSquared() < 1.0E-8F) {
                // 正对着或正背着，没有旋转轴：正背对着时直接把方向翻过来。
                this.setDeltaMovement(wanted.scale(current.length()));
            } else {
                axis.normalize();
                Quaternionf rotation = new Quaternionf()
                        .rotationAxis((float) Math.toRadians(MAX_TURN_DEGREES), axis);
                Vector3f turned = new Vector3f((float) current.x, (float) current.y, (float) current.z)
                        .rotate(rotation)
                        .normalize()
                        .mul((float) current.length());
                this.setDeltaMovement(turned.x, turned.y, turned.z);
            }
        }
        // 急拐时降到 1.8（转弯半径约 2.6 格），平飞时保持 3.12。
        this.speedLimit = degrees > SLOW_TURN_DEGREES ? TURN_SPEED : cruise;
    }

    private void startDying() {
        this.deathTicks = 0;
        this.setDeltaMovement(Vec3.ZERO);
        this.entityData.set(DATA_DYING, Boolean.TRUE);
    }

    /** 消散阶段把尾巴一点点收回去（仅客户端，轨迹本来就只在客户端）。 */
    private void trimDeathTrail() {
        if (!this.level().isClientSide) {
            return;
        }
        int keep = (int) ((1.0F - this.getDeathProgress()) * TRAIL_LENGTH);
        while (this.trailPositions.size() > keep) {
            this.trailPositions.remove(0);
        }
    }

    private void recordTrailPosition() {
        if (!this.level().isClientSide) {
            return;
        }
        this.trailPositions.add(this.position());
        while (this.trailPositions.size() > TRAIL_LENGTH) {
            this.trailPositions.remove(0);
        }
    }

    /**
     * 命中判定。
     *
     * @param passBlocks 为真时跳过方块碰撞（锁定目标期间可以穿墙），实体命中照判。
     */
    private void checkCollisions(boolean passBlocks) {
        Vec3 from = this.position();
        Vec3 to = from.add(this.getDeltaMovement());
        AABB box = this.getBoundingBox()
                .expandTowards(this.getDeltaMovement())
                .inflate(this.hitboxSize);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                this.level(), this, from, to, box, this::canHitEntity);
        if (hit != null) {
            this.onHitEntity(hit);
            return;
        }
        if (passBlocks) {
            return;
        }
        BlockHitResult blockHit = this.level().clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (blockHit.getType() != HitResult.Type.MISS) {
            this.onHitBlock(blockHit);
        }
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return target != this.getOwner() && target instanceof LivingEntity && !target.isSpectator();
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        if (this.level().isClientSide || this.hasHit) {
            return;
        }
        this.hasHit = true;
        this.detonate();

        if (hit.getEntity() instanceof LivingEntity target) {
            // 魔法伤害，算在玩家头上：无视护甲，只被抗性/保护削减；击杀与死亡提示都归玩家。
            // 数值 = (玩家数值 + 拔刀剑数值 + 精炼数) * 1.5，发射那一刻就已取定。
            float amount = (this.playerValue + this.bladeValue + this.refine) * StarShotStats.HIT_MULTIPLIER;
            if (amount > 0.0F) {
                target.hurt(StarShotStats.magic(this.level(), this.getOwner()), amount);
            }
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        if (this.level().isClientSide || this.hasHit) {
            return;
        }
        this.hasHit = true;
        this.detonate();
    }

    /**
     * 炸开的一瞬间：声音 + 生成那团「幻境」（{@link StarBurstEntity}）。
     *
     * <p>幻境实体自己管后续 55 刻的表现与范围判定，弹体这边只负责把它放出来。</p>
     */
    private void detonate() {
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        // 命中/炸开音效照抄原作：音量 20（就是他们那个“炸耳朵”的设定）、音高 1.0±0.15。
        server.playSound(null, this.getX(), this.getY(), this.getZ(),
                com.goldenstar.silverstar.registry.SSSounds.STAR_SHOT_HIT.get(),
                SoundSource.WEATHER, 20.0F, 0.85F + server.random.nextFloat() * 0.3F);

        StarBurstEntity burst = new StarBurstEntity(server, this.getOwner(),
                this.playerValue, this.bladeValue, this.refine);
        burst.moveTo(this.getX(), this.getY(), this.getZ());
        server.addFreshEntity(burst);
        // 炸开即消失：不留 40 刻的收缩动画，否则幻境已经铺开、中间那颗球还挂着。
        this.discard();
    }

    private void spawnTrailParticles() {
        if (this.isDying()) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            this.level().addParticle(ParticleTypes.ELECTRIC_SPARK,
                    this.getX() + (this.random.nextDouble() - 0.5D) * 0.5D,
                    this.getY() + (this.random.nextDouble() - 0.5D) * 0.5D,
                    this.getZ() + (this.random.nextDouble() - 0.5D) * 0.5D,
                    0.0D, 0.0D, 0.0D);
        }
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.lifeTicks = tag.getInt("LifeTicks");
        this.playerValue = tag.getFloat("PlayerValue");
        this.bladeValue = tag.getFloat("BladeValue");
        this.refine = tag.getInt("Refine");
        this.speed = tag.getDouble("Speed");
        this.hitboxSize = tag.getFloat("HitboxSize");
        this.deathTicks = tag.getInt("DeathTicks");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("LifeTicks", this.lifeTicks);
        tag.putFloat("PlayerValue", this.playerValue);
        tag.putFloat("BladeValue", this.bladeValue);
        tag.putInt("Refine", this.refine);
        tag.putDouble("Speed", this.speed);
        tag.putFloat("HitboxSize", this.hitboxSize);
        tag.putInt("DeathTicks", this.deathTicks);
    }

    /** 命中那一下会打多少（调试用；实际结算在 {@link #onHitEntity}）。 */
    public double getDamage() {
        return (this.playerValue + this.bladeValue + this.refine) * StarShotStats.HIT_MULTIPLIER;
    }
}
