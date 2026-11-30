package com.goldenstar.silverstar.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「锻刀石」——从耀魂铁锭里换出来的一次性消耗品，砸一次刀给 500 杀敌数 + 1 精炼。
 *
 * <p>和 {@link MythTerrorItem} 一样恒带附魔光效：一是好看，二是这两枚都是「用别的零件换来的」
 * 材料，一亮一暗放一起比纯白图标更像同一套东西。模型与贴图借拔刀剑的耀魂铁锭。</p>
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
