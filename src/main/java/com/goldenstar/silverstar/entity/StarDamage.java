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
 * 星辰伤害：自定义伤害类型 {@code silverstar:star_damage}。
 * <p>只做两件事：打出该类型伤害、通知 {@link StarSlow} 减帧；减帧规则全在 {@link StarSlow} 里，
 * 本类单向调用，方便别的技能单独借减帧用。用自定义类型而非 {@code minecraft:magic}：原版魔法判定太宽，
 * 拔刀剑的魔法收尾、别家的法术都长一个样，靠 {@code DamageSource} 分不出；之后
 * {@code event.getSource().is(StarDamage.KEY)} 才是干净判断。</p>
 * <p>护甲：1.20.1 由标签决定（{@code data/minecraft/tags/damage_type/bypasses_armor.json}），
 * 模组数据包与原版合并，加入 {@code silverstar:star_damage} 后与魔法一样无视护甲、只吃抗性与保护类附魔；
 * 死亡提示走 {@code death.attack.silverstar.star}。</p>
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

    /** 打一下星辰伤害并让目标减帧。先清无敌帧（这套伤害靠高频命中，吃无敌帧直接丢一半）；
     *  减帧不看 {@code hurt()} 返回值，只要真打到活物就挂上，免疫伤害也挂——判定「挨了这一下」而非「掉了血」。
     *  @return 目标是否真的掉了血（已死、无敌、免疫时为 {@code false}） */
    public static boolean hit(LivingEntity target, Entity causer, float amount) {
        if (target.level().isClientSide() || amount <= 0.0F || !target.isAlive()) {
            return false;
        }
        StarSlow.apply(target, StarSlow.DURATION);
        target.invulnerableTime = 0;
        return target.hurt(source(target.level(), causer), amount);
    }
}
