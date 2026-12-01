package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 天幕出现那一声（末地传送门开启）：不带任何数据，客户端在脚下播一遍、不做距离衰减，
 * 所以不论人在哪、隔多远，听到的音量与时机都一样。
 */
public record RiftSoundPacket() {

    public static void encode(RiftSoundPacket packet, FriendlyByteBuf buffer) {
        // 没有字段要写
    }

    public static RiftSoundPacket decode(FriendlyByteBuf buffer) {
        return new RiftSoundPacket();
    }
}
