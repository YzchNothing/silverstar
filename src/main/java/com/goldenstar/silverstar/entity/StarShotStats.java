package com.goldenstar.silverstar.entity;

import com.google.common.collect.Multimap;
import net.minecraft.core.Holder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;

/**
 * 星击（star shot）的伤害口径。
 *
 * <p>三个数在<b>发射那一刻</b>全部取定，之后不再跟着玩家换装备变化：</p>
 * <ul>
 *   <li>{@code playerValue} —— 玩家数值。<b>不含手上这把刀</b>：取面板攻击力，
 *       再把刀自己提供的近战攻击加成减掉（裸手就是面板值）。</li>
 *   <li>{@code bladeValue} —— 拔刀剑数值，即 {@code ISlashBladeState.getBaseAttackModifier()}。</li>
 *   <li>{@code refine} —— 精炼数，弹幕命中与幻境每刻伤害都吃它。</li>
 * </ul>
 *
 * <p>弹幕命中：{@code (playerValue + bladeValue + refine) * 1.5}；
 * 幻境每刻范围伤害：{@code (playerValue + bladeValue + refine) * 0.9}。
 * 两处用的是同一项精炼数 —— 早先用杀敌数做范围伤害，杀敌数上万时每刻几万点，
 * 量级失控，所以统一成精炼数。</p>
 */
public final class StarShotStats {

    /** 弹幕命中的倍率。 */
    public static final float HIT_MULTIPLIER = 1.5F;

    /** 幻境每刻范围伤害的倍率。 */
    public static final float FIELD_MULTIPLIER = 0.9F;

    private StarShotStats() {
    }

    /**
     * 伤害来源：<b>魔法伤害</b>，算在玩家头上（原创者就是玩家，击杀统计归玩家）。
     *
     * <p>用原版 {@code DamageTypes.MAGIC} 而不是自定义类型：魔法伤害无视护甲、只被抗性与保护类效果削减，
     * 死亡提示走原版那一套；{@code new DamageSource(type, causer)} 让 {@code getEntity()} 直接是玩家，
     * 不经过弹体，所以击杀/经验也记在玩家身上。</p>
     */
    public static DamageSource magic(Level level, Entity causer) {
        Holder<DamageType> type = level.damageSources().magic().typeHolder();
        return new DamageSource(type, causer);
    }

    /** 玩家数值：面板攻击力减掉手上这把刀提供的加成。 */
    public static float playerValue(Player player, ItemStack blade) {
        double panel = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        double fromBlade = 0.0D;
        Multimap<Attribute, AttributeModifier> modifiers = blade.getAttributeModifiers(EquipmentSlot.MAINHAND);
        for (AttributeModifier modifier : modifiers.get(Attributes.ATTACK_DAMAGE)) {
            if (modifier.getOperation() == AttributeModifier.Operation.ADDITION) {
                fromBlade += modifier.getAmount();
            }
        }
        return (float) Math.max(0.0D, panel - fromBlade);
    }

    /** 拔刀剑数值：刀自身的基础攻击力。不是拔刀剑返回 0。 */
    public static float bladeValue(ItemStack stack) {
        ISlashBladeState state = stateOf(stack);
        return state == null ? 0.0F : state.getBaseAttackModifier();
    }

    /** 精炼数。 */
    public static int refine(ItemStack stack) {
        ISlashBladeState state = stateOf(stack);
        return state == null ? 0 : state.getRefine();
    }

    /** 杀敌数。 */
    public static int killCount(ItemStack stack) {
        ISlashBladeState state = stateOf(stack);
        return state == null ? 0 : state.getKillCount();
    }

    private static ISlashBladeState stateOf(ItemStack stack) {
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            return null;
        }
        return stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
    }
}
