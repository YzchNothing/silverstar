package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 → 客户端：让天上出现一道裂缝。
 *
 * <p>光幕是纯客户端渲染（{@code SkyRift} 只在 {@code RenderLevelStageEvent} 里画），服务端不知道天上有什么，
 * SA 在服务端跑，只能由它通知所有客户端；不带包则只有施法者自己看得见。</p>
 *
 * <p>只带方位不带仰角：裂痕在天空球里的高度固定，换朝向只横着转。</p>
 *
 * @param ticks   显示多少 tick（20 tick = 1 秒）
 * @param azimuth 中心方位（0 = 正南，90 = 正东，±180 = 正北）
 * @param content 洞里填的内容程序（空串 = 默认青白星河）；由施法者挥刀那一刻手里的刀决定，随包冻结，之后换刀不改已展开部分
 * @param gold    手里是金色星：用暖金星空铺洞
 */
public record RiftPacket(int ticks, float azimuth, String content, boolean gold) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(ticks);
        buf.writeFloat(azimuth);
        buf.writeUtf(content == null ? "" : content);
        buf.writeBoolean(gold);
    }

    public static RiftPacket decode(FriendlyByteBuf buf) {
        return new RiftPacket(buf.readVarInt(), buf.readFloat(), buf.readUtf(), buf.readBoolean());
    }
}
