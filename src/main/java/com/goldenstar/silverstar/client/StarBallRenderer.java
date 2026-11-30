package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.entity.StarBallEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 星弹的渲染：一颗线框二十面体 + 一条拖尾带子 + 一条拖尾锥。
 *
 * <p>这一份照秘法涡流的 {@code VanShAttackEntityRenderer} 搬（作者 Luoee 已授权），
 * 结构与常量都按原作：三层二十面体（尺寸 0.5/0.6/0.7，转速 5/10/15 度每刻，透明度 1.0/0.7/0.4，
 * 星云紫在三个顶点色之间循环），外层再挂两条加色带子和一个加色锥。</p>
 *
 * <p>几个容易搬错的地方：</p>
 * <ul>
 *   <li>轨迹点是世界坐标，渲染前要全部减去「头」的位置换到实体局部，否则带子会跟着实体漂。</li>
 *   <li>带子每组画两遍（{@code perpSets} 两条正交垂线），只用一条会看到纸片。</li>
 *   <li>消散阶段（{@code isDying}）颜色直接黑掉，只留越来越短、越来越淡的尾巴。</li>
 * </ul>
 */
public class StarBallRenderer extends EntityRenderer<StarBallEntity> {

    private static final float TRAIL_WIDTH = 1.0F;
    private static final int LIGHT = 15728880;

    private static final float BASE_SIZE = 0.5F;
    private static final float SIZE_INCREMENT = 0.1F;
    private static final int LAYER_COUNT = 3;
    private static final float BASE_ROTATION_SPEED = 5.0F;
    private static final float ROTATION_SPEED_INCREMENT = 5.0F;

    private static final float[] NEBULA_MIN = {0.4F, 0.1F, 0.8F};
    private static final float[] NEBULA_MAX = {0.8F, 0.4F, 1.0F};

    private static final float BASE_ALPHA = 1.0F;
    private static final float ALPHA_DECREMENT = 0.3F;
    private static final float PULSE_AMPLITUDE = 0.1F;
    private static final float PULSE_SPEED = 0.05F;

    private static final double RENDER_DISTANCE_SQ = 64.0D * 64.0D;

    private static final float PHI = (float) ((1.0D + Math.sqrt(5.0D)) / 2.0D);

    /** 正二十面体的 12 个顶点。 */
    private static final Vec3[] VERTICES = {
            new Vec3(-1.0D, PHI, 0.0D),
            new Vec3(1.0D, PHI, 0.0D),
            new Vec3(-1.0D, -PHI, 0.0D),
            new Vec3(1.0D, -PHI, 0.0D),
            new Vec3(0.0D, -1.0D, PHI),
            new Vec3(0.0D, 1.0D, PHI),
            new Vec3(0.0D, -1.0D, -PHI),
            new Vec3(0.0D, 1.0D, -PHI),
            new Vec3(PHI, 0.0D, -1.0D),
            new Vec3(PHI, 0.0D, 1.0D),
            new Vec3(-PHI, 0.0D, -1.0D),
            new Vec3(-PHI, 0.0D, 1.0D),
    };

    /** 棱：顶点下标对。原作就是这 27 条，方向无所谓，画线不关心顺序。 */
    private static final int[][] EDGES = {
            {0, 10}, {0, 11}, {2, 3}, {2, 4}, {2, 6}, {2, 10}, {2, 11},
            {1, 5}, {1, 7}, {1, 8}, {1, 9}, {3, 4}, {3, 6}, {3, 8}, {3, 9},
            {4, 5}, {4, 9}, {4, 11}, {5, 9}, {5, 11}, {6, 7}, {6, 8}, {6, 10},
            {7, 8}, {7, 10}, {8, 9}, {10, 11},
    };

    public StarBallRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(StarBallEntity entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                double camX, double camY, double camZ) {
        return entity.distanceToSqr(camX, camY, camZ) <= RENDER_DISTANCE_SQ
                && super.shouldRender(entity, frustum, camX, camY, camZ);
    }

