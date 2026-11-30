package com.goldenstar.silverstar.client;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * 天幕出现的那一声（{@code END_PORTAL_SPAWN}，末地传送门开启）。
 *
 * <p>在本地玩家脚下播、不做距离衰减，所以全图谁都听得一样清楚。
 * 这是 {@code /star rift} 与后面终幕开天幕共用的入口。</p>
 */
public final class RiftSoundClient {

    private RiftSoundClient() {
    }

    public static void playSpawn() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.END_PORTAL_SPAWN, SoundSource.AMBIENT, 1.0F, 1.0F, false);
    }
}
