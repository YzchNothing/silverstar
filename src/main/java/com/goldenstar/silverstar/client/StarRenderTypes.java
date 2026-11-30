package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * 星空层的 {@link RenderType}（渲染类型）。
 *
 * <p>RenderType 可以理解成“这一批三角形该怎么画”的一整套开关：用哪个着色器、贴哪张图、要不要混合、
 * 要不要测深度、写不写颜色……原版把它切成一个个小碎片（StateShard），拼起来复用。</p>
 *
 * <p>这里所有碎片都是自己 new 的，没用原版现成的常量——那些常量原来是 {@code protected static final}，
 * 外部拿不到，要拿就得加 Access Transformer 改访问权限，不如自己造一份干净。</p>
 *
 * <p><b>只有一条入口：</b>{@link #type(StarSlot, ResourceLocation)}。
 * 用哪份程序、怎么混合、图元类型，全部由槽位决定（见 {@link StarSlot}），
 * 缓存键也由槽位自动拼出来，不再靠手写字符串——以前漏打一个 {@code "cpg@"} 就会让两把刀共用同一个
 * RenderType，于是金色幻影剑被画成银的。</p>
 */
public final class StarRenderTypes {
    /** 刀光星屑用的字形图集：10 列 × 64 高，每列竖排 4 颗星（授权自 Luoee，见 mods.toml 署名）。 */
    public static final ResourceLocation GLYPHS =
            new ResourceLocation(Silverstar.MODID, "textures/item/cosmic_glyphs.png");

    /** 只有星星、A 通道全满，给次元斩球用（形状由模型几何决定）。 */
    public static final ResourceLocation STARS_PLAIN =
            new ResourceLocation(Silverstar.MODID, "textures/misc/stars_plain.png");

    /** 每种（程序, 贴图）组合只造一个 RenderType，造过就缓存。 */
    private static final Map<String, RenderType> CACHE = new HashMap<>();

    /** 次元斩球：几乎是个洞，亮度压到很低。不属于任何一族，只有一份。 */
    public static RenderType dim(ResourceLocation sheet) {
        return CACHE.computeIfAbsent("dim@" + sheet,
                key -> create("stars_dim", StarSlot.Kind.ADDITIVE, sheet, StarShaders::dim));
    }

    /** 完美次元斩额外斩出的那几刀：深蓝，不属于任何一族，两把刀都会用到。 */
    public static RenderType arcBlue(ResourceLocation sheet) {
        return CACHE.computeIfAbsent("arc_blue@" + sheet,
                key -> create("cosmic_arc_blue", StarSlot.Kind.ADDITIVE, sheet, StarShaders::arcBlue));
    }

    /**
     * 某个槽位用的渲染类型。
     *
     * <p>{@code sheet} 一般是原版自己的贴图：它的 alpha 就是形状（那道弧、那把剑、那片波），
     * 星点则由 cosmic 按空间方向算，于是形状无论怎么动，星域都是“印在同一片天上”的。</p>
     */
    public static RenderType type(StarSlot slot, ResourceLocation sheet) {
        return type(slot, sheet, null);
    }

    /**
     * 带内容名的重载：这个槽位要不要换一份片元程序。
     *
     * <p>{@code content} 是刀自己 json 里 {@code star_render.slots.<槽位>.content} 写的名字
     * （取值同刀光，见 {@link StarShaders#ARC_CONTENT}）；null 或不认识就还是这个槽位自己的默认程序，
     * 行为和没加这个参数时一模一样。</p>
     *
     * <p>混合方式、图元类型、缓冲区大小全部仍按槽位走（{@link StarSlot.Kind}）：换的只是“画什么花纹”，
     * 不是“怎么和画面混合”。内容名进缓存键，所以同一份内容被两个槽位用时是两个 RenderType，互不覆盖。</p>
     */
    public static RenderType type(StarSlot slot, ResourceLocation sheet, String content) {
        if (slot == StarSlot.ARC) {
            return arc(sheet, content);
        }
        if (content == null || content.isEmpty()) {
            String program = slot.program();
            return CACHE.computeIfAbsent(program + "@" + sheet, key -> create(program, slot.kind(),
                    sheet, () -> StarShaders.get(slot)));
        }
        String name = StarShaders.effectiveContent(content);
        String tag = "content_" + name + "_" + slot.name().toLowerCase(java.util.Locale.ROOT);
        // 和刀光同一条规矩：抄来的实心内容要盖住，加法在这类槽位上会亮成一团荧光。
        Boolean solid = StarShaders.opaqueContent(name) ? Boolean.TRUE : null;
        return CACHE.computeIfAbsent(tag + "@" + sheet, key -> create(tag, slot.kind(),
                sheet, () -> StarShaders.arcProgram(content), solid));
    }

    /**
     * 刀身渐隐专用：程序写死成 {@code silverstar:arc_fantasy_blade}，<b>不走</b>
     * {@link StarShaders#effectiveContent(String)}。
     *
     * <p>为什么要绕开：那个方法会让 {@code /stararc} 的全局覆盖压过刀自己 json 写的内容名。
     * 刀身渐隐依赖自己那两份 uniform（{@code bladeOrigin}/{@code bladeAxis}）和
     * {@code vBladePos}，一旦被顶成别的程序，渐隐代码整段不存在——表现就是
     * 「fadeTo 写 1 和写 35 一样，柄照样满云」。用一个只认自己程序的 RenderType 把这个坑堵死。</p>
     */
    public static RenderType bladeFade(ResourceLocation sheet) {
        String tag = "blade_fade@" + sheet;
        // 云是实心内容，要盖住底下的原版贴图，所以按 solid 走 TRANSLUCENT。
        return CACHE.computeIfAbsent(tag, key -> create(tag, StarSlot.BLADE.kind(), sheet,
                StarShaders::bladeFadeProgram, Boolean.TRUE));
    }

    /**
     * 刀光的渲染类型：内容可以按刀换（每份内容一个 RenderType，各自缓存、互不覆盖）。
     *
     * <p>{@code content} 是刀自己 json 里 {@code star_render.arc} 写的名字，
     * null 或不认识就用默认那份。程序在 supplier 里现取，所以 {@code /stararc} 一改，
     * 下一帧就换了。</p>
     */
    public static RenderType arc(ResourceLocation sheet, String content) {
        // 混合方式（加法 / 盖住）必须跟"真正生效的那份内容"一致，
        // 否则 /stararc 一切换，程序换了而混合方式留在上一份，就会出现该透明的变实心、该实心的变荧光。
        String name = StarShaders.effectiveContent(content);
        return CACHE.computeIfAbsent("arc#" + name + "@" + sheet,
                key -> createGlyphArc(name, sheet));
    }

    /**
     * 刀光专用：比别处多绑一张字形图集。
     *
     * <p>星屑要“每个格子挑一颗星”，那颗星从图集里取，所以这一层同时需要两张贴图：
     * 0 号给形状（顶点 UV 落在哪），1 号给字形（格子里的那颗星）。原版的多贴图
     * 状态碎片正好干这件事，一次设置两个纹理单元，不用每帧手动绑。</p>
     */
    private static RenderType createGlyphArc(String name, ResourceLocation sheet) {
        return RenderType.create(
                "silverstar_stars_" + name,
                DefaultVertexFormat.BLOCK,
                VertexFormat.Mode.TRIANGLES,
                2097152,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(
                                () -> StarShaders.arcProgram(name)))
                        .setTextureState(RenderStateShard.MultiTextureStateShard.builder()
                                .add(sheet, false, false)
                                .add(GLYPHS, false, false)
                                .build())
                        // 抄来的方块内容要盖住（它们本来是实心材质）；函数星空是光，加法叠加。
                        .setTransparencyState(StarShaders.opaqueContent(name) ? TRANSLUCENT : ADDITIVE)
                        .setDepthTestState(LEQUAL_DEPTH)
                        .setLightmapState(LIGHTMAP)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));
    }

    /**
     * 裂缝的那圈描边：贴图给形状（一条细带），顶点给颜色。
     *
     * <p>用普通半透明混合，不用加法：加法在白天会和亮天空相加、冲成一片刺眼的白，
     * 而且颜色永远比底下的天更亮，压不住。普通混合才能让描边保持"青白的一条线"。</p>
     */
    public static RenderType edge(ResourceLocation sheet) {
        return CACHE.computeIfAbsent("edge@" + sheet, key -> RenderType.create(
                "silverstar_stars_edge",
                DefaultVertexFormat.POSITION_COLOR_TEX,
                VertexFormat.Mode.TRIANGLES,
                8192,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(StarShaders::edge))
                        .setTextureState(new RenderStateShard.TextureStateShard(sheet, false, false))
                        .setTransparencyState(TRANSLUCENT)
                        .setDepthTestState(LEQUAL_DEPTH)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }

    /**
     * 天上那道裂缝的底色：纯顶点色、不采贴图、不测深度。
     *
     * <p>为什么不用原版现成的 {@code entityTranslucentEmissive}：在这个时机（{@code AFTER_LEVEL}）
     * 原版那几种实体材质实测一颗像素都落不下来，只有 {@code debugQuads} 能画——干脆自己写一份
     * 最简程序，跟星空那几层走同一套（这套路径是验证过能画的）。</p>
     */
    public static RenderType skyVoid() {
        return CACHE.computeIfAbsent("sky_void", key -> RenderType.create(
                "silverstar_stars_sky_void",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.TRIANGLES,
                4096,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(StarShaders::solid))
                        .setTransparencyState(TRANSLUCENT)
                        .setDepthTestState(LEQUAL_DEPTH)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }

    /**
     * 按槽位的混合方式造一个 RenderType。
     *
     * <p>缓冲区和图元类型是踩过坑的地方，注释留在下面各处。</p>
     */
    private static RenderType create(String name, StarSlot.Kind kind, ResourceLocation sheet,
                                     java.util.function.Supplier<ShaderInstance> shader) {
        return create(name, kind, sheet, shader, null);
    }

    /** {@code solidOverride} 非 null 时强制按它决定混合（换内容的槽位要用，见 {@link #type(StarSlot, ResourceLocation, String)}）。 */
    private static RenderType create(String name, StarSlot.Kind kind, ResourceLocation sheet,
                                     java.util.function.Supplier<ShaderInstance> shader,
                                     Boolean solidOverride) {
        boolean arm = kind == StarSlot.Kind.ARM;
        boolean solid = solidOverride != null ? solidOverride : kind == StarSlot.Kind.SOLID;
        return RenderType.create(
                "silverstar_stars_" + name,
                DefaultVertexFormat.BLOCK,
                // 刀身和光效都是 .obj 模型 → 三角形；左臂是我们自己拼的四边形 → QUADS。
                arm ? VertexFormat.Mode.QUADS : VertexFormat.Mode.TRIANGLES,
                // 左臂只有一个小壳，缓冲区小一点；光效一层能铺满半个屏幕，给大的。
                arm ? 2048 : 2097152,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(shader))
                        .setTextureState(new RenderStateShard.TextureStateShard(sheet, false, false))
                        // 刀身是实体，必须普通半透明混合，否则星域暗的地方会透过去，像刀是镂空的；
                        // 光效是光，加法叠在夜色上。
                        .setTransparencyState(solid || arm ? TRANSLUCENT : ADDITIVE)
                        .setDepthTestState(LEQUAL_DEPTH)
                        .setLightmapState(LIGHTMAP)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));
    }

    /**
     * 加法混合：颜色直接往画面上“加”，亮的更亮，黑的地方等于没画。
     *
     * <p>星空就该是这种效果——星星加在夜色上，而不是把底下的东西盖住。参数含义是
     * “源颜色乘源 alpha，加到目标颜色上”。</p>
     */
    private static final RenderStateShard.TransparencyStateShard ADDITIVE =
            new RenderStateShard.TransparencyStateShard("silverstar_stars_additive",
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

    /** 深度测试用 515（GL_LEQUAL：小于等于就画），让星空层能贴在自己身上而不被自己挡掉。 */
    private static final RenderStateShard.DepthTestStateShard LEQUAL_DEPTH =
            new RenderStateShard.DepthTestStateShard("silverstar_stars_lequal", 515);

    /** 普通半透明：给刀身和左臂用，暗的地方会盖住底下的东西。 */
    private static final RenderStateShard.TransparencyStateShard TRANSLUCENT =
            new RenderStateShard.TransparencyStateShard("silverstar_stars_translucent",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.defaultBlendFunc();
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    /** 跟随世界光照：白天和夜里亮度不一样，不会白天也像夜里那样亮。 */
    private static final RenderStateShard.LightmapStateShard LIGHTMAP =
            new RenderStateShard.LightmapStateShard(true);

    /** 关掉背面剔除：刀光是个薄片，两面都要能看见。 */
    private static final RenderStateShard.CullStateShard NO_CULL =
            new RenderStateShard.CullStateShard(false);

    /** 写颜色但不写深度：星空层不该影响后面的深度判断。 */
    private static final RenderStateShard.WriteMaskStateShard COLOR_WRITE =
            new RenderStateShard.WriteMaskStateShard(true, false);

    private StarRenderTypes() {
    }
}
