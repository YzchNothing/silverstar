package com.goldenstar.silverstar.event;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.registry.SSItems;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.entity.BladeStandEntity;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 「耀魂偏方三八面体 → 神秘▮▮恐怖」的兑换。
 *
 * <p>刀挂台是继承展示框的 {@link BladeStandEntity}，左键先发可取消的 {@link SlashBladeEvent.BladeStandAttackEvent}：
 * 取消则台子与刀都不受伤，不取消则走原版受伤逻辑（刀掉出、台子可能碎）。原版「耀魂摸刀」全挂这里，照同一入口接。</p>
 *
 * <p>手持 {@code slashblade:proudsoul_trapezohedron} 左键一律取消攻击；刀上杀敌数 ≥ {@link #REQUIRED_KILLS}
 * 才扣掉 1500 杀、消耗 1 个三八面体、在台子位置掉一枚材料，不足则什么都不消耗。</p>
 *
 * <p>坑：优先度必须 {@link EventPriority#HIGH}，抢在原版 {@code BlandStandEventHandler}（{@code receiveCanceled = false}）
 * 之前取消；三八面体走注册表查，{@code SBItems} 字段是 {@code @ObjectHolder} 注入的 null 占位；
 * 创造模式不扣物品，但杀敌数照扣。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MythTerrorHandler {
    /** 换取一枚「神秘▮▮恐怖」需要刀上已有的杀敌数（换一次扣掉这么多）。 */
    public static final int REQUIRED_KILLS = 1500;

    /** 三八面体的注册名（拔刀剑本体的耀魂材料，最高一档）。 */
    private static final ResourceLocation TRAPEZOHEDRON_ID =
            new ResourceLocation("slashblade", "proudsoul_trapezohedron");

    private MythTerrorHandler() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBladeStandAttack(SlashBladeEvent.BladeStandAttackEvent event) {
        Entity attacker = event.getDamageSource().getEntity();
        if (!(attacker instanceof Player player)) {
            return;
        }
        Item trapezohedron = ForgeRegistries.ITEMS.getValue(TRAPEZOHEDRON_ID);
        if (trapezohedron == null) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (!held.is(trapezohedron)) {
            return;
        }

        // 拿了三八面体就一定取消攻击，成不成都是「摸一下」。
        event.setCanceled(true);
        if (player.level().isClientSide()) {
            return;
        }

        ISlashBladeState state = event.getSlashBladeState();
        int kills = state.getKillCount();
        if (kills < REQUIRED_KILLS) {
            return;
        }

        state.setKillCount(kills - REQUIRED_KILLS);
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }

        BladeStandEntity stand = event.getBladeStand();
        ItemEntity drop = new ItemEntity(player.level(), stand.getX(), stand.getY() + 0.5D, stand.getZ(),
                new ItemStack(SSItems.MYTH_TERROR.get()));
        drop.setPickUpDelay(10);
        player.level().addFreshEntity(drop);
    }
}
