package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端 → 客户端：让 {@code center} 半径内的玩家镜头抖起来。
 *
 * <p>参数含义与秘法涡流的 {@code ScreenShakeHelper.shakeInRadius} 一致，只是走网络发出去，
 * 这样多人服务器上也会抖（原作的调用点写在服务端分支里，数据落在服务端的表里，多人时是失效的）。</p>
 */
public record ShakePacket(float intensity, int duration, int typeId, float frequency, Vec3 center, double radius) {

    public static void encode(ShakePacket packet, FriendlyByteBuf buf) {
        buf.writeFloat(packet.intensity());
        buf.writeVarInt(packet.duration());
        buf.writeVarInt(packet.typeId());
        buf.writeFloat(packet.frequency());
        buf.writeDouble(packet.center().x);
        buf.writeDouble(packet.center().y);
        buf.writeDouble(packet.center().z);
        buf.writeDouble(packet.radius());
    }

    public static ShakePacket decode(FriendlyByteBuf buf) {
        float intensity = buf.readFloat();
        int duration = buf.readVarInt();
        int typeId = buf.readVarInt();
        float frequency = buf.readFloat();
        Vec3 center = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        double radius = buf.readDouble();
        return new ShakePacket(intensity, duration, typeId, frequency, center, radius);
    }
}
