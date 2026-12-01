package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.entity.MeteorTrail;
import com.goldenstar.silverstar.entity.MeteorVisual;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 星陨系列（主箭 + 雨点）共用的渲染：一条渐细的拖尾带子 ＋ 几颗同心旋转的星云立方。
 *
 * <p>照抄秘法涡流的 {@code NebulaBowArrowLowRenderer} / {@code NebulaBowArrowRenderer}（作者 Luoee 已授权）。
 * 两个 RenderType 定义在 {@link StarMeteorRenderTypes}，参数逐条按原作：拖尾走 cosmic 着色器的三角带，
 * 立方体走原版闪电着色器。</p>
 *
 * <p>顶点格式是 {@code POSITION_COLOR_NORMAL}（原作 {@code f_166851_}），拖尾与立方体都只写
 * pos + color + normal——<b>没有 UV、没有 uv2</b>，跟原作写法一致。</p>
 *
 * <p>主箭和雨点的差别只在四个数：头宽（0.6 对 0.2）、立方体个数（5 对 3）、基础边长（0.9 对 0.3）、
 * 每颗的递减量（0.15 对 0.05），都由构造器传进来。</p>
 */
public class MeteorRenderer<T extends Entity & MeteorVisual> extends EntityRenderer<T> {

    private static final int TRAIL_SUBDIVISIONS = 4;
    private static final int TRAIL_HEAD_R = 190;
    private static final int TRAIL_HEAD_G = 255;
    private static final int TRAIL_HEAD_B = 255;
    private static final int TRAIL_TAIL_R = 0;
    private static final int TRAIL_TAIL_G = 150;
    private static final int TRAIL_TAIL_B = 170;
    private static final float TRAIL_HEAD_ALPHA = 0.75F;

    private final float trailHeadWidth;
    private final int cubeCount;
    private final float cubeBaseSize;
    private final float cubeSizeStep;

    public MeteorRenderer(EntityRendererProvider.Context context,
                          float trailHeadWidth, int cubeCount, float cubeBaseSize, float cubeSizeStep) {
        super(context);
        this.trailHeadWidth = trailHeadWidth;
        this.cubeCount = cubeCount;
        this.cubeBaseSize = cubeBaseSize;
        this.cubeSizeStep = cubeSizeStep;
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        super.render(entity, yaw, partialTick, poseStack, buffers, light);

        float death = entity.meteorDeathProgress(partialTick);
        Vec3 at = new Vec3(
                Mth.lerp(partialTick, entity.xOld, entity.getX()),
                Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ()));
        float fade = distanceFade((float) at.distanceTo(this.entityRenderDispatcher.camera.getPosition()));
        if (fade < 0.001F) {
            return;
        }

        // 拖尾用的是我们自己的核心着色器：开着光影时 Iris 在世界那一趟把它顶掉，画了也看不见
        // （立方体用原版闪电着色器，不受影响）。所以光影下只记下来，等 StarDeferred.onStage 在 Iris 合成之后（AFTER_LEVEL）补画。
        if (StarOverlay.shaderPackActive() && !StarMeteorDeferred.isReplaying()) {
            StarMeteorDeferred.record(entity, partialTick, poseStack.last().pose());
        } else {
            this.renderTrail(entity, partialTick, poseStack, buffers, death, fade);
        }
        this.renderCubes(entity, partialTick, poseStack, buffers, death, fade);

