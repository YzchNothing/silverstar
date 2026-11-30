package com.goldenstar.silverstar.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「神秘▮▮恐怖」这枚材料。
 *
 * <p>行为上它就是个普通物品（没有右键、没有食用、没有 tick），只有两点自定义：</p>
 * <ul>
 *   <li>永远带附魔光效——{@link #isFoil(ItemStack)} 直接返回 {@code true}，不依赖附魔表，
 *       所以不会污染 NBT、也不会在铁砧里被当成有附魔的刀材料。</li>
 *   <li>名字是「神秘 + 两个乱码 + 恐怖」，金色。乱码与颜色都写在语言文件里
 *       （{@code item.silverstar.myth_terror} = {@code §6神秘§k██§6恐怖}），
 *       这样英文客户端也能各写各的，不用在代码里拼字符串。</li>
 * </ul>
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
