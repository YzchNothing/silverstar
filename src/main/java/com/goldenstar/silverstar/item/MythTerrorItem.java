package com.goldenstar.silverstar.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「神秘▮▮恐怖」材料：行为上是普通物品（无右键、不可食用、无 tick），只有两点自定义——
 * {@link #isFoil(ItemStack)} 恒返回 {@code true}（不依赖附魔表，不污染 NBT，铁砧不会当有附魔材料）；
 * 名字「神秘 + 两个乱码 + 恐怖」为金色，乱码与颜色写在语言文件
 * （{@code item.silverstar.myth_terror} = {@code §6神秘§k██§6恐怖}），英文客户端可各写各的。
 */
public class MythTerrorItem extends Item {
    public MythTerrorItem(Properties properties) {
        super(properties);
    }

    /** 恒亮：不是附魔，只是让图标像下界之星那样一直泛光。 */
    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
