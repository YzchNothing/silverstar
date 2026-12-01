package com.goldenstar.silverstar.entity;

import com.goldenstar.silverstar.registry.SSEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;


/**
 * 星弹炸开后的「幻境」（照秘法涡流的 {@code VanShFantasy}，作者 Luoee 已授权）。
 * <p>纯表现实体，寿命 55 刻：0~5 淡入、5~45 常亮、45~55 淡出，到点自删。
 * 视觉是发光核心 + 两圈高速自转立方体（{@code StarBurstRenderer}）。不结算原作那套伤害
 * ——「10 格清场必杀」属超模，没有搬；它以后是新刀常态 SA 的视觉表现，伤害那时再定。</p>
 */
public class StarBurstEntity extends Entity {


    /** 总寿命（刻）。 */
    private static final int TOTAL_LIFE_TIME = 55;

    /** 淡入 / 淡出各多少刻。 */
    private static final int FADE_IN_TIME = 5;
    private static final int FADE_OUT_TIME = 10;

    /** 范围伤害半径（格），照原作 10 格。 */
    private static final double KILL_RANGE = 10.0D;


    private int lifeTime;
    private float eae;
    private Entity attacker;

    /** 伤害口径，出生那一刻取定（见 {@link StarShotStats}）：每刻对范围内每个生物结算一次
     *  {@code (玩家数值 + 拔刀剑数值 + 精炼数) * 0.9}。用精炼数而非杀敌数：杀敌数动辄上万，
     *  进公式就是每刻几万点，量级完全不可控。 */
    private float playerValue;
    private float bladeValue;
    private int refine;

    public StarBurstEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        // 碰撞箱只有 0.01，画出来却是 16 格宽的球+两圈方块；不关剔除，小盒一离开视锥整团就不画
        //（原作构造器也这么关：Entity.noCulling = true）。
        this.noCulling = true;
    }

    public StarBurstEntity(Level level, Entity attacker) {
        this(SSEntities.STAR_BURST.get(), level);
        this.attacker = attacker;
        // 给 /star burst 这类手动生成用：口径就按施法者手上那把刀现取。
        if (attacker instanceof Player player) {
            ItemStack held = player.getMainHandItem();
            this.playerValue = StarShotStats.playerValue(player, held);
            this.bladeValue = StarShotStats.bladeValue(held);
            this.refine = StarShotStats.refine(held);
        }
    }

    public StarBurstEntity(Level level, Entity attacker,
                           float playerValue, float bladeValue, int refine) {
        this(level, attacker);
        this.playerValue = playerValue;
        this.bladeValue = bladeValue;
        // 范围伤害与弹幕命中共用同一项：精炼数。
        this.refine = refine;
    }

    public void setAttacker(Entity attacker) {
        this.attacker = attacker;
    }

    /** 已活过多少刻（浮点，含插值）。渲染器拿它当全局时间。 */
    public float getEAE() {
        return this.eae;
    }

    public float getLifeProgress(float partialTick) {
        return (this.lifeTime + partialTick) / (float) TOTAL_LIFE_TIME;
    }

    /** 透明度包络：淡入 → 常亮 → 淡出。 */
    public float getAlpha(float partialTick) {
        float t = this.lifeTime + partialTick;
        if (t <= FADE_IN_TIME) {
            return t / FADE_IN_TIME;
        }
        if (t >= TOTAL_LIFE_TIME - FADE_OUT_TIME) {
            float over = t - FADE_IN_TIME - 40.0F;
            return 1.0F - over / FADE_OUT_TIME;
        }
        return 1.0F;
    }

    @Override
    public void tick() {
        super.tick();


        this.lifeTime++;
        if (this.lifeTime >= TOTAL_LIFE_TIME) {
            this.discard();
        }
        this.eae = this.lifeTime;

        if (!this.level().isClientSide) {
            this.hurtAround();
        }
    }

    /** 每刻对范围内每个非施法者生物结算一次魔法伤害：{@code (玩家数值 + 拔刀剑数值 + 精炼数) * 0.9}。
     *  先清目标无敌帧，否则每刻一次的判定会被原版 20 刻无敌帧吃掉，55 刻里只剩两三次生效。 */
    private void hurtAround() {
        float amount = (this.playerValue + this.bladeValue + this.refine) * StarShotStats.FIELD_MULTIPLIER;
        if (amount <= 0.0F) {
            return;
        }
        for (LivingEntity victim : this.level().getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(KILL_RANGE))) {
            if (victim == this.attacker || victim.isSpectator() || !victim.isAlive()) {
                continue;
            }
            // 幻境只打「拔刀剑会打的生物」，和弹幕同一判据。
            if (!StarTargetFilter.attackable(victim)) {
                continue;
            }
            victim.invulnerableTime = 0;
            victim.hurt(StarShotStats.magic(this.level(), this.attacker), amount);
        }
    }

    @Override
    protected void defineSynchedData() {
        // 没有需要同步的状态：寿命与动画时间两侧各自按 tick 计时，结果一致。
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.lifeTime = tag.getInt("LifeTime");
        this.eae = this.lifeTime;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("LifeTime", this.lifeTime);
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
    public boolean canBeCollidedWith() {
        return false;
    }
    /** 附近还有没有活着的幻境——有就不许再放下一发（我们没有冷却，幻境消散本身就是冷却）。 */
    public static boolean isAnyActive(Level level, Vec3 around, double radius) {
        return !level.getEntitiesOfClass(StarBurstEntity.class,
                new AABB(around, around).inflate(radius)).isEmpty();
    }
}
