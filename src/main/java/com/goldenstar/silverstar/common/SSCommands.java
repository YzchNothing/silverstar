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

/** 服务端 /star 指令组：{@code rift} 由服务端广播 {@code RiftPacket}，128 格内玩家共享同一道缝；裂缝高度固定，只按施放者朝向绕天空球转。 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SSCommands {

    /** 不带参数时默认露 5 秒。 */
    private static final int DEFAULT_TICKS = 100;

    /** 没写朝向时兜底：正南（贴图原本朝向）。 */
    private static final float FALLBACK_AZIMUTH = 180.0F;

    /** 不带参数时默认播放：强化连段倒数第二个动作（两次挥砍）。 */
    private static final String DEFAULT_MOTION = "combo_a4_ex";

    /** 补全：列出拔刀剑注册表里的全部连段 id。 */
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

    /** /star starslow <秒> [目标]：给目标减帧；不写目标取准心 64 格内的生物（被方块挡住则按方块）。 */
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

    /** 沿视线找最近的生物，不看 {@code isPickable()}，但会被方块挡住。 */
    private static LivingEntity pickLiving(ServerPlayer player, double reach) {
        // 不用 player.pick：它只认 isPickable()，模组假人（如 dummmmmmy:target_dummy）不可拾取，准心永远选不中。
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(reach));

        // 方块挡路时，射线终点收到方块处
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

    /** /star endtime：报告主手刀的终幕冷却；无需权限，冷却记在刀身、从施放算 666 秒，换刀即另一份。 */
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

    /** 给主手刀挂剑技（写 {@code SpecialAttackType}）；不挂则默认 {@code judgement_cut}，id 不带命名空间补 {@code silverstar:}。 */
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

    /** 给主手刀挂 {@code SpecialEffect}（正式做法写在刀 json 的 {@code special_effects}，测试直接写刀状态）；id 不带命名空间补 {@code silverstar:}。 */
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

    /** 直接播放一段连段动作：{@code updateComboSeq} 会发 {@code BladeMotionEvent}、写 comboSeq、刷新 lastActionTime，后续动画与挥砍由拔刀剑驱动；id 可写全名或短名。 */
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

        // 不带命名空间先找自家连段（star_shot 这类），再找原版（combo_a4_ex 这类）。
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
        // 开幕唯一入口是 SSNetwork.openRift（终幕同用），这里只算回显数字。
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
