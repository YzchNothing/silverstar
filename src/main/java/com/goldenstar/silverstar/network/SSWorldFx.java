package com.goldenstar.silverstar.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 世界级特效的入口（服务端调用，自动发到附近的客户端）。
 *
 * <p>参数来自秘法涡流 {@code SkyRipperArrow.spawnDeadEffect()}：
 * 震动 = {@code shakeInRadius(pos, 60.0, 5.0f, 60, RANDOM)} —— 半径 60、强度 5、类型 RANDOM。
 * 黑屏 = {@code black_world} 全屏着色器，1 秒。</p>
 *
 * <p><b>时长也是原作值</b>：震屏 60 刻（3 秒），黑屏 1 秒。</p>
 */
public final class SSWorldFx {

    /** 震动半径（原作 60 格）。 */
    public static final double SHAKE_RADIUS = 60.0D;
    /** 震动强度（原作 5.0）。 */
    public static final float SHAKE_INTENSITY = 5.0F;
    /** 震动类型序号：0 = RANDOM（原作）。 */
    public static final int SHAKE_TYPE_RANDOM = 0;
    /** 震动频率（原作默认 1.0）。 */
    public static final float SHAKE_FREQUENCY = 1.0F;
    /** 震动时长（原作 60 刻 = 3 秒）。 */
    public static final int SHAKE_TICKS = 60;

    private SSWorldFx() {
    }

    /** 震屏 + 黑屏一起放（"空间震动 + 屏幕变黑"），参数全是原作值。 */
    public static void burst(ServerLevel level, Vec3 center) {
        SSNetwork.sendShake(level, center, SHAKE_INTENSITY, SHAKE_TICKS, SHAKE_TYPE_RANDOM,
                SHAKE_FREQUENCY, SHAKE_RADIUS);
        SSNetwork.sendBlackWorld(level, center);
    }
}
