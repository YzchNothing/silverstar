package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.registry.SSEntities;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 星弹的客户端注册：把 {@link StarBallRenderer} 挂到 {@code silverstar:star_ball} 上。
 *
 * <p>单独一个类、并且用 {@code value = Dist.CLIENT} 的 {@link Mod.EventBusSubscriber}：
 * 服务端不会加载这个类，也就不会碰到只有客户端才有的渲染类。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StarBallClientSetup {

    private StarBallClientSetup() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SSEntities.STAR_BALL.get(), StarBallRenderer::new);
        event.registerEntityRenderer(SSEntities.STAR_BURST.get(), StarBurstRenderer::new);
        event.registerEntityRenderer(SSEntities.STAR_METEOR.get(), StarMeteorRenderer::new);
        event.registerEntityRenderer(SSEntities.STAR_METEOR_ARROW.get(), StarMeteorArrowRenderer::new);
    }
}
