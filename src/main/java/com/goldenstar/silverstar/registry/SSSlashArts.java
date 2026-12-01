package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 剑技（SA）「天堂陨落」：SA 只决定按键切到哪个连段状态，动作在 {@link com.goldenstar.silverstar.art.ParadiseFalls}。
 *
 * <p>返回的 {@link ResourceLocation} 必须与 {@link SSComboStates} 登记名一致（{@code silverstar:paradise_falls}），否则按了没反应。
 * 一个 SA 最多挂三个状态：蓄力不足 → Fail（未给，无反应）；蓄满那几 tick 松手 → Jackpot（完美版）；
 * 继续按住再松手 → Success（普通版）。照抄原版次元斩。</p>
 */
public final class SSSlashArts {
    public static final DeferredRegister<SlashArts> SLASH_ARTS =
            DeferredRegister.create(SlashArts.REGISTRY_KEY, Silverstar.MODID);

    public static final RegistryObject<SlashArts> PARADISE_FALLS = SLASH_ARTS.register("paradise_falls",
            () -> new SlashArts(entity -> new ResourceLocation(Silverstar.MODID, "paradise_falls"))
                    .setComboStateJust(entity -> new ResourceLocation(Silverstar.MODID, "paradise_falls_just")));

    /** 「余烬」：只有一段，没有完美版。 */
    public static final RegistryObject<SlashArts> EMBER = SLASH_ARTS.register("ember",
            () -> new SlashArts(entity -> new ResourceLocation(Silverstar.MODID, "ember")));

    /**
     * 「一念§k星辰终焉」：第三把主刀的剑技；动作复用 {@link SSComboStates#STAR_SHOT}（原版 {@code combo_a4_ex} 800~839 帧），
     * 完美版与普通版同段（只按蓄满分流）；妖魂消耗写死 20，扣魂与刀损坏由 {@code ItemSlashBlade.releaseUsing} 处理。
     */
    public static final RegistryObject<SlashArts> YI_NIAN_ZHONG_YAN = SLASH_ARTS.register("yi_nian_zhong_yan",
            () -> {
                YiNianZhongYan arts = new YiNianZhongYan(entity -> SSComboStates.STAR_SHOT.getId());
                arts.setProudSoulCost(20);
                return arts;
            });

    /** 终幕要求蓄力 3 秒 = 60 刻（拔刀剑自身蓄满只需 9 刻，这是额外门槛）。 */
    public static final int HOLD_TICKS_FOR_END = 60;

    /** 只覆盖 {@code getDescription()}：1.20 的 Component 不认「§k」，乱码要给中间两字打 {@code obfuscated}；语言 key 需与 SSBladeTooltip 同形。 */
    public static final class YiNianZhongYan extends SlashArts {

        public YiNianZhongYan(java.util.function.Function<net.minecraft.world.entity.LivingEntity,
                ResourceLocation> state) {
            super(state);
        }

        /**
         * 施放分流：刀达标（杀敌 ≥ 3 万 且 精炼 ≥ 500）、不在冷却、蓄力 ≥ 3 秒走「终幕」，否则走普通星击。
         *
         * <p>蓄力 = {@code getUseDuration(stack) - timeLeft}，timeLeft 即松手时 {@code getUseItemRemainingTicks()}，无需另计。</p>
         */
        @Override
        public ResourceLocation doArts(SlashArts.ArtsType type, net.minecraft.world.entity.LivingEntity user) {
            if (type == SlashArts.ArtsType.Fail) {
                return super.doArts(type, user);
            }
            if (user instanceof net.minecraft.server.level.ServerPlayer player) {
                net.minecraft.world.item.ItemStack blade = player.getMainHandItem();
                int heldTicks = blade.getUseDuration() - player.getUseItemRemainingTicks();
                if (heldTicks >= HOLD_TICKS_FOR_END
                        && com.goldenstar.silverstar.art.ZhongMuState.isEnhanced(blade)
                        && com.goldenstar.silverstar.art.ZhongMuState.isReady(blade, player.level().getGameTime())) {
                    return SSComboStates.ZHONG_MU.getId();
                }
            }
            return SSComboStates.STAR_SHOT.getId();
        }

        @Override
        public net.minecraft.network.chat.Component getDescription() {
            // 名字拆三段：中间乱码；拼起来的整串另有 key（slash_art.silverstar.yi_nian_zhong_yan），SSBladeTooltip 靠它找剑技行，两处必须同形。
            return net.minecraft.network.chat.Component.translatable("slash_art.silverstar.yi_nian_zhong_yan.prefix")
                    .append(net.minecraft.network.chat.Component
                            .translatable("slash_art.silverstar.yi_nian_zhong_yan.middle")
                            .withStyle(net.minecraft.ChatFormatting.OBFUSCATED))
                    .append(net.minecraft.network.chat.Component.translatable("slash_art.silverstar.yi_nian_zhong_yan.suffix"));
        }
    }

    private SSSlashArts() {
    }
}
