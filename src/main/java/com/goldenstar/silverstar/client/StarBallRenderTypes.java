package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * 星弹的三种渲染类型，1:1 照抄秘法涡流 {@code ModRenderType.trailAdditive/trailGlowTriangles/trailGlowQuads}
 * （作者 Luoee 已授权）。
 *
 * <p>照抄点（上一版我自作聪明改错了，导致淡粉＋分段接缝＋看不到贴图）：</p>
 * <ul>
 *   <li>顶点格式是 <b>{@code DefaultVertexFormat.NEW_ENTITY}</b>（原作的 {@code f_85812_}），
 *       不是 POSITION_COLOR_TEX_LIGHTMAP —— 所以顶点必须带 position/color/uv0/overlay/uv2/normal。</li>
 *   <li>着色器是 <b>{@code rendertype_entity_translucent}</b>（原作的 {@code f_173066_}），
 *       不是 position_color —— 这样贴图和 UV 才真的起作用。</li>
 *   <li>混合是 <b>GLINT 式加色</b>（原作的 {@code f_110137_}：SRC_COLOR, ONE / ZERO, ONE），
 *       不是半透明，也不是 SRC_ALPHA/ONE。</li>
 *   <li>写深度：带子是 COLOR_WRITE（不写深度）；锥体是 COLOR_DEPTH_WRITE + LEQUAL。</li>
 * </ul>
 */
public final class StarBallRenderTypes {

    public static final ResourceLocation TRAIL_A = tex("trail_1");
    public static final ResourceLocation TRAIL_B = tex("trail_2");
    public static final ResourceLocation CONE = tex("cone");

    private static final Map<String, RenderType> CACHE = new HashMap<>();

    private StarBallRenderTypes() {
    }

    private static ResourceLocation tex(String name) {
        return new ResourceLocation(Silverstar.MODID, "textures/entity/star_ball/" + name + ".png");
    }

    /** 两条拖尾带子：加色、不写深度、上传时排序（= 原作的 trailAdditive）。 */
    public static RenderType additive(ResourceLocation sheet) {
        return CACHE.computeIfAbsent("additive@" + sheet, key -> RenderType.create(
                "silverstar_star_ball_additive",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                256,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(sheet, false, false))
                        .setTransparencyState(GLINT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(true)));
    }

    /** 锥体（三角形版）：加色、写深度、不排序（= 原作的 trailGlowTriangles）。 */
    public static RenderType glowTriangles(ResourceLocation sheet) {
        return glow(sheet, VertexFormat.Mode.TRIANGLES);
    }

    /** 锥体（四边形版）：同 {@link #glowTriangles}（= 原作的 trailGlowQuads）。 */
    public static RenderType glowQuads(ResourceLocation sheet) {
        return glow(sheet, VertexFormat.Mode.QUADS);
    }

    private static RenderType glow(ResourceLocation sheet, VertexFormat.Mode mode) {
        String name = "glow_" + mode.name() + "@" + sheet;
        return CACHE.computeIfAbsent(name, key -> RenderType.create(
                "silverstar_star_ball_glow",
                DefaultVertexFormat.NEW_ENTITY,
                mode,
                256,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(sheet, false, false))
                        .setTransparencyState(GLINT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .setDepthTestState(LEQUAL_DEPTH)
                        .createCompositeState(false)));
    }

    /** 原作的 {@code f_173066_} = rendertype_entity_translucent。 */
    private static final RenderStateShard.ShaderStateShard ENTITY_TRANSLUCENT_SHADER =
            new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeEntityTranslucentShader);

    /** 原作的 {@code f_110137_}：SRC_COLOR, ONE / ZERO, ONE（亮的更亮，越叠越白）。 */
    private static final RenderStateShard.TransparencyStateShard GLINT_TRANSPARENCY =
            new RenderStateShard.TransparencyStateShard("silverstar_star_ball_glint",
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

    private static final RenderStateShard.DepthTestStateShard LEQUAL_DEPTH =
            new RenderStateShard.DepthTestStateShard("silverstar_star_ball_lequal", 515);

    private static final RenderStateShard.LightmapStateShard LIGHTMAP =
            new RenderStateShard.LightmapStateShard(true);

    private static final RenderStateShard.OverlayStateShard OVERLAY =
            new RenderStateShard.OverlayStateShard(true);

    private static final RenderStateShard.CullStateShard NO_CULL =
            new RenderStateShard.CullStateShard(false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_DEPTH_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, true);
}
