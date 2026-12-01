package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 进出世界时把光幕状态清零。
 *
 * <p>{@link SkyRift} 的 {@code showEndTick} 存的是<b>这个世界</b>的 {@code gameTime} 绝对值，可它是静态字段，
 * 退出旧存档时不会跟着归零；换到新地图后 gameTime 从 0 重新数，旧的那个大数字还留着——于是天上一直挂着
 * 一道缝，直到新世界的游戏时间追上那个数（可能要玩十几个小时）。所以登录、退出各清一次，只动客户端状态。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT)
public final class SkyRiftReset {

    private SkyRiftReset() {
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        SkyRift.hide();
        SSScreenShake.stopAllShakes();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SkyRift.hide();
        SSScreenShake.stopAllShakes();
    }
}
