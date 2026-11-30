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
 * 特殊效果「刹那裁定」。
 *
 * <p>每一刀劈砍额外附加 <b>{@value #BONUS_MULTIPLIER}</b> 的<b>星辰伤害</b>。
 * 星辰伤害是独立的伤害类型（{@code silverstar:star_damage}，无视护甲），
 * 挨到它的生物会进入 {@code StarSlow} 的减帧状态——每 3 刻只动 1 刻，卡 2 秒。
 * 所以这个效果的真正价值不在那点附伤，在于<b>让目标动不了</b>。</p>
 *
 * <p>为什么挂在 {@code LivingDamageEvent} 而不是 {@code DoSlashEvent}：
 * 前者拿到的 {@code event.getAmount()} 就是这一刀<b>实际打出来的数字</b>（已经过护甲与保护削减），
 * 直接取它乘 0.75 就是货真价实的「本刀伤害的 75%」，不用去猜拔刀剑的倍率公式。
 * 只认 {@code PLAYER_ATTACK} 这一种来源，所以我们自己追加的星辰伤害不会再触发一次，不存在递归。</p>
 *
 * <p>需求等级 10。传 {@code REQUIRED_LEVEL - 1}：原版 tooltip 判的是 {@code requestLevel < level}
 * （严格大于），减一之后「刚满 10 级」既真的生效、提示里也是红字。</p>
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
