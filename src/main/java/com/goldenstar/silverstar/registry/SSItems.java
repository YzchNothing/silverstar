package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.item.ForgeStoneItem;
import com.goldenstar.silverstar.item.MythTerrorItem;
import com.goldenstar.silverstar.item.RevenantWillItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组自己的物品表：拔刀剑的刀共用 {@code slashblade:slashblade} 一个物品，身份写在 NBT 与
 * {@code named_blades/*.json} 里，所以这里只有「不是刀」的物品。
 *
 * <p>{@link DeferredRegister}：构造器跑时物品注册表未开，只能先排队工厂函数，等 Forge 开表再 new。</p>
 */
public final class SSItems {
    /** 物品注册表。要在 {@code Silverstar} 的构造器里 {@code register(bus)} 一次，否则表里什么都没有。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Silverstar.MODID);

    /**
     * 「神秘▮▮恐怖」：耀魂偏方三八面体在刀挂台上换来的材料；名字含两个乱码字符（语言文件用 {@code §k}），
     * 恒带附魔光效，贴图与模型借拔刀剑的三八面体。
     */
    public static final RegistryObject<Item> MYTH_TERROR =
            ITEMS.register("myth_terror", () -> new MythTerrorItem(new Item.Properties().stacksTo(16)));

    /**
     * 「锻刀石」：耀魂铁锭在刀挂台上换来的消耗品，砸一次刀给 500 杀敌数 + 1 精炼；
     * 模型贴图借耀魂铁锭，恒带附魔光效。
     */
    public static final RegistryObject<Item> FORGE_STONE =
            ITEMS.register("forge_stone", () -> new ForgeStoneItem(new Item.Properties().stacksTo(64)));

    /**
     * 「亡魂意志·赝品」：刀挂台三样祭品仪式的产物，也是以后重做阿努比斯合成表的材料；
     * 贴图自绘、恒带附魔光效，自己还能左键刀挂台给刀加 1000 杀敌数。
     */
    public static final RegistryObject<Item> REVENANT_WILL =
            ITEMS.register("revenant_will_replica", () -> new RevenantWillItem(new Item.Properties().stacksTo(16)));

    private SSItems() {
    }
}
