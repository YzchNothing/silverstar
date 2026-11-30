package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import mods.flammpfeil.slashblade.client.renderer.model.obj.Face;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * 光影下把星空层"记下来、晚一步再画"的排队处。
 *
 * <p><b>为什么要排队：</b>开着光影时，Iris 在世界渲染期间把颜色写入关掉了
 * （{@code glColorMask(0,0,0,0)}），那一刻画什么都落不到屏幕上。
 * 它做完最后的合成才放开，也就是 {@code AFTER_LEVEL}。</p>
 *
 * <p><b>怎么保证位置不歪：</b>原版渲染器算好的位姿（{@code PoseStack} 里的矩阵）原样记下来，
 * 重放时直接在单位视图矩阵下乘这份位姿，顶点仍由同一个模型（{@code WavefrontObject}）生成。</p>
 *
 * <p><b>视图矩阵保持单位阵。</b>原版把相机旋转写进了 {@code PoseStack}，顶点已经是相机相对坐标；
 * 再叠一层相机旋转只会把刀光甩成碎块（实测三种都试过）。</p>
 *
 * <p>只记录、不自己算位置——以后接幻影剑、斩击波、次元斩，都只是"多记一种槽位"。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StarDeferred {

    /** 一帧最多记这么多笔，防止某个特效刷屏把内存吃光。 */
    private static final int MAX_ENTRIES = 512;

    /**
     * 一笔待画的星空层。位姿存副本，原 PoseStack 早就被弹掉了。
     *
     * <p>除了位姿，还要把拔刀剑那几个<b>静态</b>绘制状态一起记下来：
     * 颜色、透明度处理器、UV 滚动、光照。原版渲染器每画一层都会重设它们，
     * 重放时如果不还原，模型顶点会采样到贴图上的空白区（alpha 为 0），看起来就是"什么都没画"。</p>
     */
    private record Entry(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                         int light, Matrix4f pose, Matrix4f projection, StarRender palette, float opacity, float time,
                         RenderType type,
                         Color faceCol,
                         java.util.function.BiFunction<org.joml.Vector4f, Integer, Integer> faceAlpha,
                         org.joml.Vector4f faceUv,
                         int faceLight,
                         StarSlot slot,
                         boolean late) {
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();

    /**
     * 「晚一趟」的那些：第一人称手里那把刀的云。
     *
     * <p>为什么单独排队：第一人称的手模在世界渲染<b>之后</b>才画（{@code renderItemInHand}），
     * 而 {@link #onStage} 跑在 {@code AFTER_LEVEL}——那块云比手模早，会被整个盖住，
     * 只从模型缝隙里漏一点。要让它像第三人称那样完整可见，就必须等手画完再画，
     * 于是这一笔挪到 GUI 之前（{@link net.minecraftforge.client.event.RenderGuiEvent.Pre}），
     * 那是每帧最后一个还握着世界深度缓冲的时刻。</p>
     */
    private static final List<Entry> LATE_ENTRIES = new ArrayList<>();

    private static final Logger LOG = LoggerFactory.getLogger("silverstar/deferred");
    private static boolean loggedFailure;

    /**
     * 这一帧是不是已经轮到「画第一人称的手」。
     *
     * <p>{@code RenderHandEvent} 在主手那一笔之前的同一调用栈里触发，之后的每一笔刀身绘制
     * 就是手里那把刀（刀挂台、展示框上的刀在世界渲染阶段就画完了，轮不到这里）。
     * 所以它比「镜头是不是第一人称」准：人站在第一人称盯着刀挂台看时，台子上的刀不该被当成手里的刀。</p>
     */
    private static final ThreadLocal<Boolean> HAND_FRAME = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 当前这一笔刀身绘制，是不是第一人称手里的那把。 */
    public static boolean isHandFrame() {
        return HAND_FRAME.get();
    }

    private StarDeferred() {
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent event) {
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            HAND_FRAME.set(Boolean.TRUE);
        }
    }

    /** 由 {@link StarOverlay} 在"有光影、这层本来是星空"时调用。 */
    public static void record(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                              int light, PoseStack pose,
                              StarRender palette, float opacity, float time, RenderType type) {
        record(stack, model, group, texture, light, pose, palette, opacity, time, type, null);
    }

    /**
     * 同上，额外记住这一层属于哪个槽位——重放时要按槽位选对应的着色器程序去刷新 uniform，
     * 刀身用的是自己那份程序（{@code updateBlade}），和刀光那套不是一回事。
     */
    public static void record(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                              int light, PoseStack pose,
                              StarRender palette, float opacity, float time, RenderType type, StarSlot slot) {
        record(stack, model, group, texture, light, pose, palette, opacity, time, type, slot, false);
    }

    /**
     * 记一笔，并指定它要不要排到「GUI 之前那一趟」再画。
     *
     * <p>{@code late = true} 只给第一人称手里那把刀的刀身用，理由见 {@link #LATE_ENTRIES}。</p>
     */
    public static void record(ItemStack stack, WavefrontObject model, String group, ResourceLocation texture,
                              int light, PoseStack pose,
                              StarRender palette, float opacity, float time, RenderType type, StarSlot slot,
                              boolean late) {
        List<Entry> target = late ? LATE_ENTRIES : ENTRIES;
        if (target.size() >= MAX_ENTRIES) {
            return;
        }
        target.add(new Entry(stack, model, group, texture, light,
                new Matrix4f(pose.last().pose()), new Matrix4f(RenderSystem.getProjectionMatrix()),
                palette, opacity, time, type,
                Face.col, Face.alphaOverride, new org.joml.Vector4f(Face.uvOperator), Face.lightmap, slot, late));
    }

    /** 画一笔：位姿、投影、着色器 uniform、静态绘制状态，全按记下来的原样重现。 */
    private static void replayEntry(Entry entry, Minecraft mc) {
        // 世界渲染时顶点的空间已经由位姿本身决定了（原版把相机旋转写进了 PoseStack），
        // 这里保持单位阵，别再叠一层相机旋转——实测叠上去会把刀光甩成碎块。
        PoseStack mv = RenderSystem.getModelViewStack();
        // push 和 pop 必须是同一个 try 里的两只手。
        // 中间任何一步都可能抛：着色器参数刷不进去、模型顶点生成出错、endBatch 在驱动那边炸。
        // 一旦漏掉这一层 pop，之后每一次绘制都偏一层，而且计数只增不减——表现就是越玩越歪。
        mv.pushPose();
        try {
            mv.last().pose().identity();
            mv.last().normal().identity();
            RenderSystem.applyModelViewMatrix();

            // 每一笔用它自己那份投影矩阵重放：
            // 第一人称的手是用另一套 FOV 单独设过投影的，拿世界的投影去画会整个跑偏；
            // 正交投影说明这一笔是 GUI（背包里的刀），搬不到世界空间，直接跳过。
            Matrix4f entryProjection = entry.projection();
            if (entryProjection == null || Math.abs(entryProjection.m23()) < 1.0E-6F) {
                return;
            }
            RenderSystem.setProjectionMatrix(entryProjection, VertexSorting.DISTANCE_TO_ORIGIN);

            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(entry.pose());
            // 每个槽位用的是不同的着色器程序，重放时必须刷对应那一份的 uniform，
            // 否则刀身会拿到刀光的参数、锁定环会拿到风纹的参数，颜色和浓淡全串。
            if (entry.slot() == StarSlot.BLADE) {
                StarShaders.updateBlade(entry.time(), entry.palette());
            } else if (entry.slot() == StarSlot.LOCKON) {
                StarShaders.updateLockon(entry.time(), entry.palette());
            } else if (entry.slot() == StarSlot.WIND) {
                StarShaders.updateWind(entry.time(), entry.opacity(), entry.palette(), 1.0F, 1.0F, 1.0F);
            } else {
                StarShaders.update(entry.time(), entry.opacity(), entry.palette());
            }
            // 这一笔如果换用了别的片元（刀身用水纹、刀光用云海……），
            // 那一份程序的参数要在它自己绘制之前再写一遍——上面那些只刷了槽位自己的默认程序。
            StarShaders.applySlotContent(entry.slot(), entry.time(), entry.opacity(), entry.palette());
            // 刀身渐隐那套要「模型空间的 X」，而顶点里存的是位姿变换后的坐标，
            // 所以每帧按记录下来的位姿矩阵把模型原点与 +X 方向刷进它的 uniform。
            // getFrame() != null 说明这把刀挂在展示框/刀挂台上，不是手里那把：
            // 这类刀即使在第一人称看，也要走正常渐变，不能被"只画刀刃"的硬切换掉。
            if (entry.slot() == StarSlot.BLADE) {
                StarShaders.applyBladeAxis(entry.pose());
            }

            // 用原版共享的批量缓冲，画完立刻提交。
            // 关键：把原版那一层用的静态状态（颜色 / 透明度处理器 / UV 滚动 / 光照）原样装回去，
            // 否则模型顶点会采样到贴图空白区，alpha 为 0，看着就是"什么都没画"。
            RenderType drawType = entry.type();
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            VertexConsumer vc = buffers.getBuffer(drawType);
            Face.setMatrix(pose);
            if (entry.faceCol() != null) {
                Face.setCol(entry.faceCol());
            }
            if (entry.faceAlpha() != null) {
                Face.setAlphaOverride(entry.faceAlpha());
            }
            if (entry.faceUv() != null) {
                Face.setUvOperator(entry.faceUv().x, entry.faceUv().y, entry.faceUv().z, entry.faceUv().w);
            }
            Face.setLightMap(entry.faceLight() != 0 ? entry.faceLight() : entry.light());
            try {
                entry.model().tessellateOnly(vc, entry.group());
            } finally {
                Face.resetMatrix();
                Face.resetCol();
                Face.resetAlphaOverride();
                Face.resetUvOperator();
                Face.resetLightMap();
            }
            buffers.endBatch(drawType);
        } finally {
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 把一批待画的层重放掉，并保证无论成败都把投影矩阵和深度写入还原。 */
    private static void replayAll(List<Entry> entries, Minecraft mc, Matrix4f restoreProjection) {
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        try {
            for (Entry entry : entries) {
                replayEntry(entry, mc);
            }
        } catch (Throwable failure) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOG.error("deferred replay failed", failure);
            }
        } finally {
            entries.clear();
            RenderSystem.setProjectionMatrix(restoreProjection, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.depthMask(true);
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 光影的合成已经做完、颜色写入重新放开——把这一帧记下的星空层一次性画上去。 */
    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            // 新的一帧刚开始：上一帧留下来的「正在画手」标记到此作废，
            // 否则世界里的刀（刀挂台、展示框）会被错当成手里那把排进晚一趟。
            HAND_FRAME.set(Boolean.FALSE);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            ENTRIES.clear();
            LATE_ENTRIES.clear();
            return;
        }
        if (ENTRIES.isEmpty()) {
            return;
        }
        // Iris 的 final pass 输出到主 RenderTarget 的颜色纹理，深度也挂在这上面，绑定它就能正常遮挡。
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        replayAll(ENTRIES, mc, event.getProjectionMatrix());
    }

    /**
     * 手画完、HUD 还没开始画——第一人称那把刀的刀身在这里补上，投影沿用记录时那一份（手部 FOV），
     * 深度缓冲里已经有手，所以云会正常压在手模上面而不是被包进模型里面。
     */
    @SubscribeEvent
    public static void onGuiPre(RenderGuiEvent.Pre event) {
        if (LATE_ENTRIES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            LATE_ENTRIES.clear();
            return;
        }
        // 这里不 bindWrite：GUI 本来就画在主 RenderTarget 上，绑定反而会打乱它的状态。
        replayAll(LATE_ENTRIES, mc, new Matrix4f(RenderSystem.getProjectionMatrix()));
        // 手这一趟到这里就结束了，标记清掉；万一 HUD 没画（F1），下一帧 SKY 也会兜底清。
        HAND_FRAME.set(Boolean.FALSE);
    }
}
