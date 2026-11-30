package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 剑技（SA）「天堂陨落」。
 *
 * <p>拔刀剑里一个剑技要做的事很少：告诉游戏“按这个键该切到哪个连段状态”。
 * 真正的动作写在那个状态里（见 {@link com.goldenstar.silverstar.art.ParadiseFalls}）。</p>
 *
 * <p>这里返回的 {@link ResourceLocation} 就是连段状态的名字，必须和 {@link SSComboStates}
 * 里登记的名字一模一样（{@code silverstar:paradise_falls}），对不上就是按了没反应。</p>
 * <p>一个剑技在拔刀剑里最多挂三个连段状态，靠<b>松手的时机</b>分流：</p>
 * <ul>
 *   <li>蓄力不足（不到充满）→ {@code Fail}，这里没给，按了没反应；</li>
 *   <li>正好在充满的那几 tick 内松手 → {@code Jackpot}，走 {@code setComboStateJust} 那一条（完美版）；</li>
 *   <li>充满之后继续按住再松手 → {@code Success}，走构造器那一条（普通版）。</li>
 * </ul>
 * <p>这正是原版「次元斩 / 完美次元斩」的做法，我们照抄成两段。</p>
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
     * 「一念§k星辰终焉」：第三把主刀的剑技。
     *
     * <p>动作直接复用 {@link SSComboStates#STAR_SHOT}（原版强化连段 {@code combo_a4_ex} 的
     * 800~839 帧），所以不用再登记新的连段与人形动作。完美版与普通版都指向同一段——
     * 用户要求「不区分档位，只看是否蓄满」，那就让 Jackpot 和 Success 落到同一个地方。</p>
     *
     * <p>妖魂消耗写死 20（{@link SlashArts#setProudSoulCost(int)}）。扣魂、魂不够扣坏刀
     * 都由 {@code ItemSlashBlade.releaseUsing} 自己处理，我们不用管。</p>
     */
    public static final RegistryObject<SlashArts> YI_NIAN_ZHONG_YAN = SLASH_ARTS.register("yi_nian_zhong_yan",
            () -> {
                YiNianZhongYan arts = new YiNianZhongYan(entity -> SSComboStates.STAR_SHOT.getId());
                arts.setProudSoulCost(20);
                return arts;
            });

    /** 放出「终幕」要求的蓄力时长：3 秒 = 60 刻（拔刀剑自身蓄满只要 9 刻，这里是我们加的额外门槛）。 */
    public static final int HOLD_TICKS_FOR_END = 60;

    /**
     * 只为了显示名：「§k」在 1.20 的 Component 里不生效（那是 1.12 以前的写法），
     * 要乱码效果得给那两个字打 {@code obfuscated} 样式，所以覆盖 {@code getDescription()}。
     * 拔刀剑的刀提示就是拿这个方法渲染剑技名的（{@code slashblade.tooltip.slash_art}）。
     */
    public static final class YiNianZhongYan extends SlashArts {

        public YiNianZhongYan(java.util.function.Function<net.minecraft.world.entity.LivingEntity,
                ResourceLocation> state) {
            super(state);
        }

        /**
         * 施放时二选一：
         * <ul>
         *   <li>刀够格（杀敌数 ≥ 3 万 且 精炼数 ≥ 500）、不在冷却里、<b>而且这一发蓄了 3 秒以上</b>
         *       → 走「终幕」那一段；</li>
         *   <li>其余情况（没达标 / 冷却中 / 蓄得不够久）→ 还是普通星击。</li>
         * </ul>
         *
         * <p>蓄力时长怎么算：拔刀剑的 {@code releaseUsing} 里 {@code elapsed = getUseDuration(stack) - timeLeft}，
         * 而 {@code timeLeft} 就是松手那一刻 {@code player.getUseItemRemainingTicks()}——
         * 所以这里用同一个算式就能拿到"按了多久"，不用自己另外计数。</p>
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
            // 名字拆三段拼：中间那段乱码（原作就是这么写的），三段都进语言文件，
            // 拼起来的整串另有一条 key（slash_art.silverstar.yi_nian_zhong_yan），
            // SSBladeTooltip 靠那条找「剑技那一行」，所以两处必须保持同形。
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
