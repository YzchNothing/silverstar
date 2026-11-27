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
    /** 星河形状的遮罩：中间满、靠边平滑淡出，宇宙着色器读它的 alpha。 */
    private static final ResourceLocation RIFT =
            new ResourceLocation(Silverstar.MODID, "textures/misc/sky_rift.png");

    /** 由 tools/make_rift_mask.py 烘出来的形状遮罩（按方位角 × 仰角排好的）。 */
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

    /** 1×1 全白，只给深蓝底当贴图，真正的颜色来自顶点色。 */
    private static final ResourceLocation VOID =
            new ResourceLocation(Silverstar.MODID, "textures/misc/sky_void.png");

    /** 天空球的半径：跟太阳月亮一个数量级，玩家怎么走它都保持同样大小。 */
    private static final float RADIUS = 180.0F;
    /** 老的那套「逐列上沿/下沿」带子用的分段数（现在没在画，留着给边上流光复用）。 */
    private static final int SEGMENTS = 512;
    /** 星河往一个方向流动的速度（UV/秒）。 */
    private static final float FLOW = 0.030F;
    /** 洞里星光流动的快慢：1 是原速，对应预览器里「流动速度」滑条的值。 */
    private static final float SKY_FLOW = 0.75F;

    /**
     * 光幕的底色 = 纯银星星空底色「青色—深蓝色循环」里最深的那一端，**照抄成常数**。
     *
     * <p>抄的就是这几个数：中点 (0.10, 0.225, 0.30) 减振幅 (0.00, 0.075, 0.05)
     * = (0.10, 0.15, 0.25)，换成 0–255 就是 (26, 38, 64)，{@code #1A2640}。</p>
     *
     * <p>它是副本，不跟刀的 json 联动——以后那边改了，这里要手动改。</p>
     */
    private static final int VOID_R = 26;
    private static final int VOID_G = 38;
    private static final int VOID_B = 64;

    /** 两条边那道流动光：颜色走星空那一路的青白，不是另调的一种颜色。 */
    private static final int EDGE_R = 198;
    private static final int EDGE_G = 236;
    private static final int EDGE_B = 255;
    /** 描边整体的浓淡（0~255）。 */
    private static final int EDGE_ALPHA = 220;
    /** 边有多宽：占该侧半宽的比例（剩下的是洞口）。 */
    private static final float EDGE_SHARE = 0.16F;
    /** 边上光斑的移动速度（每秒走几段）。 */
    private static final float EDGE_SPEED = 0.55F;
    /** 整条边上同时有几个光斑。 */
    private static final float EDGE_WAVES = 3.0F;

    private SkyRift() {
    }

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("silverstar/rift");
    private static boolean loggedOk;
    private static boolean loggedFail;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        // 画在「整个世界画完之后」：这时天空、地形、云都在屏上了，我们只是往上面补一层。
        // 深度测试开着但不写深度 —— 山会自然挡住它，它也不会给后面的东西挖洞。
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }

        Vec3 eye = event.getCamera().getPosition();
        float time = mc.level.getGameTime() * 0.05F;
        // 边上流光用真实时间（暂停时也不跳回原样）；形状本身是固定的，不读它。
        flowTime = (float) (System.nanoTime() / 1.0E9);

        PoseStack mv = RenderSystem.getModelViewStack();
        mv.pushPose();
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
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();

        try {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

            // 一块贴片搞定：形状靠遮罩图的 alpha，颜色和星点靠星空程序。
            RenderType starType = StarRenderTypes.type(StarSlot.SKY, RIFT_MASK);
            StarShaders.updateSkyFixed(time * SKY_FLOW);
            emitPatch(buffers.getBuffer(starType), eye);
            buffers.endBatch(starType);

            // 沿着轮廓的那圈描边
            RenderType edgeType = StarRenderTypes.edge(RIFT_EDGE);
            emitEdgePatch(buffers.getBuffer(edgeType), eye, EDGE_ALPHA);
            buffers.endBatch(edgeType);

            if (!loggedOk) {
                loggedOk = true;
                float[] p = onDome(0.5F, 1, eye);
                LOG.info("rift drawn: eye={},{},{} top-mid={},{},{} shader={}",
                        eye.x, eye.y, eye.z, p[0], p[1], p[2],
                        StarShaders.get(StarSlot.SKY) != null);
            }
            if (mc.level.getGameTime() % 100 == 0) {
                LOG.info("rift tick: eye={},{},{} yaw={} pitch={}",
                        eye.x, eye.y, eye.z,
                        mc.player == null ? 0 : mc.player.getYRot(),
                        mc.player == null ? 0 : mc.player.getXRot());
            }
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
    private static void emitEdgePatch(VertexConsumer vc, Vec3 eye, int alpha) {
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

                edgeVertex(vc, alpha, a[0], a[1], a[2], s0, v0);
                edgeVertex(vc, alpha, b[0], b[1], b[2], s1, v0);
                edgeVertex(vc, alpha, c[0], c[1], c[2], s1, v1);

                edgeVertex(vc, alpha, a[0], a[1], a[2], s0, v0);
                edgeVertex(vc, alpha, c[0], c[1], c[2], s1, v1);
                edgeVertex(vc, alpha, d[0], d[1], d[2], s0, v1);
            }
        }
    }

    /** 描边顶点：格式是 POSITION_COLOR_TEX，所以只喂位置、颜色、UV 三样。 */
    private static void edgeVertex(VertexConsumer vc, int alpha,
                                   float x, float y, float z, float u, float v) {
        vc.vertex(x, y, z).color(EDGE_R, EDGE_G, EDGE_B, alpha).uv(u, v).endVertex();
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

    private static void emitBand(VertexConsumer vc, Vec3 eye, float time, boolean dark) {
        for (int i = 0; i < SEGMENTS; i++) {
            float s0 = i / (float) SEGMENTS;
            float s1 = (i + 1) / (float) SEGMENTS;

            float u0 = s0 * 6.0F + time * FLOW;
            float u1 = s1 * 6.0F + time * FLOW;

            float[] top0 = onDome(s0, +1, eye);
            float[] bot0 = onDome(s0, -1, eye);
            float[] top1 = onDome(s1, +1, eye);
            float[] bot1 = onDome(s1, -1, eye);

            if (dark) {
                // 原版材质的图元是 QUADS：一个四边形正好四个顶点。
                // 这层是"从球里面看内壁"，正面朝向没法事先算准，所以正反两种绕序各画一遍，
                // 不管哪种被背面剔除掉，另一种都会留下——代价只是多八个顶点，完全可以忽略。
                vertex(vc, eye, true, bot0[0], bot0[1], bot0[2], u0, 0.0F);
                vertex(vc, eye, true, bot1[0], bot1[1], bot1[2], u1, 0.0F);
                vertex(vc, eye, true, top1[0], top1[1], top1[2], u1, 1.0F);
                vertex(vc, eye, true, top0[0], top0[1], top0[2], u0, 1.0F);

                vertex(vc, eye, true, bot0[0], bot0[1], bot0[2], u0, 0.0F);
                vertex(vc, eye, true, top0[0], top0[1], top0[2], u0, 1.0F);
                vertex(vc, eye, true, top1[0], top1[1], top1[2], u1, 1.0F);
                vertex(vc, eye, true, bot1[0], bot1[1], bot1[2], u1, 0.0F);
            } else {
                // 我们自己的类型是 TRIANGLES：六点两三角
                vertex(vc, eye, false, bot0[0], bot0[1], bot0[2], u0, 0.0F);
                vertex(vc, eye, false, bot1[0], bot1[1], bot1[2], u1, 0.0F);
                vertex(vc, eye, false, top1[0], top1[1], top1[2], u1, 1.0F);

                vertex(vc, eye, false, bot0[0], bot0[1], bot0[2], u0, 0.0F);
                vertex(vc, eye, false, top1[0], top1[1], top1[2], u1, 1.0F);
                vertex(vc, eye, false, top0[0], top0[1], top0[2], u0, 1.0F);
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

    /** 每帧写入的时间（秒），只有边上的流光读它；形状本身是固定的。 */
    private static float flowTime;

    /**
     * 参数 s、方向（+1 上沿 / -1 下沿）→ 世界里的一条方向乘半径（以眼睛为球心）。
     *
     * <p>这就是它「钉在天上」的原因：这些方向不随视角变化，旋进相机空间的事交给矩阵。</p>
     */
    private static float[] onDome(float s, int side, Vec3 eye) {
        return onDomeAt(s, side, eye);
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
            LOG.info("rift range: az {}..{}, el {}..{}", AZ_LO, AZ_HI, EL_LO, EL_HI);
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
        float azDeg = AZ_LO + (AZ_HI - AZ_LO) * s;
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
        float x = cosE * (float) Math.sin(az) * RADIUS;
        float y = (float) Math.sin(elev) * RADIUS;
        float z = cosE * (float) Math.cos(az) * RADIUS;

        return new float[]{x, y, z};
    }

    /**
     * 两条边那道会流动的亮光。
     *
     * <p>光不是另写的着色器：沿整条边每列算一个亮度，{@code 0..1} 之间按正弦滚过去，
     * 灌进顶点色的 alpha —— 亮的地方看着就是一段光停在边上走。</p>
     */
    private static void bandEdge(VertexConsumer vc, Vec3 eye, int side, float time) {
        for (int i = 0; i < SEGMENTS; i++) {
            float s0 = i / (float) SEGMENTS;
            float s1 = (i + 1) / (float) SEGMENTS;

            float[] out0 = onDomeAt(s0, side, eye);
            float[] in0 = onDomeAt(s0, side * (1.0F - EDGE_SHARE), eye);
            float[] out1 = onDomeAt(s1, side, eye);
            float[] in1 = onDomeAt(s1, side * (1.0F - EDGE_SHARE), eye);

            int a0 = edgeAlpha(s0, time);
            int a1 = edgeAlpha(s1, time);

            edgeVertex(vc, a0, out0[0], out0[1], out0[2]);
            edgeVertex(vc, a0, in0[0], in0[1], in0[2]);
            edgeVertex(vc, a1, in1[0], in1[1], in1[2]);

            edgeVertex(vc, a0, out0[0], out0[1], out0[2]);
            edgeVertex(vc, a1, in1[0], in1[1], in1[2]);
            edgeVertex(vc, a1, out1[0], out1[1], out1[2]);
        }
    }

    /** 边上某一点的亮度：两道错开的光斑滚过去，取较亮的那道。 */
    private static int edgeAlpha(float s, float time) {
        float u = s * EDGE_WAVES - time * EDGE_SPEED;
        float a = 0.5F + 0.5F * (float) Math.sin(u * Math.PI * 2.0);
        float b = 0.5F + 0.5F * (float) Math.sin(u * Math.PI * 2.0 + 2.1F);
        float lit = (float) Math.pow(Math.max(a, b * 0.85F), 2.2F);
        return (int) (70 + 185 * lit);
    }

    private static void edgeVertex(VertexConsumer vc, int alpha, float x, float y, float z) {
        vc.vertex(x, y, z).color(EDGE_R, EDGE_G, EDGE_B, alpha).uv(0.0F, 0.0F)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(0x00F000F0).normal(0.0F, 1.0F, 0.0F).endVertex();
    }

    /**
     * 深蓝底那一层：整条裂缝用纯色画一遍。
     *
     * <p>我们自己的类型是 TRIANGLES，所以一个四边形必须拆成两个三角形、六个顶点。
     * 之前只喂了四个，每个格子少一半三角形，屏幕上看就是一道道竖着的缝。</p>
     */
    private static void bandSolid(VertexConsumer vc, Vec3 eye, int r, int g, int b, float dy) {
        for (int i = 0; i < SEGMENTS; i++) {
            float s0 = i / (float) SEGMENTS;
            float s1 = (i + 1) / (float) SEGMENTS;
            float[] t0 = onDome(s0, +1, eye), b0 = onDome(s0, -1, eye);
            float[] t1 = onDome(s1, +1, eye), b1 = onDome(s1, -1, eye);
            solidVertex(vc, r, g, b, b0[0], b0[1] + dy, b0[2]);
            solidVertex(vc, r, g, b, b1[0], b1[1] + dy, b1[2]);
            solidVertex(vc, r, g, b, t1[0], t1[1] + dy, t1[2]);

            solidVertex(vc, r, g, b, b0[0], b0[1] + dy, b0[2]);
            solidVertex(vc, r, g, b, t1[0], t1[1] + dy, t1[2]);
            solidVertex(vc, r, g, b, t0[0], t0[1] + dy, t0[2]);
        }
    }

    private static void solidVertex(VertexConsumer vc, int r, int g, int b,
                                    float x, float y, float z) {
        vc.vertex(x, y, z).color(r, g, b, 255).uv(0.0F, 0.0F)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(0x00F000F0).normal(0.0F, 1.0F, 0.0F).endVertex();
    }

    /**
     * 临时诊断用：一个纯色四边形（POSITION_COLOR 格式，只喂 debugQuads 这类材质）。
     * 不走我们的 vertex()，因为那个会塞 uv / 光照 / 法线，格式对不上。
     */
    private static void solidQuad(VertexConsumer vc,
                                  float x0, float y0, float z0,
                                  float x1, float y1, float z1,
                                  float x2, float y2, float z2,
                                  float x3, float y3, float z3) {
        flat(vc, x0, y0, z0);
        flat(vc, x1, y1, z1);
        flat(vc, x2, y2, z2);
        flat(vc, x0, y0, z0);
        flat(vc, x2, y2, z2);
        flat(vc, x3, y3, z3);
    }

    private static void flat(VertexConsumer vc, float x, float y, float z) {
        vc.vertex(x, y, z).color(255, 0, 255, 255).endVertex();
    }

    private static void vertex(VertexConsumer vc, Vec3 eye, boolean dark,                               float x, float y, float z, float u, float v) {
        int r = dark ? VOID_R : 255;
        int g = dark ? VOID_G : 255;
        int b = dark ? VOID_B : 255;
        int a = dark ? 255 : 210;
        vc.vertex(x, y, z)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(0)
                .uv2(0x00F000F0)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}
