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
 * 「耀魂铁锭 ⇄ 锻刀石」这条兑换线。
 *
 * <p>两个方向都在刀挂台上，走同一个可取消事件
 * {@link SlashBladeEvent.BladeStandAttackEvent}（拔刀剑 1.20.1 的刀挂台是继承原版展示框的实体，
 * 没有方块、没有 GUI，所有「拿东西摸刀」都挂在这个事件上）：</p>
 * <ul>
 *   <li><b>往下换</b>：手持 {@code slashblade:proudsoul_ingot} 左键刀挂台，台上那把刀杀敌数 ≥
 *       {@link #KILLS_PER_STONE} ⇒ 扣掉 500 杀敌数、消耗 1 个耀魂铁锭、掉一枚锻刀石。
 *       不足 500 ⇒ 只取消攻击（台子和刀都不受伤），什么都不消耗。</li>
 *   <li><b>往上砸</b>：手持锻刀石左键刀挂台 ⇒ 消耗 1 个锻刀石，台上那把刀杀敌数 +500、精炼 +1。</li>
 * </ul>
 *
 * <p>两条都是「只要手里是这两样东西就取消攻击」——刀挂台是展示框，不取消就会真的被砸掉、刀掉出来。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ForgeStoneHandler {
    /** 换一枚锻刀石要扣掉的杀敌数；砸一枚锻刀石会把这同样的数字加回去。 */
    public static final int KILLS_PER_STONE = 500;

    /** 砸一枚锻刀石加的精炼数。 */
    public static final int REFINE_PER_STONE = 1;

    /** 耀魂铁锭的注册名。 */
    private static final ResourceLocation INGOT_ID = new ResourceLocation("slashblade", "proudsoul_ingot");

    private ForgeStoneHandler() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBladeStandAttack(SlashBladeEvent.BladeStandAttackEvent event) {
        Entity attacker = event.getDamageSource().getEntity();
        if (!(attacker instanceof Player player)) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        Item ingot = ForgeRegistries.ITEMS.getValue(INGOT_ID);
        Item stone = SSItems.FORGE_STONE.get();

        if (ingot != null && held.is(ingot) && !held.isEnchanted()) {
            // 铁锭 → 锻刀石。只认<b>没附魔</b>的铁锭：附魔铁锭是原版「复制 SA」的钥匙
            // （BlandStandEventHandler.eventCopySA 要吃它），我们得让路，不能把它当成兑换材料。
            event.setCanceled(true);
            if (player.level().isClientSide()) {
                return;
            }
            ISlashBladeState state = event.getSlashBladeState();
            int kills = state.getKillCount();
            if (kills < KILLS_PER_STONE) {
                return;
            }
            state.setKillCount(kills - KILLS_PER_STONE);
            consume(player, held);
            dropAt(event.getBladeStand(), new ItemStack(stone));
            return;
        }

        if (held.is(stone)) {
            // 锻刀石 → 砸刀
            event.setCanceled(true);
            if (player.level().isClientSide()) {
                return;
            }
            ISlashBladeState state = event.getSlashBladeState();
            state.setKillCount(state.getKillCount() + KILLS_PER_STONE);
            state.setRefine(state.getRefine() + REFINE_PER_STONE);
            consume(player, held);
        }
    }

    /** 非创造模式才真的扣一个。 */
    private static void consume(Player player, ItemStack held) {
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
    }

    /** 在刀挂台的位置丢出产物，拾取延迟 10 刻（免得刚丢出来就被自己吸走）。 */
    private static void dropAt(BladeStandEntity stand, ItemStack stack) {
        ItemEntity drop = new ItemEntity(stand.level(), stand.getX(), stand.getY() + 0.5D, stand.getZ(), stack);
        drop.setPickUpDelay(10);
        stand.level().addFreshEntity(drop);
    }
}
