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
 * 特殊效果「幻刃风暴·终焉」：结构照抄 SJAP 的 {@code slashblade_addon:burst_drive}，
 * 每刀斩出时（{@link SlashBladeEvent.DoSlashEvent}）在玩家面前额外生成一道幻影刃。
 *
 * <p>与原版不同两处：门槛改为 ≥ {@value #REQUIRED_LEVEL}；伤害改为 {@code (玩家数值 + 拔刀剑数值 + 精炼数) * 1.5}。
 * 写成倍率是因为 {@link Drive#doSlash} 只存数字，真正结算在 {@code AttackManager.areaAttack → doMeleeAttack →
 * PlayerAttackHelper.attack} 还会乘面板攻击力与附魔、集中力/精炼奖励；代价是最终值有漂移，换来原版整套命中判定。</p>
 *
 * <p>传 {@code REQUIRED_LEVEL - 1}：tooltip 判 {@code requestLevel < level}，减一后刚满足等级时既生效又红字。</p>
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
