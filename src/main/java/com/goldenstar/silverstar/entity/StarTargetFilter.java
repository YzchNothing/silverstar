package com.goldenstar.silverstar.entity;

import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.world.entity.LivingEntity;

/**
 * 「拔刀剑会打的生物」的唯一判据：直接复用 {@link TargetSelector.AttackablePredicate}，不自造白名单。
 * <p>它已处理：{@code PVP_ENABLE} 关闭时玩家不算目标；{@code FRIENDLY_ENABLE} 关闭时非 {@code Enemy}
 * 的友好生物不算；盔甲架只在有标记时算；带 {@code RevengeAttacker}（刚打过你的）算；
 * 玩家驯服/拥有的宠物不算；类型在 {@code ATTACKABLE_BLACKLIST} 里的不算。</p>
 * <p>因此配置里改 PVP / 友好生物开关，弹幕与幻境会跟着变。</p>
 */
public final class StarTargetFilter {

    /** 无状态，建一次就够；内部每次读的都是当前配置。 */
    private static final TargetSelector.AttackablePredicate PREDICATE = new TargetSelector.AttackablePredicate();

    private StarTargetFilter() {
    }

    /** 这个生物现在算不算「拔刀剑的目标」。 */
    public static boolean attackable(LivingEntity entity) {
        return PREDICATE.test(entity);
    }
}
