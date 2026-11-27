package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组自己的物品登记表。
 *
 * <p>目前只有一个试验品 {@code cosmic_demo}：数值和贴图都照抄钻石剑，唯一不同的是它的<b>画法</b>——
 * 由 {@link com.goldenstar.silverstar.client.CosmicItemModel} 接管，在剑身轮廓里铺一层程序化星云，
 * 外面再套一圈柔光。做它是为了在拔刀剑之外，先单独验证「一把普通物品怎么被画成宇宙刀」。</p>
 */
public final class SSItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(net.minecraftforge.registries.ForgeRegistries.ITEMS, Silverstar.MODID);

    /** 钻石剑数值：攻击 3、攻速 -2.4、1561 耐久（全部由 {@link Tiers#DIAMOND} 与构造参数决定）。 */
    public static final RegistryObject<Item> COSMIC_DEMO = ITEMS.register("cosmic_demo",
            () -> new SwordItem(Tiers.DIAMOND, 3, -2.4F, new Item.Properties()));

    /**
     * 照搬试验品 {@code sec_demo}：贴图与遮罩都用对方那套，用来比对「视觉是否一模一样」。
     *
     * <p>数值随便：它只是画法试验，不是要玩的刀。</p>
     */
    public static final RegistryObject<Item> SEC_DEMO = ITEMS.register("sec_demo",
            () -> new SwordItem(Tiers.DIAMOND, 3, -2.4F, new Item.Properties()));

    private SSItems() {
    }
}
