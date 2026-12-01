package com.goldenstar.silverstar.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.goldenstar.silverstar.art.Ember;
import com.goldenstar.silverstar.config.SSConfig;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 把纯银星放出的刀光、幻影剑、次元斩换成星空材质画。
 *
 * <p>做法是替换而非叠加：早期版本在原版渲染后再补画一层星空，要重算整套位移/旋转/缩放，
 * 永远差一点，看起来就是两层刀光错位。现在只换最后的 {@link RenderType}，
 * 模型、位置、朝向、组名全沿用原版算好的，星空层天然同尺寸同方向。</p>
 *
 * <p>本类不注入，是三个 mixin 的后勤：{@code begin*} 记当前实体，绘制处问该不该换，{@code end} 收尾。</p>
 */
public final class StarOverlay {

    /**
     * 判定“是不是纯银星”用语言键，不用物品 id。
     *
     * <p>各种来源的刀物品都是 {@code slashblade:slashblade}，区分靠刀上记着的名字，
     * 经 {@code getTranslationKey()} 转出来就是这个键。</p>
     */
    public static final String BLADE_TRANSLATION_KEY = "item.silverstar.silver_star";

    /** 「金色星」的语言键，判定方式同纯银星。 */
    public static final String GOLDEN_TRANSLATION_KEY = "item.silverstar.golden_star";

    /**
     * 「阿努比斯「星辰幻想」」——第三把主刀，左臂与刀身走它自己的深蓝调色板。
     *
     * <p>枯石系模型（dios.obj）刃和鞘共用像素，json 里写 {@code blade_mode: group}：
     * 不切图，blade 组整组上星空，鞘照常原版。</p>
     */
    public static final String ANUBIS_TRANSLATION_KEY = "item.silverstar.anubis_starfantasy";

    /**
     * 测试刀的键。换模型试验期间当"我们的刀"处理，只让刀刃是星空，
     * 遮罩贴图换成按它自己 UV 切的那两张。
     */
    private static final String TEST_BLADE_KEY = "item.silverstar.test_annihilation";

    /**
     * 特效“属不属于纯银星”只在第一次被画时算一次，结论存起来。
     *
     * <p>不能每帧问“放招的人手上拿的是什么”：刀光比挥砍活得久，挥完立刻切刀，
     * 已放出的刀光会被重判一遍，颜色当场变掉。</p>
     */
    private static final String BELONGS_TAG = "silverstar_starry";

    /** 当前渲染调用里这团特效是否属于纯银星。 */
    private static final ThreadLocal<Boolean> STARRY = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 当前这一层的不透明度，淡入淡出用。 */
    private static final ThreadLocal<Float> FADE = ThreadLocal.withInitial(() -> 1.0F);

    private static boolean shaderPackActive;
    private static long nextPackProbe;
    private static Object irisApi;
    private static java.lang.reflect.Method isPackInUse;
    private static java.lang.reflect.Method isShadowPass;

    private StarOverlay() {
    }

    /**
     * 是否在画光影的阴影贴图。
     *
     * <p>阴影那一趟相机换成正交的光照矩阵，记下的位姿重放会跑到屏幕外，记录前要排除。</p>
     */
    public static boolean shadowPass() {
        if (!shaderPackActive()) {
            return false;
        }
        try {
            if (isShadowPass == null) {
                isShadowPass = Class.forName("net.irisshaders.iris.api.v0.IrisApi")
                        .getMethod("isRenderingShadowPass");
            }
            return Boolean.TRUE.equals(isShadowPass.invoke(irisApi));
        } catch (Throwable ignored) {
            isShadowPass = null;
            return false;
        }
    }

    /**
     * 当前是否开着光影。
     *
     * <p>每 500 毫秒最多探一次，只在真要画我们自己的层时探，避免每帧碰反射。</p>
     */
    public static boolean shaderPackActive() {
        long now = System.currentTimeMillis();
        if (now >= nextPackProbe) {
            nextPackProbe = now + 500L;
            shaderPackActive = probeShaderPack();
        }
        return shaderPackActive;
    }

    /**
     * 用反射问 Iris 有没有在跑光影。
     *
     * <p>反射是为了不把 Iris 变成硬依赖：没装时抛异常就当没开光影，模组照常启动；
     * 类和 Method 缓存起来，避免每次重查。</p>
     *
     * <p>只决定要不要画星空层：Iris 接管核心着色器后我们画不出来，硬画只有一块黑，
     * 有光影时整层交回原版，颜色仍按原版。</p>
     */
    private static boolean probeShaderPack() {
        try {
            if (isPackInUse == null) {
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = apiClass.getMethod("getInstance").invoke(null);
                isPackInUse = apiClass.getMethod("isShaderPackInUse");
            }
            return Boolean.TRUE.equals(isPackInUse.invoke(irisApi));
        } catch (Throwable ignored) {
            isPackInUse = null;
            irisApi = null;
            return false;
        }
    }

