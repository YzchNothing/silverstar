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
 * 光影下把星空层「记下来、晚一步再画」的排队处。
 *
 * <p><b>为什么要排队：</b>开光影时 Iris 在世界渲染期间关掉了颜色写入（{@code glColorMask(0,0,0,0)}），
 * 此时画什么都落不到屏幕；它做完最后的合成才放开，也就是 {@code AFTER_LEVEL}。</p>
 *
 * <p><b>位置不歪：</b>原版算好的位姿（{@code PoseStack} 矩阵）原样记下，重放时在单位视图矩阵下乘这份位姿，
 * 顶点仍由同一个 {@code WavefrontObject} 生成。<b>视图矩阵必须保持单位阵</b>——原版把相机旋转写进了
 * {@code PoseStack}，再叠一层相机旋转会把刀光甩成碎块（三种都实测过）。</p>
 *
 * <p>只记录、不自己算位置：以后接幻影剑、斩击波、次元斩，都只是多记一种槽位。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StarDeferred {

    /** 一帧最多记这么多笔，防止某个特效刷屏把内存吃光。 */
    private static final int MAX_ENTRIES = 512;

    /**
     * 一笔待画的星空层；原 PoseStack 早被弹掉，位姿存副本。
     *
     * <p>拔刀剑那几个<b>静态</b>绘制状态也要记：颜色、透明度处理器、UV 滚动、光照。原版每画一层都会重设，
     * 重放时不还原，模型顶点就会采样到贴图空白区（alpha 0），看着像什么都没画。</p>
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
     * <p>不能跟别的层一起在 {@code AFTER_LEVEL} 画——手模在世界渲染<b>之后</b>才画
     * （{@code renderItemInHand}），云比它早，会被整个盖住，只从模型缝隙里漏一点。</p>
     *
     * <p>两个出口，按「这一帧有没有刀鞘」分流：</p>
     * <ol>
     *   <li>刀在鞘里（拔刀剑顺序 {@code blade → blade_luminous → sheath → sheath_luminous}）：
     *       {@link #flushHandCloudBeforeSheath()} 在鞘那一笔动手前把云吐出去，顺序回到「刃 → 云 → 鞘」，
     *       鞘后画后混合把云盖住，不依赖深度。</li>
     *   <li>刀出鞘：没有东西挡它，走 {@link #onGuiPre} 在手画完之后补上，云完整可见。</li>
     * </ol>
     *
     * <p>不能一刀切扔给 GUI 之前：第一人称手那一趟的深度在画手前被清过（原版就是为了让手持物品不被墙挡住），
     * 那里谁都挡不住云，刀在鞘里时也必须自己排序，否则云会从鞘里「透」出来。</p>
     */
    private static final List<Entry> LATE_ENTRIES = new ArrayList<>();

    private static final Logger LOG = LoggerFactory.getLogger("silverstar/deferred");
    private static boolean loggedFailure;

    /**
     * 这一帧是不是已经轮到「画第一人称的手」。
     *
     * <p>{@code RenderHandEvent} 在主手那一笔之前的同一调用栈里触发，之后每一笔刀身绘制就是手里那把刀
     * （刀挂台、展示框上的刀在世界渲染阶段就画完了）。所以它比「镜头是不是第一人称」准：人站在第一人称
     * 盯着刀挂台看时，台子上的刀不该被当成手里的刀。</p>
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
     * 同上，额外记住槽位：重放时要按槽位刷对应那份程序的 uniform（刀身走 {@code updateBlade}，与刀光不是一回事）。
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
        // 世界渲染时顶点的空间已由位姿本身决定（原版把相机旋转写进了 PoseStack），这里保持单位阵，
        // 再叠一层相机旋转实测会把刀光甩成碎块。
        PoseStack mv = RenderSystem.getModelViewStack();
        // push/pop 必须在同一个 try 里：中间任何一步都可能抛（uniform 刷不进、顶点生成出错、endBatch 在驱动那边炸），
        // 漏掉 pop 之后每次绘制都偏一层，而且计数只增不减——越玩越歪。
        mv.pushPose();
        try {
            mv.last().pose().identity();
            mv.last().normal().identity();
            RenderSystem.applyModelViewMatrix();

            // 每笔用它自己那份投影重放：第一人称的手用另一套 FOV 单独设过投影，拿世界投影画会整个跑偏；
            // m23 ≈ 0 说明是正交投影（GUI 里的刀），搬不到世界空间，直接跳过。
            Matrix4f entryProjection = entry.projection();
            if (entryProjection == null || Math.abs(entryProjection.m23()) < 1.0E-6F) {
                return;
            }
            RenderSystem.setProjectionMatrix(entryProjection, VertexSorting.DISTANCE_TO_ORIGIN);

            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(entry.pose());
            // 每个槽位用不同的着色器程序，重放时必须刷对应那份的 uniform，
            // 否则刀身拿到刀光参数、锁定环拿到风纹参数，颜色和浓淡全串。
            if (entry.slot() == StarSlot.BLADE) {
                StarShaders.updateBlade(entry.time(), entry.palette());
            } else if (entry.slot() == StarSlot.LOCKON) {
                StarShaders.updateLockon(entry.time(), entry.palette());
            } else if (entry.slot() == StarSlot.WIND) {
                StarShaders.updateWind(entry.time(), entry.opacity(), entry.palette(), 1.0F, 1.0F, 1.0F);
            } else {
                StarShaders.update(entry.time(), entry.opacity(), entry.palette());
            }
            // 这一笔如果换了别的片元（刀身水纹、刀光云海……），那份程序的参数要在它自己绘制之前再写一遍，
            // 上面那些只刷了槽位自己的默认程序。
            StarShaders.applySlotContent(entry.slot(), entry.time(), entry.opacity(), entry.palette());
            // 刀身渐隐要「模型空间的 X」，顶点里存的却是位姿变换后的坐标，所以每帧按记下的位姿把模型原点与 +X 刷进 uniform。
            // getFrame() != null 说明刀挂在展示框/刀挂台上而非手里：这类刀第一人称下也走正常渐变，不能被「只画刀刃」硬切换掉。
            if (entry.slot() == StarSlot.BLADE) {
                StarShaders.applyBladeAxis(entry.pose());
            }

            // 用原版共享的批量缓冲，画完立刻提交。关键：把原版那层用的静态状态（颜色 / 透明度处理器 / UV 滚动 / 光照）
            // 原样装回去，否则顶点采样到贴图空白区，alpha 为 0，看着就是「什么都没画」。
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
            // 新的一帧开始：上一帧的「正在画手」标记作废，否则世界里的刀（刀挂台、展示框）会被错当成手里那把排进晚一趟。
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
            StarMeteorDeferred.clear();
            return;
        }
        if (ENTRIES.isEmpty() && !StarMeteorDeferred.hasPending()) {
            return;
        }
        // Iris 的 final pass 输出到主 RenderTarget 的颜色纹理，深度也挂在这上面，绑定它就能正常遮挡。
        mc.getMainRenderTarget().bindWrite(true);
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        if (!ENTRIES.isEmpty()) {
            replayAll(ENTRIES, mc, event.getProjectionMatrix());
        }
        // 星陨拖尾走的是自定义核心着色器，光影下只能等 Iris 收工后再补——和刀身星空同一个时机。
        StarMeteorDeferred.replay(mc);
    }

    /**
     * 刀鞘要开始画了：把手里那把刀的云<b>现在</b>就吐出去（由 {@code BladeRenderStateMixin} 在
     * {@code target == "sheath"} 那一笔的 HEAD 调用）。
     *
     * <p>两步顺序都不能少：先把已排队的原版刀身批次 {@code endBatch()} 掉——云必须在刃之后；再重放云
     * （{@link #replayEntry} 内部逐个 endBatch，画完即落地）——鞘此时还没进缓冲，一定画在云之后把它盖住。</p>
     *
     * <p>不靠深度：第一人称手那一趟深度在画手之前被清空过，没有鞘的深度可用，顺序是唯一可靠的遮挡手段，
     * 这也正是原版的顺序。没有排队（刀不在手里、或这一帧已经吐过）时什么都不做，可以放心在每一笔鞘上调用。</p>
     */
    public static void flushHandCloudBeforeSheath() {
        if (LATE_ENTRIES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            LATE_ENTRIES.clear();
            return;
        }
        // 手里的刀和手模共用 renderBuffers().bufferSource()，所以这一下刷的正是刚排队的那批刃。
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        buffers.endBatch();
        replayAll(LATE_ENTRIES, mc, new Matrix4f(RenderSystem.getProjectionMatrix()));
    }

    /**
     * 手画完、HUD 还没开始画——<b>没画鞘</b>的那些（挥刀、收在手上但刀没入鞘）在这里补上云。
     *
     * <p>刀在鞘里时这一笔已经被 {@link #flushHandCloudBeforeSheath()} 提前吐掉，到这里
     * {@code LATE_ENTRIES} 是空的，不会画第二遍。投影沿用记录时那一份（手部 FOV），
     * 拿世界的投影去画会整个跑偏。</p>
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
