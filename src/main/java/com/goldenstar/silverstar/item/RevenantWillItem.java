package com.goldenstar.silverstar.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「亡魂意志·赝品」：刀挂台仪式的产物，也是后面重做阿努比斯合成表的材料。行为上是普通物品（无右键、无 tick），
 * 只有恒带附魔光效一点自定义：{@link #isFoil(ItemStack)} 直接返回 {@code true}，不写 NBT、不进附魔表，
 * 铁砧/砂轮不会当成真附魔；颜色与光效交给语言文件。
 *
 * <p>唯一用法是左键刀挂台给刀加 1000 杀敌数，逻辑在 {@code event.RevenantWillHandler}，物品类保持无状态。</p>
 */
public class RevenantWillItem extends Item {
    public RevenantWillItem(Properties properties) {
        super(properties);
    }

    /** 恒亮：和神秘恐怖、锻刀石一致，图标一直泛光。 */
    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
