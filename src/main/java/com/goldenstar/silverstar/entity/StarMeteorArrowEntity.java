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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 星陨的主箭：从落点上空垂直落下，撞到地面那一刻在原地下一场箭雨。
 *
 * <p>这一层是照秘法涡流星云之弓的结构拆的——原作也是「主箭飞出去，命中点调用
 * {@code triggerArrowRain} 生成一堆子箭」，子箭的落点范围、生成高度、速度倍率全部以主箭
 * 的落点为基准。我们这里把主箭的来源换成指令：{@code /star meteor} 在施放者周围随机取一个
 * 落点，从落点上空生成一颗主箭，速度在 {@code 1.0 ~ 3.0 格/刻} 之间随机，落地即开雨。</p>
 *
 * <p>主箭只认方块，不撞生物（{@link #canHitEntity} 恒为 false）：定的是「撞到方块/地面
 * 才召唤箭雨」，穿过去比被路过的小怪截胡更符合这个用法。</p>
 *
 * <p>伤害跟着玩家走：{@code 玩家当前攻击力 × 0.75}，在<b>射出那一刻</b>算好并冻结，
 * 之后换刀换装备都不影响已经射出去的这一发。</p>
 */
public class StarMeteorArrowEntity extends Projectile implements MeteorVisual {

    /** 主箭速度下限（格/刻）。*/
    public static final double MIN_SPEED = 1.0D;

    /** 主箭速度上限（格/刻）。*/
    public static final double MAX_SPEED = 3.0D;

    /** 主箭的轨迹点数量：原作主箭与子箭都是 30 个点。*/
    public static final int TRAIL_MAX_POINTS = 30;

    /** 主箭的相邻点最大间距（格）：原作主箭 1.5，比子箭的 0.75 粗一倍。*/
    public static final double TRAIL_MAX_SPACING = 1.5D;

    /** 兜底寿命：正常落地就用不到它。*/
    private static final int LIFESPAN = 400;

    private static final float HITBOX = 0.6F;

    /** 落点在玩家周围这个半径内随机（圆盘均匀取点）。*/
    private static final double LAND_RADIUS = 10.0D;

    /** 生成在落点上方这么多格。*/
    private static final double SPAWN_HEIGHT = 12.0D;

    /** 落地后的消散时长（刻）：原作是 15，这里按用户要求拉长到 30（1.5 秒）让拖尾收得慢一点。*/
    public static final int DEATH_DURATION = 30;

    private static final EntityDataAccessor<Boolean> DATA_DYING =
            SynchedEntityData.defineId(StarMeteorArrowEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_DEATH_TICKS =
            SynchedEntityData.defineId(StarMeteorArrowEntity.class, EntityDataSerializers.INT);

    private int rainCount;
    private float rainDamage;
    private int aliveTicks;
    private int deathAnimTicks;
    private boolean fired;

    /** 消散时冻住的落点：拖尾的头点钉在这里，其余点往它收拢。*/
    private Vec3 frozenHeadPos;

    private final MeteorTrail trail = new MeteorTrail(TRAIL_MAX_POINTS, TRAIL_MAX_SPACING);

    public StarMeteorArrowEntity(EntityType<? extends StarMeteorArrowEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noCulling = true;
    }

    /**
     * 在施放者头顶生成一颗主箭，竖直向下飞，落地时下 {@code count} 颗的星陨。
     *
     * @return 生成的主箭（已经加进世界。
     */
    public static StarMeteorArrowEntity cast(ServerLevel level, Player player, int count) {
        // 伤害跟着玩家当前攻击力走（含手上刀与药水加成），主箭落地时再按这个数开雨。
        float damage = StarMeteorEntity.damageOf(player);

        // 落点：以玩家为圆心、半径 LAND_RADIUS 的圆盘里均匀随机取一点。
        // sqrt 让内外圈面积均匀，不加的话大半都堆在圆心。
        double angle = level.random.nextDouble() * Math.PI * 2.0D;
        double radius = LAND_RADIUS * Math.sqrt(level.random.nextDouble());
        double landX = player.getX() + Math.cos(angle) * radius;
        double landZ = player.getZ() + Math.sin(angle) * radius;
        double speed = MIN_SPEED + level.random.nextDouble() * (MAX_SPEED - MIN_SPEED);

        StarMeteorArrowEntity arrow = new StarMeteorArrowEntity(SSEntities.STAR_METEOR_ARROW.get(), level);
        arrow.setOwner(player);
        arrow.rainCount = count;
        arrow.rainDamage = damage;
        // 落点正上方 SPAWN_HEIGHT 格，竖直往下掉——水平速度是 0，所以一定落在 landX/landZ。
        arrow.moveTo(landX, player.getY() + SPAWN_HEIGHT, landZ, 0.0F, 0.0F);
        arrow.setDeltaMovement(0.0D, -speed, 0.0D);
        level.addFreshEntity(arrow);
        level.playSound(null, arrow.getX(), arrow.getY(), arrow.getZ(),
                SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 1.0F, 0.7F);
        return arrow;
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

    /** 0~1 的消散进度，渲染拿它收窄拖尾、缩小方块。*/
    public float getDeathProgress(float partialTick) {
        if (!this.isDying()) {
            return 0.0F;
        }
        float ticks = this.getDeathTicks() + partialTick;
        return Math.min(ticks / DEATH_DURATION, 1.0F);
    }

    /** 落地（或撞块）那一刻开始 15 刻消散：位置钉住、速度清零，拖尾往落点收拢。*/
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
    public MeteorTrail meteorTrail() {
        return this.trail;
    }

    @Override
    public float meteorDeathProgress(float partialTick) {
        return this.getDeathProgress(partialTick);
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

        if (this.aliveTicks++ > LIFESPAN) {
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

        this.setPos(to.x, to.y, to.z);

        if (block.getType() != HitResult.Type.MISS) {
            this.onHitBlock(block);
        }

        if (!this.trail.isInitialized()) {
            this.trail.init(this.position());
        }
        this.trail.update(this.position());
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.fired) {
            return;
        }
        this.fired = true;

        if (this.level() instanceof ServerLevel server) {
            Entity owner = this.getOwner();
            LivingEntity shooter = owner instanceof LivingEntity living ? living : null;
            if (shooter != null) {
                StarMeteorEntity.rain(server, shooter, result.getLocation(), this.rainDamage, this.rainCount);
            }
            server.playSound(null, result.getLocation().x, result.getLocation().y, result.getLocation().z,
                    SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 1.2F, 0.7F);
        }
        // 原作也是 startDeathAnimation 而不是 discard：留 15 刻让拖尾收拢、方块缩小。
        this.startDeathAnimation();
    }

    /** 主箭不撞生物：它只负责落地开雨。 */
    @Override
    protected boolean canHitEntity(Entity target) {
        return false;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(HITBOX, HITBOX);
    }

    @Override
    public boolean isPickable() {
        return false;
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
        this.rainCount = tag.getInt("RainCount");
        this.rainDamage = tag.getFloat("RainDamage");
        this.aliveTicks = tag.getInt("AliveTicks");
        this.fired = tag.getBoolean("Fired");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("RainCount", this.rainCount);
        tag.putFloat("RainDamage", this.rainDamage);
        tag.putInt("AliveTicks", this.aliveTicks);
        tag.putBoolean("Fired", this.fired);
    }
}
