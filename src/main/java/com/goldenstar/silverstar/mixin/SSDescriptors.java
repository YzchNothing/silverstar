package com.goldenstar.silverstar.mixin;

/**
 * 拔刀剑 1.1.23 里被 mixin 盯上的那几个方法的 JVM 方法描述符。
 *
 * <p>Mixin 靠这些字符串精确定位方法与调用点。集中放一处是因为以前每个 mixin 各抄一份（最多抄 3 遍），
 * 拔刀剑改签名时漏改的那份不报错、只在日志留一行 WARN，那一路渲染悄悄失效。</p>
 *
 * <p>注解属性要求编译期常量，所以只做字符串拼接，不做运行期拼装。升级拔刀剑后核对三件事：
 * 这五个方法还在不在、参数顺序变没变、{@code mods.toml} 的版本上限要不要跟进。</p>
 */
public final class SSDescriptors {
    private SSDescriptors() {
    }

    /** {@code BladeRenderState} 的类描述符，省得每行都写一遍全名。 */
    public static final String BLADE_RENDER_STATE =
            "Lmods/flammpfeil/slashblade/client/renderer/util/BladeRenderState;";

    /** {@code WavefrontObject} 的类描述符。 */
    public static final String WAVEFRONT_OBJECT =
            "Lmods/flammpfeil/slashblade/client/renderer/model/obj/WavefrontObject;";

    /**
     * 各渲染器 {@code render(...)} 里实体参数之后那段尾巴：两个 float（实体朝向、帧插值）、位姿栈、顶点缓冲、光照值。
     */
    public static final String RENDER_REST =
            "FF"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "I)V";

    /**
     * {@code renderOverrided*} 系列里从 {@code String group} 开始到方法结尾的那一段。
     */
    private static final String OVERRIDED_REST =
            "Ljava/lang/String;"
            + "Lnet/minecraft/resources/ResourceLocation;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "I)V";

    /** 普通混合那一路的绘制：刀光、风纹用它。 */
    public static final String COLOR_WRITE =
            BLADE_RENDER_STATE + "renderOverridedColorWrite("
            + "Lnet/minecraft/world/item/ItemStack;"
            + WAVEFRONT_OBJECT
            + OVERRIDED_REST;

    /** 自发光那一路的绘制：刀光的后两层、幻影剑、斩击波用它。 */
    public static final String LUMINOUS =
            BLADE_RENDER_STATE + "renderOverridedLuminous("
            + "Lnet/minecraft/world/item/ItemStack;"
            + WAVEFRONT_OBJECT
            + OVERRIDED_REST;

    /** 自发光 + 写深度那一版：锁定目标的圆环和血条用它。 */
    public static final String LUMINOUS_DEPTH_WRITE =
            BLADE_RENDER_STATE + "renderOverridedLuminousDepthWrite("
            + "Lnet/minecraft/world/item/ItemStack;"
            + WAVEFRONT_OBJECT
            + OVERRIDED_REST;

    /** 底层那个 8 参版本，多一个 RenderType getter 和一个 useGlint。 */
    public static final String OVERRIDED =
            BLADE_RENDER_STATE + "renderOverrided("
            + "Lnet/minecraft/world/item/ItemStack;"
            + WAVEFRONT_OBJECT
            + "Ljava/lang/String;"
            + "Lnet/minecraft/resources/ResourceLocation;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "I"
            + "Ljava/util/function/Function;"
            + "Z)V";

    /** 设置当层颜色（int 形式，ARGB）。 */
    public static final String SET_COL_INT = BLADE_RENDER_STATE + "setCol(I)V";

    /** 设置当层颜色（{@code java.awt.Color} 形式）。 */
    public static final String SET_COL_COLOR = BLADE_RENDER_STATE + "setCol(Ljava/awt/Color;)V";
}