    /** 刀光渲染器开头调用：判定这次要画的是不是我们的刀光。 */
    public static void begin(Entity entity, float partialTicks) {
        // 开光影时照常判定：星空层记下来等合成后重放（见 StarDeferred）。
        ARC_DRAWN.set(Boolean.FALSE);
        if (!isSilverStarSlash(entity)) {
            STARRY.set(Boolean.FALSE);
            FADE.set(1.0F);
            BLUE_SLASH.set(Boolean.FALSE);
            PALETTE.set(StarRender.FALLBACK_SILVER);
            // 余烬刀光：原版那几层偏白，光靠实体颜色出不来刀色，得把刀色乘上去（不是给我们的刀上色）。
            SLASH_COLOR.set(bladeColour(entity));
            return;
        }
        SLASH_COLOR.set(-1);
        STARRY.set(Boolean.TRUE);
        FADE.set(fade(entity, partialTicks));
        // 完美次元斩额外斩出的那几刀由 SlashMarker 打了标记，这里跟着切换配色。
        BLUE_SLASH.set(entity.getPersistentData().getBoolean(BLUE_SLASH_TAG));
        // 「银色星 / 金色星」的刀光各用自己的调色板，颜色全来自刀自己的 json。
        PALETTE.set(paletteOf(entity));
    }

    /**
     * 特效“是谁放的、用哪把刀”的结论，只在第一次被画时算一次。
     *
     * <p>以前每帧问“放招的人<b>现在</b>拿的是什么”：举着彩虹刀挥出去、刀光淡出时切到水纹刀，
     * 还在飞的刀光会立刻变样（连着色器程序都换）。特效属于它<b>出生时</b>那把刀。</p>
     *
     * <p>{@link WeakHashMap} 让它自己收尾：实体被删后没人引用，条目被 GC 顺手清掉，不用维护寿命。</p>
     */
    private static final Map<Entity, Identity> IDENTITY =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** 一团特效出生时的那把刀。{@code palette} 不会是 {@code null}。 */
    private record Identity(boolean starry, boolean gold, StarRender palette) {
    }

    /** 问这团特效属于哪把刀；第一次问的时候定下来，之后一直用那份。 */
    private static Identity identityOf(Entity entity) {
        Identity known = IDENTITY.get(entity);
        if (known != null) {
            return known;
        }
        Entity shooter = shooterOf(entity);
        // 以前 gold/starry 两个判断写死，加第三把主刀（family = fantasy）时 starry 为 false，
        // 刀光/幻影剑/斩击波/风纹全退回原版发光，只有锁环走数据驱动；现统一问 OurBlade。
        OurBlade kind = OurBlade.of(shooter);
        boolean gold = kind.gold();
        boolean starry = kind.starry();
        StarRender palette = starry ? kind.palette() : null;
        if (palette == null) {
            palette = starry && gold ? StarRender.FALLBACK_GOLD : markerPalette(entity);
        }
        Identity identity = new Identity(starry, gold, palette);
        IDENTITY.put(entity, identity);
        return identity;
    }

    /** 这团特效该用的星空调色板（出生时那份，不随手上换刀变）。 */
    private static StarRender paletteOf(Entity entity) {
        return identityOf(entity).palette();
    }

    /** 只按实体上的标记兜底（幻影剑、斩击波没有可靠的主手可查时用）。 */
    private static StarRender markerPalette(Entity entity) {
        return entity.getPersistentData().getBoolean(GOLD_TAG)
                ? StarRender.FALLBACK_GOLD : StarRender.FALLBACK_SILVER;
    }

