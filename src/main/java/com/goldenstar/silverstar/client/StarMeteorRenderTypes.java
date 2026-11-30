package com.goldenstar.silverstar.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * 星陨的两个渲染类型，1:1 照抄秘法涡流的 {@code ModRenderType.nebula_bow_trail_low} 与
 * {@code ModRenderType.CUBE}（作者 Luoee 已授权）。
 *
 * <p>照抄的依据是反编译原文（{@code D:\GoldenStar\_decomp\out3\...\Content\ModRenderType.java}），
 * 再按「声明顺序对齐」的办法把 SRG 名翻成官方名（拼字母那套是错的，会得出
 * POSITION_COLOR_TEX_LIGHTMAP 这种错答案）：</p>
 *
 * <ul>
 *   <li>{@code f_166851_} = {@code POSITION_COLOR_NORMAL} —— 顶点只有 pos + color + normal，
 *       没有 UV、没有 uv2。</li>
 *   <li>{@code f_110113_/f_110152_/f_110137_/f_110110_/f_110114_} =
 *       {@code LEQUAL_DEPTH_TEST / LIGHTMAP / GLINT_TRANSPARENCY / NO_CULL / COLOR_DEPTH_WRITE}。</li>
 *   <li>{@code f_173091_/f_110115_/f_110136_} =
 *       {@code RENDERTYPE_LIGHTNING_SHADER / COLOR_WRITE / LIGHTNING_TRANSPARENCY}。</li>
 *   <li>{@code InventoryMenu.f_39692_} = {@code BLOCK_ATLAS}。</li>
 * </ul>
 *
 * <p>这些 shard 常量在 vanilla 里都是 {@code protected static}，外部包拿不到，
 * 所以这里按同样的参数自己 new 一份（GLINT = SRC_COLOR,ONE / ZERO,ONE；
 * LIGHTNING = SRC_ALPHA,ONE）。</p>
 */
public final class StarMeteorRenderTypes {

    // ---- shard 先声明：静态初始化里用简单名引用后面的字段是非法的 ----

    /** 原作的 {@code CosmicShaders.cosmicShader} —— 我们这边是逐字节拷来的 {@code cosmic_neo_meteor}。 */
    private static final RenderStateShard.ShaderStateShard NEO_SHADER =
            new RenderStateShard.ShaderStateShard(StarMeteorShaders::forTrail);

    /** 原作的 {@code f_173091_}。 */
    private static final RenderStateShard.ShaderStateShard LIGHTNING_SHADER =
            new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeLightningShader);

    /** 原作的 {@code f_110137_}（GLINT）：SRC_COLOR, ONE / ZERO, ONE。 */
    private static final RenderStateShard.TransparencyStateShard GLINT_TRANSPARENCY =
            new RenderStateShard.TransparencyStateShard("silverstar_star_meteor_glint",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.blendFuncSeparate(
                                GlStateManager.SourceFactor.SRC_COLOR,
                                GlStateManager.DestFactor.ONE,
                                GlStateManager.SourceFactor.ZERO,
                                GlStateManager.DestFactor.ONE);
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    /** 原作的 {@code f_110136_}（LIGHTNING）：SRC_ALPHA, ONE。 */
    private static final RenderStateShard.TransparencyStateShard LIGHTNING_TRANSPARENCY =
            new RenderStateShard.TransparencyStateShard("silverstar_star_meteor_lightning",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.blendFunc(
                                GlStateManager.SourceFactor.SRC_ALPHA,
                                GlStateManager.DestFactor.ONE);
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    private static final RenderStateShard.DepthTestStateShard LEQUAL_DEPTH =
            new RenderStateShard.DepthTestStateShard("silverstar_star_meteor_lequal", 515);

    private static final RenderStateShard.LightmapStateShard LIGHTMAP =
            new RenderStateShard.LightmapStateShard(true);

    private static final RenderStateShard.CullStateShard NO_CULL =
            new RenderStateShard.CullStateShard(false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_DEPTH_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, true);

    // ---- 两个渲染类型 ----

    /** 拖尾：cosmic_neo 程序的三角带，贴图是方块图集（照原作的 {@code InventoryMenu.BLOCK_ATLAS}）。 */
    private static final RenderType TRAIL = RenderType.create(
            "silverstar_star_meteor_trail",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.TRIANGLES,
            2097149,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(NEO_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(InventoryMenu.BLOCK_ATLAS, false, false))
                    .setDepthTestState(LEQUAL_DEPTH)
                    .setLightmapState(LIGHTMAP)
                    .setTransparencyState(GLINT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_DEPTH_WRITE)
                    .createCompositeState(true));

    /** 立方体：原版闪电着色器，加色、写深度、不剔除。 */
    private static final RenderType CUBE = RenderType.create(
            "silverstar_star_meteor_cube",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.TRIANGLES,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(LIGHTNING_SHADER)
                    .setWriteMaskState(COLOR_WRITE)
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH)
                    .createCompositeState(false));

    private StarMeteorRenderTypes() {
    }

    public static RenderType trail() {
        return TRAIL;
    }

    public static RenderType cube() {
        return CUBE;
    }
}
