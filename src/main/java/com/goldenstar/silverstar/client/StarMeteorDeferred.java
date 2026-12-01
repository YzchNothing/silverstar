package com.goldenstar.silverstar.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 星陨拖尾的「晚一趟」队列。
 *
 * <p><b>为什么需要它：</b>{@link MeteorRenderer} 的拖尾走的是我们自己的核心着色器
 * （{@code cosmic_neo_meteor}，见 {@link StarMeteorRenderTypes}）。开着光影（Iris / Oculus）时，
 * Iris 在世界渲染阶段把着色器程序换成了它自己的管线，<b>模组自带的核心着色器在那一趟里画不出来</b>——
 * 表现就是拖尾整个消失，而同一批的立方体还在（它们用原版闪电着色器，Iris 认得）。
 * 这和刀身星空是同一个病，解法也一样：世界渲染那段先只记下来，等 Iris 合成完
 * （{@code RenderLevelStageEvent.AFTER_LEVEL}）再把几何补画上去。</p>
 *
 * <p><b>为什么记「实体 + 位姿」而不是顶点：</b>拖尾的几何每帧按实体位置现算
 * （{@link MeteorRenderer#renderTrail}），存顶点等于复制一整条带子；记下实体与它当时的位姿矩阵，
 * 重放时再调一次同一个方法，几何天然一致。同一帧内实体位置不会再动，所以重放画出来的就是这一帧该有的样子。</p>
 *
 * <p>重放期间用 {@link #isReplaying()} 挡住 {@link MeteorRenderer} 的再次记录，避免自己排自己。</p>
 */
final class StarMeteorDeferred {

    /** 一条待画的拖尾：实体、这一帧的插值量、以及实体渲染器拿到的那份位姿（已含相机变换）。 */
    private record Pending(Entity entity, float partialTick, Matrix4f pose) {
    }

    private static final List<Pending> PENDING = new ArrayList<>();
    private static boolean replaying;

    private StarMeteorDeferred() {
    }

    /** 记下一条待画的拖尾。位姿要复制一份——PoseStack 里那个矩阵每帧都会被复用。 */
    static void record(Entity entity, float partialTick, Matrix4f pose) {
        PENDING.add(new Pending(entity, partialTick, new Matrix4f(pose)));
    }

    static boolean isReplaying() {
        return replaying;
    }

    static boolean hasPending() {
        return !PENDING.isEmpty();
    }

    static void clear() {
        PENDING.clear();
    }

    /**
     * 在世界渲染之后把这一帧记下的拖尾画出来。
     *
     * <p>投影矩阵由调用方先设好（{@code StarDeferred.onStage} 已按当前帧设过一次）；这里只把 modelview
     * 清成单位阵——记录的位姿矩阵里已经含了相机变换，不清会被再乘一次，整条带子飞到几十格外去。</p>
     */
    static void replay(Minecraft mc) {
        if (PENDING.isEmpty()) {
            return;
        }
        replaying = true;
        PoseStack poseStack = new PoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        var mv = RenderSystem.getModelViewStack();
        mv.pushPose();
        try {
            mv.last().pose().identity();
            RenderSystem.applyModelViewMatrix();
            for (Pending pending : PENDING) {
                EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().getRenderer(pending.entity());
                if (!(renderer instanceof MeteorRenderer<?> meteor)) {
                    continue;
                }
                poseStack.last().pose().set(pending.pose());
                poseStack.last().normal().set(new Matrix3f(pending.pose()).invert().transpose());
                replayOne(meteor, pending, poseStack, buffers);
            }
            buffers.endBatch();
        } finally {
            PENDING.clear();
            replaying = false;
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 泛型擦一下：{@code replayTrail} 的参数类型是具体实体，这里只用到它的擦除签名。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void replayOne(MeteorRenderer meteor, Pending pending, PoseStack poseStack,
                                  MultiBufferSource buffers) {
        meteor.replayTrail(pending.entity(), pending.partialTick(), poseStack, buffers);
    }
}
