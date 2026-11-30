package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.item.ForgeStoneItem;
import com.goldenstar.silverstar.item.MythTerrorItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组自己的物品表。
 *
 * <p>拔刀剑的刀不是我们的物品——所有刀共用 {@code slashblade:slashblade} 一个物品，
 * 刀的身份写在 NBT 与 {@code named_blades/*.json} 里。所以这张表里只有「不是刀」的东西，
 * 目前只有一枚材料：{@link #MYTH_TERROR}。</p>
 *
 * <p>{@link DeferredRegister} 的原因和别处一样：构造器跑的时候物品注册表还没开，
 * 只能先把工厂函数排队，等 Forge 开表时再真正 new。</p>
 */
public final class SSItems {
    /** 物品注册表。要在 {@code Silverstar} 的构造器里 {@code register(bus)} 一次，否则表里什么都没有。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Silverstar.MODID);

    /**
     * 「神秘▮▮恐怖」——用耀魂偏方三八面体在刀挂台上换来的材料。
     * 名字带两个乱码字符（语言文件里用 {@code §k}），永远附魔光效，贴图与模型直接借拔刀剑的三八面体。
     */
    public static final RegistryObject<Item> MYTH_TERROR =
            ITEMS.register("myth_terror", () -> new MythTerrorItem(new Item.Properties().stacksTo(16)));

    /**
     * 「锻刀石」——用耀魂铁锭在刀挂台上换来的消耗品，砸一次刀给 500 杀敌数 + 1 精炼。
     * 模型贴图借拔刀剑的耀魂铁锭，同样恒带附魔光效。
     */
    public static final RegistryObject<Item> FORGE_STONE =
            ITEMS.register("forge_stone", () -> new ForgeStoneItem(new Item.Properties().stacksTo(64)));

    private SSItems() {
    }
}
