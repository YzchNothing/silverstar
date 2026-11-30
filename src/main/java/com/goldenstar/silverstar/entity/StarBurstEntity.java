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
 * 星弹炸开之后留下的那团东西（照秘法涡流的 {@code VanShFantasy} 搬，作者 Luoee 已授权）。
 *
 * <p>它不是弹体，是一个纯表现实体，寿命 55 刻：</p>
 * <ul>
 *   <li>0~5 刻淡入、5~45 刻常亮、45~55 刻淡出，到点自己删。</li>
 *   <li>视觉是一只发光的核心 + 两圈高速自转的立方体（见 {@code StarBurstRenderer}）。</li>
 *   <li><b>不结算任何伤害</b>：原作那套「10 格清场必杀」属于超模，没有搬；
 *       它以后是新刀常态 SA 的视觉表现，伤害那时再定。</li>
 * </ul>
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

    /**
     * 伤害口径，和弹幕一样在<b>出生那一刻</b>取定（见 {@link StarShotStats}）。
     * 幻境每刻对范围内每个生物结算一次：{@code (玩家数值 + 拔刀剑数值 + 精炼数) * 0.9}。
     *
     * <p>这里用的是精炼数而不是杀敌数：杀敌数动辄上万，进公式就是每刻几万点，
     * 幻境会变成「范围内没有东西能活着」，量级完全不可控。</p>
     */
    private float playerValue;
    private float bladeValue;
    private int refine;

    public StarBurstEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        // 碰撞箱只有 0.01，而实际画出来是一个 16 格宽的球+两圈方块。
        // 不关剔除的话，只要那个 0.01 的小盒子稍微离开视锥，整团东西就不画了
        // （原作构造器里也是这么关的：Entity.noCulling = true）。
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

    /**
     * 每刻对范围内每个非施法者生物结算一次魔法伤害：
     * {@code (玩家数值 + 拔刀剑数值 + 精炼数) * 0.9}。
     *
     * <p>先把目标的受击无敌帧清零，否则每刻一次的判定会被原版那 20 刻无敌帧吃掉，
     * 55 刻里只剩两三次生效（原作也是这么做的，只是它打的是无限伤害）。</p>
     */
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
