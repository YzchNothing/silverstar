package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端 → 客户端：以 {@code center} 为中心播一次「世界变黑再恢复」（1 秒）。
 *
 * <p>对应秘法涡流 {@code black_world} 全屏着色器的那一下，参数照抄 sky_ripper 的命中表现。</p>
 */
public record BlackWorldPacket(Vec3 center) {

    public static void encode(BlackWorldPacket packet, FriendlyByteBuf buf) {
        buf.writeDouble(packet.center().x);
        buf.writeDouble(packet.center().y);
        buf.writeDouble(packet.center().z);
    }

    public static BlackWorldPacket decode(FriendlyByteBuf buf) {
        return new BlackWorldPacket(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
    }
}
