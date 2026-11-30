package com.goldenstar.silverstar.common;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.art.ZhongMuState;
import com.goldenstar.silverstar.entity.StarSlow;
import com.goldenstar.silverstar.network.SSNetwork;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.slashblade.CapabilitySlashBlade;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;
import java.util.Set;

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

    /** 不带参数时先播这一段：强化连段倒数第二个动作，正好两次挥砍。 */
    private static final String DEFAULT_MOTION = "combo_a4_ex";

    /** 补全用：把拔刀剑注册表里所有连段 id 都列出来。 */
    private static final SuggestionProvider<CommandSourceStack> COMBO_SUGGESTIONS = (ctx, builder) -> {
        Set<ResourceLocation> keys = ComboStateRegistry.REGISTRY.get().getKeys();
        String[] ids = keys.stream().map(ResourceLocation::toString).toArray(String[]::new);
        return SharedSuggestionProvider.suggest(ids, builder);
    };

    private SSCommands() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("star")
                        .then(Commands.literal("rift").requires(source -> source.hasPermission(2))
                                .executes(ctx -> open(ctx.getSource(), DEFAULT_TICKS))
                                .then(Commands.argument("seconds", FloatArgumentType.floatArg(0.05F, 60.0F))
                                        .executes(ctx -> open(ctx.getSource(), Math.round(
                                                FloatArgumentType.getFloat(ctx, "seconds") * 20.0F)))))
                        .then(Commands.literal("motion").requires(source -> source.hasPermission(2))
                                .executes(ctx -> playMotion(ctx.getSource(), DEFAULT_MOTION))
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .suggests(COMBO_SUGGESTIONS)
                                        .executes(ctx -> playMotion(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("sa").requires(source -> source.hasPermission(2))
                                .executes(ctx -> attachArts(ctx.getSource(), "yi_nian_zhong_yan"))
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> attachArts(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("se").requires(source -> source.hasPermission(2))
                                .executes(ctx -> attachEffect(ctx.getSource(), "phantom_storm_finale"))
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> attachEffect(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("enhance").requires(source -> source.hasPermission(2))
                                .executes(ctx -> enhanceBlade(ctx.getSource())))
                        .then(Commands.literal("starslow").requires(source -> source.hasPermission(2))
                                .then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0.05D, 600.0D))
                                        .executes(ctx -> slowFromCrosshair(ctx.getSource(),
                                                DoubleArgumentType.getDouble(ctx, "seconds")))
                                        .then(Commands.argument("target", EntityArgument.entity())
                                                .executes(ctx -> applySlow(ctx.getSource(),
                                                        DoubleArgumentType.getDouble(ctx, "seconds"),
                                                        EntityArgument.getEntity(ctx, "target"))))))
                        .then(Commands.literal("endtime")
                                .executes(ctx -> showEndCooldown(ctx.getSource()))
                                .then(Commands.literal("reset").requires(source -> source.hasPermission(2))
                                        .executes(ctx -> resetEndCooldown(ctx.getSource())))));
    }

    /**
     * /star starslow <秒> [目标]：给目标挂减帧。不写目标就取准心指向的那只。
     *
     * <p>准心射线 64 格，被方块挡住就按方块算。这里<b>不用</b> {@code player.pick}：
     * 它只认 {@code isPickable()} 的实体，而很多模组假人（例如 {@code dummmmmmy:target_dummy}）
     * 把自己设成不可拾取，于是准心永远选不中。这里自己打射线，只看 {@code LivingEntity}。</p>
     */
    private static int slowFromCrosshair(CommandSourceStack source, double seconds) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only.target"));
            return 0;
        }
        LivingEntity picked = pickLiving(player, 64.0D);
        if (picked == null) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.no_target"));
            return 0;
        }
        return applySlow(source, seconds, picked);
    }

    /**
     * 沿视线找最近的生物，不看 {@code isPickable()}，但会被方块挡住。
     */
    private static LivingEntity pickLiving(ServerPlayer player, double reach) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(reach));

        // 方块挡路时，射线终点收到方块那里
        HitResult blockHit = player.pick(reach, 1.0F, false);
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            end = blockHit.getLocation();
        }

        AABB search = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1.0D);
        LivingEntity nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (LivingEntity candidate : player.level().getEntitiesOfClass(LivingEntity.class, search,
                e -> e != player && !e.isSpectator() && e.isAlive())) {
            AABB box = candidate.getBoundingBox().inflate(candidate.getPickRadius());
            Optional<Vec3> hit = box.clip(eye, end);
            if (hit.isEmpty()) {
                continue;
            }
            double dist = eye.distanceToSqr(hit.get());
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = candidate;
            }
        }
        return nearest;
    }

    /** 真正挂减帧：秒数换成刻、钳到 1~12000 刻（最长 10 分钟）。 */
    private static int applySlow(CommandSourceStack source, double seconds, Entity target) {
        if (!(target instanceof LivingEntity living)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.not_living",
                    target.getDisplayName()));
            return 0;
        }
        int ticks = Mth.clamp((int) Math.round(seconds * 20.0D), 1, 12000);
        StarSlow.apply(living, ticks);
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.slow",
                living.getDisplayName(),
                String.format("%.2f", ticks / 20.0D),
                ticks), false);
        return ticks;
    }

    /** /star endtime reset：把手上这把刀的终幕冷却清零，立刻可以再放一次。 */
    private static int resetEndCooldown(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.need_blade"));
            return 0;
        }
        ZhongMuState.resetCooldown(stack);
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.endtime.reset"), false);
        return 1;
    }

    /**
     * /star endtime：报一下手上这把刀的终幕冷却。
     *
     * <p>不需要管理员权限（这条指令没有 permission 要求），生存里也能随时看。
     * 冷却记在刀身上、从施放那一刻算 666 秒，所以换刀就是另一份冷却。</p>
     */
    private static int showEndCooldown(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.need_blade"));
            return 0;
        }
        int seconds = ZhongMuState.cooldownSeconds(stack, player.level().getGameTime());
        if (seconds <= 0) {
            source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.endtime.ready"), false);
            return 1;
        }
        int minutes = seconds / 60;
        int rest = seconds % 60;
        Component pretty = minutes > 0
                ? Component.translatable("commands.silverstar.star.ok.endtime.minutes", minutes, rest)
                : Component.translatable("commands.silverstar.star.ok.endtime.seconds", rest);
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.endtime.cooling",
                pretty, seconds), false);
        return 1;
    }

    /** /star enhance：把主手那把刀强行练到「终幕」的门槛（杀敌 3 万、精炼 500），方便测试。 */
    private static int enhanceBlade(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only.blade"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.not_blade"));
            return 0;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.no_state"));
            return 0;
        }
        state.setKillCount(ZhongMuState.REQUIRED_KILLS);
        state.setRefine(ZhongMuState.REQUIRED_REFINE);
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.enhanced",
                ZhongMuState.REQUIRED_KILLS, ZhongMuState.REQUIRED_REFINE), false);
        return 1;
    }

    /**
     * 给手上的拔刀剑挂一门剑技：写刀状态里的 {@code SpecialAttackType}。     *
     * <p>拔刀剑按这一格决定右键蓄满松手放哪门 SA（{@code ISlashBladeState.getSlashArts()}），
     * 不设就是默认的 {@code judgement_cut}。所以 SA 光注册还不够，刀上必须挂上它。</p>
     *
     * <p>id 不带命名空间时补 {@code silverstar:}，写全名可以挂原版剑技。</p>
     */
    private static int attachArts(CommandSourceStack source, String id) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only.blade"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.not_blade"));
            return 0;
        }
        ResourceLocation loc = id.contains(":")
                ? new ResourceLocation(id)
                : new ResourceLocation(Silverstar.MODID, id);
        if (!mods.flammpfeil.slashblade.registry.SlashArtsRegistry.REGISTRY.get().containsKey(loc)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.unknown_art", loc.toString()));
            return 0;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.no_arts_state"));
            return 0;
        }
        state.setSlashArtsKey(loc);
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.arts", loc.toString()), true);
        return 1;
    }

    /**
     * 给手上的拔刀剑挂一个特殊效果（{@code SpecialEffect}）。
     *
     * <p>正式做法是写在刀的 json 的 {@code special_effects} 列表里，测试时那样改要重启，
     * 所以这里直接写刀状态。id 不带命名空间时补 {@code silverstar:}，写全名也能挂原版或附属包的效果。</p>
     */
    private static int attachEffect(CommandSourceStack source, String id) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only.blade"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.not_blade"));
            return 0;
        }
        ResourceLocation loc = id.contains(":")
                ? new ResourceLocation(id)
                : new ResourceLocation(Silverstar.MODID, id);
        if (!mods.flammpfeil.slashblade.registry.SpecialEffectsRegistry.REGISTRY.get().containsKey(loc)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.unknown_se", loc.toString()));
            return 0;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.no_state"));
            return 0;
        }
        boolean added = state.addSpecialEffect(loc);
        if (!added) {
            source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.se_exists", loc.toString()), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.se", loc.toString()), true);
        return 1;
    }

    /**
     * 直接播放拔刀剑的某一段连段动作，不走输入、不走连段进度。
     *
     * <p>实现就是官方给的那条路：{@code ISlashBladeState.updateComboSeq(实体, 连段 id)} ——
     * 它会发 {@code BladeMotionEvent}、写 comboSeq、刷新 lastActionTime，再执行这段的 clickAction。
     * 之后每刻的动画与挥砍（{@code tickAction} 里的 {@code AttackManager.doSlash}）由拔刀剑自己驱动。</p>
     *
     * <p>id 可以写全名 {@code slashblade:combo_a4_ex}，也可以只写 {@code combo_a4_ex}。</p>
     */
    private static int playMotion(CommandSourceStack source, String id) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.player_only.motion"));
            return 0;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.not_blade.motion"));
            return 0;
        }

        // 带命名空间就直接用；不带就先按我们的 modid 找（star_shot 这类自家连段），
        // 找不到再按 slashblade 找（combo_a4_ex 这类原版连段）。
        ResourceLocation loc = null;
        if (id.indexOf(':') >= 0) {
            loc = ResourceLocation.tryParse(id);
        } else {
            ResourceLocation own = new ResourceLocation(Silverstar.MODID, id);
            loc = ComboStateRegistry.REGISTRY.get().containsKey(own) ? own : SlashBlade.prefix(id);
        }
        if (loc == null || !ComboStateRegistry.REGISTRY.get().containsKey(loc)) {
            source.sendFailure(Component.translatable("commands.silverstar.star.err.unknown_combo", id));
            return 0;
        }

        final ResourceLocation resolved = loc;
        stack.getCapability(CapabilitySlashBlade.BLADESTATE)
                .ifPresent(state -> state.updateComboSeq(player, resolved));
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.combo", resolved.toString()), true);
        return 1;
    }

    private static int open(CommandSourceStack source, int ticks) {
        // 开幕只有 SSNetwork.openRift 这一个入口（终幕调的是同一个），
        // 这里只负责算回显用的数字，不再自己拼包参数。
        if (source.getEntity() instanceof ServerPlayer player) {
            SSNetwork.RiftFill fill = SSNetwork.openRift(player, ticks);
            Component fillName = fill.content().isEmpty()
                    ? Component.translatable(fill.gold()
                            ? "commands.silverstar.star.fill.gold"
                            : "commands.silverstar.star.fill.default")
                    : Component.literal(fill.content());
            source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.rift",
                    String.format("%.1f", ticks / 20.0F),
                    String.format("%.0f", fill.azimuth()),
                    fillName), true);
            return 1;
        }

        ServerLevel level = source.getLevel();
        if (level != null) {
            SSNetwork.sendRift(level, source.getPosition(), ticks, FALLBACK_AZIMUTH);
        }
        source.sendSuccess(() -> Component.translatable("commands.silverstar.star.ok.rift.console",
                String.format("%.1f", ticks / 20.0F)), true);
        return 1;
    }
}
