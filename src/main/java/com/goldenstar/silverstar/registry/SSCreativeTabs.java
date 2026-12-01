package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 把本模组物品塞进创造标签页：{@code DeferredRegister} 只管「物品存在」，不进标签页就翻不到
 * （搜索页列的是各标签页内容，不是注册表全集），看起来像被藏了。
 *
 * <p>放进拔刀剑那页（{@code slashblade:slashblade}，由 {@code SlashBladeCreativeGroup} 注册），不另开页。
 * {@link BuildCreativeModeTabContentsEvent} 是模组总线（{@code Bus.MOD}）事件，挂 Forge 总线会抛 {@code IllegalArgumentException}。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SSCreativeTabs {
    /** 拔刀剑的创造标签页：{@code slashblade:slashblade}。 */
    private static final ResourceKey<CreativeModeTab> SLASHBLADE_TAB =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, new ResourceLocation("slashblade", "slashblade"));

    private SSCreativeTabs() {
    }

    @SubscribeEvent
    public static void onBuildContents(BuildCreativeModeTabContentsEvent event) {
        if (!SLASHBLADE_TAB.equals(event.getTabKey())) {
            return;
        }
        event.accept(SSItems.FORGE_STONE);
        event.accept(SSItems.MYTH_TERROR);
        event.accept(SSItems.REVENANT_WILL);
    }
}
