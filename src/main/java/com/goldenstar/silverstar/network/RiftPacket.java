package com.goldenstar.silverstar.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 → 客户端：让天上出现一道裂缝。
 *
 * <p>为什么必须走包：光幕是纯客户端渲染（{@code SkyRift}，只有 {@code RenderLevelStageEvent}），
 * 服务端根本不知道天上有什么。SA 在服务端跑，所以只能由它告诉所有客户端“该裂了”。
 * 不带这条包的话，放 SA 的人自己看得见、别人看不见。</p>
 *
 * <p>只带方位，不带仰角：裂缝在天空里的高度是固定的，换朝向只沿着天空球横着转。</p>
 *
 * @param ticks   裂痕显示多少 tick（20 tick = 1 秒）
 * @param azimuth 裂痕中心朝哪个方位（0 = 正南，90 = 正东，±180 = 正北）
 */
public record RiftPacket(int ticks, float azimuth) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(ticks);
        buf.writeFloat(azimuth);
    }

    public static RiftPacket decode(FriendlyByteBuf buf) {
        return new RiftPacket(buf.readVarInt(), buf.readFloat());
    }
}
