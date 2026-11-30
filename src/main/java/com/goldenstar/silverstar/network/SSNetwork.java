package com.goldenstar.silverstar.network;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.client.RiftClientHandler;
import com.goldenstar.silverstar.client.RiftSoundClient;
import com.goldenstar.silverstar.client.SSBlackWorld;
import com.goldenstar.silverstar.client.SSScreenShake;
import com.goldenstar.silverstar.client.StarRender;
import com.goldenstar.silverstar.client.StarSlot;
import com.goldenstar.silverstar.entity.StarSlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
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
        CHANNEL.registerMessage(1, ShakePacket.class,
                ShakePacket::encode,
                ShakePacket::decode,
                SSNetwork::handleShake);
        CHANNEL.registerMessage(2, BlackWorldPacket.class,
                BlackWorldPacket::encode,
                BlackWorldPacket::decode,
                SSNetwork::handleBlackWorld);
        CHANNEL.registerMessage(3, RiftSoundPacket.class,
                RiftSoundPacket::encode,
                RiftSoundPacket::decode,
                SSNetwork::handleRiftSound);
        CHANNEL.registerMessage(4, StarSlowPacket.class,
                StarSlowPacket::encode,
                StarSlowPacket::decode,
                SSNetwork::handleStarSlow);
    }

    private static void handleStarSlow(StarSlowPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        // 到期刻要用客户端世界的 gameTime 算，所以这一步必须交给客户端类，不能在 common 里取
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.goldenstar.silverstar.client.StarSlowClient.applySlow(packet.entityId(), packet.ticks())));
        ctx.setPacketHandled(true);
    }

    /** 服务端：告诉正在看这只生物的玩家「它要卡多久」——两边一起卡才像减帧。 */
    public static void sendStarSlow(LivingEntity target, int ticks) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> target),
                new StarSlowPacket(target.getId(), ticks));
    }

    private static void handleRiftSound(RiftSoundPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> RiftSoundClient::playSpawn));
        ctx.setPacketHandled(true);
    }

    /** 服务端：全服所有人听见天裂开的那一声（末地传送门开启）。 */
    public static void sendRiftSoundAll() {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new RiftSoundPacket());
    }

    private static void handleShake(ShakePacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> SSScreenShake.shakeInRadius(packet.center(), packet.radius(),
                        packet.intensity(), packet.duration(),
                        SSScreenShake.ShakeType.byId(packet.typeId()))));
        ctx.setPacketHandled(true);
    }

    private static void handleBlackWorld(BlackWorldPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> SSBlackWorld.start(packet.center())));
        ctx.setPacketHandled(true);
    }

    /** 服务端：让 center 附近 60 格的玩家镜头抖起来（sky_ripper 的半径）。 */
    public static void sendShake(ServerLevel level, Vec3 center, float intensity, int duration,
                                 int typeId, float frequency, double radius) {
        CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        center.x, center.y, center.z, radius, level.dimension())),
                new ShakePacket(intensity, duration, typeId, frequency, center, radius));
    }

    /** 服务端：让 origin 附近 128 格的玩家看到一次"世界变黑"（1 秒）。 */
    public static void sendBlackWorld(ServerLevel level, Vec3 origin) {
        CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        origin.x, origin.y, origin.z, RIFT_RADIUS, level.dimension())),
                new BlackWorldPacket(origin));
    }

    private static void handleRift(RiftPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        // 渲染是客户端的事，而且必须回到主线程再动 SkyRift 的状态。
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RiftClientHandler.onRift(packet.ticks(), packet.azimuth(),
                        packet.content(), packet.gold())));
        ctx.setPacketHandled(true);
    }

    /**
     * 开一道幕需要的三个参数：朝哪、洞里填什么程序、是不是金色。
     *
     * <p>方位角是 {@link com.goldenstar.silverstar.client.SkyRift} 的约定（角度，0 = 正南、90 = 正东，
     * 几何上是 {@code (sin az, cos az)}），而玩家 yaw 朝的是 {@code (-sin yaw, cos yaw)}，
     * 所以两者差一个符号：{@code azimuth = -yaw}。这一步以前在两个调用点各写一遍，
     * 终幕那边漏了，东西方向就会镜像。</p>
     */
    public record RiftFill(float azimuth, String content, boolean gold) {
    }

    /**
     * 由「放招的人 + 他手里那把刀」算出开幕参数。
     *
     * <p>洞里的填充取刀自己 json 里 {@code star_render} 的 sky 槽内容（例如幻想测试刀 = {@code arc_fantasy}），
     * 空串交给客户端走默认青白星河。</p>
     */
    public static RiftFill riftFillFor(ServerPlayer player, ItemStack blade) {
        String content = "";
        boolean gold = false;
        try {
            StarRender palette = StarRender.of(blade);
            if (palette != null) {
                gold = palette.gold();
                String sky = palette.content(StarSlot.SKY);
                content = sky == null ? "" : sky;
            }
        } catch (RuntimeException ignored) {
            // 调色板没加载好就按默认星河处理，不能因为一个填充样式把招式弄崩。
        }
        return new RiftFill(-player.getYRot(), content, gold);
    }

    /**
     * 开一道幕 —— 这是唯一入口，{@code /star rift} 与终幕都调它。
     *
     * <p>方位（{@code azimuth = -yaw}）、洞里填什么（他手里那把刀的 sky 槽）、是不是金色，
     * 全在这里一次算完；调用方只管说「给这个玩家开多少刻」。返回本次用的参数，
     * 方便指令把「方位 / 填充」回显给玩家。</p>
     */
    public static RiftFill openRift(ServerPlayer player, int ticks) {
        RiftFill fill = riftFillFor(player, player.getMainHandItem());
        sendRift(player.serverLevel(), player.position(), ticks,
                fill.azimuth(), fill.content(), fill.gold());
        return fill;
    }

    /**
     * 服务端：告诉<b>同一个维度里的所有人</b>“天上裂了”。洞里填什么由 content/gold 决定（空串 = 默认）。
     *
     * <p>范围是<b>整个维度</b>，不是 {@link #RIFT_RADIUS} 格：光幕画在天上，本来就不该只有
     * 跑到跟前的人才看得见——离得远的人抬头照样能看到同一片天。跨维度仍然收不到
     * （别的维度没有这片天，方位角也没有意义）。</p>
     *
     * <p>震屏与黑屏不跟着放宽，它们还是按自己那点半径发（远处的人不该被震、也不该被黑屏），
     * 见 {@link #sendShake} 与 {@link #sendBlackWorld}。</p>
     */
    public static void sendRift(ServerLevel level, Vec3 origin, int ticks, float azimuth,
                                String content, boolean gold) {
        RiftPacket packet = new RiftPacket(ticks, azimuth, content, gold);
        CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), packet);
        // 天幕出现的同时全世界都听见“末地传送门：开启”。
        sendRiftSoundAll();
    }

    /** 默认填充（青白星河）的简便版。 */
    public static void sendRift(ServerLevel level, Vec3 origin, int ticks, float azimuth) {
        sendRift(level, origin, ticks, azimuth, "", false);
    }

    /** 服务端：全服所有人（不限维度、不限距离）。 */
    public static void sendRiftToAll(int ticks, float azimuth) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new RiftPacket(ticks, azimuth, "", false));
        sendRiftSoundAll();
    }
}
