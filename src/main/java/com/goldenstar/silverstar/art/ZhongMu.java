package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.network.SSNetwork;
import com.goldenstar.silverstar.network.SSWorldFx;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;

/**
 * 「终幕·星河欲转千帆舞」的时间线：动作照抄原版强化连段 {@code combo_a5ex}（900~1013 帧），
 * 只在其中两个刻度插事。
 *
 * <ul>
 *   <li><b>第 20 刻</b>：空间震动 + 屏幕变黑（sky_ripper 的原参数，震动 60 刻、黑屏 1 秒）；</li>
 *   <li><b>第 25 刻</b>：天上裂开一道幕（60 秒），同时世界末地传送门的开启声全图广播，
 *       并给玩家挂上终幕状态（buff / 减伤 / 星陨 / 冷却都从这一刻起算）。</li>
 * </ul>
 *
 * <p>为什么第 25 刻才开幕：动作本身就占 113 帧（约 3.77 秒），第 25 刻是挥刀最狠的那一下，
 * 幕开在"刀刚劈下去"的瞬间，视觉上才是被这一刀劈开的。</p>
 */
public final class ZhongMu {

    /** 震屏 + 黑屏落在第 20 刻。 */
    public static final long FX_TICK = 20L;

    /** 天幕与状态落在第 25 刻。 */
    public static final long RIFT_TICK = 25L;

    /** 某实体这一段跑到第几 tick、上一 tick 是哪一刻。 */
    private record Progress(long lastTick, int elapsed) {
    }

    private static final Map<Integer, Progress> PROGRESS = new HashMap<>();

    /**
     * 每个实体上一次放「震屏 + 黑屏」的游戏刻。
     *
     * <p>为什么需要这道闸：{@link #tick} 是按「连段状态跑了几刻」计数的，如果这段动作因为
     * 收刀/重入被切断后重新从第 1 刻数起，第 20 刻就会再来一次——表现就是终幕全程镜头一直在抖。
     * 一次终幕只该有开头那一下，所以同一个实体 60 秒内只放一次。</p>
     */
    private static final Map<Integer, Long> LAST_BURST = new HashMap<>();

    /** 两次爆点之间的最短间隔：等于终幕的持续时间，一次施放内不会重放。 */
    private static final long BURST_GUARD_TICKS = ZhongMuState.DURATION_TICKS;

    private ZhongMu() {
    }

    /** 每 tick 调一次（挂在连段状态的 tickAction 上）。 */
    public static void tick(LivingEntity user) {
        if (user.level().isClientSide()) {
            return;
        }
        int id = user.getId();
        long now = user.level().getGameTime();
        Progress prev = PROGRESS.get(id);
        // 与 StarShot 同一套记法：上一 tick 紧挨着才算同一段，断过就从头数。
        int elapsed = (prev != null && now - prev.lastTick() <= 1L) ? prev.elapsed() + 1 : 1;
        PROGRESS.put(id, new Progress(now, elapsed));

        if (!(user instanceof ServerPlayer player)) {
            return;
        }
        if (elapsed == FX_TICK) {
            Long last = LAST_BURST.get(id);
            if (last == null || now - last >= BURST_GUARD_TICKS) {
                LAST_BURST.put(id, now);
                SSWorldFx.burst(player.serverLevel(), player.position());
            }
        }
        if (elapsed == RIFT_TICK) {
            // 直接调 /star rift 用的那个入口：方位换算与填充内容都由它负责，
            // 终幕这边不再自己拼参数（以前自己拼，内容丢了、东西方向还镜像）。
            SSNetwork.openRift(player, ZhongMuState.DURATION_TICKS);
            ZhongMuState.start(player, player.getMainHandItem());
        }
    }
}
