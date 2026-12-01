package com.goldenstar.silverstar.se;

import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.specialeffects.SpecialEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 特殊效果「亡者之歌」，需求等级 30，击杀数用刀自带计数器（{@link ISlashBladeState#getKillCount()}）。
 *
 * <p>只搬「唯余其一」的追加伤害那条：每 600 杀追加本刀伤害的 15%，不封顶（6000 杀即 +150%）；
 * 没有每三刀翻倍，也不拆魔法/龙息，追加伤害直接并进本次结算。门槛是唯余其一的两倍。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public class SongOfTheDead extends SpecialEffect {
    public static final ResourceLocation ID = new ResourceLocation(Silverstar.MODID, "song_of_the_dead");

    /** 生效需求：玩家经验等级达到这个值。 */
    public static final int REQUIRED_LEVEL = 30;
    /** 见 {@link OneLeft}：传 30 的话要 31 级才变红字，传 29 才能让 30 级既生效又是红字。 */
    private static final int TOOLTIP_REQUEST_LEVEL = REQUIRED_LEVEL - 1;

    /** 每多少击杀进一档（唯余其一是 300，这里翻倍）。 */
    private static final int KILLS_PER_STEP = 600;
    /** 每档追加本刀伤害的百分比。 */
    private static final double BONUS_PER_STEP = 0.15D;

    public SongOfTheDead() {
        super(TOOLTIP_REQUEST_LEVEL);
    }

    /**
     * 命中：按击杀数把追加伤害并进本次结算（{@code LivingDamageEvent} 在护甲算完、扣血前，追加部分不吃护甲）；
     * 改 setAmount 可继承暴击/附魔/斩击范围，也避免额外无敌帧与伤害归属问题。
     */
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide() || !target.isAlive()) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof Player player)) {
            return;
        }
        // 只认近战劈砍，刀光、流星、追加伤害不会再叠一次。
        if (!event.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)) {
            return;
        }

        ISlashBladeState state = stateOf(player.getMainHandItem());
        if (!eligible(player, state)) {
            return;
        }

        int kills = state.getKillCount();
        if (kills < KILLS_PER_STEP) {
            return;
        }

        double bonus = (double) (kills / KILLS_PER_STEP) * BONUS_PER_STEP;
        float extra = (float) (event.getAmount() * bonus);
        if (extra <= 0.0F) {
            return;
        }
        event.setAmount(event.getAmount() + extra);
    }

    private static boolean eligible(Player player, ISlashBladeState state) {
        return player.experienceLevel >= REQUIRED_LEVEL
                && state != null
                && state.hasSpecialEffect(ID);
    }

    private static ISlashBladeState stateOf(ItemStack stack) {
        return stack.getCapability(ItemSlashBlade.BLADESTATE).resolve().orElse(null);
    }
}
