package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 天上那道「被刀划开的裂缝」：一块深蓝色的洞，洞里铺满青白色的星河。
 *
 * <p><b>它像太阳月亮一样挂在天空球上</b>：所有顶点都画在「以玩家为球心、半径固定」的球面上，
 * 所以走多远、飞多高，它的大小和位置看起来都不变——不是钉在世界某个坐标上的实体。</p>
 *
 * <p><b>为什么在 {@code AFTER_LEVEL} 画</b>：开了光影（Iris / Oculus）时，世界渲染阶段
 * 颜色写入是被锁住的，只有场景画完、最终合成之后这个时机才落得下像素。</p>
 *
 * <p><b>两层</b>：先铺一层完全不透明的深蓝底（把天空彻底挡掉，形成一个"洞"），
 * 再用我们的星空程序把青白色的星点叠上去。底色那层用原版材质，图元是 QUADS，
 * 所以每格正好四个顶点；星河那层是我们自己的类型，图元是 TRIANGLES，每格六个。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SkyRift {
    /** 由 tools/rift_warp.py 烘出来的形状遮罩（按方位角 × 仰角排好的）。 */
    private static final ResourceLocation RIFT_MASK =
            new ResourceLocation(Silverstar.MODID, "textures/misc/sky_rift_mask.png");

    /** 由 tools/make_rift_edge.py 从遮罩里抠出来的那圈描边。 */
    private static final ResourceLocation RIFT_EDGE =
            new ResourceLocation(Silverstar.MODID, "textures/misc/sky_rift_edge.png");

    /** 这块「天空贴片」覆盖的方位角、仰角范围，由 tools/rift_warp.py 生成的 json 决定。 */
    private static final ResourceLocation MASK_RANGE =
            new ResourceLocation(Silverstar.MODID, "sky_rift_mask.json");
    private static float AZ_LO = 110.0F;
    private static float AZ_HI = 250.0F;
    private static float EL_LO = -10.0F;
    private static float EL_HI = 70.0F;
    private static boolean rangeTried;
    /** 贴片切多少段：够贴住形变就行，太多只是白烧顶点。 */
    private static final int GRID_U = 192;
    private static final int GRID_V = 48;

    /**
     * 天空球的半径：跟太阳月亮一个数量级，玩家怎么走它都保持同样大小。
     *
     * <p><b>这个值必须跟着投影矩阵的远裁剪面走</b>：远裁剪面 = 渲染距离 × 16 × 4
     * （渲染距离 2 格时只有 128）。球面整个放在远裁剪面外面会被裁掉，
     * 只会剩下"视野轴线附近那一圈"没被裁——屏幕上看起来就是一个以准心为中心的圆洞。
     * 所以每帧从投影矩阵里把 far 反解出来，把球放在它里面。</p>
     */
    private static final float RADIUS_FALLBACK = 180.0F;
    private static float domeRadius = RADIUS_FALLBACK;
    /** 离远裁剪面留多少余量。 */
    private static final float FAR_MARGIN = 6.0F;
    /** 洞里星光流动的快慢：1 是原速，对应预览器里「流动速度」滑条的值。 */
    private static final float SKY_FLOW = 0.75F;

    /** 两条边那道流动光：颜色走星空那一路的青白，不是另调的一种颜色。 */
    private static final int EDGE_R = 198;
    private static final int EDGE_G = 236;
    private static final int EDGE_B = 255;
    /** 描边整体的浓淡（0~255）。 */
    private static final int EDGE_ALPHA = 170;

    /** 金色星那道裂缝配的暖金描边。 */
    private static final int[] EDGE_GOLD = { 245, 215, 140 };

    /** 手持那把刀决定光幕填什么；不是我们的刀时返回 null。 */
    /**
     * 每一种填充内容配一圈**同色系**的描边。
     *
     * <p>不用淡灰：灰和洞里的青、紫、金都不挨着，于是看起来像另贴了一条边。
     * 这里给每个内容挑一个和它最亮那部分同族的颜色，描边就变成洞的延伸而不是外加的框。</p>
     */
    private static final java.util.Map<String, int[]> EDGE_COLORS = java.util.Map.of(
            "arc_water", new int[] { 128, 236, 240 },        // 水纹：青绿
            "arc_star_sky", new int[] { 172, 162, 255 },     // 星空隧道：蓝紫
            "arc_ragnarok", new int[] { 208, 170, 255 },     // 雷电：紫白
            "arc_volumetric", new int[] { 255, 232, 198 },   // 体积光：暖白
            "arc_sky", new int[] { 196, 238, 255 },          // 云海：淡青
            "arc_fantasy", new int[] { 136, 208, 255 },      // 幻想：冷青
            "arc_rainbow", new int[] { 238, 224, 255 });     // 彩虹：近白微紫

    private SkyRift() {
    }

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("silverstar/rift");
    private static boolean loggedFail;

    /** 光幕到这一刻之前可见（世界 tick 数）。用 tick 而不是毫秒：发包时只传“持续多少 tick”，
     *  各客户端按自己这份 {@code level.getGameTime()} 对齐，卡的玩家也不会晚半拍。 */
    private static long showEndTick = -1L;

    /** 整片裂缝绕天空球转多少度。0 = 贴图原本的位置（正南）。只动左右，上下永远固定。 */
    private static float azimuthOffset;

    /** 这一道裂缝要填的内容程序（空串 = 默认青白星河），在 {@link #show} 时冻结。 */
    private static String domeContent = "";

    /** 这一道裂缝是不是金色星召出来的（用暖金星空铺）。 */
    private static boolean domeGold;

    /**
     * 让光幕出现一段时间。这是给指令和 SA 用的唯一入口。
     *
     * <p>默认是不显示的：只有谁明确叫它，它才会出现在天上。重复调用只延长、不缩短。</p>
     *
     * <p>只有方位可以变：裂缝在天空里的高度（仰角范围）是固定的，换朝向时整片沿着
     * 天空球横着转过去，不会忽高忽低。</p>
     *
     * @param ticks   显示多少 tick（20 tick = 1 秒）
     * @param azimuth 裂缝中心朝哪个方位（0 = 正南，90 = 正东，±180 = 正北；
     *                和 {@code onDomeAt} 里 {@code (sin az, cos az)} 的约定一致）
     */
    public static void show(int ticks, float azimuth) {
        show(ticks, azimuth, "", false);
    }

    /**
     * 同 {@link #show(int, float)}，但这道裂缝要填什么内容一并冻在这里。
     *
     * <p>内容由施法者挥刀那一刻手里那把刀决定（服务端随包发过来），之后换刀不会改变
     * 已经展开的这一片——和刀光/幻影剑那批「特效属于出生时那把刀」的规矩一致。</p>
     *
     * @param content 内容程序名（{@code arc_water} 之类）；空串 = 默认的青白星河
     * @param gold    用金色星的暖金星空铺洞
     */
    public static void show(int ticks, float azimuth, String content, boolean gold) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        long until = now + Math.max(1, ticks);
        if (until > showEndTick) {
            showEndTick = until;
            // 贴图那片裂缝的中心原本在方位 180，所以偏移量就是“目标 - 180”。
            azimuthOffset = wrapDegrees(azimuth - (AZ_LO + AZ_HI) * 0.5F);
            domeContent = content == null ? "" : content;
            domeGold = gold;
        }
    }

    /** 同 {@link #show(int, float)}，用秒；朝向保持贴图原本的位置。 */
    public static void show(float seconds) {
        show(Math.round(seconds * 20.0F), (AZ_LO + AZ_HI) * 0.5F);
    }

    /** 立刻收起光幕。 */
    public static void hide() {
        showEndTick = -1L;
    }

    /** 现在该不该画。 */
    public static boolean visible() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getGameTime() < showEndTick;
    }

    private static float wrapDegrees(float degrees) {
        float d = degrees % 360.0F;
        if (d < -180.0F) {
            d += 360.0F;
        } else if (d > 180.0F) {
            d -= 360.0F;
        }
        return d;
    }

    /**
     * 优先级 HIGH：必须比 {@link StarDeferred} 先跑。
     *
     * <p>两者都画在 {@code AFTER_LEVEL}，但光幕在 180 格外、刀在眼前。刀身那层星空不写深度
     * （我们的类型只有颜色写入），所以谁后画谁就糊在谁上面——曾经的表现是"光幕把刀盖掉"。
     * 让光幕先画、刀后画，刀自然压在光幕上面。</p>
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onStage(RenderLevelStageEvent event) {
        // 画在「整个世界画完之后」：这时天空、地形、云都在屏上了，我们只是往上面补一层。
        // 深度测试开着但不写深度 —— 山会自然挡住它，它也不会给后面的东西挖洞。
        // AFTER_SKY 试过：天空之后那一刻 mc 的 bufferSource 还在被天空/云使用，
        // 铺出来的只有暗底、星星和描边全丢，所以退回 AFTER_LEVEL。
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!visible()) {
            // 默认不显示：谁叫它，它才出现。
            return;
        }

        Vec3 eye = event.getCamera().getPosition();
        float time = mc.level.getGameTime() * 0.05F;

        PoseStack mv = RenderSystem.getModelViewStack();
        mv.pushPose();
        // push 之后的所有东西——矩阵、投影、绑目标、GL 状态、顶点——全待在同一个 try 里。
        // 只要其中一步抛（这一帧的 shader 没编译上、顶点装不下、绑定失败），
        // finally 都会把矩阵和 GL 状态拉回原样；否则后面整帧世界都带着半截相机空间画。
        try {
            mv.last().pose().identity();
            mv.last().normal().identity();
            // 顶点按「世界方位」算出来，这里把世界方向旋进相机空间——
            // 于是它和月亮一样，永远钉在世界里的同一个方向。
            // 不用四元数（它的正负约定害我们来回翻了几次），直接按 yaw/pitch 拼三个轴：
            // 右 = (-cosYaw, 0, -sinYaw)、上 = (-sinYaw*sinPitch, cosPitch, cosYaw*sinPitch)、
            // 前方 = (-sinYaw*cosPitch, -sinPitch, cosYaw*cosPitch)，相机看向 -Z 所以第三行取负。
            mv.mulPoseMatrix(cameraToWorldInverse(event.getCamera()));
            RenderSystem.applyModelViewMatrix();

            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            domeRadius = radiusInsideFarPlane(event.getProjectionMatrix());
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.enableBlend();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.enableDepthTest();

            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

            // 洞里填什么在 show() 那一刻就冻住了：之后换刀不会改这一片。
            String content = domeContent == null ? "" : domeContent;
            boolean contentFill = !content.isEmpty();
            boolean goldFill = !contentFill && domeGold;

            // 一块贴片搞定：形状靠遮罩图的 alpha，颜色和星点靠着色程序。
            RenderType starType = StarRenderTypes.type(StarSlot.SKY, RIFT_MASK, content);
            if (contentFill) {
                // 抄来的那七份内容：不透明度 1，当背景里的洞，别让它透出天空。
                StarShaders.applyDomeContent(time * SKY_FLOW, content);
            } else if (goldFill) {
                // 金色星：参数与默认那条一模一样，只把底色和星点换成暖色。
                StarShaders.updateSkyGold(time * SKY_FLOW);
            } else {
                StarShaders.updateSkyFixed(time * SKY_FLOW);
            }
            emitPatch(buffers.getBuffer(starType), eye);
            buffers.endBatch(starType);

            // 沿着轮廓的那圈描边：跟着洞里填的内容走同色系，默认仍是青白。
            int[] edge = contentFill ? EDGE_COLORS.get(content) : (goldFill ? EDGE_GOLD : null);
            RenderType edgeType = StarRenderTypes.edge(RIFT_EDGE);
            emitEdgePatch(buffers.getBuffer(edgeType), eye, EDGE_ALPHA,
                    edge == null ? EDGE_R : edge[0],
                    edge == null ? EDGE_G : edge[1],
                    edge == null ? EDGE_B : edge[2]);
            buffers.endBatch(edgeType);

        } catch (Throwable failure) {
            // 画不出来也不能连累整帧
            if (!loggedFail) {
                loggedFail = true;
                LOG.error("rift draw failed", failure);
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /**
     * 沿着裂缝轮廓的那圈描边。
     *
     * <p>几何跟星空层完全一样（同一块贴片、同一套 UV），只是换了着色器和贴图：
     * 那张图的 alpha 就是"边界那一圈"，颜色走顶点色，于是描边能跟着形状一起弯。</p>
     */
    private static void emitEdgePatch(VertexConsumer vc, Vec3 eye, int alpha, int red, int green, int blue) {
        for (int i = 0; i < GRID_U; i++) {
            float s0 = i / (float) GRID_U;
            float s1 = (i + 1) / (float) GRID_U;
            for (int j = 0; j < GRID_V; j++) {
                float f0 = -1.0F + 2.0F * j / GRID_V;
                float f1 = -1.0F + 2.0F * (j + 1) / GRID_V;

                float v0 = 1.0F - (f0 + 1.0F) * 0.5F;
                float v1 = 1.0F - (f1 + 1.0F) * 0.5F;

                float[] a = onDomeAt(s0, f0, eye);
                float[] b = onDomeAt(s1, f0, eye);
                float[] c = onDomeAt(s1, f1, eye);
                float[] d = onDomeAt(s0, f1, eye);

                edgeVertex(vc, alpha, red, green, blue, a[0], a[1], a[2], s0, v0);
                edgeVertex(vc, alpha, red, green, blue, b[0], b[1], b[2], s1, v0);
                edgeVertex(vc, alpha, red, green, blue, c[0], c[1], c[2], s1, v1);

                edgeVertex(vc, alpha, red, green, blue, a[0], a[1], a[2], s0, v0);
                edgeVertex(vc, alpha, red, green, blue, c[0], c[1], c[2], s1, v1);
                edgeVertex(vc, alpha, red, green, blue, d[0], d[1], d[2], s0, v1);
            }
        }
    }

    /** 描边顶点：格式是 POSITION_COLOR_TEX，所以只喂位置、颜色、UV 三样。 */
    private static void edgeVertex(VertexConsumer vc, int alpha, int red, int green, int blue,
                                   float x, float y, float z, float u, float v) {
        vc.vertex(x, y, z).color(red, green, blue, alpha).uv(u, v).endVertex();
    }

    /**
     * 把这块「天空贴片」画出来。
     *
     * <p>UV 就是遮罩贴图的坐标：横向 = 沿线方向，纵向 = 仰角（0 在上沿）。
     * 形状全由那张图的 alpha 决定，我们只负责把它贴到球面上——
     * 于是图里那些斜出去的须、缺掉的角都能原样出现在天上。</p>
     */
    private static void emitPatch(VertexConsumer vc, Vec3 eye) {
        for (int i = 0; i < GRID_U; i++) {
            float s0 = i / (float) GRID_U;
            float s1 = (i + 1) / (float) GRID_U;
            for (int j = 0; j < GRID_V; j++) {
                float f0 = -1.0F + 2.0F * j / GRID_V;
                float f1 = -1.0F + 2.0F * (j + 1) / GRID_V;

                float v0 = 1.0F - (f0 + 1.0F) * 0.5F;   // 贴图第 0 行在最上面
                float v1 = 1.0F - (f1 + 1.0F) * 0.5F;

                float[] a = onDomeAt(s0, f0, eye);
                float[] b = onDomeAt(s1, f0, eye);
                float[] c = onDomeAt(s1, f1, eye);
                float[] d = onDomeAt(s0, f1, eye);

                vertex(vc, eye, false, a[0], a[1], a[2], s0, v0);
                vertex(vc, eye, false, b[0], b[1], b[2], s1, v0);
                vertex(vc, eye, false, c[0], c[1], c[2], s1, v1);

                vertex(vc, eye, false, a[0], a[1], a[2], s0, v0);
                vertex(vc, eye, false, c[0], c[1], c[2], s1, v1);
                vertex(vc, eye, false, d[0], d[1], d[2], s0, v1);
            }
        }
    }

    /**
     * 把「世界方向」变成「相机方向」的矩阵（世界 → 相机）。
     *
     * <p>自己按 yaw / pitch 拼，不依赖四元数——它的正负约定在不同地方不一样，
     * 之前害得上下和左右各反了一次。</p>
     */
    private static org.joml.Matrix4f cameraToWorldInverse(net.minecraft.client.Camera camera) {
        float yaw = (float) Math.toRadians(camera.getYRot());
        float pitch = (float) Math.toRadians(camera.getXRot());
        float cy = (float) Math.cos(yaw);
        float sy = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch);
        float sp = (float) Math.sin(pitch);

        org.joml.Matrix4f m = new org.joml.Matrix4f();
        // 第 0 行：相机右方向在世界里的分量
        m.setRow(0, new org.joml.Vector4f(-cy, 0.0F, -sy, 0.0F));
        // 第 1 行：相机上方向
        m.setRow(1, new org.joml.Vector4f(-sy * sp, cp, cy * sp, 0.0F));
        // 第 2 行：-前方（相机看向 -Z）
        m.setRow(2, new org.joml.Vector4f(sy * cp, sp, -cy * cp, 0.0F));
        m.setRow(3, new org.joml.Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
        return m;
    }

    /**
     * 从投影矩阵反解远裁剪面，再把天幕半径定在它里面一点。
     *
     * <p>透视矩阵里 {@code m22 = -(far+near)/(far-near)}、{@code m23 = -2·far·near/(far-near)}，
     * 两式一除就得到 {@code far = m23 / (m22 + 1)}。远裁剪面 = 渲染距离 × 16 × 4，
     * 渲染距离 2 格时只有 128——天幕半径比它大，球面就被裁掉，只在视野轴线附近剩一圈，
     * 屏幕上就是一个以准心为中心的圆洞。</p>
     */
    private static float radiusInsideFarPlane(org.joml.Matrix4f projection) {
        float far = projection.m23() / (projection.m22() + 1.0F);
        if (!(far > 8.0F) || far > 16384.0F) {
            return RADIUS_FALLBACK;
        }
        // 只允许往内收，不许往外放：半径越大雾越浓，超过了整块贴片会被雾吃掉。
        // 默认就是 RADIUS_FALLBACK（180），正常渲染距离下永远取到它。
        return Math.max(16.0F, Math.min(RADIUS_FALLBACK, far - FAR_MARGIN));
    }

    /**
     * 读一次「这张遮罩覆盖多少角度」。tools/rift_warp.py 生成遮罩时会同时写一份 json，
     * 两边用同一组数才不会错位；读不到就用默认值。
     */
    private static void loadRange() {
        if (rangeTried) {
            return;
        }
        rangeTried = true;
        try (java.io.InputStream in = Minecraft.getInstance().getResourceManager()
                .getResource(MASK_RANGE).orElseThrow().open()) {
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            AZ_LO = root.get("azLo").getAsFloat();
            AZ_HI = root.get("azHi").getAsFloat();
            EL_LO = root.get("elLo").getAsFloat();
            EL_HI = root.get("elHi").getAsFloat();
        } catch (Throwable failure) {
            LOG.warn("rift range json missing, using defaults", failure);
        }
    }

    /**
     * 贴片上的一个点：{@code s} 横向 0..1（方位角从 {@code AZ_LO} 到 {@code AZ_HI}），
     * {@code frac} 纵向 -1..+1（仰角从 {@code EL_LO} 到 {@code EL_HI}）。
     *
     * <p>形状不在这里算：这一整块是矩形，真正"哪里是洞"由遮罩贴图的 alpha 决定。</p>
     */
    private static float[] onDomeAt(float s, float frac, Vec3 eye) {
        loadRange();
        float azDeg = AZ_LO + (AZ_HI - AZ_LO) * s + azimuthOffset;
        float blend = (frac + 1.0F) * 0.5F;
        if (blend < 0.0F) {
            blend = 0.0F;
        } else if (blend > 1.0F) {
            blend = 1.0F;
        }
        float elevDeg = EL_LO + (EL_HI - EL_LO) * blend;
        float elev = (float) Math.toRadians(elevDeg);
        float az = (float) Math.toRadians(azDeg);

        float cosE = (float) Math.cos(elev);
        float x = cosE * (float) Math.sin(az) * domeRadius;
        float y = (float) Math.sin(elev) * domeRadius;
        float z = cosE * (float) Math.cos(az) * domeRadius;

        return new float[]{x, y, z};
    }

    /** 星空层的一个顶点：BLOCK 格式（位置 + 颜色 + UV + 光照 + 法线）。 */
    private static void vertex(VertexConsumer vc, Vec3 eye, boolean dark,                               float x, float y, float z, float u, float v) {
        vc.vertex(x, y, z)
                .color(255, 255, 255, 210)
                .uv(u, v)
                .overlayCoords(0)
                .uv2(0x00F000F0)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}