        // 原作在这之后立刻 endBatch()：带子的 uniform 是全局的，不在这刷掉会被后面的绘制复用。
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            source.endBatch();
        }
    }

    /**
     * 重放用入口：{@link StarMeteorDeferred} 在 {@code AFTER_LEVEL} 调回来，只补这一条拖尾
     * （立方体已经在世界那一趟画过了，不能重复画）。参数与 {@link #render} 同一帧捕获，
     * 所以重算出来的淡出与距离衰减跟当时一致。
     */
    void replayTrail(T entity, float partialTick, PoseStack poseStack, MultiBufferSource buffers) {
        float death = entity.meteorDeathProgress(partialTick);
        Vec3 at = new Vec3(
                Mth.lerp(partialTick, entity.xOld, entity.getX()),
                Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ()));
        float fade = distanceFade((float) at.distanceTo(this.entityRenderDispatcher.camera.getPosition()));
        if (fade < 0.001F) {
            return;
        }
        this.renderTrail(entity, partialTick, poseStack, buffers, death, fade);
    }

    /** 原作 {@code shouldRender}：距离平方 < 65536（256 格），不看视锥。 */
    @Override
    public boolean shouldRender(T entity, Frustum frustum, double camX, double camY, double camZ) {
        double dx = entity.getX() - camX;
        double dy = entity.getY() - camY;
        double dz = entity.getZ() - camZ;
        return dx * dx + dy * dy + dz * dz < 65536.0D;
    }

    /** 原作 {@code Helper.calculateDistanceFade}：0.5 格内全透明、0.5~1.5 格线性、1.5 格外满值，只为防带子糊在镜头上，不是「远一点就淡掉」。 */
    private static float distanceFade(float distance) {
        if (distance <= 0.5F) {
            return 0.0F;
        }
        return distance >= 1.5F ? 1.0F : (distance - 0.5F);
    }

    private void renderTrail(T entity, float partialTick, PoseStack poseStack,
                             MultiBufferSource buffers, float death, float fade) {
        MeteorTrail trail = entity.meteorTrail();
        if (!trail.isInitialized()) {
            return;
        }
        List<Vec3> now = trail.points();
        List<Vec3> prev = trail.previous();
        if (now.size() < 2 || prev.size() != now.size()) {
            return;
        }

        List<Vec3> points = new ArrayList<>(now.size());
        for (int i = 0; i < now.size(); i++) {
            points.add(StarBallTrail.lerp(prev.get(i), now.get(i), partialTick));
        }

        // 头几个点重合时（刚生成）跳过，免得画出一堆零长度片。
        int valid = 1;
        for (int i = 1; i < points.size() && points.get(i).distanceToSqr(points.get(i - 1)) > 1.0E-4D; i++) {
            valid = i + 1;
        }
        if (valid < 2) {
            return;
        }

        List<Vec3> sampled = new ArrayList<>();
        for (int i = 0; i < valid - 1; i++) {
            Vec3 a = points.get(i);
            Vec3 b = points.get(i + 1);
            for (int s = 0; s < TRAIL_SUBDIVISIONS; s++) {
                sampled.add(StarBallTrail.lerp(a, b, (float) s / TRAIL_SUBDIVISIONS));
            }
        }
        sampled.add(points.get(valid - 1));
        if (sampled.size() < 2) {
            return;
        }

        float shrink = 1.0F - death * death;
        float alphaScale = (1.0F - death) * fade;

        // 顶点坐标必须是「相对实体」的：poseStack 已经被 dispatcher 平移到了实体身上，
        // 直接塞世界坐标会被再平移一次，整条带子飞到几十格外去（原作在这里减的就是实体位置）。
        Vec3 base = new Vec3(
                Mth.lerp(partialTick, entity.xOld, entity.getX()),
                Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ()));
        Vec3 cameraPos = this.entityRenderDispatcher.camera.getPosition();

        var pose = poseStack.last();
        Matrix4f matrix = pose.pose();
        Matrix3f normal = pose.normal();
        VertexConsumer vc = buffers.getBuffer(StarMeteorRenderTypes.trail());

        int last = sampled.size() - 1;
        for (int i = 0; i < last; i++) {
            float t0 = (float) i / last;
            float t1 = (float) (i + 1) / last;
            Vec3 a = sampled.get(i);
            Vec3 b = sampled.get(i + 1);
            Vec3 dir = b.subtract(a);
            if (dir.lengthSqr() < 1.0E-8D) {
                continue;
            }
            dir = dir.normalize();

            // 侧向量 = 方向 × 指向镜头的向量（原作写法），这样带子永远侧对镜头，不会变成一条线。
            Vec3 mid = a.add(b).scale(0.5D);
            Vec3 toCam = cameraPos.subtract(mid).normalize();
            Vec3 side = dir.cross(toCam).normalize();
            if (side.lengthSqr() < 1.0E-6D) {
                side = dir.cross(new Vec3(0.0D, 1.0D, 0.0D));
                if (side.lengthSqr() < 1.0E-6D) {
                    side = dir.cross(new Vec3(1.0D, 0.0D, 0.0D));
                }
                side = side.normalize();
            }

            float width0 = this.trailHeadWidth * (1.0F - t0 * t0) * shrink;
            float width1 = this.trailHeadWidth * (1.0F - t1 * t1) * shrink;
            int r0 = (int) Mth.lerp(t0, TRAIL_HEAD_R, TRAIL_TAIL_R);
            int g0 = (int) Mth.lerp(t0, TRAIL_HEAD_G, TRAIL_TAIL_G);
            int b0 = (int) Mth.lerp(t0, TRAIL_HEAD_B, TRAIL_TAIL_B);
            int r1 = (int) Mth.lerp(t1, TRAIL_HEAD_R, TRAIL_TAIL_R);
            int g1 = (int) Mth.lerp(t1, TRAIL_HEAD_G, TRAIL_TAIL_G);
            int b1 = (int) Mth.lerp(t1, TRAIL_HEAD_B, TRAIL_TAIL_B);
            int a0 = (int) (Mth.lerp(t0, TRAIL_HEAD_ALPHA, 0.0F) * alphaScale * 255.0F);
            int a1 = (int) (Mth.lerp(t1, TRAIL_HEAD_ALPHA, 0.0F) * alphaScale * 255.0F);

            float ax = (float) (a.x - base.x);
            float ay = (float) (a.y - base.y);
            float az = (float) (a.z - base.z);
            float bx = (float) (b.x - base.x);
            float by = (float) (b.y - base.y);
            float bz = (float) (b.z - base.z);
            float sx = (float) side.x;
            float sy = (float) side.y;
            float sz = (float) side.z;

            // TRIANGLES 模式：一段带子就是两个三角形、六个顶点（原作也是写六个）。
            trailVertex(vc, matrix, normal, ax + sx * width0, ay + sy * width0, az + sz * width0, r0, g0, b0, a0);
            trailVertex(vc, matrix, normal, ax - sx * width0, ay - sy * width0, az - sz * width0, r0, g0, b0, a0);
            trailVertex(vc, matrix, normal, bx + sx * width1, by + sy * width1, bz + sz * width1, r1, g1, b1, a1);
            trailVertex(vc, matrix, normal, ax - sx * width0, ay - sy * width0, az - sz * width0, r0, g0, b0, a0);
            trailVertex(vc, matrix, normal, bx - sx * width1, by - sy * width1, bz - sz * width1, r1, g1, b1, a1);
            trailVertex(vc, matrix, normal, bx + sx * width1, by + sy * width1, bz + sz * width1, r1, g1, b1, a1);
        }
    }

    private void renderCubes(T entity, float partialTick, PoseStack poseStack,
                             MultiBufferSource buffers, float death, float fade) {
        float time = (entity.tickCount + partialTick) * 0.1F;
        poseStack.pushPose();
        // 实体渲染器拿到的这条栈就是世界渲染那条，外面每帧都要查它是否配平；
        // 中间任何一步抛异常都不能把这一层留在栈上。
        try {
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(time * 20.0F));
            poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(time * 15.0F));
            poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(time * 10.0F));

            VertexConsumer vc = buffers.getBuffer(StarMeteorRenderTypes.cube());
            var pose = poseStack.last();
            Matrix4f matrix = pose.pose();
            Matrix3f normal = pose.normal();

            float shrink = 1.0F - death * death;
            float fadeOut = 1.0F - death;

            for (int i = 0; i < this.cubeCount; i++) {
                float size = (this.cubeBaseSize - (float) i * this.cubeSizeStep) * shrink;
                if (size <= 0.0F) {
                    continue;
                }
                float k = (float) i / this.cubeCount;
                int r = (int) Mth.lerp(k, 0.0F, 90.0F);
                int g = (int) Mth.lerp(k, 230.0F, 200.0F);
                int b = (int) Mth.lerp(k, 255.0F, 220.0F);
                float alpha = (0.6F - k * 0.1F) * fadeOut * fade;

                cube(vc, matrix, normal, size, r / 255.0F, g / 255.0F, b / 255.0F, alpha);
            }
        } finally {
            poseStack.popPose();
        }
    }

    /** 一个立方体的六个面，每个面两个三角形。 */
    private static void cube(VertexConsumer vc, Matrix4f m, Matrix3f n,
                             float s, float r, float g, float b, float a) {
        // +Z
        face(vc, m, n, r, g, b, a, -s, -s, s, s, -s, s, s, s, s, -s, s, s);
        // -Z
        face(vc, m, n, r, g, b, a, s, -s, -s, -s, -s, -s, -s, s, -s, s, s, -s);
        // +Y
        face(vc, m, n, r, g, b, a, -s, s, s, s, s, s, s, s, -s, -s, s, -s);
        // -Y
        face(vc, m, n, r, g, b, a, -s, -s, -s, s, -s, -s, s, -s, s, -s, -s, s);
        // +X
        face(vc, m, n, r, g, b, a, s, -s, s, s, -s, -s, s, s, -s, s, s, s);
        // -X
        face(vc, m, n, r, g, b, a, -s, -s, -s, -s, -s, s, -s, s, s, -s, s, -s);
    }

    private static void face(VertexConsumer vc, Matrix4f m, Matrix3f n,
                             float r, float g, float b, float a,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3) {
        tri(vc, m, n, r, g, b, a, x0, y0, z0, x1, y1, z1, x2, y2, z2);
        tri(vc, m, n, r, g, b, a, x0, y0, z0, x2, y2, z2, x3, y3, z3);
    }

    private static void tri(VertexConsumer vc, Matrix4f m, Matrix3f n,
                            float r, float g, float b, float a,
                            float x0, float y0, float z0,
                            float x1, float y1, float z1,
                            float x2, float y2, float z2) {
        vertex(vc, m, n, r, g, b, a, x0, y0, z0);
        vertex(vc, m, n, r, g, b, a, x1, y1, z1);
        vertex(vc, m, n, r, g, b, a, x2, y2, z2);
    }

    /**
     * 拖尾顶点：原作只写
     * {@code vertex(matrix,x,y,z).color(r,g,b,a).normal(matrix3,nx,ny,nz).endVertex()}，
     * 格式是 POSITION_COLOR_NORMAL，多写 uv 会直接抛异常。颜色是 0~255 的整数。
     */
    private static void trailVertex(VertexConsumer vc, Matrix4f m, Matrix3f n,
                                    float x, float y, float z, int r, int g, int b, int a) {
        vc.vertex(m, x, y, z)
                .color(r, g, b, a)
                .normal(n, 0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    /** 立方体顶点：同样是 POSITION_COLOR_NORMAL，只写 pos + color + normal。 */
    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n,
                               float r, float g, float b, float a,
                               float x, float y, float z) {
        vc.vertex(m, x, y, z)
                .color(r, g, b, a)
                .normal(n, 0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return null;
    }
}
