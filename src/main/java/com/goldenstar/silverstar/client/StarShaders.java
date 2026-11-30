package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * 星空着色器程序的登记表和参数刷新。
 *
 * <p><b>为什么一个槽位要一份独立程序：</b>uniform（画之前塞给着色器的参数）是跟着程序走的，
 * 而顶点是攒成一批最后统一提交，提交时才按当前 uniform 算。所以刀光淡到 0 的那一帧，
 * 跟它共用程序的圆环也会一起熄。于是「槽位各一份程序」，谁也不会改到别人。</p>
 *
 * <p><b>银和金的差别不再靠两份程序：</b>以前金的是另一套 {@code .fsh}，颜色写死在 json 默认值里，
 * 等于把「染成什么色」也钉死在程序上。现在只有一套程序，五组颜色参数（底色中心 / 振幅 / 相位、
 * 星点基色 / 抖动）全部走 uniform，由 {@link StarRender} 在画之前灌进去。</p>
 *
 * <p>另外两份不属于任何槽位的程序还留在这里：{@code stars_dim}（次元斩的球，亮度压得极低）
 * 和 {@code cosmic_arc_blue}（完美次元斩额外斩出的几刀，走深蓝）。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class StarShaders {
    /** 次元斩中间那颗球，亮度压得很低，看起来像一个洞。 */
    private static final ResourceLocation ID_DIM = new ResourceLocation(Silverstar.MODID, "stars_dim");

    /** 完美次元斩额外斩出的那几刀：和风纹同一个深蓝。 */
    private static final ResourceLocation ID_ARC_BLUE =
            new ResourceLocation(Silverstar.MODID, "cosmic_arc_blue");

    /** 程序 id → 已加载的着色器。启动时被 {@link #onRegisterShaders} 填满。 */
    private static final Map<ResourceLocation, ShaderInstance> PROGRAMS = new HashMap<>();

    /** 左臂的另一套观感：fantasy 那套流动雾（阿努比斯用），见 {@link #get(StarSlot)}。 */
    private static final ResourceLocation ID_ARM_FANTASY =
            new ResourceLocation(Silverstar.MODID, "cosmic_arm_fantasy");

    /** 这一帧画左臂用哪一套：true = fantasy 云，false = 通用星点壳。由 {@link #updateArm} 每帧根据刀决定。 */
    private static boolean armFantasy;

    /**
     * 刀身专用的 fantasy：算法与 {@code arc_fantasy} 完全一样，只多一条按模型坐标的渐隐
     * （靠柄那侧淡出，让底下那层原版材质接上来）。
     *
     * <p>注意它<b>不能</b>塞进 {@link #ARC_CONTENT}：那个数组是刀光的「轮刷表」，
     * 每帧会被 {@code applyArcContents} 按刀光的淡出值把 opacity 刷一遍。
     * 放进去的话刀刃上的云就会跟着刀光一起出现、一起消失——踩过这个坑。
     * 所以它像 {@link #ID_ARM_FANTASY} 那样单独注册。</p>
     */
    private static final ResourceLocation ID_ARC_FANTASY_BLADE =
            new ResourceLocation(Silverstar.MODID, "arc_fantasy_blade");

    /** 最朴素的一份程序：只把顶点色画出来，不采贴图、不管光照。给天上那道裂缝的底色用。 */
    private static final ResourceLocation ID_SOLID = new ResourceLocation(Silverstar.MODID, "star_solid");
    /** 描边：贴图给形状（alpha）、顶点给颜色。 */
    private static final ResourceLocation ID_EDGE = new ResourceLocation(Silverstar.MODID, "star_edge");

    /**
     * 刀光的「内容表」：同一个刀光槽位，片元程序可以换，几何与混合方式不变。
     *
     * <p>这些片元是从秘法涡流那九个着色器方块里搬过来的（授权见 mods.toml 署名），
     * 各自算的东西完全不同：彩虹史莱姆、水纹、体积星云、雷纹、彩带、云海。
     * 游戏里用 {@code /stararc} 在它们之间来回切，一次只看一种。</p>
     *
     * <p>第 0 项就是 {@link StarSlot#ARC} 自己的程序（{@code cosmic_arc.json}），
     * 由槽位那圈循环负责注册，这里只补后面几项。</p>
     */
    private static final ResourceLocation[] ARC_CONTENT = {
            new ResourceLocation(Silverstar.MODID, "cosmic_arc"),
            new ResourceLocation(Silverstar.MODID, "arc_water"),
            new ResourceLocation(Silverstar.MODID, "arc_star_sky"),
            new ResourceLocation(Silverstar.MODID, "arc_ragnarok"),
            new ResourceLocation(Silverstar.MODID, "arc_volumetric"),
            new ResourceLocation(Silverstar.MODID, "arc_sky"),
            new ResourceLocation(Silverstar.MODID, "arc_fantasy"),
            new ResourceLocation(Silverstar.MODID, "arc_rainbow"),
    };

    /**
     * 全局覆盖：不为 null 时，所有刀光都用这一份内容（不管刀自己 json 写了什么）。
     *
     * <p>平时是 null —— 每把刀按自己 {@code star_render.arc} 走。
     * 调试时 {@code /stararc} 可以强行统一成一份，方便同一把刀来回比。</p>
     */
    private static String arcOverride = null;

    /** 全部可选名字，给指令补全与回显用。 */
    public static java.util.List<String> arcNames() {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (ResourceLocation id : ARC_CONTENT) {
            names.add(id.getPath());
        }
        return names;
    }

    /** 当前生效的覆盖名；null 表示按刀自己的 json。 */
    public static String arcOverride() {
        return arcOverride;
    }

    /** 轮流切覆盖：null → 第一份 → … → 最后一份 → null。返回新状态（null 用 “（按刀）” 表示）。 */
    public static String cycleArc() {
        int next = 0;
        if (arcOverride != null) {
            for (int i = 0; i < ARC_CONTENT.length; i++) {
                if (ARC_CONTENT[i].getPath().equals(arcOverride)) {
                    next = i + 1;
                    break;
                }
            }
        }
        arcOverride = next >= ARC_CONTENT.length ? null : ARC_CONTENT[next].getPath();
        return arcOverride == null ? "（按刀）" : arcOverride;
    }

    /** 直接指定覆盖；名字不认识返回 false。 */
    public static boolean setArc(String name) {
        for (ResourceLocation id : ARC_CONTENT) {
            if (id.getPath().equals(name)) {
                arcOverride = name;
                return true;
            }
        }
        return false;
    }

    /** 取消覆盖，回到「每把刀按自己 json」。 */
    public static void clearArc() {
        arcOverride = null;
    }

    /**
     * 这份内容要不要盖住底下（不透明混合）。
     *
     * <p>从方块着色器搬来的那几份（水纹、星空隧道、雷电、体积光、云海、幻想、彩虹）原本就是
     * 「整面铺满」的着色器，用普通半透明混合才像一块实心材质；而 {@code cosmic_arc} 是纯银星、
     * 金色星一直在用的函数星空，它必须保持加法混合——那是刀光，是光，不该把夜色盖掉。</p>
     */
    private static final java.util.Set<String> OPAQUE_CONTENT = java.util.Set.of(
            "arc_water", "arc_star_sky", "arc_ragnarok", "arc_volumetric",
            "arc_sky", "arc_fantasy", "arc_fantasy_blade", "arc_rainbow");

    /** 这份内容用普通半透明混合（true）还是加法混合（false）。 */
    public static boolean opaqueContent(String name) {
        return name != null && OPAQUE_CONTENT.contains(name);
    }

    /**
     * 每份抄来的内容「每现实秒时间涨多少」，照着原方块 1:1 对齐。
     *
     * <p>原作的着色器时间不是秒：{@code TimeSystem.getShaderTimeValue() = 真实秒 / 20}，
     * 然后每个方块渲染器再各自乘一个系数。所以同一个 {@code time} 变量，
     * 水纹方块每现实秒只涨 <b>0.05</b>，彩虹方块涨 <b>1.25</b>，幻想方块涨 <b>5</b>。
     * 我们这边统一按「1 单位 = 1 秒」喂，照搬过来的片元就会一个快 20 倍、一个慢 5 倍。</p>
     *
     * <p>表里没写的（含 {@code cosmic_arc} 这个我们自己的函数星空）按 1.0 来，即一分不动。</p>
     */
    private static final java.util.Map<String, Float> CONTENT_TIME_SCALE = java.util.Map.of(
            "arc_water", 0.05F,        // water_block:      shaderTime + 位置/4000
            "arc_ragnarok", 0.05F,     // ragnarok_block:   shaderTime + 位置/2000
            "arc_volumetric", 0.05F,   // volumetric_block: shaderTime
            "arc_star_sky", 0.05F,     // star_sky:         shaderTime + 位置/4000
            "arc_rainbow", 1.25F,      // rainbow_slime:    shaderTime * 25
            "arc_sky", 1.25F,          // sky_block:        shaderTime * 25
            "arc_fantasy", 5.0F,       // fantasy_block:    shaderTime * 100
            "arc_fantasy_blade", 5.0F);// 刀刃版：同一套云，靠柄那一侧渐隐

    /** 某份内容的时间比例（每现实秒涨多少单位）；未知内容返回 1.0。 */
    public static float contentTimeScale(String content) {
        if (content == null) {
            return 1.0F;
        }
        return CONTENT_TIME_SCALE.getOrDefault(content, 1.0F);
    }

    /**
     * 抄来的那份内容固定用多浓的不透明度。
     *
     * <p>它们是整面铺满的方块着色器，按原样满不透明会把刀光糊成一块实心墙；
     * 0.75 保留厚度、又能透出一点背后的东西。刀身槽位例外——刀刃要有实体感，用满不透明，
     * 见 {@link #applySlotContent}。</p>
     */
    private static final float CONTENT_ALPHA = 0.75F;
    /**
     * 按名字取某一份刀光程序（刀自己 json 里写的那种）。
     *
     * <p>名字不认识、或者那份程序没加载成功，都退回 {@link #ARC_CONTENT} 第 0 项，
     * 免得某把刀的 json 写错一个字母就整条刀光不见。</p>
     */
    public static ShaderInstance arcProgram(String name) {
        String wanted = effectiveContent(name);
        try {
            ShaderInstance shader = PROGRAMS.get(new ResourceLocation(Silverstar.MODID, wanted));
            if (shader != null) {
                return shader;
            }
        } catch (RuntimeException ignored) {
            // 名字不是合法的 ResourceLocation：当没写
        }
        return PROGRAMS.get(ARC_CONTENT[0]);
    }

    /**
     * 当前真正会用哪一份内容：{@code /stararc} 的全局覆盖优先，其次刀自己 json 写的那份，
     * 都没有就是 {@code cosmic_arc}。
     *
     * <p>RenderType 的混合方式要跟着它走（加法还是盖住），所以这份判定必须是公开且只在这一处。</p>
     */
    public static String effectiveContent(String name) {
        String wanted = arcOverride != null ? arcOverride : name;
        return (wanted == null || wanted.isEmpty()) ? "cosmic_arc" : wanted;
    }

    /**
     * 给刀光那几份「备用片元」也灌一遍参数。
     *
     * <p>为什么要全灌：刀光现在可以按刀指定内容（{@link StarRender#arc()}），
     * 而每把刀画之前都会重刷 uniform。如果只刷槽位那一份（{@code cosmic_arc}），
     * 其他几份的 {@code time} 会永远停在 0、{@code screenSize} 停在 json 默认的 1920×1080，
     * 于是水纹不流、云不动、位置还偏。反正只有六份，每笔重放前写一遍不值钱。</p>
     *
     * <p>槽位那一份也在这里一并覆盖（下标从 0 开始），所以刀光不再吃
     * {@link StarSlot#opacity(float)} 的淡出、也不吃刀色与槽位亮度。</p>
     */
    private static void applyArcContents(float time, float opacity, StarRender palette) {
        StarRender colours = palette == null ? StarRender.FALLBACK_SILVER : palette;
        for (int i = 0; i < ARC_CONTENT.length; i++) {
            ShaderInstance shader = PROGRAMS.get(ARC_CONTENT[i]);
            if (shader == null) {
                continue;
            }
            // 抄来的方块内容按程序自己的默认参数画：不透明度 0.75（它们本来是整屏的场，满不透明会糊死）、
            // tint 恒白、亮度恒 1，但要吃刀光的淡出，否则刀光会“啪”地断掉。
            // 函数星空（cosmic_arc，纯银星/金色星的原生刀光）不乘 0.75——它是光，本来就该按自己的浓淡走。
            boolean nativeArc = "cosmic_arc".equals(ARC_CONTENT[i].getPath());
            apply(shader, time * contentTimeScale(ARC_CONTENT[i].getPath()),
                    (nativeArc ? 1.0F : CONTENT_ALPHA) * opacity, 1.0F, colours, null);
            applyScreenSpace(shader);
            set(shader, "brightness", 1.0F);
            set(shader, "tint", 1.0F, 1.0F, 1.0F);
        }
    }

    private StarShaders() {
    }

    /**
     * 给某一笔（某个槽位）换用的那份内容灌参数。
     *
     * <p>为什么不能只靠 {@link #applyArcContents}：那一段是“所有内容都刷一遍”，
     * 用的是当帧最后一次调用给的不透明度；刀身与刀光共用同一份程序时，最后写进去的会是刀光的淡出值。
     * 这一笔要什么值，就在它自己绘制之前再写一遍。</p>
     *
     * <p>不透明度分工：刀身是实体，满不透明、不跟刀光淡出（否则刀光淡到 0 的那一帧刀刃也一起没了）；
     * 其它槽位是光或场，吃 {@link #CONTENT_ALPHA} 与淡出。</p>
     */
    public static void applySlotContent(StarSlot slot, float time, float opacity, StarRender palette) {
        if (slot == null || palette == null) {
            return;
        }
        String content = palette.content(slot);
        if (content == null || content.isEmpty()) {
            return;
        }
        ShaderInstance shader = arcProgram(content);
        if (shader == null) {
            return;
        }
        float alpha = slot == StarSlot.BLADE ? 1.0F : CONTENT_ALPHA * opacity;
        apply(shader, time * contentTimeScale(content), alpha, 1.0F, palette, null);
        applyScreenSpace(shader);
        set(shader, "brightness", 1.0F);
        set(shader, "tint", 1.0F, 1.0F, 1.0F);
    }

    /**
     * 光幕专用：把「这份内容」刷到这个程序上，不透明度恒为 1。
     *
     * <p>和 {@link #applySlotContent} 只差一件事——光幕要当背景里的一个「洞」，
     * 底下不能透出天空，所以不能吃 {@link #CONTENT_ALPHA} 那 0.75。</p>
     */
    public static void applyDomeContent(float time, String content) {
        if (content == null || content.isEmpty()) {
            return;
        }
        ShaderInstance shader = arcProgram(content);
        if (shader == null) {
            return;
        }
        apply(shader, time * contentTimeScale(content), 1.0F, 1.0F, null, null);
        applyScreenSpace(shader);
        set(shader, "brightness", 1.0F);
        set(shader, "tint", 1.0F, 1.0F, 1.0F);
    }

    /** 按程序 id 取着色器；还没加载好时返回 null（RenderType 的 supplier 允许这样）。 */
    public static ShaderInstance get(ResourceLocation id) {
        return PROGRAMS.get(id);
    }

    /** 某槽位用的那套程序。 */
    public static ShaderInstance get(StarSlot slot) {
        if (slot == StarSlot.ARM && armFantasy) {
            // 左臂有两套观感：通用星点壳（银星/金星）与 fantasy 云（阿努比斯）。
            // RenderType 的 supplier 每帧都问一次，所以这里换掉就够了，不用重建 RenderType。
            return PROGRAMS.get(ID_ARM_FANTASY);
        }
        return PROGRAMS.get(new ResourceLocation(Silverstar.MODID, slot.program()));
    }

    /** 次元斩中间那颗球（亮度压得极低）。 */
    public static ShaderInstance dim() {
        return PROGRAMS.get(ID_DIM);
    }

    /** 完美次元斩额外斩出的那几刀用的深蓝 cosmic。 */
    public static ShaderInstance arcBlue() {
        return PROGRAMS.get(ID_ARC_BLUE);
    }

    /** 纯顶点色那套程序（裂缝的深蓝底）。 */
    public static ShaderInstance solid() {
        return PROGRAMS.get(ID_SOLID);
    }

    /** 描边那一份程序（贴图取形状、顶点取颜色）。 */
    public static ShaderInstance edge() {
        return PROGRAMS.get(ID_EDGE);
    }

    /**
     * 刷新所有「跟刀光一起淡出」的槽位。
     *
     * @param time    游戏时间，驱动星空缓慢漂移
     * @param opacity 当前这一层的淡出值，实际不透明度由 {@link StarSlot#opacity(float)} 换算
     * @param palette 这一刀的颜色，null 时按纯银星兜底
     */
    public static void update(float time, float opacity, StarRender palette) {
        StarRender colours = palette == null ? StarRender.FALLBACK_SILVER : palette;
        // 球是实心的，星域铺得太开看着像贴纸，收紧一点更像"球里面是星空"
        apply(dim(), time, opacity, 1.9F, StarRender.FALLBACK_SILVER, null);
        apply(arcBlue(), time, opacity, 1.15F, StarRender.FALLBACK_SILVER, null);
        for (StarSlot slot : StarSlot.values()) {
            if (!slot.fades()) {
                continue;
            }
            apply(slot, time, slot.opacity(opacity), colours, null);
        }
        // 刀光可以按刀换内容，那几份备用片元也要跟着刷（见 applyArcContents）。
        applyArcContents(time, opacity, colours);
    }

    /**
     * 刷新刀身那一份的参数。
     *
     * <p><b>为什么不和特效共用 {@link #update}：</b>特效那一套每帧都在改不透明度（刀光要淡出），
     * 刀的星空不需要淡出——两拨人往同一份程序上写，结果就是刀光淡到 0 的那一帧，
     * 刀身上的星空也被写成 0，看着像"跟着刀光一起消失"。所以刀身不透明度恒为 1，谁也别来改。</p>
     */
    public static void updateBlade(float time, StarRender palette) {
        applySteady(StarSlot.BLADE, time, palette);
    }

    /**
     * 刷新锁定圆环的参数。
     *
     * <p>它也不走 {@link #update}：那个方法的 opacity 是刀光的淡出值，圆环跟着走的话，
     * 挥刀最后一帧会闪一下。单独一份程序 + 固定 1.0，两边彻底不打架。</p>
     */
    public static void updateLockon(float time, StarRender palette) {
        applySteady(StarSlot.LOCKON, time, palette);
    }

    /**
     * 刷新左臂星空的参数。
     *
     * <p>{@code opacity} 恒为 1：手臂上"上淡下浓"是靠遮罩贴图的 alpha 做的，
     * 这里再乘一个系数会把梯度压扁。缩放 2.4 来自 {@link StarSlot#ARM}。</p>
     */
    public static void updateArm(float time, StarRender palette) {
        // family 决定用哪套观感：fantasy 走流动雾，其余（silver/gold）保持原来的星点壳。
        armFantasy = palette != null && "fantasy".equals(palette.family());
        applySteady(StarSlot.ARM, time, palette);
        if (armFantasy) {
            applyChaosCamera(get(StarSlot.ARM));
        }
    }

    /**
     * 刀身渐隐那套程序（{@code silverstar:arc_fantasy_blade}）。
     *
     * <p>单独开这个入口，是因为它<b>不能</b>走 {@link #arcProgram(String)}：那个会先过
     * {@link #effectiveContent(String)}，{@code /stararc} 一覆盖就把刀身的程序顶掉，
     * 渐隐那段代码随之消失（踩过：fadeTo 写 1 和写 35 表现一样）。</p>
     */
    public static ShaderInstance bladeFadeProgram() {
        return PROGRAMS.get(ID_ARC_FANTASY_BLADE);
    }

    /**
     * 给刀身渐隐那套程序灌「模型空间的 X 轴」。
     *
     * <p><b>为什么需要它：</b>{@code Position} 顶点属性里的坐标<b>不是</b>模型坐标——
     * 1.20.1 的 {@code VertexConsumer.vertex(PoseStack.Pose, x, y, z)} 在 CPU 端就把位姿矩阵
     * 乘进去了，写进缓冲区的是变换后的位置。所以片元里直接读 {@code Position.x} 拿到的是
     * 「世界里的 x」，镜头一动整把刀就一起平移，按模型长度写的阈值（0~46）根本对不上，
     * 表现就是「写 1 和写 35 一样，柄照样满云」。</p>
     *
     * <p><b>怎么修：</b>不去猜那个坐标系，而是把同一个位姿矩阵的两样东西送进着色器——
     * 模型原点落在哪儿（{@code bladeOrigin = M * (0,0,0)}），以及模型 +X 方向被拉成什么向量
     * （{@code bladeAxis = M * (1,0,0)}，<b>不归一化</b>，缩放信息留着）。
     * 片元里投回去：{@code modelX = dot(pos - bladeOrigin, bladeAxis) / dot(bladeAxis, bladeAxis)}
     * ⇒ 得到的就是模型单位，与 {@code fadeFrom}/{@code fadeTo} 的语义一致。</p>
     *
     * @param pose 记录那一刻的位姿矩阵（{@code StarDeferred} 存下来的那份，重放时也用它）
     */
    public static void applyBladeAxis(Matrix4f pose) {
        ShaderInstance shader = bladeFadeProgram();
        if (shader == null) {
            return;
        }
        Vector3f origin = pose.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
        Vector3f axis = pose.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F));
        set(shader, "bladeOrigin", origin.x, origin.y, origin.z);
        set(shader, "bladeAxis", axis.x, axis.y, axis.z);
        // 这一份程序已经从「按名字轮刷」的那张表里摘出来了（进了就会被刀光的淡出值接管），
        // 所以时间轴和屏幕尺寸得在这里自己补：不补的话 time 恒为 json 里的 0，云是静止的。
        Minecraft minecraft = Minecraft.getInstance();
        float base = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;
        set(shader, "time", base * contentTimeScale("arc_fantasy_blade"));
        applyScreenSpace(shader);
        // 第一人称不再单独走「只画刀刃」的硬切：手里那把刀的云现在排到 GUI 之前才画
        // （见 StarDeferred.LATE_ENTRIES），深度上能压在手模前面，整条渐变就都能看见了。
    }

    /**
     * 刷新天上那道裂缝里的星河。
     *
     * <p>它有自己的程序（{@link StarSlot#SKY}），所以刀光每帧改 opacity 不会把这道缝写没了。</p>
     */
    public static void updateSky(float time, StarRender palette) {
        applySteady(StarSlot.SKY, time, palette);
    }

    /** 裂缝的底色：纯银星星空底色里最深的那一端，直接写死，不跟着循环走。 */
    private static final float SKY_BG_R = 26.0F / 255.0F;
    private static final float SKY_BG_G = 38.0F / 255.0F;
    private static final float SKY_BG_B = 64.0F / 255.0F;
    /** 星点的疏密：数越大星越多越细，这里比刀光那边小一档。 */
    private static final float SKY_SCALE = 1.0F;

    /**
     * 刷新天上那道裂缝：底色固定深蓝（不走青色—深蓝循环），星点比刀光那边稀。
     */
    public static void updateSkyFixed(float time) {
        ShaderInstance shader = get(StarSlot.SKY);
        if (shader == null) {
            return;
        }
        apply(shader, time, 1.0F, SKY_SCALE, null, null);
        set(shader, "bgBase", SKY_BG_R, SKY_BG_G, SKY_BG_B);
        set(shader, "bgAmp", 0.0F, 0.0F, 0.0F);
        set(shader, "bgPhase", 0.0F, 0.0F, 0.0F);
        set(shader, "starBase", 0.40F, 0.60F, 0.70F);
        set(shader, "starJitter", 0.30F, 0.40F, 0.30F);
        set(shader, "brightness", 1.0F);
        set(shader, "tint", 1.0F, 1.0F, 1.0F);
    }

    /** 金色星那道缝的底色：暗暖褐，和冷蓝的默认底色互不干扰。 */
    private static final float SKY_GOLD_BG_R = 46.0F / 255.0F;
    private static final float SKY_GOLD_BG_G = 32.0F / 255.0F;
    private static final float SKY_GOLD_BG_B = 14.0F / 255.0F;

    /**
     * 金色星那道缝：**和默认那条一模一样**，只是把底色换成暗暖褐、星点换成暖金。
     *
     * <p>之前这里直接喂金色调的整套调色板（底色 0.42/0.26/0.09、星点带绿），叠在白天
     * 蓝天上就成了橄榄色底 + 绿星点。这里改成一模一样抄默认的参数，只动两个颜色，
     * 疏密、亮度、缩放全部与默认一致。</p>
     */
    public static void updateSkyGold(float time) {
        ShaderInstance shader = get(StarSlot.SKY);
        if (shader == null) {
            return;
        }
        apply(shader, time, 1.0F, SKY_SCALE, null, null);
        set(shader, "bgBase", SKY_GOLD_BG_R, SKY_GOLD_BG_G, SKY_GOLD_BG_B);
        set(shader, "bgAmp", 0.0F, 0.0F, 0.0F);
        set(shader, "bgPhase", 0.0F, 0.0F, 0.0F);
        set(shader, "starBase", 0.95F, 0.78F, 0.40F);
        set(shader, "starJitter", 0.20F, 0.25F, 0.20F);
        set(shader, "brightness", 1.0F);
        set(shader, "tint", 1.0F, 1.0F, 1.0F);
    }

    /**
     * 给风纹那一摊单独刷参数。
     *
     * <p>原版风纹是循环画的五道，每一道的颜色和透明度都不同，都靠画之前设的那个颜色值区分。
     * 颜色值在 {@code BladeRenderState} 的私有静态字段里读不到，所以由 mixin 拦下设置动作时
     * 顺手存一份分数，这里只把"这一道自己的浓淡"乘进去。</p>
     *
     * <p>要不要让这一道自己的颜色参与，由调色板的 {@code laneWind} 决定：纯银星参与，
     * 金色量把整片星域统一成暖金，风纹就不该再被染成青绿。</p>
     */
    public static void updateWind(float time, float opacity, StarRender palette,
                                  float red, float green, float blue) {
        StarRender colours = palette == null ? StarRender.FALLBACK_SILVER : palette;
        float[] lane = colours.laneWind() ? new float[]{red, green, blue} : null;
        apply(StarSlot.WIND, time, opacity, colours, lane);
    }

    /** 不跟淡出走的那几种（刀身 / 锁环 / 左臂）：按恒定的不透明度 1 刷一遍。 */
    private static void applySteady(StarSlot slot, float time, StarRender palette) {
        apply(slot, time, 1.0F, palette == null ? StarRender.FALLBACK_SILVER : palette, null);
    }

    /**
     * 把「槽位基调 × 刀的颜色」一起塞进这一槽的程序。
     *
     * @param lane 额外乘进 tint 的颜色（风纹用），null 表示不乘
     */
    private static void apply(StarSlot slot, float time, float opacity, StarRender palette, float[] lane) {
        ShaderInstance shader = get(slot);
        apply(shader, time, opacity, slot.scale(), palette, lane);
        if (shader == null) {
            return;
        }
        applyColours(shader, palette);
        if (slot == StarSlot.ARC) {
            // 刀光这一版是屏幕空间里 raymarch 出来的（照搬彩虹史莱姆方块那套着色器），
            // 它要两个原版方块才有的东西：视口尺寸，和真实的视线角度。
            applyScreenSpace(shader);
        }
        set(shader, "brightness", palette.brightness(slot));
        float[] tint = palette.tint(slot);
        if (lane != null) {
            tint[0] *= lane[0];
            tint[1] *= lane[1];
            tint[2] *= lane[2];
        }
        set(shader, "tint", tint[0], tint[1], tint[2]);
    }

    /**
     * 把时间类参数塞进某一份着色器（颜色类由 {@link #apply} 的另一半负责）。
     *
     * <p>{@code yaw} / {@code pitch} 固定填 0：这两个是原版用来让星空跟着玩家视线转的，
     * 我们用不到（刀光本身已经在转了），留着是为了不改着色器接口。</p>
     *
     * <p>{@code palette} 为 null 时只刷时间参数（次元斩的球、深蓝斩击那两份特例用）。</p>
     */
    private static void apply(ShaderInstance shader, float time, float opacity, float scale,
                              StarRender palette, float[] lane) {
        if (shader == null) {
            return;
        }
        set(shader, "time", time);
        set(shader, "yaw", 0.0F);
        set(shader, "pitch", 0.0F);
        set(shader, "externalScale", scale);
        set(shader, "opacity", opacity);
        setViewToWorld(shader);
    }

    /**
     * 刀光用的「屏幕空间」参数：视口像素尺寸 + 真实视线角度（弧度）。
     *
     * <p>彩虹史莱姆那颗球是在屏幕空间里 raymarch 出来的：<code>uv = (gl_FragCoord - 0.5*size) / size.y</code>，
     * 再用 yaw / pitch 把射线整体旋一下，于是你转头时球是"钉在世界上"的，而不是贴在屏幕中央。
     * 视口尺寸必须每帧真填，否则 1920×1080 的默认值会让球的大小和位置全错。</p>
     */
    private static void applyScreenSpace(ShaderInstance shader) {
        var size = shader.safeGetUniform("screenSize");
        if (size != null) {
            var window = Minecraft.getInstance().getWindow();
            size.set((float) window.getWidth(), (float) window.getHeight());
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        set(shader, "yaw", camera.getYRot() * ((float) Math.PI / 180.0F));
        set(shader, "pitch", camera.getXRot() * ((float) Math.PI / 180.0F));
    }

    /**
     * 刀刃用的「相机 → 世界」旋转：让刀刃上的星空按世界方向采样。
     *
     * <p>手里的刀相对相机是固定的，用视空间采样时星星会像焊在刀面上；
     * 拧到世界系之后，转头 = 星空从刀身上滑过去，和天上的光幕同一个观感。</p>
     *
     * <p>只取旋转、不带平移：星空球以相机为球心，采样方向与相机位置无关。</p>
     */
    private static void setViewToWorld(ShaderInstance shader) {
        var uniform = shader.safeGetUniform("viewToWorld");
        if (uniform == null) {
            return;
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        float yaw = camera.getYRot() * ((float) Math.PI / 180.0F);
        float pitch = camera.getXRot() * ((float) Math.PI / 180.0F);
        float cy = (float) Math.cos(yaw);
        float sy = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch);
        float sp = (float) Math.sin(pitch);
        // 世界 → 相机（相机看 -Z），转置一次就是相机 → 世界
        Matrix4f worldToView = new Matrix4f();
        worldToView.setRow(0, new Vector4f(-cy, 0.0F, -sy, 0.0F));
        worldToView.setRow(1, new Vector4f(-sy * sp, cp, cy * sp, 0.0F));
        worldToView.setRow(2, new Vector4f(sy * cp, sp, -cy * cp, 0.0F));
        worldToView.setRow(3, new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
        uniform.set(worldToView.transpose());
    }

    /** 把一整套星空颜色参数写进某份程序（底色三条曲线 + 星点颜色）。 */
    /**
     * 把秘法涡流那套「屏幕空间相机参数」写进程序：视口尺寸 + 相机两个角度。
     *
     * <p>数值口径逐字照抄 {@code FantasyBlockEntityRender#render}：yaw 传 {@code -2 × getYRot()}、
     * pitch 传 {@code 2 × getXRot()}，单位是「度直接当弧度用」——他的着色器就是按这个吃的。
     * 别自作主张换成弧度，否则整片云会跟着转头乱转（算过一遍就懂了：度×2 对 2π 取模后
     * 每转 180° 重复一次，正好和方块上看到的一致）。</p>
     *
     * <p>视口尺寸必须每帧真填，否则 json 里 1920×1080 的默认值会让云的尺度不对。</p>
     */
    private static void applyChaosCamera(ShaderInstance shader) {
        if (shader == null) {
            return;
        }
        var size = shader.safeGetUniform("screenSize");
        if (size != null) {
            var window = Minecraft.getInstance().getWindow();
            size.set((float) window.getWidth(), (float) window.getHeight());
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        set(shader, "yaw", -2.0F * camera.getYRot());
        set(shader, "pitch", 2.0F * camera.getXRot());
    }

    private static void applyColours(ShaderInstance shader, StarRender palette) {
        if (shader == null || palette == null) {
            return;
        }
        set(shader, "bgBase", palette.bgBase());
        set(shader, "bgAmp", palette.bgAmp());
        set(shader, "bgPhase", palette.bgPhase());
        set(shader, "starBase", palette.starBase());
        set(shader, "starJitter", palette.starJitter());
    }

    /**
     * 给某一份着色器设一个 uniform。
     *
     * <p>各份程序声明的 uniform 不完全一样（{@code cosmic} 那份没有 {@code yaw} / {@code pitch}），
     * 所以要先问一句有没有，没有就跳过——{@code safeGetUniform} 找不到时返回 null。</p>
     */
    private static void set(ShaderInstance shader, String name, float value) {
        if (shader == null) {
            return;
        }
        var uniform = shader.safeGetUniform(name);
        if (uniform != null) {
            uniform.set(value);
        }
    }

    /** 一次性设三个分量（比如 {@code tint} 这种 vec3）。 */
    private static void set(ShaderInstance shader, String name, float x, float y, float z) {
        if (shader == null) {
            return;
        }
        var uniform = shader.safeGetUniform(name);
        if (uniform != null) {
            uniform.set(x, y, z);
        }
    }

    /** 一次性设一个 vec3（数组形式）。 */
    private static void set(ShaderInstance shader, String name, float[] values) {
        set(shader, name, values[0], values[1], values[2]);
    }

    /** 游戏启动时由 Forge 调：先按槽位登记全套程序，再补上两份特例。 */
    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        for (StarSlot slot : StarSlot.values()) {
            register(event, idOf(slot));
        }
        register(event, ID_DIM);
        register(event, ID_ARC_BLUE);
        register(event, ID_ARM_FANTASY);
        register(event, ID_ARC_FANTASY_BLADE);
        registerSolid(event);
        registerEdge(event);
        registerArcContent(event);
    }

    /** 把刀光内容表里除槽位自带那份以外的程序都注册进来。 */
    private static void registerArcContent(RegisterShadersEvent event) {
        for (int i = 1; i < ARC_CONTENT.length; i++) {
            register(event, ARC_CONTENT[i]);
        }
    }

    /** 描边那份：位置 + 颜色 + UV0（不采光照、不算法线）。 */
    private static void registerEdge(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), ID_EDGE,
                            DefaultVertexFormat.POSITION_COLOR_TEX),
                    shader -> PROGRAMS.put(ID_EDGE, shader)
            );
        } catch (IOException e) {
            throw new RuntimeException("Failed to load shader " + ID_EDGE, e);
        }
    }

    /**
     * 纯色那份程序的顶点格式不一样（只有位置和颜色），不能走 {@link #register}，
     * 否则按 BLOCK 解析会读越界。
     */
    private static void registerSolid(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), ID_SOLID,
                            DefaultVertexFormat.POSITION_COLOR),
                    shader -> PROGRAMS.put(ID_SOLID, shader)
            );
        } catch (IOException e) {
            throw new RuntimeException("Failed to load shader " + ID_SOLID, e);
        }
    }

    private static ResourceLocation idOf(StarSlot slot) {
        return new ResourceLocation(Silverstar.MODID, slot.program());
    }

    private static void register(RegisterShadersEvent event, ResourceLocation id) {
        try {
            // 顶点格式跟原版刀光一致：BLOCK（位置 + 颜色 + UV + 光照 + 法线），
            // 这样我们的 RenderType 能直接吃原版模型吐出来的顶点。
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.BLOCK),
                    shader -> PROGRAMS.put(id, shader)
            );
        } catch (IOException e) {
            throw new RuntimeException("Failed to load shader " + id, e);
        }
    }
}
