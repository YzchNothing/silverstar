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
 * 把本模组的物品塞进创造模式标签页。
 *
 * <p>为什么必须有这个类：{@code DeferredRegister} 只负责「物品存在」，<b>不负责它在创造栏里出现</b>。
 * 物品不进任何标签页，创造模式里就翻不到（搜索页列的是各标签页的内容，不是注册表全集），
 * 看起来像被藏了。</p>
 *
 * <p>放的是拔刀剑自己的那页（{@code slashblade:slashblade}，由 {@code SlashBladeCreativeGroup} 注册），
 * 不另外开我们自己的页——我们所有东西都是给刀用的零件，和耀魂系材料放在一起最顺手。</p>
 *
 * <p>{@link BuildCreativeModeTabContentsEvent} 是<b>模组总线</b>（{@code Bus.MOD}）的事件，
 * 挂到 Forge 总线上会抛 {@code IllegalArgumentException}。</p>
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
    }
}
