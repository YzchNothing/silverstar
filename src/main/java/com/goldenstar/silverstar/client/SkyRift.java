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

    /** 1×1 全白，只给深蓝底当贴图，真正的颜色来自顶点色。 */
    private static final ResourceLocation VOID =
            new ResourceLocation(Silverstar.MODID, "textures/misc/sky_void.png");

    /** 天空球的半径：跟太阳月亮一个数量级，玩家怎么走它都保持同样大小。 */
    private static final float RADIUS = 180.0F;
    /** 整条裂缝在水平方向张开多少度。 */
    private static final float SWEEP_DEG = 130.0F;
    /** 裂缝中线的仰角（度）。 */
    private static final float ELEV_DEG = 20.0F;
    /** 最宽处，从中线往上 / 往下各多少度。 */
    private static final float UP_DEG = 13.0F;
    private static final float DOWN_DEG = 10.0F;
    /** 整条裂缝绕竖轴朝向哪个方位（度）；180 = 南边那片天。 */
    private static final float AZIMUTH_DEG = 180.0F;
    /** 分段数。 */
    private static final int SEGMENTS = 160;
    /** 星河往一个方向流动的速度（UV/秒）。 */
    private static final float FLOW = 0.030F;

    /** 深蓝的底色（青-深蓝循环里的深蓝段），完全不透明。 */
    private static final int VOID_R = 9;
    private static final int VOID_G = 20;
    private static final int VOID_B = 74;

    /** 两条边的那道粉色：比星空亮，像被撕开时边缘在发烫。 */
    private static final int EDGE_R = 255;
    private static final int EDGE_G = 96;
    private static final int EDGE_B = 166;
    /** 边有多宽：占裂缝半边宽度的比例。 */
    private static final float EDGE_WIDTH = 0.17F;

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

            // ① 深蓝底：我们自己那份纯色程序（POSITION_COLOR + TRIANGLES），把天空彻底挡掉
            RenderType voidType = StarRenderTypes.skyVoid();
            bandSolid(buffers.getBuffer(voidType), eye, VOID_R, VOID_G, VOID_B, 0);
            buffers.endBatch(voidType);

            // ② 星河：青白色的星点，铺满这个洞
            RenderType starType = StarRenderTypes.type(StarSlot.SKY, RIFT);
            StarShaders.updateSky(time, StarRender.FALLBACK_SILVER);
            emitBand(buffers.getBuffer(starType), eye, time, false);
            buffers.endBatch(starType);

            // ③ 两侧的粉色亮边：从缝的边缘往里收 EDGE_WIDTH，一条窄带
            bandEdge(buffers.getBuffer(voidType), eye, +1);
            bandEdge(buffers.getBuffer(voidType), eye, -1);
            buffers.endBatch(voidType);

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

    /** 两端收尖的包络：中段一直是满的，只在两端迅速收缩。 */
    private static float envelope(float s) {
        return (float) Math.pow(Math.sin(Math.PI * s), 0.28);
    }

    /** 撕裂感：三条不同频率的正弦叠加。 */
    private static float noise(float s, float phase) {
        return 0.55F * (float) Math.sin(s * Math.PI * 5.3F + phase)
                + 0.30F * (float) Math.sin(s * Math.PI * 11.9F + phase * 1.7F + 1.1F)
                + 0.15F * (float) Math.sin(s * Math.PI * 23.7F + phase * 2.3F + 2.7F);
    }

    /**
     * 一侧的粉色亮边：沿着边缘、往缝里收 EDGE_WIDTH 那么宽的一条窄带。
     *
     * <p>它和深蓝底用同一份纯色程序，只是换了顶点色。</p>
     */
    private static void bandEdge(VertexConsumer vc, Vec3 eye, int side) {
        for (int i = 0; i < SEGMENTS; i++) {
            float s0 = i / (float) SEGMENTS;
            float s1 = (i + 1) / (float) SEGMENTS;

            float[] out0 = onDomeAt(s0, side, eye);
            float[] in0 = onDomeAt(s0, side * (1.0F - EDGE_WIDTH), eye);
            float[] out1 = onDomeAt(s1, side, eye);
            float[] in1 = onDomeAt(s1, side * (1.0F - EDGE_WIDTH), eye);

            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, out0[0], out0[1], out0[2]);
            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, in0[0], in0[1], in0[2]);
            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, in1[0], in1[1], in1[2]);

            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, out0[0], out0[1], out0[2]);
            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, in1[0], in1[1], in1[2]);
            solidVertex(vc, EDGE_R, EDGE_G, EDGE_B, out1[0], out1[1], out1[2]);
        }
    }

    /**
     * 参数 s、方向（+1 上沿 / -1 下沿）→ 世界里的一条方向乘半径（以眼睛为球心）。
     *
     * <p>这就是它「钉在天上」的原因：这些方向不随视角变化，旋进相机空间的事交给矩阵。</p>
     */
    private static float[] onDome(float s, int side, Vec3 eye) {
        return onDomeAt(s, side, eye);
    }

    /**
     * 同 {@link #onDome}，但 {@code frac} 是「占该侧半宽的比例」：±1 = 正好在边缘，0 = 回到中线。
     * 粉色亮边就是靠它从边缘往里收一条窄带。
     */
    private static float[] onDomeAt(float s, float frac, Vec3 eye) {
        float az = (float) Math.toRadians((s - 0.5F) * SWEEP_DEG + AZIMUTH_DEG);
        float env = envelope(s);

        boolean up = frac >= 0.0F;
        float half = (up ? UP_DEG : DOWN_DEG) * env * (0.82F + 0.36F * noise(s, up ? 0.4F : 2.1F));
        if (half < 0.0F) {
            half = 0.0F;
        }
        float elev = (float) Math.toRadians(ELEV_DEG + 5.0F * (float) Math.sin(s * Math.PI * 1.7F + 0.9F))
                + (float) Math.toRadians(frac * half);

        float cosE = (float) Math.cos(elev);
        float x = cosE * (float) Math.sin(az) * RADIUS;
        float y = (float) Math.sin(elev) * RADIUS;
        float z = cosE * (float) Math.cos(az) * RADIUS;

        return new float[]{x, y, z};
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
