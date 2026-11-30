package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 只在客户端存在的调试指令：换刀光的片元程序。
 *
 * <p><b>为什么是客户端指令：</b>刀光是纯视觉的东西，服务端一无所知，
 * 换哪一份也不用告诉任何人——所以根本不进 {@code /star} 那个服务端指令树，
 * 免得为了看一眼效果还要开权限。</p>
 *
 * <p>用法：{@code /stararc} 切下一份；{@code /stararc arc_water} 直接指定；
 * {@code /stararc list} 列出全部可选名字。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ArcCommand {
    private ArcCommand() {
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("stararc")
                        .executes(ctx -> {
                            String name = StarShaders.cycleArc();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("commands.silverstar.stararc.now", name), false);
                            return 1;
                        })
                        .then(Commands.literal("list").executes(ctx -> {
                            String all = String.join(" / ", StarShaders.arcNames());
                            String now = StarShaders.arcOverride();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("commands.silverstar.stararc.list", all,
                                            now == null ? Component.translatable("commands.silverstar.stararc.default") : Component.literal(now)),
                                    false);
                            return 1;
                        }))
                        .then(Commands.literal("reset").executes(ctx -> {
                            StarShaders.clearArc();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("commands.silverstar.stararc.reset"), false);
                            return 1;
                        }))
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx, builder) -> {
                                    for (String name : StarShaders.arcNames()) {
                                        builder.suggest(name);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> {
                                    String name = StringArgumentType.getString(ctx, "name");
                                    if (!StarShaders.setArc(name)) {
                                        ctx.getSource().sendFailure(
                                                Component.translatable("commands.silverstar.stararc.unknown", name));
                                        return 0;
                                    }
                                    ctx.getSource().sendSuccess(
                                            () -> Component.translatable("commands.silverstar.stararc.now", name), false);
                                    return 1;
                                })));
    }
}
