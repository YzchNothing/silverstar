package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.entity.StarDamage;
import com.goldenstar.silverstar.network.SSNetwork;
import com.goldenstar.silverstar.network.SSWorldFx;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 「终幕·星河欲转千帆舞」时间线：动作照抄原版强化连段 {@code combo_a5ex}（900~1013 帧），只在两个刻度插事。
 * <p>第 20 刻：空间震动 + 黑屏（sky_ripper 原参数：震动 60 刻、黑屏 1 秒）。
 * 第 25 刻：挥刀劈下——先对眼前一条长线造成伤害，天上裂开一道幕（60 秒），全图广播末地传送门开启声，
 * 并挂上终幕状态（buff / 减伤 / 星陨 / 冷却都从这一刻起算）。</p>
 * <p>第 25 刻才开幕：动作占 113 帧（约 3.77 秒），第 25 刻是挥刀最狠的一下，幕像是被这一刀劈开的；
 * 伤害同刻，刀到、伤到、天开。</p>
 */
public final class ZhongMu {

    /** 震屏 + 黑屏落在第 20 刻。 */
    public static final long FX_TICK = 20L;

    /** 天幕、伤害与状态落在第 25 刻。 */
    public static final long RIFT_TICK = 25L;

    /** 劈天这一刀的伤害倍率（面板攻击力的倍数）。 */
    public static final double SKY_SPLIT_DAMAGE = 10.0D;

    /** 劈天这一刀能劈到多远（格）。 */
    public static final double SKY_SPLIT_RANGE = 32.0D;

    /** 劈天这一刀的半宽（格）——它是一条竖劈的线，不是圆。 */
    public static final double SKY_SPLIT_HALF_WIDTH = 4.0D;

    /** 某实体这一段跑到第几 tick、上一 tick 是哪一刻。 */
    private record Progress(long lastTick, int elapsed) {
    }

    private static final Map<Integer, Progress> PROGRESS = new HashMap<>();

    /** 每个实体上次放「震屏 + 黑屏」的刻。{@link #tick} 按连段刻数计数，动作被收刀/重入切断后会从 1 重数，
     *  第 20 刻就会再震一次、全程镜头抖；一次终幕只该有开头那一下，同实体 60 秒内只放一次。 */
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
            // 刀到、伤到、天开：三件事同一刻。
            skySplit(player);
            // 直接调 /star rift 的入口：方位换算与填充都由它负责
            //（以前自己拼，内容丢了、东西方向还镜像）。
            SSNetwork.openRift(player, ZhongMuState.DURATION_TICKS);
            ZhongMuState.start(player, player.getMainHandItem());
        }
    }

    /**
     * 劈天：从眼睛朝前一条直线，32 格长、半宽 4 格。
     * <p>取线不取圆：天堂陨落已是圆形范围，终幕是竖直劈开天空，命中区就得是刀锋那条线。
     * 不判视线遮挡——劈的是天不是墙，挡住它的只有朝向与距离。伤害走 {@link StarDamage}：
     * 本模组星辰伤害（穿甲、独立死亡提示），顺带减帧，与刹那裁定同套。</p>
     */
    private static void skySplit(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 eye = player.getEyePosition();
        float attack = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float amount = attack * (float) SKY_SPLIT_DAMAGE;

        AABB box = new AABB(eye, eye.add(look.scale(SKY_SPLIT_RANGE))).inflate(SKY_SPLIT_HALF_WIDTH);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive())) {
            // 用目标胸口而不是脚底算，矮个子贴在视线高度上也劈得到。
            Vec3 to = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D).subtract(eye);
            double along = to.dot(look);
            if (along < 0.0D || along > SKY_SPLIT_RANGE) {
                continue;   // 在身后，或者比刀锋还远
            }
            double perpendicular = to.subtract(look.scale(along)).length();
            if (perpendicular > SKY_SPLIT_HALF_WIDTH + target.getBbWidth() * 0.5D) {
                continue;   // 偏离刀锋太远
            }
            StarDamage.hit(target, player, amount);
        }
    }
}
