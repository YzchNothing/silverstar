package com.goldenstar.silverstar.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「锻刀石」：耀魂铁锭换出来的一次性消耗品，砸一次刀给 500 杀敌数 + 1 精炼。恒带附魔光效
 * （与 {@link MythTerrorItem} 同属换来的材料），模型贴图借拔刀剑的耀魂铁锭。
 */
public class ForgeStoneItem extends Item {
    public ForgeStoneItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
