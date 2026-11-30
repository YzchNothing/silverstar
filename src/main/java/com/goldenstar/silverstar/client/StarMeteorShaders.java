package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector4f;

import java.io.IOException;

/**
 * 星陨拖尾用的 {@code cosmic_neo_meteor} 程序。
 *
 * <p>这一份<b>逐行照搬</b>秘法涡流的 {@code ModShaders.setCosmicShader}
 * （作者 Luoee 已授权），只把 {@code arcanevortex} 换成 {@code silverstar}、
 * 把 {@code CosmicShaders.xxx} 换成本类的 uniform 字段。改的时候不许「重写」，
 * 数组下标与参数顺序必须和原文一字不差。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class StarMeteorShaders {

    public static final ResourceLocation ID = new ResourceLocation(Silverstar.MODID, "cosmic_neo_meteor");

    private static final long START_NANOS = System.nanoTime();

    private static ShaderInstance shader;
    private static Uniform cosmicTime;
    private static Uniform cosmicYaw;
    private static Uniform cosmicPitch;
    private static Uniform cosmicExternalScale;
    private static Uniform cosmicOpacity;
    private static Uniform cosmicUseType;
    private static Uniform cosmicColor;
    private static Uniform cosmicUVs;

    /** 照搬 {@code CosmicShaders.COSMIC_UVS}：10 张 {@code item/misc/cosmic_N}。 */
    public static final float[] COSMIC_UVS = new float[40];

    private StarMeteorShaders() {
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws IOException {
        ShaderInstance instance = new ShaderInstance(event.getResourceProvider(), ID, DefaultVertexFormat.BLOCK);
        event.registerShader(instance, loaded -> {
            shader = loaded;
            cosmicTime = loaded.getUniform("time");
            cosmicYaw = loaded.getUniform("yaw");
            cosmicPitch = loaded.getUniform("pitch");
            cosmicExternalScale = loaded.getUniform("externalScale");
            cosmicOpacity = loaded.getUniform("opacity");
            cosmicUseType = loaded.getUniform("useCosmicType");
            cosmicColor = loaded.getUniform("cosmicColor0");
            cosmicUVs = loaded.getUniform("cosmicuvs");
        });
    }

    /** 拖尾用的一组参数：照搬 {@code setCosmicShader(1.0F, 1.0F, 13, null)}。 */
    public static ShaderInstance forTrail() {
        setCosmicShader(1.0F, 1.0F, 13, (Vector4f) null);
        return shader;
    }

    /**
     * 原文 {@code ModShaders.setCosmicShader(float, float, int, Vector4f, boolean)}。
     * 逐行照搬，只改名字。
     */
    public static boolean setCosmicShader(float externalScale, float opacity, int useCosmicType, Vector4f color, boolean vrFixed) {
        Minecraft mc = Minecraft.getInstance();
        float yaw = 0.0F;
        float pitch = 0.0F;
        if (mc.player != null) {
            yaw = (float) ((double) (mc.player.getYRot() * 2.0F) * Math.PI / 360.0D);
            pitch = -((float) ((double) (mc.player.getXRot() * 2.0F) * Math.PI / 360.0D));
        }

        // TimeSystem.getInstance().getShaderTimeValue() = 真实秒 / 20，原式再 × 500
        if (cosmicTime != null) {
            cosmicTime.set((float) ((System.nanoTime() - START_NANOS) * 1.0E-9D) / 20.0F * 500.0F);
        }
        if (!vrFixed) {
            if (cosmicYaw != null) {
                cosmicYaw.set(yaw);
            }
            if (cosmicPitch != null) {
                cosmicPitch.set(pitch);
            }
        } else {
            if (cosmicYaw != null) {
                cosmicYaw.set(180.0F);
            }
            if (cosmicPitch != null) {
                cosmicPitch.set(0.0F);
            }
        }

        if (cosmicExternalScale != null) {
            cosmicExternalScale.set(externalScale);
        }
        if (cosmicOpacity != null) {
            cosmicOpacity.set(opacity);
        }
        if (cosmicUseType != null) {
            cosmicUseType.set(useCosmicType);
        }
        if (color == null) {
            if (cosmicColor != null) {
                cosmicColor.set(new Vector4f(0.0F, 0.02F, 0.03F, 1.0F));
            }
        } else {
            if (cosmicColor != null) {
                cosmicColor.set(color);
            }
        }

        for (int i = 0; i < 10; ++i) {
            TextureAtlasSprite sprite = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                    .apply(new ResourceLocation(Silverstar.MODID, "item/misc/cosmic_" + i));
            COSMIC_UVS[i * 4] = sprite.getU0();
            COSMIC_UVS[i * 4 + 1] = sprite.getV0();
            COSMIC_UVS[i * 4 + 2] = sprite.getU1();
            COSMIC_UVS[i * 4 + 3] = sprite.getV1();
        }

        if (cosmicUVs != null) {
            cosmicUVs.set(COSMIC_UVS);
        }
        return true;
    }

    public static boolean setCosmicShader(float externalScale, float opacity, int useCosmicType, Vector4f color) {
        return setCosmicShader(externalScale, opacity, useCosmicType, color, false);
    }
}
