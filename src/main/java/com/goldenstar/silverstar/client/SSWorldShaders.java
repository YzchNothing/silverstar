package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

/**
 * 全屏"世界变黑"用的 {@code black_world} 程序。
 *
 * <p>着色器文件整份复制自秘法涡流（作者 Luoee 已授权），只把程序名换成
 * {@code silverstar:black_world}。顶点格式与原文一致：{@code DefaultVertexFormat.POSITION}
 * （原文写的是 SRG 名 {@code f_85814_}，按字段声明顺序核对过就是 POSITION）。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SSWorldShaders {

    public static final ResourceLocation BLACK_WORLD = new ResourceLocation(Silverstar.MODID, "black_world");

    private static ShaderInstance blackWorld;

    private SSWorldShaders() {
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(
                new ShaderInstance(event.getResourceProvider(), BLACK_WORLD, DefaultVertexFormat.POSITION),
                loaded -> blackWorld = loaded);
    }

    public static ShaderInstance blackWorld() {
        return blackWorld;
    }
}
