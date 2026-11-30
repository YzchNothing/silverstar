package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 → 客户端：这只生物要减帧多少刻。
 *
 * <p>只发实体 id 与刻数：具体怎么卡（每几刻放行、相位怎么算）由客户端自己按
 * {@code StarSlow} 的同一套规则算，包尽量小。发的时候只发给跟踪这只实体的玩家。</p>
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
