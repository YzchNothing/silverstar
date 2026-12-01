package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.entity.StarBallEntity;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 剑技「星击」的时间线。连段状态照抄原版 {@code combo_a4_ex}：800~839 帧、同优先级、
 * 第 22 帧切 {@code combo_a5ex}、超时切 {@code combo_a4_ex_end}、命中给僵直；只换两条 {@code doSlash}：
 * 第 7 刻照抄下劈 {@code doSlash(70°, 0.5)}（有刀光有伤害）；第 14 刻原版是上挑
 * {@code doSlash(255°, 0.5)}，这里改成不出刀光、不判定，只从刀尖放一颗星弹。
 * <p>计数带时间戳：{@code tickAction} 只在段内跑，第 22 帧切走后计数器停在半路（约 15）；
 * 只按 id 存自增数的话，第二次会错过第 14 刻、第三次在 40 归零后又落回第 7 刻发射。
 * 按「上一 tick 是否紧挨着」判断，断过就从 1 重新数。</p>
 */
public final class StarShot {
    /** 第一刀：原版在 combo_a4_ex 的第 7 刻，roll 70°（下劈）。 */
    public static final long CAST_TICK = 7L;
    /** 第二刀：原版在第 14 刻（roll 255°，上挑）。这里换成发射星弹。 */
    public static final long SECOND_TICK = 14L;
    /** 刀尖离眼睛多远（星弹从刀尖出手，不从眼睛出手）。 */
    private static final double BLADE_REACH = 1.2D;

    /** 某实体这一段跑到第几 tick、上一 tick 是哪一刻。 */
    private record Progress(long lastTick, int elapsed) {
    }

    private static final Map<Integer, Progress> PROGRESS = new HashMap<>();

    private StarShot() {
    }

    /** 每 tick 调一次（挂在连段状态的 tickAction 上）。 */
    public static void tick(LivingEntity user) {
        if (user.level().isClientSide()) {
            return;
        }
        int id = user.getId();
        long now = user.level().getGameTime();
        Progress prev = PROGRESS.get(id);
        // 上一 tick 紧挨着 → 同一段继续数；断过（换状态/重新施放）→ 这一段从 1 开始。
        int elapsed = (prev != null && now - prev.lastTick() <= 1L) ? prev.elapsed() + 1 : 1;
        PROGRESS.put(id, new Progress(now, elapsed));

        if (elapsed == CAST_TICK) {
            // 与 combo_a4_ex 原参数一致：mute=false（出声）、critical=false、comboRatio=0.5。
            AttackManager.doSlash(user, 70.0F, false, false, 0.5D);
        }
        if (elapsed == SECOND_TICK) {
            // 没有冷却：幻境还在天上也不拦着，放就是放。
            Vec3 dir = user.getViewVector(1.0F);
            Vec3 origin = user.getEyePosition().add(dir.scale(BLADE_REACH)).add(0.0D, -0.15D, 0.0D);
            StarBallEntity.fireFrom(user, user.getMainHandItem(), origin, dir,
                    0.0D, StarBallEntity.DEFAULT_SPEED);
        }
    }
}
