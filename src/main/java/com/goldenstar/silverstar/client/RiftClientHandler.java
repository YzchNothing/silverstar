package com.goldenstar.silverstar.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 收包之后唯一要做的事：把参数交给客户端渲染器。
 *
 * <p>单开一个类是为了让服务端永远不加载 {@link SkyRift}——那个类里全是客户端渲染类型。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class RiftClientHandler {

    private RiftClientHandler() {
    }

    public static void onRift(int ticks, float azimuth, String content, boolean gold) {
        SkyRift.show(ticks, azimuth, content, gold);
    }
}
