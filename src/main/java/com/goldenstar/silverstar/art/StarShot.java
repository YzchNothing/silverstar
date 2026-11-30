package com.goldenstar.silverstar.art;

import com.goldenstar.silverstar.entity.StarBallEntity;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 新剑技「星击」的时间线。
 *
 * <p>连段状态本身完全照抄原版 {@code combo_a4_ex}：同样 800~839 帧、同样优先级、
 * 第 22 帧切 {@code combo_a5ex}、超时切 {@code combo_a4_ex_end}、命中给僵直。
 * 这里只替换原版那两条 {@code doSlash}：</p>
 *
 * <ul>
 *   <li>第 7 刻：照抄原版下劈 {@code doSlash(70°, 0.5)} —— 有刀光、有伤害；</li>
 *   <li>第 14 刻：原版是 {@code doSlash(255°, 0.5)} 上挑，这里换成<b>不出刀光、不判定</b>，
 *       只从刀尖放一颗星弹。</li>
 * </ul>
 *
 * <p><b>计数为什么带时间戳</b>：{@code tickAction} 只在这段状态里跑，第 22 帧切去
 * {@code combo_a5ex} 就停了，计数器会停在半路（约 15）。如果只按实体 id 存一个自增数，
 * 下一次施放就从上一次停下的地方继续数——于是第二次刚好错过第 14 刻、第三次数到 40
 * 归零后又落在第 7 刻发射。这里改成按「上一 tick 是不是紧挨着」判断：中间断过就是新的一段，
 * 从 1 重新数。</p>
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
