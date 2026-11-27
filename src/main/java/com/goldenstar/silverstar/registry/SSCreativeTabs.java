package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 把试验用的物品放进原版的「战斗」页签，省得用命令拿。 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SSCreativeTabs {
    private SSCreativeTabs() {
    }

    @SubscribeEvent
    public static void buildContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(SSItems.COSMIC_DEMO);
            event.accept(SSItems.SEC_DEMO);
        }
    }
}
