package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.entity.StarBurstEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 照搬 ArcaneVortex 的 VanShFantasyRenderer（1:1 移植，仅改类名与包名）。
 * 关键点：整份绘制只用一个顶点消费者 RenderType.lightning()（POSITION_COLOR / QUADS / 加法混合 / 不剔除），
 * 所有面都是四边形（renderQuad 把每个四边形正反各写一遍，共 4 个 quad、16 个顶点）。
 */
public class StarBurstRenderer extends EntityRenderer<StarBurstEntity> {
    private static final Vector3f ROYAL_PURPLE = new Vector3f(0.4F, 0.2F, 0.8F);
    private static final Vector3f DEEP_PURPLE = new Vector3f(0.3F, 0.1F, 0.6F);
    private static final Vector3f LAVENDER = new Vector3f(0.7F, 0.6F, 1.0F);
    private static final Vector3f WHITE_HIGHLIGHT = new Vector3f(1.0F, 1.0F, 1.0F);

    private static final int BIG_CUBE_COUNT = 15;
    private static final float RING_RADIUS = 7.0F;
    private static final float RING_TILT = 25.0F;
    private static final float RING_ROTATION_SPEED = 0.05F;
    private static final float BIG_CUBE_SIZE = 0.75F;
    private static final float BIG_CUBE_SELF_ROTATION_SPEED = 0.1F;
    private static final int SMALL_CUBE_COUNT = 5;
    private static final float SMALL_RING_RADIUS = 2.0F;
    private static final float SMALL_RING_ROTATION_SPEED = 0.15F;
    private static final float SMALL_CUBE_SIZE = 0.25F;
    private static final float SMALL_CUBE_SELF_ROTATION_SPEED = 0.25F;

    private static final float FADE_IN_TIME = 1.5F;
    private static final float FADE_OUT_TIME = 1.5F;
    private static final float STAY_TIME = 8.0F;

    private final float[] randomSeeds = new float[15];
    private final float[] tiltSeedsX = new float[15];
    private final float[] tiltSeedsZ = new float[15];

    public StarBurstRenderer(EntityRendererProvider.Context context) {
        super(context);
        for (int i = 0; i < 15; i++) {
            randomSeeds[i] = (float) Math.random() * 1000.0F;
            tiltSeedsX[i] = (float) Math.random() * 60.0F - 30.0F;
            tiltSeedsZ[i] = (float) Math.random() * 60.0F - 30.0F;
        }
    }

    @Override
    public ResourceLocation getTextureLocation(StarBurstEntity entity) {
        return null;
    }

