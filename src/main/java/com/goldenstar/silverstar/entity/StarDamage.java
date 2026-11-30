package com.goldenstar.silverstar.entity;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

/**
 * 星辰伤害：我们自己的伤害类型（{@code silverstar:star_damage}）。
 *
 * <p>它只做两件事：打出这个类型的伤害、通知 {@link StarSlow} 把目标变慢。
 * 减帧的规则、持续、动画与出伤延后全在 {@link StarSlow} 里，本类不认识它的内部实现
 * —— 只单向调用，方便以后别的技能也能单独借减帧用。</p>
 *
 * <p>为什么要有自己的类型而不是继续用 {@code minecraft:magic}：原版魔法伤害的判定太宽，
 * 拔刀剑自己的魔法收尾、别家的法术伤害全都长一个样，靠 {@code DamageSource} 分不出
 * 「这一下到底是什么打的」。有了自己的类型之后，{@code event.getSource().is(StarDamage.KEY)}
 * 就是干净的判断。</p>
 *
 * <p>护甲：1.20.1 里「穿不穿甲」不是伤害类型的字段，而是标签决定的
 * （{@code data/minecraft/tags/damage_type/bypasses_armor.json}）。模组的数据包会和原版那份
 * 合并，我们把 {@code silverstar:star_damage} 加进去，于是它和魔法伤害一样无视护甲、
 * 只吃抗性与保护类附魔。死亡提示走 {@code death.attack.silverstar.star}。</p>
 */
public final class StarDamage {

    /** 伤害类型的注册名。 */
    public static final ResourceLocation ID = new ResourceLocation(Silverstar.MODID, "star_damage");

    /** 注册键，查 {@code Holder} 用它。 */
    public static final ResourceKey<DamageType> KEY = ResourceKey.create(Registries.DAMAGE_TYPE, ID);

    private StarDamage() {
    }

    /** 造一个星辰伤害来源，记在 {@code causer} 头上（击杀、经验都归他）。 */
    public static DamageSource source(Level level, Entity causer) {
        Holder<DamageType> holder = level.registryAccess()
                .registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(KEY);
        return new DamageSource(holder, causer);
    }

    /**
     * 打一下星辰伤害，并让目标开始减帧。
     *
     * <p>先把无敌帧清掉：这套伤害本来就是靠高频命中的，吃无敌帧会直接丢一半。</p>
     *
     * <p>减帧不跟着 {@code hurt()} 的返回值走：只要这一下真打到了活着的生物就挂上，
     * 哪怕它免疫伤害（假人、无敌帧外的特殊实体）。判定的是「挨了这一下」，不是「掉了血」。</p>
     *
     * @return 目标是否真的掉了血（已经死了、无敌、免疫时为 {@code false}）
     */
    public static boolean hit(LivingEntity target, Entity causer, float amount) {
        if (target.level().isClientSide() || amount <= 0.0F || !target.isAlive()) {
            return false;
        }
        StarSlow.apply(target, StarSlow.DURATION);
        target.invulnerableTime = 0;
        return target.hurt(source(target.level(), causer), amount);
    }
}