    /**
     * 非星空刀光该乘的颜色（-1 = 不处理）。
     *
     * <p>只认余烬生成的刀光：颜色高 8 位是标记位，低 24 位是刀色。颜色是同步字段、客户端读得到；
     * {@code getPersistentData()} 只在服务端有内容，用不了（踩过一次）。</p>
     */
    private static int bladeColour(Entity entity) {
        if (!(entity instanceof EntitySlashEffect slash)) {
            return -1;
        }
        int raw = slash.getColor();
        if ((raw & 0xFF000000) != Ember.MARK) {
            return -1;
        }
        // 原版那几层本来就亮，刀色乘上去后偏暗一档；余烬提亮 1/4 找回“火”的亮度。
        int rgb = raw & 0xFFFFFF;
        int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * 1.25F));
        int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * 1.25F));
        int b = Math.min(255, (int) ((rgb & 0xFF) * 1.25F));
        return (r << 16) | (g << 8) | b;
    }

    /** 渲染器问：这道非星空刀光该乘什么颜色（-1 = 不处理）。 */
    public static int slashTint() {
        return SLASH_COLOR.get();
    }

    /** 金色星写进刀里的效果色（新旧两版都认，老刀里还留着旧值）。 */
    private static final int GOLD_EFFECT = 0xE0BC65;
    private static final int GOLD_EFFECT_LEGACY = 0xE8C46A;
    /** 斩击波压到原亮度的几成。 */
    private static final float GOLD_DRIVE = 0.55F;

    /**
     * 金色星的斩击波在原版那一路用「效果色 + 加法混合 + 满亮度」画，金色比原版的蓝亮好几倍，
     * 碰到光影包的 bloom 会烧成一片白，所以交给原版时压亮度（走星空着色器用不上）。
     */
    public static int dimDrive(int argb) {
        int rgb = argb & 0xFFFFFF;
        if (rgb != GOLD_EFFECT && rgb != GOLD_EFFECT_LEGACY) {
            return argb;
        }
        int r = (int) (((rgb >> 16) & 0xFF) * GOLD_DRIVE);
        int g = (int) (((rgb >> 8) & 0xFF) * GOLD_DRIVE);
        int b = (int) ((rgb & 0xFF) * GOLD_DRIVE);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** 渲染器结束时调用，把状态清掉，免得影响下一个实体。 */
    public static void end() {
        STARRY.set(Boolean.FALSE);
        SLASH_COLOR.set(-1);
        ARC_DRAWN.set(Boolean.FALSE);
    }

    public static boolean active() {
        return STARRY.get();
    }

    /**
     * 刀光淡出：前半段满亮度，最后 45% 的寿命平滑降到 0。
     *
     * <p>原版到点直接消失，像“啪”一下。用 smoothstep（{@code t * t * (3 - 2t)}），两头慢中间快；
     * {@code partialTicks} 让淡出与帧率无关。</p>
     */
    private static float fade(Entity entity, float partialTicks) {
        if (!(entity instanceof EntitySlashEffect slash)) {
            return 1.0F;
        }
        float lifetime = Math.max(1.0F, slash.getLifetime());
        float progress = Math.min(lifetime, slash.tickCount + partialTicks) / lifetime;
        // 0.65 不能再小：实体在 tickCount 到 lifetime 时被删，最后一帧通常只到 progress ≈ 0.9，
        // 窗口太窄那一刻还剩十几的透明度，删掉时就是“啪”一下。
        float remain = 1.0F - progress;
        float t = Math.min(1.0F, remain / 0.65F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static boolean isSilverStarSlash(Entity entity) {
        if (!(entity instanceof EntitySlashEffect)) {
            return false;
        }
        return isStarry(entity);
    }

    /**
     * 这团特效是否属于纯银星，只在第一次被画时判定一次。
     *
     * <p>结论存 {@link #IDENTITY} 而不写实体持久化数据：{@code getPersistentData()} 只在服务端有内容，
     * 客户端每帧拿到空表（以前“半途换刀、刀光跟着变色”的根源）。</p>
     */
    private static boolean isStarry(Entity entity) {
        return identityOf(entity).starry();
    }

    /** 这团特效是不是「金色星」放的（决定用金色那份程序），同样看出生时结论。 */
    private static boolean isGolden(Entity entity) {
        return entity instanceof EntitySlashEffect && identityOf(entity).gold();
    }

    /** 三种特效各自的“是谁放的”取法不一样，这里统一一下。 */
    private static Entity shooterOf(Entity entity) {
        if (entity instanceof EntitySlashEffect slash) {
            return slash.getShooter();
        }
        if (entity instanceof EntityAbstractSummonedSword sword) {
            return sword.getShooter();
        }
        if (entity instanceof EntityJudgementCut dim) {
            return dim.getShooter();
        }
        if (entity instanceof EntityDrive drive) {
            return drive.getShooter();
        }
        return null;
    }

    /** 幻影剑渲染器开头调用：幻影剑是“凭空出现”的，所以前 6 tick 做个淡入。 */
    public static void beginSword(Entity entity, float partialTicks) {
        if (!(entity instanceof EntityAbstractSummonedSword sword) || !isStarry(sword)) {
            STARRY.set(Boolean.FALSE);
            FADE.set(1.0F);
            PALETTE.set(StarRender.FALLBACK_SILVER);
            return;
        }
        STARRY.set(Boolean.TRUE);
        // 金色星放的幻影剑用金色调色板。
        PALETTE.set(paletteOf(sword));
        // 不透明度恒为 1：uniform 是程序级状态、顶点攒批提交，新剑从 0 淡入会把同批
        // 还活着的剑一起压暗，看着就是"一起闪一下"。
        FADE.set(1.0F);
    }

    /** 次元斩渲染器开头调用：次元斩前 25% 的寿命做淡入，让它像“张开”而不是“闪一下”。 */
    public static void beginDim(Entity entity, float partialTicks) {
        if (!(entity instanceof EntityJudgementCut dim) || !isStarry(dim)) {
            STARRY.set(Boolean.FALSE);
            FADE.set(1.0F);
            PALETTE.set(StarRender.FALLBACK_SILVER);
            return;
        }
        STARRY.set(Boolean.TRUE);
        PALETTE.set(paletteOf(dim));
        float lifetime = Math.max(1.0F, dim.getLifetime());
        float progress = Math.min(lifetime, dim.tickCount + partialTicks) / lifetime;
        float t = Math.min(1.0F, progress / 0.25F);
        FADE.set(t * t * (3.0F - 2.0F * t));
    }

    /**
     * 斩击波渲染器开头调用。
     *
     * <p>{@code EntityDrive} 是波刀龙胆、纵斩/横斩波共用的实体，原版一次只画一层，
     * 只判一次归属、算一次浓淡；末尾淡出理由同刀光。</p>
     */
    public static void beginWave(Entity entity, float partialTicks) {
        if (!(entity instanceof EntityDrive drive) || !isStarry(drive)) {
            STARRY.set(Boolean.FALSE);
            FADE.set(1.0F);
            PALETTE.set(StarRender.FALLBACK_SILVER);
            return;
        }
        STARRY.set(Boolean.TRUE);
        // 金色星放的斩击波用金色调色板。
        PALETTE.set(paletteOf(drive));
        float lifetime = Math.max(1.0F, drive.getLifetime());
        float progress = Math.min(lifetime, drive.tickCount + partialTicks) / lifetime;
        float t = Math.min(1.0F, (1.0F - progress) / 0.5F);
        FADE.set(t * t * (3.0F - 2.0F * t));
    }


    /** 用星空着色器画一层原版刀光。由 mixin 的 Redirect 调用，进来时位姿与面部状态都是原版算好的，不要重算。 */
    public static void draw(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                            PoseStack pose, MultiBufferSource buffers, int light) {
        // 一道刀光只画一遍：原版那四层是给硬边贴图补柔边用的，我们的程序自带层次。
        if (ARC_DRAWN.get()) {
            return;
        }
        ARC_DRAWN.set(Boolean.TRUE);
        // 用原版刀光的贴图当 Sampler0：alpha 就是弧的形状，星点由 cosmic 按空间方向算，
        // 于是 UV 偏移时看到的仍是同一片星空。
        boolean blue = BLUE_SLASH.get();
        StarRender palette = PALETTE.get();
        // 刀光内容按刀走：json 的 star_render.arc 写哪份用哪份，不写就是默认（彩虹史莱姆）。
        RenderType type = blue
                ? StarRenderTypes.arcBlue(texture)
                : StarRenderTypes.arc(texture, palette == null ? null : palette.arc());
        if (shaderPackActive()) {
            if (shadowPass()) {
                // 阴影那一趟用的是光照正交矩阵，记录下来的位姿重放会飞出屏幕，直接跳过。
                return;
            }
        }
        // 一律记账、等 AFTER_LEVEL 重放（见 StarDeferred）：光幕也在那时画、且比我们早（HIGH），
        // 就地画会被它压掉一截；光影期间颜色写入被 Iris 关掉，这里更画不进去。
        defer(stack, model, group, texture, light, pose, palette, FADE.get(), type, StarSlot.ARC);
    }

    /** 这个槽位用哪份片元程序（json 的 {@code star_render.slots.<槽位>.content}）；拿不到调色板返回 null。 */
    private static String contentOf(StarSlot slot) {
        StarRender palette = PALETTE.get();
        return palette == null ? null : palette.content(slot);
    }
    /** 幻影剑：整把剑都在发光，星点稀疏一些；纯银星是深紫，金色星是金色。 */
    public static void drawSword(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                 PoseStack pose, MultiBufferSource buffers, int light) {
        defer(stack, model, group, texture, light, pose, PALETTE.get(), FADE.get(),
                StarRenderTypes.type(StarSlot.PHANTOM, texture, contentOf(StarSlot.PHANTOM)), StarSlot.PHANTOM);
    }

    /**
     * 斩击波（波刀龙胆这类 drive 招式）：整片换成星空。
     *
     * <p>同刀光：原版贴图当 Sampler0、alpha 当形状，星点由 cosmic 按空间方向算，
     * 所以星星“印在同一片天上”，不跟着片走。</p>
     */
    public static void drawWave(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                PoseStack pose, MultiBufferSource buffers, int light) {
        defer(stack, model, group, texture, light, pose, PALETTE.get(), FADE.get(),
                StarRenderTypes.type(StarSlot.WAVE, texture, contentOf(StarSlot.WAVE)), StarSlot.WAVE);
    }

    /** 次元斩的球：原版贴图是纯白，形状完全靠模型几何——这颗球已经退回原版，这里保留给以后备用。 */
    public static void drawDim(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                               PoseStack pose, MultiBufferSource buffers, int light) {
        defer(stack, model, group, texture, light, pose, PALETTE.get(), FADE.get(),
                StarRenderTypes.dim(StarRenderTypes.STARS_PLAIN), null);
    }

    /**
     * 锁定圆环：手上捏着纯银星时整圈换成星空。
     *
     * <p>它不是实体，是 {@code RenderLivingEvent} 里现画的三个组（底座、血条遮罩、血条），
     * 没有“属于谁”可查，只能看本地玩家手上的刀。</p>
     */
    public static boolean lockonStarry() {
        // 装光影时也照常判定：drawLockon 会把它记进 StarDeferred，等合成之后重放。
        return OurBlade.of(Minecraft.getInstance().player).starry();
    }

    /** 圆环的三个组都用同一套星空画，形状仍由原版贴图的 alpha 决定。 */
    public static void drawLockon(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                  PoseStack pose, MultiBufferSource buffers, int light) {
        // 用单独一份着色器程序（cosmic_lockon）+ 固定 1.0 的不透明度。
        // 混用 cosmic_arc 的话，刀光淡出到 0 的那一帧圆环会跟着熄一下（uniform 是程序级状态）。
        Minecraft minecraft = Minecraft.getInstance();
        float time = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;
        // 圆环没有“属于谁”可查，只能看本地玩家手上拿的是哪把刀。
        StarRender palette = StarRender.of(Minecraft.getInstance().player);
        if (palette == null) {
            palette = StarRender.FALLBACK_SILVER;
        }
        RenderType renderType = StarRenderTypes.type(StarSlot.LOCKON, texture, palette.content(StarSlot.LOCKON));

        defer(stack, model, group, texture, light, pose, palette, 1.0F, renderType, StarSlot.LOCKON);
    }

    /**
     * 绕着次元斩球转的五道风纹。
     *
     * <p>原版循环画五道，颜色和透明度各不相同，靠画前设的颜色值区分。我们在拦下“设颜色”时
     * 存下来，再当 tint 塞进 cosmic：与刀光同一套算法、同一色调，每道的浓淡保留。</p>
     */
    public static void drawWind(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        float time = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;

        float alpha = WIND_ALPHA.get();
        RenderType renderType = StarRenderTypes.type(StarSlot.WIND, texture, contentOf(StarSlot.WIND));

        // 调色板决定这一片星域是什么颜色；每道自身的浓淡靠不透明度带过去。
        defer(stack, model, group, texture, light, pose, PALETTE.get(), FADE.get() * alpha,
                renderType, StarSlot.WIND);
    }

    /** 当前这一道风纹自身的不透明度（0~1，来自原版设置的颜色值里的 alpha）。 */
    private static final ThreadLocal<Float> WIND_ALPHA = ThreadLocal.withInitial(() -> 1.0F);

    /** 由 mixin 在拦下原版“给风纹设颜色”时调用，把这一道的浓淡记下来。 */
    public static void setWindTint(java.awt.Color colour) {
        WIND_ALPHA.set(colour.getAlpha() / 255.0F);
    }

    /** 正在用星空画刀身本体，用来防止我们的重画又绕回同一个拦截点（无限递归）。 */
    private static final ThreadLocal<Boolean> BLADE_BUSY = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * 这一趟是否在画「待命刀」（挂在腰后那把）。
     *
     * <p>由 {@code LayerMainBladeMixin} 在 {@code renderStandbyBlade} 前后置位/清除。只给测试刀用：
     * 它们要看模型、贴图、收刀姿态，被星空整层替换就白搭，所以这趟交回原版材质。</p>
     */
    public static final ThreadLocal<Boolean> STANDBY = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 这一刀是不是完美次元斩额外斩出来的（由 {@code SlashMarker} 打标记）。 */
    public static final String BLUE_SLASH_TAG = "silverstar_blue_slash";

    /** 当前这一刀要不要用深蓝配色，跟风纹统一。 */
    private static final ThreadLocal<Boolean> BLUE_SLASH = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** 这团特效是不是「金色星」放的（决定刀光用金色那一份着色器）。同一个实体只判定一次。 */
    private static final String GOLD_TAG = "silverstar_gold_starry";

    /** 当前这一团特效用哪套调色板（决定这一片星空染成什么色）。每种实体的 {@code begin*} 各置一次。 */
    private static final ThreadLocal<StarRender> PALETTE =
            ThreadLocal.withInitial(() -> StarRender.FALLBACK_SILVER);

    /** 非星空刀光要乘上去的刀色（-1 = 不处理）。只有写着标记位的余烬刀光会被乘。 */
    private static final ThreadLocal<Integer> SLASH_COLOR = ThreadLocal.withInitial(() -> -1);

    /**
     * 这道刀光这一帧是否已用我们的程序画过。
     *
     * <p>原版一道刀光调四次绘制（同一模型、同一组、共面，靠亮度/颜色/UV 偏移堆层次），
     * 是替硬边贴图补柔边；我们的片元自带层次与软边，叠四遍只会把曝光再乘一遍。首次命中就画，其余吞掉。</p>
     */
    private static final ThreadLocal<Boolean> ARC_DRAWN = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 这几个组会被拦下来重画：刀身、破损刀身、刀鞘。图标和附魔光保持原样。 */
    private static boolean isBladeGroup(String target) {
        return "blade".equalsIgnoreCase(target)
                || "blade_damaged".equalsIgnoreCase(target)
                || "sheath".equalsIgnoreCase(target);
    }

    /** 刀身类（含刀柄，柄就在 blade 组里）。只有这两个组会按 UV 切成"身体 + 刀刃"两半。 */
    private static boolean isBodyGroup(String target) {
        return "blade".equalsIgnoreCase(target)
                || "blade_damaged".equalsIgnoreCase(target);
    }

    /**
     * 模型自带的额外发光层（组名带 luminous），不含物品图标那几组。
     * 只在测试刀上掐掉，用来确认"双影"是不是它造成的。
     */
    private static boolean isLuminousExtra(String target) {
        if (target == null) {
            return false;
        }
        String t = target.toLowerCase(java.util.Locale.ROOT);
        return t.contains("luminous") && !t.startsWith("item");
    }

    /** 刀贴图挖掉刀刃那条之后的版本：刀柄、护手这些从这张出，走原版混合。 */
    private static final ResourceLocation BLADE_BODY_TEXTURE =
            new ResourceLocation("silverstar", "model/silver_star_body.png");

    /** 只有刀刃那条有像素的版本：它的 alpha 就是星空的形状遮罩。 */
    private static final ResourceLocation BLADE_MASK_TEXTURE =
            new ResourceLocation("silverstar", "model/silver_star_blade.png");

    /** 换模型试验刀的两张：按湮灭之刃自己的 UV 位置切的，只在测试刀上用。 */
    private static final ResourceLocation TEST_BODY_TEXTURE =
            new ResourceLocation("silverstar", "model/test_annihilation_body.png");
    private static final ResourceLocation TEST_MASK_TEXTURE =
            new ResourceLocation("silverstar", "model/test_annihilation_mask.png");

    /**
     * 刀光框架自带模型（无铭的 {@code slashblade:model/blade.obj}）的一对切图：
     * body 挖掉金属刃、只剩刀柄/护手/刀背，mask 只有金属刃。
     *
     * <p>切法见 {@code tools/make_arc_blade_mask.py}：贴图 64×128，金属刃落在第 58~105 行，
     * 橙色缠绳、护手、灰蓝色纹条都算“非刃”，留在 body。</p>
     */
    private static final ResourceLocation ARC_BLADE_BODY_TEXTURE =
            new ResourceLocation("silverstar", "model/arc_blade_body.png");
    private static final ResourceLocation ARC_BLADE_MASK_TEXTURE =
            new ResourceLocation("silverstar", "model/arc_blade_mask.png");

    /**
     * 「整组上星空」用的遮罩：16×16 全白，等于这一组每个像素都要星空。
     *
     * <p>枯石系（dios.obj）刃和鞘共用像素，按 UV 切会连鞘一起挖空，所以这类刀写
     * {@code blade_mode: group}，不切图、{@code blade} 组整组上星空；鞘是独立组，照常原版。</p>
     */
    private static final ResourceLocation SOLID_MASK_TEXTURE =
            new ResourceLocation("silverstar", "model/solid.png");

    /** 「金色星」的刀身贴图：散华模型换成暗金，刀刃那条同样挖空，由金色调程序补星空。 */
    private static final ResourceLocation GOLDEN_BODY_TEXTURE =
            new ResourceLocation("silverstar", "model/golden_star_body.png");

    /**
     * 这个物品栈是不是我们的星空刀。
     *
     * <p>判定标准是刀 json 里有 {@code star_render} 段——{@link StarRender#of(ItemStack)} 只在这种情况下
     * 给得出调色板。以前写死三个语言键（银、金、湮灭试验刀），后加的七把测试刀刀光对、刀刃却退回原版。</p>
     */
    public static boolean isOurBlade(ItemStack stack) {
        return StarRender.of(stack) != null;
    }

    /** 刀上记着的语言键；不是拔刀剑或读不到时返回空串。 */
    private static String bladeKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return stack.getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getTranslationKey())
                .orElse("");
    }

    /**
     * 把“正在画纯银星刀身”这一层换成星空，返回 true 表示已画完、调用方应取消原调用。
     *
     * <p>由 {@code BladeRenderStateMixin} 在 {@code renderOverrided} 开头调用。门槛：只接刀身和刀鞘，
     * 图标（item_blade）与附魔光保持原样；{@link #BLADE_BUSY} 防止自己的 {@code renderOverrided} 又被拦一次。
     * 光影下不就地画，改记下来等 Iris 合成后重放。</p>
     */
    public static boolean tryBladeStar(ItemStack stack, WavefrontObject model, String target,
                                       ResourceLocation texture, PoseStack pose,
                                       MultiBufferSource buffers, int light) {
        if (BLADE_BUSY.get()) {
            return false;
        }
        // 待命刀（挂在腰后）：mask 系保持原版材质，不然测试刀连贴图和模型都看不清；
        // group 系的刀不在这个标记里（见 LayerMainBladeMixin），背在背后照样上星空。
        if (STANDBY.get()) {
            return false;
        }
        String key = bladeKey(stack);
        // 有些模型自带"发光描边"（组名带 luminous），叠在星空上会糊成双影。
        // 测试刀整组掐掉，返回 true 表示"这层我处理了"（什么都不画）。
        if (TEST_BLADE_KEY.equals(key) && isLuminousExtra(target)) {
            return true;
        }
        if (!isOurBlade(stack) || !isBladeGroup(target)) {
            return false;
        }
        // 开关只管"整把刀"，刀刃永远走下面两遍绘制，所以任何状态都能看到星空刃。
        // 测试刀用自己那两张按湮灭之刃 UV 切的贴图，但同样只让刀刃是星空。
        boolean testBlade = TEST_BLADE_KEY.equals(key);
        // 刀身用哪套调色板：刀自己的 json 说了算（测试刀不在表里，按银的那套画）。
        StarRender palette = StarRender.of(stack);
        if (palette == null) {
            palette = StarRender.FALLBACK_SILVER;
        }
        boolean goldBlade = OurBlade.of(stack).gold();
        boolean whole = SSConfig.bladeStarRender() && !testBlade;
        // 这把刀有没有写自己的刀刃内容（json 的 slots.blade.content）。
        // 有的话只让刀刃那条用这份内容，刀柄、护手、刀背仍用原版贴图。
        String bladeContent = palette.content(StarSlot.BLADE);
        boolean contentBlade = bladeContent != null && !bladeContent.isEmpty();
        // 光影下 Iris 接管管线：世界渲染期间颜色写入是关的，等它合成完（AFTER_LEVEL）才放开，
        // 就地画的每一笔都会被盖掉。刀光早就在走"记账、等 AFTER_LEVEL 再画"并且光影下正常，
        // 说明我们的程序在合成之后能跑、那时深度也够用。刀身同一套办法：这一帧每一笔都只记不画。
        boolean deferred = shaderPackActive();
        // 枯石系模型（刃和鞘共用像素，没法切图）：按模型作者切好的两组分开画——
        // blade_damaged 是靠手那半（刀柄），blade_fragment 是靠尖那半（刀刃）。
        // 鞘、破损刃、残片、图标、附魔光一律交回原版——断刀保持原样，代表「刀失去力量」。
        // 这里不看 bladeStarRender：那开关只决定整把刀是否全星空，刃是否上着色器是另一回事。
        boolean groupBlade = palette.bladeGroupMode();
        if (groupBlade && !"blade".equalsIgnoreCase(target)) {
            return false;
        }
        if (!whole && !isBodyGroup(target)) {
            // 关着开关时刀鞘保持原版：不拦，交给原渲染。
            return false;
        }
        BLADE_BUSY.set(Boolean.TRUE);
        // 刀身有自己的不透明度，不跟刀光那条淡出曲线走。
        // FADE 是 ThreadLocal，刀光算完留下的是寿命末尾的 0，直接用会等到下一次刀光才看得见——
        // 这就是"刀光消失、刀上的星空也一起没了"。
        float previousFade = FADE.get();
        FADE.set(1.0F);
        try {
            // 刀身程序不透明度恒为 1，这里只刷动画相位；不能走 StarShaders.update()，
            // 否则刀光淡到 0 时会把刀身一起写暗。
            Minecraft minecraft = Minecraft.getInstance();
            float time = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;
            // 刀身那份程序不透明度恒为 1；颜色按这把刀的调色板灌进去。
            StarShaders.updateBlade(time, palette);
            if (groupBlade) {
                // 刃和鞘共用像素，没法用贴图切刃。模型作者已把整把刀劈成两组且严丝合缝：
                // blade_damaged 262 面（靠手）+ blade_fragment 122 面（靠尖）= blade 组 384 面，
                // 按面心逐个比对互不重叠（tools 探针实测）。画法：先按原版整把画一遍，
                // 再按 blade 整组叠一层云，片元按模型坐标渐隐——刃（x ≤ 0）与柄前半满云，
                // 从柄中点 −51.3 散到柄尾 +45.8 归零（blade_damaged 的 x 是 −148.3 → +45.8，长 194.1，中点 −51.25）。
                // 两组面在中间交错，必须对整组用同一条曲线，分两次画会有两层浓度。
                // 第一/第三人称同曲线；手里那把的遮挡靠「画在鞘之前」，见 StarDeferred.flushHandCloudBeforeSheath。
                RenderType bodyType = BladeRenderState.getSlashBladeBlend(texture);
                if (deferred) {
                    // 光影下就地的颜色会被 Iris 合成盖掉，打底这一笔也排队，排在云前面。
                    defer(stack, model, "blade", texture, light, pose, palette, 1.0F, bodyType, StarSlot.BLADE);
                } else {
                    renderGroup(stack, model, "blade", texture, pose, buffers, light, bodyType);
                    // 立刻提交：别留到帧末，那时别处可能已经把全局状态改掉。
                    flush(buffers, bodyType);
                }
                StarDeferred.record(stack, model, "blade", SOLID_MASK_TEXTURE, light, pose, palette, 1.0F, time,
                        StarRenderTypes.bladeFade(SOLID_MASK_TEXTURE), StarSlot.BLADE,
                        // 无光影时手里这把走两出口：刀在鞘里画在鞘之前（鞘盖住它），出鞘画在手之后。
                        // 光影下那条路不通（鞘那一笔在颜色写入被关的阶段），直接交给 AFTER_LEVEL。
                        !deferred && StarDeferred.isHandFrame());
            } else if (whole) {
                // 整组画成星空。先记下来等 AFTER_LEVEL——光幕也在那时画、而且比我们晚
                // （StarDeferred 是 NORMAL，光幕是 HIGH），所以刀身盖在光幕前面。
                // 直接画会被后画的光幕压掉一截，看着就像刀被切成两段。
                StarDeferred.record(stack, model, target, texture, light, pose, palette, 1.0F, time,
                        StarRenderTypes.type(StarSlot.BLADE, texture, null), StarSlot.BLADE);
            } else {
                // 只让刀刃那条上着色器，其余保持原贴图：body 里刀刃被挖空（只出其余部分），
                // mask 里只有刀刃（星点只落在刃上）。
                ResourceLocation bodyTex;
                ResourceLocation maskTex;
                if (contentBlade) {
                    // 写了自己内容的刀（无铭那把无刀光框架的模型）：用它自己对应的一对切图。
                    bodyTex = ARC_BLADE_BODY_TEXTURE;
                    maskTex = ARC_BLADE_MASK_TEXTURE;
                } else if (testBlade) {
                    bodyTex = TEST_BODY_TEXTURE;
                    maskTex = TEST_MASK_TEXTURE;
                } else {
                    bodyTex = goldBlade ? GOLDEN_BODY_TEXTURE : BLADE_BODY_TEXTURE;
                    maskTex = BLADE_MASK_TEXTURE;
                }
                // 第一遍：原版混合，贴图里刀刃那条已被挖空，所以只出刀柄、护手。
                RenderType bodyType = BladeRenderState.getSlashBladeBlend(bodyTex);
                if (deferred) {
                    // 同上：光影下只记不画，打底排在遮罩云前面。
                    defer(stack, model, target, bodyTex, light, pose, palette, 1.0F, bodyType, StarSlot.BLADE);
                } else {
                    renderGroup(stack, model, target, bodyTex, pose, buffers, light, bodyType);
                    // 立刻提交，别让顶点留到帧末——那时别处可能已经改掉全局状态。
                    flush(buffers, bodyType);
                }
                // 第二遍：遮罩贴图的 alpha 只在刀刃那条上，星点也只落在刀刃。
                StarDeferred.record(stack, model, target, maskTex, light, pose, palette, 1.0F, time,
                        StarRenderTypes.type(StarSlot.BLADE, maskTex, bladeContent), StarSlot.BLADE);
            }
        } finally {
            FADE.set(previousFade);
            BLADE_BUSY.set(Boolean.FALSE);
        }
        return true;
    }

    /**
     * 用指定的 RenderType 把模型的一组画出去，并处理颜色置白/复位。
     *
     * <p>{@code setCol(0xFFFFFFFF)} 是必须的——原版画刀光前会把颜色设成当层配色，
     * 我们的颜色全在着色器里算，不先置白会被残留颜色染一遍。</p>
     */
    private static void renderGroup(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                    PoseStack pose, MultiBufferSource buffers, int light,
                                    RenderType renderType) {
        BladeRenderState.setCol(0xFFFFFFFF);
        BladeRenderState.renderOverrided(stack, model, group, texture, pose, buffers, light,
                ignored -> renderType, false);
        BladeRenderState.resetCol();
    }

    /**
     * 把一层星空记进延迟队列，等 {@code AFTER_LEVEL}、等光幕画完之后统一重放。
     *
     * <p>为什么所有星空层都要走这里：渲染类型只写颜色不写深度，谁后画谁压在上面。
     * 光幕最晚画（{@code StarDeferred} 是 NORMAL，光幕是 HIGH），就地画的层都会被它压掉一截，
     * 看着就像"被切开"或者"缺了一块"。</p>
     */
    private static void defer(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                              int light, PoseStack pose,
                              StarRender palette, float opacity, RenderType type, StarSlot slot) {
        if (shadowPass()) {
            // 阴影那一趟用的是光照正交矩阵，记下来的位姿重放会飞出屏幕。
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        float time = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;
        StarDeferred.record(stack, model, group, texture, light, pose, palette, opacity, time, type, slot);
    }

    /** 四种特效最终都走这里：刷一次着色器动画参数，然后把这层画出去。 */
    private static void drawWith(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                 PoseStack pose, MultiBufferSource buffers, int light,
                                 RenderType renderType) {
        drawWith(stack, model, group, texture, pose, buffers, light, renderType, FADE.get());
    }

    /**
     * 同上，但自己指定不透明度。
     *
     * <p>用于"不属于刀光"的绘制（比如锁定圆环）：它们和刀光共用同一个程序，
     * 跟着刀光淡出值走会在挥刀最后一帧一起消失。</p>
     */
    private static void drawWith(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                 PoseStack pose, MultiBufferSource buffers, int light,
                                 RenderType renderType, float opacity) {
        drawWith(stack, model, group, texture, pose, buffers, light, renderType, opacity, PALETTE.get());
    }

    /**
     * 同上，但调色板也自己指定。
     *
     * <p>物品渲染这条路上 {@link #PALETTE} 是空的（只在特效里设置过），让它去取的话
     * 两把刀的刀身会用同一个残留调色板——先画的那把是青的，另一把也跟着变青。</p>
     */
    private static void drawWith(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                                 PoseStack pose, MultiBufferSource buffers, int light,
                                 RenderType renderType, float opacity, StarRender palette) {
        Minecraft minecraft = Minecraft.getInstance();
        // 游戏时间推进星空漂移；乘 0.05 只是把“每 tick”换成着色器里好用的量级。
        float time = minecraft.level == null ? 0.0F : (float) minecraft.level.getGameTime() * 0.05F;

        // 光影期间画不进去（世界渲染阶段颜色写入被关掉），记下来等 AFTER_LEVEL 原样重放
        // （见 StarDeferred）。阴影那一趟用光照正交矩阵，跳过。
        if (shaderPackActive()) {
            if (!shadowPass()) {
                StarDeferred.record(stack, model, group, texture, light, pose, palette, opacity, time, renderType);
            }
            return;
        }

        StarShaders.update(time, opacity, palette);

        renderGroup(stack, model, group, texture, pose, buffers, light, renderType);

        // 立刻把这一批顶点提交掉：否则同一缓冲区会攒着多个实体/多层的顶点，
        // 而 uniform 是每批提交时才读的，结果全批都用了“最后一个”的不透明度——
        // 召唤新幻影剑时，已经存在的那些会跟着它一起淡入闪一下。
        flush(buffers, renderType);
    }

    /**
     * 把某个 RenderType 的顶点立刻提交掉。
     *
     * <p>两道保险：传进来的 {@code buffers} 不一定就是 {@code BufferSource}（发光描边会包一层），
     * 所以再让全局层级缓冲区也刷一次同一份 RenderType——顶点只在一个地方攒着，谁攒谁刷，不会重复画。</p>
     */
    private static void flush(MultiBufferSource buffers, RenderType renderType) {
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(renderType);
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            minecraft.renderBuffers().bufferSource().endBatch(renderType);
        }
    }
}
