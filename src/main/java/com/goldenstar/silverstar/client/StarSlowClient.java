package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarSlow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 减帧的客户端那一半：把挥砍动画拨慢，再给自己泛一层紫。
 *
 * <p>服务端只负责「谁、挂多久」（{@link StarSlow}）。动画是纯客户端的事：
 * {@code LivingEntity} 的 {@code attackAnim} 是由 {@code swingTime} 除出来的，所以每刻把
 * {@code swingTime} 往回拨一格，{@link StarSlow#STRETCH} 刻里有 3 刻拨回去，净速度就只剩 1/4，
 * 而且仍然是逐刻插值的平滑慢放，不是每 4 刻跳一格。</p>
 *
 * <p>身体转向同理：{@code yBodyRotO} 是这一帧开始时的角度、{@code yBodyRot} 是算完之后的角度，
 * 把差值缩到 1/4 就够——下一帧会以这个新角度当起点，不会累积误差。</p>
 */
public final class StarSlowClient {

    /** 泛紫的颜色（RGB）。 */
    private static final int AURA_RGB = 0xB07BFF;

    /** 紫光淡出到底线：整段最低 30% 不透明度，不会再往下掉。 */
    private static final float MIN_OPACITY = 0.30F;

    /**
     * 原版一刀的时长（刻）。
     *
     * <p>{@code LivingEntity.getCurrentSwingDuration()} 是 <b>private</b> 的、也没有任何子类覆盖
     * （javap 核过：{@code Player} / {@code LocalPlayer} 都没有），所以恒为 6——这里写常量是安全的。</p>
     */
    private static final float SWING_TICKS = 6.0F;

    /** 减帧后一刀该花多少毫秒：{@code 6 刻 × 4 = 24 刻 = 1200 毫秒}。 */
    private static final float STRETCHED_MILLIS = SWING_TICKS * 50.0F * StarSlow.STRETCH;

    /** 每只生物这一刀的进度（0~1）。 */
    private static final Map<Integer, Float> PROGRESS = new HashMap<>();

    /**
     * 上一次推进的墙钟毫秒。
     *
     * <p>进度必须按<b>时间</b>涨，不能按调用次数加：这个处理器一旦某一刻被调两次（事件重发、
     * 客户端追赶 tick 都会），按次数加就把 4 倍慢放直接砍成 2 倍。按时间算则与调用频率无关。</p>
     */
    private static final Map<Integer, Long> LAST_MILLIS = new HashMap<>();

    private StarSlowClient() {
    }

    /** 收到服务端的减帧通知：按客户端自己的 {@code gameTime} 记下到期刻。 */
    public static void applySlow(int entityId, int ticks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        StarSlow.applyClient(entityId, ticks, mc.level.getGameTime());
    }

    /**
     * 正在减帧的实体，逐刻把挥砍动画往前推 1/4。
     *
     * <p><b>为什么不直接 {@code swingTime--}</b>：原版每刻把 {@code attackAnim} 重算成
     * {@code swingTime / duration}，那个是整数除法；我们在它之后往回拨，两者叠一起就变成
     * 在两个整数之间来回跳，手臂、身体每刻换一个姿势——就是「抽搐」。所以这里改成自己维护一个
     * 浮点进度、把 {@code attackAnim}/{@code oAttackAnim} 直接写死成连续值，并让
     * {@code swingTime} 恒为 0（原版既不推进也不收尾），收尾由我们把 {@code swinging} 关掉。</p>
     */
    public static void slowAnimations() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Set<Integer> ids = StarSlow.clientIds(mc.level.getGameTime());
        if (ids.isEmpty()) {
            PROGRESS.clear();
            LAST_MILLIS.clear();
            return;
        }
        long now = Util.getMillis();
        for (int id : ids) {
            Entity entity = mc.level.getEntity(id);
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (StarSlow.isExempt(living)) {
                // 手持拔刀剑：动画交还原版，被冻住的那一刀会从 0 继续按正常速度走完
                PROGRESS.remove(id);
                LAST_MILLIS.remove(id);
                continue;
            }
            if (!living.swinging) {
                PROGRESS.remove(id);
                LAST_MILLIS.remove(id);
                continue;
            }
            Float cached = PROGRESS.get(id);
            float previous = cached == null ? 0.0F : cached;
            // 单次最多认 1/4 秒：卡顿或窗口失去焦点回来时不能一口气把整刀跳完
            float delta = cached == null ? 0.0F : Math.min((now - LAST_MILLIS.getOrDefault(id, now)) / STRETCHED_MILLIS, 0.25F);
            LAST_MILLIS.put(id, now);
            float progress = previous + delta;
            if (progress >= 1.0F) {
                // 这一刀挥完了：交还控制权，让原版回到待机姿势
                PROGRESS.remove(id);
                LAST_MILLIS.remove(id);
                living.swingTime = 0;
                living.swinging = false;
                living.attackAnim = 0.0F;
                living.oAttackAnim = 0.0F;
                continue;
            }
            PROGRESS.put(id, progress);
            living.swingTime = 0;
            // 上一帧的进度当 oAttackAnim，插值就落在两次调用之间，和调用频率无关
            living.oAttackAnim = previous;
            living.attackAnim = progress;
            // 身体转向同理只走 1/STRETCH：yBodyRotO 是这一帧开始时的角度
            living.yBodyRot = living.yBodyRotO + (living.yBodyRot - living.yBodyRotO) / StarSlow.STRETCH;
        }
    }

    /**
     * 玩家被减帧时，空中的那一段只走弹道：先把离地那刻的水平初速记下来，之后每刻把水平速度写回去，
     * 输入直接被覆盖（原版空中还能用 WASD 修方向，靠的是不吃 {@code MOVEMENT_SPEED} 的 {@code flyingSpeed}）。
     *
     * <p>玩家的移动是客户端预测的，所以这一支只能在客户端跑——服务端每刻改写会被客户端顶回来。
     * 生物的空中阻尼由服务端补，见 {@link StarSlow#applyAirPhysics}。</p>
     */
    public static void applyAirPhysics() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        for (int id : StarSlow.clientIds(mc.level.getGameTime())) {
            if (mc.level.getEntity(id) instanceof Player player) {
                StarSlow.applyAirPhysics(player);
            }
        }
    }

    /** 自己中招时屏幕四周的呼吸紫光；不用药水，所以牛奶解不掉。 */
    private static void renderAura(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        int left = StarSlow.clientRemaining(mc.player.getId(), mc.level.getGameTime());
        if (left <= 0) {
            return;
        }
        // 淡出：从满强度一路降到 30%，之后不再往下掉（用户要求「改成淡出，最小透明度 30%」）。
        // 原来那版是「满强度撑到 80% 再收尾」，看起来是紫色贴到最后才突然消失；
        // 这一版整段都在慢慢退，但退到 30% 就停住，所以撑得住整段时间。
        float elapsed = 1.0F - Math.min(1.0F, left / (float) StarSlow.DURATION);
        float fade = 1.0F - elapsed;
        float opacity = MIN_OPACITY + (1.0F - MIN_OPACITY) * fade;
        float phase = (mc.player.tickCount + event.getPartialTick()) * 0.45F;
        float pulse = 0.94F + 0.06F * ((Mth.sin(phase) + 1.0F) * 0.5F);
        // 呼吸不能把不透明度压到 30% 以下，否则「最小 30%」就不成立了。
        float strength = Math.max(MIN_OPACITY, opacity * pulse);
        int alpha = Mth.clamp((int) (strength * 255.0F), 0, 255);
        if (alpha <= 0) {
            return;
        }
        int edge = (alpha << 24) | AURA_RGB;
        int soft = ((alpha / 2) << 24) | AURA_RGB;
        int none = AURA_RGB;

        int width = event.getWindow().getGuiScaledWidth();
        int height = event.getWindow().getGuiScaledHeight();
        int band = Math.max(20, height / 5);
        int side = Math.max(10, width / 10);

        GuiGraphics graphics = event.getGuiGraphics();
        graphics.fillGradient(0, 0, width, band, edge, none);
        graphics.fillGradient(0, height - band, width, height, none, edge);
        graphics.fill(0, 0, side, height, soft);
        graphics.fill(width - side, 0, width, height, soft);
    }

    @Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT)
    public static final class ClientHandler {

        private ClientHandler() {
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                return;
            }
            StarSlow.tickClient(mc.level.getGameTime());
            slowAnimations();
            applyAirPhysics();
        }

        @SubscribeEvent
        public static void onRenderGui(RenderGuiEvent.Post event) {
            renderAura(event);
        }
    }
}
