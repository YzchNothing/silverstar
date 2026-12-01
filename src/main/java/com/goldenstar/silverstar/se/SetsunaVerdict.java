package com.goldenstar.silverstar.se;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarDamage;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.registry.specialeffects.SpecialEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 特殊效果「刹那裁定」，需求等级 10：每刀额外附加 {@value #BONUS_MULTIPLIER} 的星辰伤害
 * （独立类型 {@code silverstar:star_damage}，无视护甲），命中使目标进入 {@code StarSlow} 减帧——每 3 刻只动 1 刻，卡 2 秒。
 *
 * <p>挂 {@code LivingDamageEvent} 而非 {@code DoSlashEvent}：{@code getAmount()} 已是护甲/保护削减后的实际伤害，
 * 乘 0.75 即「本刀伤害的 75%」；只认 {@code PLAYER_ATTACK}，追加的星辰伤害不会递归。
 * tooltip 判 {@code requestLevel < level}，传 {@code REQUIRED_LEVEL - 1} 让刚满 10 级既生效又红字。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public class SetsunaVerdict extends SpecialEffect {

    /** 注册名，与 {@code registry.SSSpecialEffects} 和语言文件里的键一致。 */
    public static final ResourceLocation ID = new ResourceLocation(Silverstar.MODID, "setsuna_verdict");

    /** 生效门槛：玩家经验等级达到这个值。 */
    public static final int REQUIRED_LEVEL = 10;

    /** 附加的星辰伤害占本次劈砍伤害的比例。 */
    public static final float BONUS_MULTIPLIER = 0.75F;

    private static final int TOOLTIP_REQUEST_LEVEL = REQUIRED_LEVEL - 1;

    public SetsunaVerdict() {
        super(TOOLTIP_REQUEST_LEVEL);
    }

    /** 劈中了：按这一刀的实际伤害追加 75% 的星辰伤害，并让目标开始减帧。 */
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide()) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof Player player)) {
            return;
        }
        // 只认真正的近战劈砍：我们自己追加的星辰伤害不是 PLAYER_ATTACK，不会再触发一次。
        if (!event.getSource().is(DamageTypes.PLAYER_ATTACK)) {
            return;
        }
        if (player.experienceLevel < REQUIRED_LEVEL) {
            return;
        }
        ISlashBladeState state = OneLeft.stateOf(player.getMainHandItem());
        if (state == null || !state.hasSpecialEffect(ID)) {
            return;
        }
        float bonus = event.getAmount() * BONUS_MULTIPLIER;
        if (bonus <= 0.0F) {
            return;
        }
        StarDamage.hit(target, player, bonus);
    }
}
