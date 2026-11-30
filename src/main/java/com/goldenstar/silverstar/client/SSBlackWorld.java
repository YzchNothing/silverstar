package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * 全屏"世界变黑再恢复"。
 *
 * <p><b>逐行照搬</b>秘法涡流的 {@code SkyRipperArrowDeadEffect0Renderer#render}（作者 Luoee 已授权）：
 * 取当前画面的颜色纹理与深度纹理，用 yaw/pitch/投影矩阵和中心点重建出屏幕像素对应的世界方向，
 * 围着中心点把画面压黑并留一圈光。曲线也照抄——前 0.25 秒全黑、后 0.75 秒淡出，一共 1 秒。</p>
 *
 * <p>和原作唯一的差别：原作是挂在一个 3 秒寿命的纯表现实体上、在实体渲染阶段画的；
 * 我们不生成那个实体，改在 {@code AFTER_LEVEL} 阶段画（优先级最高，必须排在光幕前面，
 * 否则光幕也会被一起压黑）。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT)
public final class SSBlackWorld {

    /** 总时长（秒）。原作：渲染器只在前 1 秒里画，实体本身活 3 秒。 */
    private static final float DURATION = 1.0F;
    /** 前 0.25 秒：全黑且光圈从 1 收到 0。 */
    private static final float LIGHT_FADE = 0.25F;

    private static Vec3 center = Vec3.ZERO;
    private static long startNanos = -1L;

    private SSBlackWorld() {
    }

    /** 客户端：以 {@code at} 为中心播一次。重复调用会重新起算。 */
    public static void start(Vec3 at) {
        center = at;
        startNanos = System.nanoTime();
    }

    public static boolean isActive() {
        return startNanos >= 0L;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        if (startNanos < 0L) {
            return;
        }
        float elapsed = (System.nanoTime() - startNanos) / 1.0E9F;
        if (elapsed > DURATION) {
            startNanos = -1L;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        ShaderInstance shader = SSWorldShaders.blackWorld();
        if (shader == null) {
            return;
        }

        float lightIntensity = elapsed < LIGHT_FADE ? 1.0F - elapsed / LIGHT_FADE : 0.0F;
        float effectAlpha;
        if (elapsed < LIGHT_FADE) {
            effectAlpha = 1.0F;
        } else {
            effectAlpha = 1.0F - (elapsed - LIGHT_FADE) / (DURATION - LIGHT_FADE);
        }
        effectAlpha = Mth.clamp(effectAlpha, 0.0F, 1.0F);

        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        Matrix4f inverseProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        inverseProjection.invert();
        Matrix4f pose = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f modelView = new Matrix4f(pose);
        modelView.translate((float) -(center.x - cameraPos.x),
                (float) -(center.y - cameraPos.y),
                (float) -(center.z - cameraPos.z));
        Matrix4f inverseModelView = new Matrix4f(modelView);
        inverseModelView.invert();

        RenderTarget target = mc.getMainRenderTarget();
        int depthTexture = target.getDepthTextureId();
        int colorTexture = target.getColorTextureId();

        RenderSystem.setShader(() -> shader);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA);

        shader.setSampler("DepthSampler", depthTexture);
        shader.setSampler("ColorSampler", colorTexture);
        setUniform1(shader, "yaw", camera.getYRot() * 2.0F * (float) Math.PI / 360.0F);
        setUniform1(shader, "pitch", -camera.getXRot() * 2.0F * (float) Math.PI / 360.0F);
        setUniform2(shader, "screenSize", target.width, target.height);
        setUniform1(shader, "time", ((float) mc.level.getGameTime() + event.getPartialTick()) / 400.0F);
        setUniformMatrix(shader, "projectionMatrix", inverseProjection);
        setUniformMatrix(shader, "modelViewMatrix", inverseModelView);
        setUniform3(shader, "cameraPos", (float) cameraPos.x, (float) cameraPos.y, (float) cameraPos.z);
        setUniform3(shader, "projectilePos", (float) center.x, (float) center.y, (float) center.z);
        setUniform1(shader, "lightIntensity", lightIntensity);
        setUniform1(shader, "effectAlpha", effectAlpha);

        drawFullscreenQuadPosition();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        shader.clear();
    }

    private static void setUniform1(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    private static void setUniform2(ShaderInstance shader, String name, float x, float y) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(x, y);
        }
    }

    private static void setUniform3(ShaderInstance shader, String name, float x, float y, float z) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(x, y, z);
        }
    }

    private static void setUniformMatrix(ShaderInstance shader, String name, Matrix4f value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    /** 照搬 {@code Helper.drawFullscreenQuadPosition()}：正交投影下画一块铺满屏幕的四边形。 */
    private static void drawFullscreenQuadPosition() {
        Matrix4f previousProjection = RenderSystem.getProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(-1.0F, 1.0F, -1.0F, 1.0F, -1.0F, 1.0F),
                VertexSorting.ORTHOGRAPHIC_Z);
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        // 投影、ModelView、顶点构建、绘制全部锁在同一个 try 里：
        // 这里任何一步抛异常（缓冲在驱动那边炸、着色器没了），都必须把两套矩阵还原，
        // 否则后面整帧的世界都用正交投影＋单位视图矩阵画，画面直接糊成一片。
        try {
            modelViewStack.setIdentity();
            RenderSystem.applyModelViewMatrix();
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.vertex(-1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, -1.0D, 0.0D).endVertex();
            buffer.vertex(1.0D, 1.0D, 0.0D).endVertex();
            buffer.vertex(-1.0D, 1.0D, 0.0D).endVertex();
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            modelViewStack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }
}
