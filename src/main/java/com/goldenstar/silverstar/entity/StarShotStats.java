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
 * 星击的伤害口径：三个数在发射那一刻全部取定，之后不随换装备变化。
 * <p>{@code playerValue}：面板攻击力减掉手上这把刀提供的近战加成（裸手就是面板值）；
 * {@code bladeValue}：{@code ISlashBladeState.getBaseAttackModifier()}；
 * {@code refine}：精炼数，弹幕命中与幻境每刻伤害都吃它。</p>
 * <p>弹幕命中 {@code (playerValue + bladeValue + refine) * 1.5}；幻境每刻 {@code * 0.9}。
 * 早先范围伤害用杀敌数，上万时每刻几万点、量级失控，所以统一成精炼数。</p>
 */
public final class StarShotStats {

    /** 弹幕命中的倍率。 */
    public static final float HIT_MULTIPLIER = 1.5F;

    /** 幻境每刻范围伤害的倍率。 */
    public static final float FIELD_MULTIPLIER = 0.9F;

    private StarShotStats() {
    }

    /** 魔法伤害，算在玩家头上（原创者即玩家，击杀统计归玩家）。用原版 {@code DamageTypes.MAGIC} 而非自定义：
     *  无视护甲、只被抗性与保护类削减，死亡提示走原版；{@code new DamageSource(type, causer)} 让
     *  {@code getEntity()} 直接是玩家，不经弹体，击杀/经验才记在玩家身上。 */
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