    @Override
    public void render(StarBurstEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight) {
        float alpha = entity.getAlpha(partialTick);
        if (alpha <= 0.0F) {
            return;
        }
        float time = entity.getEAE() + partialTick;

        poseStack.pushPose();
        try {
            poseStack.mulPose(Axis.YP.rotation(0.1F));

            VertexConsumer consumer = buffers.getBuffer(RenderType.lightning());

            renderCenterCore(poseStack, consumer, alpha, time);
            renderBigCubeRing(poseStack, consumer, alpha, time, 5.0F, true, 25.0F, 6, 0.75F);
            renderBigCubeRing(poseStack, consumer, alpha, time, 8.0F, false, -30.0F, 15, 0.5F);
        } finally {
            poseStack.popPose();
        }

        super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight);
    }

    private void renderCenterCore(PoseStack poseStack, VertexConsumer consumer, float alpha, float time) {
        Matrix4f matrix = poseStack.last().pose();
        float baseRadius = 4.0F + Mth.sin(time * 3.0F) * 0.4F;
        float baseAlpha = alpha * (0.8F + Mth.sin(time * 4.0F) * 0.2F);

        for (int layer = 0; layer < 4; layer++) {
            float radius = (0.1F + (float) layer * 0.05F) * baseRadius;
            float layerAlpha = baseAlpha * (1.0F - (float) layer * 0.2F);
            Vector3f color;
            switch (layer) {
                case 0 -> color = new Vector3f(WHITE_HIGHLIGHT);
                case 1 -> color = new Vector3f(LAVENDER);
                case 2 -> color = new Vector3f(ROYAL_PURPLE);
                default -> color = new Vector3f(DEEP_PURPLE);
            }
            renderGlowingSphere(consumer, matrix, radius, color, layerAlpha, time);
        }
    }

    private void renderBigCubeRing(PoseStack poseStack, VertexConsumer consumer, float alpha, float time,
                                   float radius, boolean spawnSmall, float tilt, int count, float size) {
        poseStack.pushPose();
        try {
            poseStack.mulPose(Axis.XP.rotationDegrees(tilt));
            poseStack.mulPose(Axis.YP.rotation(time * RING_ROTATION_SPEED));

            for (int i = 0; i < count; i++) {
                poseStack.pushPose();
                try {
                    float angle = (float) i / (float) count * ((float) Math.PI * 2F);
                    float x = radius * Mth.cos(angle);
                    float z = radius * Mth.sin(angle);
                    poseStack.translate(x, 0.0F, z);

                    float spin = time * BIG_CUBE_SELF_ROTATION_SPEED + (float) i * 0.5F;
                    poseStack.mulPose(Axis.YP.rotation(spin));
                    poseStack.mulPose(Axis.XP.rotation(spin * 0.7F));
                    poseStack.mulPose(Axis.ZP.rotation(spin * 0.3F));

                    float pulse = 1.0F + Mth.sin(time * 2.0F + (float) i) * 0.1F;
                    float cubeSize = size * pulse;
                    Vector3f color = getRandomCubeColor(i, time);
                    float cubeAlpha = alpha * (0.7F + Mth.sin(time * 3.0F + (float) i * 0.3F) * 0.3F);

                    renderCube(poseStack, consumer, cubeSize, color, cubeAlpha);

                    if (spawnSmall) {
                        renderSmallCubeRing(poseStack, consumer, alpha, time, i);
                    }
                } finally {
                    poseStack.popPose();
                }
            }
        } finally {
            poseStack.popPose();
        }
    }

    private void renderSmallCubeRing(PoseStack poseStack, VertexConsumer consumer, float alpha, float time, int index) {
        poseStack.pushPose();
        try {
            poseStack.mulPose(Axis.XP.rotationDegrees(tiltSeedsX[index]));
            poseStack.mulPose(Axis.ZP.rotationDegrees(tiltSeedsZ[index]));
            poseStack.mulPose(Axis.YP.rotation(time * SMALL_RING_ROTATION_SPEED + (float) index * 0.2F));

            for (int j = 0; j < SMALL_CUBE_COUNT; j++) {
                poseStack.pushPose();
                try {
                    float angle = (float) j / (float) SMALL_CUBE_COUNT * ((float) Math.PI * 2F);
                    float x = SMALL_RING_RADIUS * Mth.cos(angle);
                    float z = SMALL_RING_RADIUS * Mth.sin(angle);
                    poseStack.translate(x, 0.0F, z);

                    float spin = time * SMALL_CUBE_SELF_ROTATION_SPEED + (float) (index * j);
                    poseStack.mulPose(Axis.YP.rotation(spin));
                    poseStack.mulPose(Axis.XP.rotation(spin * 1.3F));
                    poseStack.mulPose(Axis.ZP.rotation(spin * 0.8F));

                    float pulse = 1.0F + Mth.sin(time * 4.0F + (float) index + (float) j) * 0.15F;
                    float cubeSize = SMALL_CUBE_SIZE * pulse;
                    Vector3f color = getSmallCubeColor(index, j, time);
                    float cubeAlpha = alpha * (0.6F + Mth.sin(time * 5.0F + (float) (index * j)) * 0.4F);

                    renderCube(poseStack, consumer, cubeSize, color, cubeAlpha);
                } finally {
                    poseStack.popPose();
                }
            }
        } finally {
            poseStack.popPose();
        }
    }

    private Vector3f getRandomCubeColor(int index, float time) {
        float seed = randomSeeds[index];
        float phase = seed + time * (0.1F + seed % 1.0F * 0.2F);
        float pick = Mth.sin(phase) * 0.5F + 0.5F;
        float jitterX = Mth.cos(phase * 1.3F) * 0.5F + 0.5F;
        float jitterY = Mth.sin(phase * 0.7F) * 0.5F + 0.5F;

        Vector3f color;
        if (pick < 0.25F) {
            color = new Vector3f(DEEP_PURPLE);
        } else if (pick < 0.5F) {
            color = new Vector3f(ROYAL_PURPLE);
        } else if (pick < 0.75F) {
            color = new Vector3f(LAVENDER);
        } else {
            color = new Vector3f(WHITE_HIGHLIGHT);
        }

        color.x += (jitterX - 0.5F) * 0.2F;
        color.y += (jitterY - 0.5F) * 0.2F;
        color.z += (pick - 0.5F) * 0.2F;
        color.x = Mth.clamp(color.x, 0.1F, 1.0F);
        color.y = Mth.clamp(color.y, 0.1F, 1.0F);
        color.z = Mth.clamp(color.z, 0.3F, 1.0F);
        return color;
    }

    private Vector3f getSmallCubeColor(int index, int sub, float time) {
        float seed = randomSeeds[index] + (float) (sub * 100);
        float phase = seed + time * 0.3F;
        float dim = Mth.sin(phase) * 0.3F + 0.7F;
        Vector3f base = getRandomCubeColor(index, time);
        Vector3f color = new Vector3f(base.x * dim + 0.2F, base.y * dim + 0.1F, base.z * dim + 0.3F);
        color.x = Mth.clamp(color.x, 0.2F, 1.0F);
        color.y = Mth.clamp(color.y, 0.1F, 1.0F);
        color.z = Mth.clamp(color.z, 0.4F, 1.0F);
        return color;
    }

    private void renderCube(PoseStack poseStack, VertexConsumer consumer, float size, Vector3f color, float alpha) {
        Matrix4f matrix = poseStack.last().pose();

        Vector3f[] corners = new Vector3f[] {
                new Vector3f(-size, -size, -size),
                new Vector3f(size, -size, -size),
                new Vector3f(size, size, -size),
                new Vector3f(-size, size, -size),
                new Vector3f(-size, -size, size),
                new Vector3f(size, -size, size),
                new Vector3f(size, size, size),
                new Vector3f(-size, size, size)
        };

        int[][] faces = new int[][] {
                {0, 1, 2, 3},
                {4, 7, 6, 5},
                {0, 4, 5, 1},
                {3, 2, 6, 7},
                {0, 3, 7, 4},
                {1, 5, 6, 2}
        };

        for (int[] face : faces) {
            renderQuad(consumer, matrix, corners[face[0]], corners[face[1]], corners[face[2]], corners[face[3]],
                    color, alpha * 0.6F);
        }

        Vector3f edgeColor = new Vector3f(color.x * 1.2F, color.y * 1.2F, color.z * 1.2F);
        renderCubeEdges(consumer, matrix, corners, edgeColor, alpha);
    }

    private void renderCubeEdges(VertexConsumer consumer, Matrix4f matrix, Vector3f[] corners, Vector3f color,
                                 float alpha) {
        int[][] edges = new int[][] {
                {0, 1}, {1, 2}, {2, 3}, {3, 0},
                {4, 5}, {5, 6}, {6, 7}, {7, 4},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}
        };

        for (int[] edge : edges) {
            renderLine(consumer, matrix, corners[edge[0]], corners[edge[1]], color, alpha);
        }
    }

    private void renderLine(VertexConsumer consumer, Matrix4f matrix, Vector3f from, Vector3f to, Vector3f color,
                            float alpha) {
        float halfWidth = 0.01F;
        Vector3f dir = new Vector3f(to).sub(from);
        Vector3f offset = new Vector3f(dir.z, 0.0F, -dir.x).normalize().mul(halfWidth);
        Vector3f a = new Vector3f(from).add(offset);
        Vector3f b = new Vector3f(from).sub(offset);
        Vector3f c = new Vector3f(to).sub(offset);
        Vector3f d = new Vector3f(to).add(offset);
        renderQuad(consumer, matrix, a, b, c, d, color, alpha);
    }

    private void renderGlowingSphere(VertexConsumer consumer, Matrix4f matrix, float radius, Vector3f color,
                                     float alpha, float time) {
        int segments = 12;
        for (int lon = 0; lon < segments; lon++) {
            for (int lat = 0; lat < segments; lat++) {
                float lon0 = (float) lon / (float) segments * ((float) Math.PI * 2F);
                float lon1 = (float) (lon + 1) / (float) segments * ((float) Math.PI * 2F);
                float lat0 = (float) lat / (float) segments * (float) Math.PI;
                float lat1 = (float) (lat + 1) / (float) segments * (float) Math.PI;

                Vector3f a = sphericalToCartesian(radius, lon0, lat0);
                Vector3f b = sphericalToCartesian(radius, lon1, lat0);
                Vector3f c = sphericalToCartesian(radius, lon1, lat1);
                Vector3f d = sphericalToCartesian(radius, lon0, lat1);
                renderQuad(consumer, matrix, a, b, c, d, color, alpha);
            }
        }
    }

    /** 与原作一致：每个四边形正反各写一遍（a-b-c、a-c-d 及其反绕向），共 4 个 quad、16 个顶点。 */
    private void renderQuad(VertexConsumer consumer, Matrix4f matrix, Vector3f a, Vector3f b, Vector3f c, Vector3f d,
                            Vector3f color, float alpha) {
        addVertex(consumer, matrix, a, color, alpha);
        addVertex(consumer, matrix, b, color, alpha);
        addVertex(consumer, matrix, c, color, alpha);
        addVertex(consumer, matrix, a, color, alpha);

        addVertex(consumer, matrix, a, color, alpha);
        addVertex(consumer, matrix, c, color, alpha);
        addVertex(consumer, matrix, d, color, alpha);
        addVertex(consumer, matrix, a, color, alpha);

        addVertex(consumer, matrix, a, color, alpha);
        addVertex(consumer, matrix, c, color, alpha);
        addVertex(consumer, matrix, b, color, alpha);
        addVertex(consumer, matrix, a, color, alpha);

        addVertex(consumer, matrix, a, color, alpha);
        addVertex(consumer, matrix, d, color, alpha);
        addVertex(consumer, matrix, c, color, alpha);
        addVertex(consumer, matrix, a, color, alpha);
    }

    private void addVertex(VertexConsumer consumer, Matrix4f matrix, Vector3f pos, Vector3f color, float alpha) {
        consumer.vertex(matrix, pos.x, pos.y, pos.z)
                .color(color.x, color.y, color.z, alpha)
                .uv(0.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(240, 240)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    private Vector3f sphericalToCartesian(float radius, float lon, float lat) {
        return new Vector3f(
                radius * Mth.sin(lat) * Mth.cos(lon),
                radius * Mth.cos(lat),
                radius * Mth.sin(lat) * Mth.sin(lon));
    }
}
