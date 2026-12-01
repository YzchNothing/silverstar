package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端 → 客户端：让 {@code center} 半径内的玩家镜头抖动。参数同秘法涡流
 * {@code ScreenShakeHelper.shakeInRadius}，但走网络发送——原作写在服务端分支、数据落在服务端表里，多人时失效。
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
