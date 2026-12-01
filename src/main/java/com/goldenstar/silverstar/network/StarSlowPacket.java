package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 → 客户端：这只生物要减帧多少刻。只发实体 id 与刻数，具体卡法客户端按
 * {@code StarSlow} 的同一套规则算；只发给跟踪这只实体的玩家。
 */
public record StarSlowPacket(int entityId, int ticks) {

    public static void encode(StarSlowPacket packet, FriendlyByteBuf buf) {
        buf.writeVarInt(packet.entityId());
        buf.writeVarInt(packet.ticks());
    }

    public static StarSlowPacket decode(FriendlyByteBuf buf) {
        return new StarSlowPacket(buf.readVarInt(), buf.readVarInt());
    }
}