    @Override
    public void render(StarBallEntity entity, float yaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffers, int light) {
        float time = entity.tickCount + partialTick;

        // 拖尾只在飞行时画。炸开之后位置冻结、轨迹点还在，继续画就会拖出一条
        // 停在原地的黑带子（半透明混合下纯黑是可见的），所以消散阶段整条不画。
        if (!entity.isDying()) {
            renderTrail(entity, time, poseStack, buffers);
        }

        // 消散阶段剩下的就是本体：线框按进度缩到零，收得干净。
        float scale = entity.isDying() ? 1.0F - entity.getDeathProgress() : 1.0F;
        if (scale <= 0.01F) {
            super.render(entity, yaw, partialTick, poseStack, buffers, light);
            return;
        }

        poseStack.pushPose();
        try {
            poseStack.mulPose(Axis.YP.rotationDegrees(yaw - 90.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(entity.getXRot()));
            poseStack.scale(scale, scale, scale);

            for (int layer = LAYER_COUNT - 1; layer >= 0; layer--) {
                renderIcosahedronLayer(poseStack, buffers, layer, time);
            }
        } finally {
            poseStack.popPose();
        }

        super.render(entity, yaw, partialTick, poseStack, buffers, light);
    }

    /** 一层线框：外三层各绕不同的组合轴旋转，越外层转得越快、越透明、越大。 */
    private void renderIcosahedronLayer(PoseStack poseStack, MultiBufferSource buffers, int layer, float time) {
        float speed = BASE_ROTATION_SPEED + layer * ROTATION_SPEED_INCREMENT;
        poseStack.pushPose();
        // 层与层之间是嵌套的，缺一层 pop 后面所有层都会跟着这层的旋转跑。
        try {
            switch (layer % 3) {
                case 0 -> {
                    poseStack.mulPose(Axis.YP.rotationDegrees(time * speed));
                    poseStack.mulPose(Axis.XP.rotationDegrees(time * speed * 0.7F));
                }
                case 1 -> {
                    poseStack.mulPose(Axis.XP.rotationDegrees(time * speed * 0.8F));
                    poseStack.mulPose(Axis.ZP.rotationDegrees(time * speed * 0.6F));
                }
                default -> {
                    poseStack.mulPose(Axis.ZP.rotationDegrees(time * speed * 0.9F));
                    poseStack.mulPose(Axis.YP.rotationDegrees(time * speed * 0.5F));
                }
            }

            renderIcosahedronFrame(poseStack, buffers, layer, time);
        } finally {
            poseStack.popPose();
        }
    }

    private void renderIcosahedronFrame(PoseStack poseStack, MultiBufferSource buffers, int layer, float time) {
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());

        float size = BASE_SIZE + layer * SIZE_INCREMENT;
        float pulse = size * (1.0F + PULSE_AMPLITUDE * Mth.sin(time * PULSE_SPEED + layer));
        float alpha = Math.max(0.1F, BASE_ALPHA - layer * ALPHA_DECREMENT);
        float norm = 1.0F / (float) Math.sqrt(1.0D + PHI * PHI);

        for (int edge = 0; edge < EDGES.length; edge++) {
            Vec3 a = VERTICES[EDGES[edge][0]];
            Vec3 b = VERTICES[EDGES[edge][1]];

            // 沿棱做一次双顶点渐变，颜色随时间和层号在星云紫之间循环。
            float phaseA = edgePhase(time, edge, layer);
            float phaseB = edgePhase(time, edge + 1, layer);
            float[] ca = nebula(phaseA);
            float[] cb = nebula(phaseB);

            writeLine(vc, poseStack, a, norm, pulse, ca, alpha);
            writeLine(vc, poseStack, b, norm, pulse, cb, alpha);
        }
    }

    private static float edgePhase(float time, int edge, int layer) {
        float phase = (time * 0.02F + edge * 0.1F + layer * 0.5F) % 1.0F;
        return (phase + 0.1F) % 1.0F;
    }

