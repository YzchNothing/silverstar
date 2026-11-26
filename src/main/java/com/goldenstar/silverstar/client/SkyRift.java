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
    /** 整条裂缝绕 Y 轴朝向哪个方位（度）。 */
    private static final float AZIMUTH_DEG = 0.0F;
    /** 分段数。 */
    private static final int SEGMENTS = 160;
    /** 星河往一个方向流动的速度（UV/秒）。 */
    private static final float FLOW = 0.030F;

    /** 深蓝的底色（青-深蓝循环里的深蓝段），完全不透明。 */
    private static final int VOID_R = 9;
    private static final int VOID_G = 20;
    private static final int VOID_B = 74;

    private SkyRift() {
    }

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("silverstar/rift");
    private static boolean loggedOk;
    private static boolean loggedFail;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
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
        RenderSystem.applyModelViewMatrix();

        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();

        try {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

            // ① 深蓝底：自己那份纯色程序，把天空彻底挡掉，形成一个"洞"
            RenderType voidType = StarRenderTypes.skyVoid();
            bandSolid(buffers.getBuffer(voidType), eye, VOID_R, VOID_G, VOID_B, 0);
            buffers.endBatch(voidType);

            // ② 星河：青白色的星点，铺满这个洞
            RenderType starType = StarRenderTypes.type(StarSlot.SKY, RIFT);
            StarShaders.updateSky(time, StarRender.FALLBACK_SILVER);
            emitBand(buffers.getBuffer(starType), eye, time, false);
            buffers.endBatch(starType);

            if (!loggedOk) {
                loggedOk = true;
                float[] p = onDome(0.5F, 1, eye);
                LOG.info("rift drawn: eye={},{},{} top-mid={},{},{} shader={}",
                        eye.x, eye.y, eye.z, p[0], p[1], p[2],
                        StarShaders.get(StarSlot.SKY) != null);
            }
        } catch (Throwable failure) {
            // 画不出来也不能连累整帧
            if (!loggedFail) {
                loggedFail = true;
                LOG.error("rift draw failed", failure);
            }
        } finally {
            RenderSystem.depthMask(true);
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
     * 参数 s、方向（+1 上沿 / -1 下沿）→ 天空球上的一个点（相机相对坐标）。
     *
     * @param eye 只用来把世界点换成相机相对坐标；球心永远是玩家眼睛
     */
    private static float[] onDome(float s, int side, Vec3 eye) {
        float az = (float) Math.toRadians((s - 0.5F) * SWEEP_DEG + AZIMUTH_DEG);
        float env = envelope(s);

        float half = (side > 0 ? UP_DEG : DOWN_DEG) * env * (0.82F + 0.36F * noise(s, side > 0 ? 0.4F : 2.1F));
        if (half < 0.0F) {
            half = 0.0F;
        }
        float elev = (float) Math.toRadians(ELEV_DEG + 5.0F * (float) Math.sin(s * Math.PI * 1.7F + 0.9F))
                + (float) Math.toRadians(side * half);

        float cosE = (float) Math.cos(elev);
        float x = cosE * (float) Math.sin(az) * RADIUS;
        float y = (float) Math.sin(elev) * RADIUS;
        float z = cosE * (float) Math.cos(az) * RADIUS;

        // 球心是玩家眼睛 → 世界点就是相机相对点，不需要再减 eye；
        // 传 eye 只是留个参数位，避免以后误以为是世界坐标。
        return new float[]{x, y, z};
    }

    /**
     * 深蓝底那一层：整条裂缝用纯色画一遍。
     *
     * <p>图元是 TRIANGLES（我们自己造的类型），所以一个四边形要拆成两个三角形、六个顶点。</p>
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
        vc.vertex(x, y, z).color(r, g, b, 255).endVertex();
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
