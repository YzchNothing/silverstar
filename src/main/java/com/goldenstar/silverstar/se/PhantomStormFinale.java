package com.goldenstar.silverstar.se;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarShotStats;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.registry.specialeffects.SpecialEffect;
import mods.flammpfeil.slashblade.slasharts.Drive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 特殊效果「幻刃风暴·终焉」。
 *
 * <p>结构照抄 SJAP 的 {@code slashblade_addon:burst_drive}（幻刃风暴）：
 * 每一刀斩出的瞬间（{@link SlashBladeEvent.DoSlashEvent}），在玩家面前额外生成一道幻影刃。
 * 与那一边不同的只有两处：</p>
 *
 * <ul>
 *   <li><b>门槛</b>：原版是「玩家经验等级 &gt; 30」，这里是 <b>≥ {@value #REQUIRED_LEVEL}</b>；</li>
 *   <li><b>伤害</b>：原版直接把本次斩击的倍率原样交回去，这里换成我们自己的口径
 *       {@code (玩家数值 + 拔刀剑数值 + 精炼数) * 1.5}。</li>
 * </ul>
 *
 * <p>为什么伤害写成「倍率」而不是直接给一个伤害值：{@link Drive#doSlash} 只是把数字存进
 * {@code EntityDrive}，真正的结算在 {@code AttackManager.areaAttack → doMeleeAttack →
 * PlayerAttackHelper.attack}，那里会再乘玩家面板攻击力（以及附魔、集中力/精炼奖励）。
 * 所以这里把目标伤害除以面板攻击力折成倍率。代价是最终值会带一点「附魔 + 集中力」的漂移，
 * 换来的是照抄原版那一整套命中判定（范围、无敌帧处理、击退、命中音效）。</p>
 *
 * <p>需求等级传 {@code REQUIRED_LEVEL - 1}：原版 tooltip 判的是 {@code requestLevel < level}
 * （严格大于），减一之后「刚满足等级」时既真的生效、提示里也是红字。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public class PhantomStormFinale extends SpecialEffect {

    /** 注册名，必须与 {@code registry.SSSpecialEffects} 里的名字、语言文件里的键一致。 */
    public static final ResourceLocation ID =
            new ResourceLocation(Silverstar.MODID, "phantom_storm_finale");

    /** 生效门槛：玩家经验等级达到这个值。 */
    public static final int REQUIRED_LEVEL = 10;

    /** 伤害倍率：{@code (玩家数值 + 拔刀剑数值 + 精炼数) * 这个数}。 */
    public static final float DAMAGE_MULTIPLIER = 1.5F;

    /** 幻影刃寿命（刻），照抄原版。 */
    private static final int DRIVE_LIFETIME = 10;

    /** 幻影刃飞行速度（格/刻），照抄原版。 */
    private static final float DRIVE_SPEED = 1.5F;

    private static final int TOOLTIP_REQUEST_LEVEL = REQUIRED_LEVEL - 1;

    public PhantomStormFinale() {
        super(TOOLTIP_REQUEST_LEVEL);
    }

    /** 每斩出一刀就多一道幻影刃。 */
    @SubscribeEvent
    public static void onDoingSlash(SlashBladeEvent.DoSlashEvent event) {
        ISlashBladeState state = event.getSlashBladeState();
        if (state == null || !state.hasSpecialEffect(ID)) {
            return;
        }
        if (!(event.getUser() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        if (player.experienceLevel < REQUIRED_LEVEL) {
            return;
        }

        ItemStack blade = player.getMainHandItem();
        float amount = (StarShotStats.playerValue(player, blade)
                + StarShotStats.bladeValue(blade)
                + StarShotStats.refine(blade)) * DAMAGE_MULTIPLIER;

        // 折算成倍率：原版结算时还会乘一次面板攻击力。
        double panel = Math.max(1.0D, player.getAttributeValue(Attributes.ATTACK_DAMAGE));
        double ratio = amount / panel;

        Drive.doSlash(player, event.getRoll(), DRIVE_LIFETIME, Vec3.ZERO, false, ratio, DRIVE_SPEED);
    }
}
