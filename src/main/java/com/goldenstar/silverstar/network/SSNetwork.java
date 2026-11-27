package com.goldenstar.silverstar.network;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.client.RiftClientHandler;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
 * 本 mod 的网络通道。目前只有一条消息：{@link RiftPacket}。
 *
 * <p>用 1.20.1 的老接口 {@code NetworkRegistry.newSimpleChannel}（这个版本的 Forge 还没有
 * {@code ChannelBuilder}），注册完立刻可以用 {@code send}。</p>
 */
public final class SSNetwork {

    private static final String PROTOCOL = "1";
    private static final ResourceLocation CHANNEL_NAME =
            new ResourceLocation(Silverstar.MODID, "main");

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            CHANNEL_NAME, () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    /** 裂缝要发多远的玩家：128 格内。再远的人抬头也看不到自己头顶那片天。 */
    private static final double RIFT_RADIUS = 128.0D;

    private SSNetwork() {
    }

    /** 在 mod 构造器里调一次。 */
    public static void register() {
        CHANNEL.registerMessage(0, RiftPacket.class,
                RiftPacket::encode,
                RiftPacket::decode,
                SSNetwork::handleRift);
    }

    private static void handleRift(RiftPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        // 渲染是客户端的事，而且必须回到主线程再动 SkyRift 的状态。
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RiftClientHandler.onRift(packet.ticks(), packet.azimuth())));
        ctx.setPacketHandled(true);
    }

    /** 服务端：告诉 origin 周围的玩家“天上裂了”。 */
    public static void sendRift(ServerLevel level, Vec3 origin, int ticks, float azimuth) {
        RiftPacket packet = new RiftPacket(ticks, azimuth);
        CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                origin.x, origin.y, origin.z, RIFT_RADIUS, level.dimension())), packet);
    }

    /** 服务端：全服所有人（不限维度、不限距离）。 */
    public static void sendRiftToAll(int ticks, float azimuth) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new RiftPacket(ticks, azimuth));
    }
}
