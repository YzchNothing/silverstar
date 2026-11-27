package com.goldenstar.silverstar.common;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.network.SSNetwork;
import com.mojang.brigadier.arguments.FloatArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 服务端指令：{@code /star rift [秒数]} 让天上的裂缝出现几秒再消失。
 *
 * <p>做成服务端指令而不是客户端指令，是为了多人服里也能用：服务端收指令、发 {@code RiftPacket}，
 * 周围 128 格内的玩家一起看见同一道缝。单人游戏里服务端就在本地，效果一样。</p>
 *
 * <p>裂缝朝向取“放的人当时朝着哪个方向”——SA 挥向哪边、缝就裂在哪边的天上。
 * 高度不动：裂缝在天空里的仰角范围是固定的，换朝向只是整片沿天空球横着转过去。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SSCommands {

    /** 不带参数时默认露 5 秒。 */
    private static final int DEFAULT_TICKS = 100;

    /** 没写朝向时的兜底：正南（就是贴图原本摆的位置）。 */
    private static final float FALLBACK_AZIMUTH = 180.0F;

    private SSCommands() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("star")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("rift")
                                .executes(ctx -> open(ctx.getSource(), DEFAULT_TICKS))
                                .then(Commands.argument("seconds", FloatArgumentType.floatArg(0.05F, 60.0F))
                                        .executes(ctx -> open(ctx.getSource(), Math.round(
                                                FloatArgumentType.getFloat(ctx, "seconds") * 20.0F))))));
    }

    private static int open(CommandSourceStack source, int ticks) {
        float azimuth = FALLBACK_AZIMUTH;
        Vec3 origin = source.getPosition();

        if (source.getEntity() instanceof ServerPlayer player) {
            // 玩家 yaw 0 朝正南(+Z)、90 朝西(-X)，而我们的方位角是 (sin az, cos az)：
            // 两者的关系正好是 az = -yaw。
            azimuth = -player.getYRot();
            origin = player.position();
        }

        ServerLevel level = source.getLevel();
        if (level != null) {
            SSNetwork.sendRift(level, origin, ticks, azimuth);
        }

        final float shownAzimuth = azimuth;
        source.sendSuccess(() -> Component.literal(String.format(
                "裂缝已开启：%.1f 秒，方位 %.0f°", ticks / 20.0F, shownAzimuth)), true);
        return 1;
    }
}
