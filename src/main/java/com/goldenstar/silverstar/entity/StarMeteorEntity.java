package com.goldenstar.silverstar.entity;

import com.goldenstar.silverstar.registry.SSEntities;
import com.goldenstar.silverstar.registry.SSSounds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 星陨雨点：从主箭落点上空砸下的星云立方。
 * <p>取自秘法涡流星云之弓箭雨（{@code NebulaBowArrowLow.triggerArrowRain} / {@code createSubArrow}，
 * 作者 Luoee，见 {@code mods.toml}）：落点水平 ±8 格内随机 {@code 20 + rand.nextInt(11)} 个，
 * 上方 20 格生成、朝落点飞、按主箭一半伤害结算。</p>
 * <p>照抄：速度 {@code launchSpeed(3) × 1.8 = 5.4 格/刻}；{@code aliveTicks} 从
 * {@code -rand.nextInt(20)} 起算错峰；每刻先算方块落点（{@code Block.COLLIDER}）再判实体，
 * 都命中时先结算实体；拖尾 30 点、相邻最多 0.75 格，消散 15 刻（现 30 刻）后删除。</p>
 * <p>伤害改自己的：{@code 玩家当前攻击力 × 0.75}，每波取一次冻在弹体上，落地对
 * {@link #IMPACT_RADIUS} 格内活物各结算一次。</p>
 */
public class StarMeteorEntity extends Projectile implements MeteorVisual {

    /** 消散动画长度（刻）：原作 15，跟着主箭一起拉长到 30。*/
    public static final int DEATH_DURATION = 30;

    /** 客户端保留多少个轨迹点。*/
    public static final int TRAIL_MAX_POINTS = 30;

    /** 相邻轨迹点的最大间距（格）：比星弹的 1.5 细，原作小箭就是 0.75。*/
    public static final double TRAIL_MAX_SPACING = 0.75D;

    /** 每颗伤害 = 玩家当前攻击力（含刀与药水）× 此系数；每波取一次冻在弹体上，同刀光「出生即判定」的规矩。 */
    public static final float DAMAGE_FACTOR = 0.75F;

    /** 落点范围伤害的半径（格）：落地不再"只打一个"，这一圈内的活物各吃一次。 */
    public static final double IMPACT_RADIUS = 2.0D;

    /** 一颗雨点伤害：玩家当前攻击力（含手上刀、力量等药水）× {@link #DAMAGE_FACTOR}，每波生成取一次。 */
    public static float damageOf(Player player) {
        return (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE) * DAMAGE_FACTOR;
    }

    /** 落点范围：以主箭落点为圆心、这么多格为半径的圆盘（原作是以落点为心的 8×8 方块）。*/
    public static final double RAIN_RADIUS = 8.0D;

    /** 生成高度：落点上方这么多格。*/
    public static final double SPAWN_HEIGHT = 20.0D;

    /** 生成高度上的额外抖动（格）：原作 {@code (rand - 0.5) * 2 * 8}。*/
    public static final double HEIGHT_JITTER = 8.0D;

    /** 飞行速度（格/刻）：原作 {@code launchSpeed(3.0) * 1.8}。*/
    public static final double SPEED = 5.4D;

    /** 不带参数时的颗数区间：20~28。*/
    public static final int DEFAULT_MIN_COUNT = 20;
    public static final int DEFAULT_MAX_COUNT = 28;

    private static final int LIFESPAN = 200;
    private static final float HITBOX = 0.5F;

    private static final EntityDataAccessor<Boolean> DATA_DYING =
            SynchedEntityData.defineId(StarMeteorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_DEATH_TICKS =
            SynchedEntityData.defineId(StarMeteorEntity.class, EntityDataSerializers.INT);

    private float damage;
    private int aliveTicks;
    private int deathAnimTicks;
    private boolean hasHitBlock;

    /** 轨迹点（只在客户端有意义）。*/
    private final MeteorTrail trail = new MeteorTrail(TRAIL_MAX_POINTS, TRAIL_MAX_SPACING);
    private Vec3 frozenHeadPos;

    public StarMeteorEntity(EntityType<? extends StarMeteorEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        // 与幻境同样的理由：碰撞箱只用来做碰撞，不该影响“画不画”的距离判定。
        this.noCulling = true;
    }

    /** 下一场星陨：以 {@code center} 为心撒 {@code count} 颗，伤害 {@code damage} 已冻结。 */
    public static int rain(ServerLevel level, LivingEntity shooter, Vec3 center, float damage, int count) {
        for (int i = 0; i < count; i++) {
            // 落点 = 半径 RAIN_RADIUS 的圆盘内均匀取一点；sqrt 防止大半落在圆心附近。
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double radius = RAIN_RADIUS * Math.sqrt(level.random.nextDouble());
            double dx = Math.cos(angle) * radius;
            double dz = Math.sin(angle) * radius;
            double dy = (level.random.nextDouble() - 0.5D) * 2.0D * HEIGHT_JITTER;

            Vec3 target = new Vec3(center.x + dx, center.y, center.z + dz);
            Vec3 spawn = new Vec3(target.x, center.y + dy + SPAWN_HEIGHT, target.z);

            StarMeteorEntity meteor = new StarMeteorEntity(SSEntities.STAR_METEOR.get(), level);
            meteor.setOwner(shooter);
            meteor.damage = damage;
            meteor.moveTo(spawn.x, spawn.y, spawn.z, 0.0F, 0.0F);
            Vec3 dir = target.subtract(spawn).normalize();
            meteor.shoot(dir.x, dir.y, dir.z, (float) SPEED, 0.0F);
            // 负数起步 = 各颗寿命错开（照抄原作，别改成暂停）。
            meteor.aliveTicks = -level.random.nextInt(20);
            level.addFreshEntity(meteor);
        }
        return count;
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_DYING, false);
        this.entityData.define(DATA_DEATH_TICKS, 0);
    }

    public boolean isDying() {
        return this.entityData.get(DATA_DYING);
    }

    private void setDying(boolean dying) {
        this.entityData.set(DATA_DYING, dying);
    }

    private int getDeathTicks() {
        return this.entityData.get(DATA_DEATH_TICKS);
    }

    private void setDeathTicksSynced(int ticks) {
        this.entityData.set(DATA_DEATH_TICKS, ticks);
    }

    /** 0~1 的消散进度，渲染拿它收缩方块、压暗拖尾。*/
    public float getDeathProgress(float partialTick) {
        if (!this.isDying()) {
            return 0.0F;
        }
        float ticks = this.getDeathTicks() + partialTick;
        return Math.min(ticks / DEATH_DURATION, 1.0F);
    }

    @Override
    public float meteorDeathProgress(float partialTick) {
        return this.getDeathProgress(partialTick);
    }

    @Override
    public MeteorTrail meteorTrail() {
        return this.trail;
    }

    public List<Vec3> getTrailPoints() {
        return this.trail.points();
    }

    public List<Vec3> getTrailPointsPrev() {
        return this.trail.previous();
    }

    public boolean isTrailInitialized() {
        return this.trail.isInitialized();
    }

    private void startDeathAnimation() {
        if (!this.isDying()) {
            this.setDying(true);
            this.deathAnimTicks = 0;
            this.setDeathTicksSynced(0);
            this.setDeltaMovement(Vec3.ZERO);
            this.frozenHeadPos = this.position();
        }
    }

    @Override
    public void tick() {
        super.tick();

        if (this.isDying()) {
            this.deathAnimTicks++;
            this.setDeathTicksSynced(this.deathAnimTicks);
            if (this.trail.isInitialized()) {
                this.trail.updateDying(this.frozenHeadPos != null ? this.frozenHeadPos : this.position(),
                        this.getDeathProgress(0.0F));
            }
            if (this.deathAnimTicks >= DEATH_DURATION) {
                this.discard();
            }
            return;
        }

        this.aliveTicks++;
        if (this.aliveTicks > LIFESPAN) {
            this.startDeathAnimation();
            return;
        }

        Vec3 from = this.position();
        Vec3 to = from.add(this.getDeltaMovement());

        BlockHitResult block = this.level().clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (block.getType() != HitResult.Type.MISS) {
            to = block.getLocation();
        }

        EntityHitResult entityHit = this.findEntityOnPath(from, to);
        if (entityHit != null) {
            this.onHitEntity(entityHit);
        }
        if (block.getType() != HitResult.Type.MISS && !this.hasHitBlock) {
            this.onHitBlock(block);
        }

        if (!this.hasHitBlock && !this.isDying()) {
            this.setPos(to.x, to.y, to.z);
            // 原作还调了 Entity.checkInsideBlocks()（SRG m_20101_），触发仙人掌、蜜块等方块回调。
            this.checkInsideBlocks();
        }

        if (!this.trail.isInitialized()) {
            this.trail.init(this.position());
        }
        this.trail.update(this.position());
    }

    private EntityHitResult findEntityOnPath(Vec3 from, Vec3 to) {
        return ProjectileUtil.getEntityHitResult(this.level(), this, from, to,
                this.getBoundingBox().expandTowards(this.getDeltaMovement()).inflate(HITBOX),
                this::canHitEntity);
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return target != this.getOwner()
                && target instanceof LivingEntity
                && !target.isSpectator()
                && target.isAlive();
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.level().isClientSide || this.isDying()) {
            return;
        }
        this.impactDamage();
        this.startDeathAnimation();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level().isClientSide || this.isDying()) {
            return;
        }
        // 每颗雨点落地都响一下；20~28 颗同时着地，音量压到 0.35、音高随机错开。
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS,
                0.35F, 1.3F + this.level().random.nextFloat() * 0.4F);
        this.impactDamage();
        this.startDeathAnimation();
    }

    /** 落点范围伤害：以自身为心、{@link #IMPACT_RADIUS} 格内活物各吃一次 {@link #damage}；
     *  不必正好砸中，砸在脚边也算。 */
    private void impactDamage() {
        if (this.level().isClientSide() || this.damage <= 0.0F) {
            return;
        }
        Entity owner = this.getOwner();
        Entity causer = owner == null ? this : owner;
        DamageSource source = StarShotStats.magic(this.level(), causer);
        for (LivingEntity victim : this.level().getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(IMPACT_RADIUS),
                e -> e != owner && !e.isSpectator() && e.isAlive())) {
            victim.invulnerableTime = 0;
            victim.hurt(source, this.damage);
        }
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(HITBOX, HITBOX);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 4096.0D;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.damage = tag.getFloat("Damage");
        this.aliveTicks = tag.getInt("AliveTicks");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Damage", this.damage);
        tag.putInt("AliveTicks", this.aliveTicks);
    }
}
