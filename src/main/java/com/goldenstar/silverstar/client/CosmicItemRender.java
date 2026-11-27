package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

/**
 * 「物品被画成宇宙刀」这套画法的客户端部分：两份额外程序 + 两个渲染类型 + 模型替换。
 *
 * <p>和拔刀剑那套的区别在于：那边画的是<b>特效实体</b>（模型 + 星空），这里画的是<b>一件普通物品</b>。
 * 物品最终由 {@code ItemRenderer} 按 {@link net.minecraft.client.resources.model.BakedModel#getRenderPasses}
 * 逐层提交，所以只要我们的模型愿意返回三层、每层报一个自己的渲染类型，就能在原版管线下叠出
 * 「本体 + 星云 + 柔光」——完全不用碰屏幕拷贝和后期。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CosmicItemRender {
    /** 照搬版的遮罩：在物品图集里的 sprite 名（文件在 textures/item/neo/mask.png）。 */
    public static final ResourceLocation NEO_MASK_SPRITE =
            new ResourceLocation(Silverstar.MODID, "item/neo/mask");
    /** 星屑字形条带（160×64，10 段），走 Sampler1。 */
    public static final ResourceLocation GLYPHS =
            new ResourceLocation(Silverstar.MODID, "textures/item/cosmic_glyphs.png");

    /** 试验品物品 id。 */
    private static final ResourceLocation ITEM_ID = new ResourceLocation(Silverstar.MODID, "cosmic_demo");
    /** 照搬试验品物品 id。 */
    private static final ResourceLocation NEO_ITEM_ID = new ResourceLocation(Silverstar.MODID, "sec_demo");

    /** 遮罩贴图：白色 + alpha 就是剑的形状，星云只画在 alpha 里。 */
    public static final ResourceLocation MASK =
            new ResourceLocation(Silverstar.MODID, "textures/item/cosmic_demo_mask.png");

    /** 星点图集：16×64，竖排 4 颗（四角星 / 细十字 / 六角星 / 方点），alpha 是形状。 */
    public static final ResourceLocation STARS =
            new ResourceLocation(Silverstar.MODID, "textures/item/cosmic_stars.png");

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("silverstar/cosmic_item");

    /**
     * 合并贴图（160×128）：上面 10 段星屑字形（每段 16×64），左下 64×64 是剑形遮罩。
     *
     * <p>照着对方的做法，遮罩与字形必须在<b>同一张贴图</b>里——他们的着色器只用一个
     * {@code Sampler0}，遮罩靠 {@code texture0} 这个矩形去取，字形靠字形矩形去取。</p>
     */
    public static final ResourceLocation NEO_ATLAS =
            new ResourceLocation(Silverstar.MODID, "textures/item/cosmic_neo_atlas.png");

    private static final ResourceLocation ID_NEBULA = new ResourceLocation(Silverstar.MODID, "cosmic_item");
    private static final ResourceLocation ID_GLOW = new ResourceLocation(Silverstar.MODID, "cosmic_item_glow");
    private static final ResourceLocation ID_NEO = new ResourceLocation(Silverstar.MODID, "cosmic_neo");

    private static ShaderInstance nebula;
    private static ShaderInstance glow;
    private static ShaderInstance neo;

    /** 遮罩在合并贴图里的矩形：u0=0, v0=64/128, du=64/160, dv=64/128。 */
    private static final float[] MASK_RECT = {0.0F, 0.5F, 0.4F, 0.5F};
    /** 对方实体清除器那一条配置：useCosmicType = 1、强度 1.2、描边色 (0.9,0.8,1.0)。 */
    private static final int COSMIC_TYPE = 1;
    private static final float[] COSMIC_COLOR = {0.9F, 0.8F, 1.0F, 1.0F};

    /** 星云颜色：偏冷的天蓝，和两把刀的金/银不冲突。 */
    private static final float[] NEBULA_TINT = {0.42F, 0.72F, 1.0F, 1.0F};
    /** 外圈柔光的颜色：更淡一点的白蓝。 */
    private static final float[] GLOW_TINT = {0.62F, 0.86F, 1.0F, 1.0F};

    private static RenderType bodyType;
    private static RenderType cosmicType;
    private static RenderType glowType;
    private static RenderType neoType;

    private CosmicItemRender() {
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ID_NEBULA,
                DefaultVertexFormat.NEW_ENTITY), shader -> nebula = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ID_GLOW,
                DefaultVertexFormat.NEW_ENTITY), shader -> glow = shader);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ID_NEO,
                DefaultVertexFormat.NEW_ENTITY), shader -> neo = shader);
    }

    /** 把我们的模型包进原版烘焙结果里；原版那个模型仍然留着当"本体"那一层。 */
    @SubscribeEvent
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        // 这里的键是 ResourceLocation 的类型，但物品模型的键实际是 ModelResourceLocation，
        // 形如 silverstar:cosmic_demo#inventory —— 所以按 id 比对，别按整串字符串猜。
        int[] hits = {0};
        event.getModels().replaceAll((key, original) -> {
            // 同一个烘焙模型可能挂在多个键下面（"物品#inventory"、"物品#standalone"…），
            // 一旦被包了第二层，就会把层数翻倍、applyTransform 也重复做一遍，
            // 结果就是"一个物品画出两把刀"。所以已经是我们自己的就直接放过。
            if (original instanceof CosmicItemModel) {
                return original;
            }
            boolean match = key.getNamespace().equals(ITEM_ID.getNamespace())
                    && key.getPath().startsWith(ITEM_ID.getPath());
            boolean neoMatch = key.getNamespace().equals(NEO_ITEM_ID.getNamespace())
                    && key.getPath().startsWith(NEO_ITEM_ID.getPath());
            if (match) {
                hits[0]++;
                return new CosmicItemModel(original, false);
            }
            if (neoMatch) {
                hits[0]++;
                return new CosmicItemModel(original, true);
            }
            return original;
        });
        LOG.debug("cosmic item: baking result has {} models, matched {}",
                event.getModels().size(), hits[0]);
    }

    /**
     * 每 tick 把时间与颜色灌进两个程序。
     *
     * <p>uniform 是"程序级"的状态，跟程序走，不跟某一次绘制走——所以这里统一刷新即可，
     * 画的时候不必再设。</p>
     */
    @Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class Uniforms {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            float time = 0.0F;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                time = mc.level.getGameTime() + mc.getFrameTime();
            }
            apply(nebula, time, 1.0F, NEBULA_TINT);
            apply(glow, time, 1.0F, GLOW_TINT);
            applyNeo(time);
        }

        /** 照搬来的程序要的那一堆 uniform，每 tick 灌一次。 */
        private static void applyNeo(float time) {
            if (neo == null) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            neo.safeGetUniform("time").set(time);
            neo.safeGetUniform("opacity").set(1.0F);
            neo.safeGetUniform("externalScale").set(1.0F);
            neo.safeGetUniform("useCosmicType").set(COSMIC_TYPE);
            neo.safeGetUniform("cosmicColor0").set(COSMIC_COLOR[0], COSMIC_COLOR[1], COSMIC_COLOR[2], COSMIC_COLOR[3]);
            neo.safeGetUniform("texture0").set(MASK_RECT[0], MASK_RECT[1], MASK_RECT[2], MASK_RECT[3]);
            neo.safeGetUniform("textureXYZ").set(0.0F, 0.0F, 0.0F);
            neo.safeGetUniform("screenSize").set((float) mc.getWindow().getWidth(), (float) mc.getWindow().getHeight());
            net.minecraft.client.Camera camera = mc.gameRenderer.getMainCamera();
            neo.safeGetUniform("yaw").set((float) Math.toRadians(camera.getYRot()));
            neo.safeGetUniform("pitch").set((float) Math.toRadians(camera.getXRot()));
        }

        private static void apply(ShaderInstance shader, float time, float opacity, float[] tint) {
            if (shader == null) {
                return;
            }
            shader.safeGetUniform("time").set(time);
            shader.safeGetUniform("opacity").set(opacity);
            shader.safeGetUniform("tint").set(tint[0], tint[1], tint[2], tint[3]);
        }
    }

    /**
     * 本体层：**替代**原版贴图那一层来画。
     *
     * <p>它跟原版共用同一份几何与同一个图集贴图，只是换成我们的着色器——所以形状、
     * 遮挡、第一/第三人称全都天然正确，不会出现「特效被剑身压住」的问题。</p>
     */
    public static RenderType bodyType() {
        if (bodyType == null) {
            bodyType = RenderType.create(
                    "silverstar_cosmic_item_body",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    2097152,
                    true,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> nebula))
                            .setTextureState(new RenderStateShard.TextureStateShard(
                                    net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,
                                    false, false))
                            .setTransparencyState(SOLID_BLEND)
                            .setDepthTestState(LEQUAL_DEPTH)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_DEPTH_WRITE)
                            .createCompositeState(false));
        }
        return bodyType;
    }

    /**
     * 星屑层：两张贴图一起交给着色器——单元 0 是遮罩（决定形状），单元 1 是星点图集。
     *
     * <p>{@code MultiTextureStateShard} 就是干这个的：按 add 的顺序绑到 0、1… 号单元，
     * 每次提交这一层时自动绑好，不用每帧手动 {@code setShaderTexture}。</p>
     */
    public static RenderType cosmicType() {
        if (cosmicType == null) {
            cosmicType = RenderType.create(
                    "silverstar_cosmic_item_cosmic",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    8192,
                    true,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> nebula))
                            .setTextureState(RenderStateShard.MultiTextureStateShard.builder()
                                    .add(MASK, false, false)
                                    .add(STARS, false, false)
                                    .build())
                            .setTransparencyState(SOLID_BLEND)
                            .setDepthTestState(LEQUAL_DEPTH)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }
        return cosmicType;
    }

    /**
     * 照搬版：整层交给 {@code cosmic_neo} 程序，贴图是那张合并图集（字形 + 遮罩）。
     *
     * <p>与原版物品几何共用顶点，遮罩决定"画在剑形里"，所以不需要额外对齐。</p>
     */
    public static RenderType neoType() {
        if (neoType == null) {
            neoType = RenderType.create(
                    "silverstar_cosmic_item_neo",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    8192,
                    true,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> neo))
                            .setTextureState(RenderStateShard.MultiTextureStateShard.builder()
                                    .add(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS, false, false)
                                    .add(GLYPHS, false, false)
                                    .build())
                            .setTransparencyState(SOLID_BLEND)
                            .setDepthTestState(LEQUAL_DEPTH)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_DEPTH_WRITE)
                            .createCompositeState(false));
        }
        return neoType;
    }

    public static RenderType glowType() {
        if (glowType == null) {
            glowType = RenderType.create(
                    "silverstar_cosmic_item_glow",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    8192,
                    true,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> glow))
                            .setTextureState(new RenderStateShard.TextureStateShard(MASK, false, false))
                            .setTransparencyState(ADDITIVE)
                            .setDepthTestState(LEQUAL_DEPTH)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }
        return glowType;
    }

    private static final RenderStateShard.TransparencyStateShard ADDITIVE =
            new RenderStateShard.TransparencyStateShard("silverstar_cosmic_item_additive",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.blendFuncSeparate(
                                GlStateManager.SourceFactor.SRC_ALPHA,
                                GlStateManager.DestFactor.ONE,
                                GlStateManager.SourceFactor.ONE,
                                GlStateManager.DestFactor.ZERO);
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    private static final RenderStateShard.TransparencyStateShard SOLID_BLEND =
            new RenderStateShard.TransparencyStateShard("silverstar_cosmic_item_solid",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.blendFuncSeparate(
                                GlStateManager.SourceFactor.SRC_ALPHA,
                                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                                GlStateManager.SourceFactor.ONE,
                                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    private static final RenderStateShard.DepthTestStateShard LEQUAL_DEPTH =
            new RenderStateShard.DepthTestStateShard("silverstar_cosmic_item_lequal", 515);

    private static final RenderStateShard.CullStateShard NO_CULL =
            new RenderStateShard.CullStateShard(false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, false);

    private static final RenderStateShard.WriteMaskStateShard COLOR_DEPTH_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, true);
}
