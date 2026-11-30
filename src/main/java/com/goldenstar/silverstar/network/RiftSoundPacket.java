package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 天幕出现的那一声：末地传送门开启的音效。
 *
 * <p>不带任何数据——声音本身是原版常量（{@code SoundEvents.END_PORTAL_SPAWN}），
 * 客户端收到就在自己脚下播一遍，不做距离衰减。这样不管人在哪、隔多远，
 * 听到的音量和时机都一样，才像"全世界都听见天裂了"。</p>
 */
public record RiftSoundPacket() {

    public static void encode(RiftSoundPacket packet, FriendlyByteBuf buffer) {
        // 没有字段要写
    }

    public static RiftSoundPacket decode(FriendlyByteBuf buffer) {
        return new RiftSoundPacket();
    }
}