    private static void writeLine(VertexConsumer vc, PoseStack poseStack, Vec3 vertex, float norm,
                                  float scale, float[] rgb, float alpha) {
        vc.vertex(poseStack.last().pose(),
                        (float) (vertex.x * norm * scale),
                        (float) (vertex.y * norm * scale),
                        (float) (vertex.z * norm * scale))
                .color(rgb[0], rgb[1], rgb[2], alpha)
                .normal(poseStack.last().normal(), 0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    /** 星云紫：在两个端色之间来回插值（phase 0..1 走一个正弦周期）。 */
    private static float[] nebula(float phase) {
        float v = (Mth.sin(phase * (float) (Math.PI * 2.0D)) + 1.0F) * 0.5F;
        return new float[]{
                Mth.lerp(v, NEBULA_MIN[0], NEBULA_MAX[0]),
                Mth.lerp(v, NEBULA_MIN[1], NEBULA_MAX[1]),
                Mth.lerp(v, NEBULA_MIN[2], NEBULA_MAX[2])
        };
    }

    // ------------------------------------------------------------------ 拖尾

    private void renderTrail(StarBallEntity entity, float time, PoseStack poseStack, MultiBufferSource buffers) {
        List<Vec3> points = entity.getTrailPositions();
        if (points.size() < 3) {
            return;
        }

        // 第一个点丢掉（刚出生时和第二个点几乎重合，会拉出难看的长三角）。
        List<Vec3> trimmed = new ArrayList<>(points.size() - 1);
        for (int i = 1; i < points.size(); i++) {
            trimmed.add(points.get(i));
        }
        if (trimmed.size() < 2) {
            return;
        }

        Vec3 head = trimmed.get(trimmed.size() - 1);
        List<Vec3> dirs = new ArrayList<>(trimmed.size());
        for (Vec3 point : trimmed) {
            dirs.add(point.subtract(head));
        }

        boolean dying = entity.isDying();
        renderTrailStrip(dirs, dying, StarBallRenderTypes.TRAIL_A, LIGHT, time, poseStack, buffers);
        renderTrailStrip(dirs, dying, StarBallRenderTypes.TRAIL_B, LIGHT, time, poseStack, buffers);
        renderTrailCone(dirs, time, false, LIGHT, poseStack, buffers);
        renderTrailCone(dirs, time, true, LIGHT, poseStack, buffers);
    }

    /** 拖尾带子：沿轨迹铺两条互相正交的窄面，颜色沿轨迹流动。 */
    private void renderTrailStrip(List<Vec3> points, boolean dying, ResourceLocation target, int light,
                                  float time, PoseStack poseStack, MultiBufferSource buffers) {
        if (points.size() < 2) {
            return;
        }
        VertexConsumer vc = buffers.getBuffer(StarBallRenderTypes.additive(target));
        List<Vec3> dirs = StarBallTrail.smoothDirections(points);
        List<Vec3[]> perpSets = StarBallTrail.perpendicularSets(dirs, 2);
        int sets = perpSets.isEmpty() ? 0 : perpSets.get(0).length;
        for (int i = 0; i < sets; i++) {
            renderContinuousTrailPlane(points, perpSets, i, vc, poseStack.last().pose(),
                    poseStack.last().normal(), dying, light, time);
        }
    }

    private void renderContinuousTrailPlane(List<Vec3> points, List<Vec3[]> perpSets, int setIndex,
                                            VertexConsumer vc, org.joml.Matrix4f pose,
                                            org.joml.Matrix3f normal, boolean dying, int light, float time) {
        int segments = points.size() - 1;
        int subdivisions = 5;

        // 逐段细分，段与段之间共享采样点，缝就看不出来了。
        for (int seg = 0; seg < segments; seg++) {
            Vec3 a = points.get(seg);
            Vec3 b = points.get(seg + 1);
            Vec3 perpA = perpSets.get(seg)[setIndex];
            Vec3 perpB = perpSets.get(seg + 1)[setIndex];

            for (int s = 0; s < subdivisions; s++) {
                float t0 = s / (float) subdivisions;
                float t1 = (s + 1) / (float) subdivisions;

                Vec3 p0 = StarBallTrail.lerp(a, b, t0);
                Vec3 p1 = StarBallTrail.lerp(a, b, t1);

                float global0 = (seg + t0) / segments;
                float global1 = (seg + t1) / segments;

                float w0 = StarBallTrail.trailWidth(global0, 0.05F, TRAIL_WIDTH);
                float w1 = StarBallTrail.trailWidth(global1, 0.05F, TRAIL_WIDTH);

                float a0 = StarBallTrail.alpha(global0, dying) * 0.6F;
                float a1 = StarBallTrail.alpha(global1, dying) * 0.6F;

                float[] c0 = flowingColor(global0, time, dying);
                float[] c1 = flowingColor(global1, time, dying);

                StarBallTrail.vertex(vc, pose, normal, p0.add(perpA.scale(w0)), c0, a0, 0.0F, global0, light);
                StarBallTrail.vertex(vc, pose, normal, p1.add(perpB.scale(w1)), c1, a1, 0.0F, global1, light);
                StarBallTrail.vertex(vc, pose, normal, p1.subtract(perpB.scale(w1)), c1, a1, 1.0F, global1, light);
                StarBallTrail.vertex(vc, pose, normal, p0.subtract(perpA.scale(w0)), c0, a0, 1.0F, global0, light);
            }
        }
    }

    /** 拖尾锥：一颗尖头锥体，罩住轨迹末端，让「头部」看起来在发光。 */
    private void renderTrailCone(List<Vec3> points, float time, boolean glow, int light,
                                 PoseStack poseStack, MultiBufferSource buffers) {
        if (points.size() < 2) {
            return;
        }
        float length = glow ? 1.9F : 2.1F;
        float radius = glow ? 0.8F : 1.3F;
        int sides = glow ? 8 : 32;

        Vec3 last = points.get(points.size() - 1);
        Vec3 prev = points.get(points.size() - 2);
        Vec3 dir = last.subtract(prev);
        if (dir.lengthSqr() < 0.001D) {
            dir = points.size() >= 3
                    ? points.get(points.size() - 2).subtract(points.get(points.size() - 3))
                    : new Vec3(0.0D, 0.0D, 1.0D);
        }
        if (dir.lengthSqr() < 0.001D) {
            dir = new Vec3(0.0D, 0.0D, 1.0D);
        }
        dir = dir.normalize();

        Vec3 start = last.add(dir.scale(length * 0.3D));
        Vec3 tip = last.subtract(dir.scale(length * 0.7D));

        Vec3 perp = StarBallTrail.perpendicular(dir);
        Vec3 cross = dir.cross(perp).normalize();

        VertexConsumer vc = buffers.getBuffer(glow
                ? StarBallRenderTypes.glowTriangles(StarBallRenderTypes.CONE)
                : StarBallRenderTypes.glowQuads(StarBallRenderTypes.CONE));

        renderConeGeometry(vc, poseStack, start, tip, perp, cross, light, time, radius, sides);
    }

    private void renderConeGeometry(VertexConsumer vc, PoseStack poseStack, Vec3 start, Vec3 tip,
                                    Vec3 perp, Vec3 cross, int light, float time, float radius, int sides) {
        org.joml.Matrix4f pose = poseStack.last().pose();
        org.joml.Matrix3f normal = poseStack.last().normal();

        // 锥底一圈的采样点，锥尖单独一个顶点。
        Vec3[] ring = new Vec3[sides];
        for (int i = 0; i < sides; i++) {
            double angle = i * 2.0D * Math.PI / sides;
            ring[i] = start.add(perp.scale(Math.cos(angle) * radius))
                    .add(cross.scale(Math.sin(angle) * radius));
        }

        float[] tipColor = flowingColor(1.0F, time, false);
        StarBallTrail.vertex(vc, pose, normal, tip, tipColor, 1.0F, 0.5F, 1.0F, light);

        for (int i = 0; i < sides; i++) {
            Vec3 a = ring[i];
            Vec3 b = ring[(i + 1) % sides];
            float[] ca = flowingColor(0.7F, time, false);
            StarBallTrail.vertex(vc, pose, normal, a, ca, 0.0F, i / (float) sides, 0.0F, light);
            StarBallTrail.vertex(vc, pose, normal, b, ca, 0.0F, (i + 1) / (float) sides, 0.0F, light);
        }
    }

    /**
     * 流动色：沿轨迹把紫梦渐变推着走。
     *
     * @param t       轨迹进度 0（尾）..1（头）
     * @param time    世界时间（刻 + 插值）
     * @param dying   消散阶段整条黑掉，只留形状
     */
    private static float[] flowingColor(float t, float time, boolean dying) {
        if (dying) {
            return new float[]{0.0F, 0.0F, 0.0F};
        }
        float v = (t * 2.0F + time * 0.1F) % 1.0F;
        return StarBallTrail.gradient(v);
    }

    @Override
    public ResourceLocation getTextureLocation(StarBallEntity entity) {
        return null;
    }
}
