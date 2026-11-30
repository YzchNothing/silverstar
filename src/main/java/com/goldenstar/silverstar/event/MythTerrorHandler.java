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
 * <p>拔刀剑 1.20.1 的刀挂台不是方块，而是一个 {@link BladeStandEntity}（继承原版展示框）。
 * 它被左键攻击时会先发一个可取消的 {@link SlashBladeEvent.BladeStandAttackEvent}，
 * 事件被取消 ⇒ 台子与刀都不受伤；不取消 ⇒ 走原版展示框的受伤逻辑（刀掉出来、台子可能碎）。
 * 原版那套「耀魂物品摸刀」全挂在这个事件上（结晶换 SE、宝珠换 SA、已附魔的耀魂搬附魔），
 * 我们照同一个入口接。</p>
 *
 * <p>规则：</p>
 * <ul>
 *   <li>手持 {@code slashblade:proudsoul_trapezohedron} 左键刀挂台 ⇒ <b>一律取消攻击</b>，
 *       台子不会碎、刀不会掉（和「拿着耀魂物品摸台子不砸台子」的体感一致）。</li>
 *   <li>台上那把刀的杀敌数 ≥ {@link #REQUIRED_KILLS} ⇒ 扣掉 {@code REQUIRED_KILLS} 杀敌数、消耗 1 个三八面体、
 *       在台子位置掉一枚「神秘▮▮恐怖」。</li>
 *   <li>不足门槛 ⇒ 只取消攻击，什么都不消耗、什么都不掉。</li>
 * </ul>
 *
 * <p>几个容易踩的点：</p>
 * <ul>
 *   <li>优先度用 {@link EventPriority#HIGH}：要抢在原版那几个 {@code receiveCanceled = false}
 *       的处理者（{@code BlandStandEventHandler}，文件名原样拼写）之前把它取消掉。</li>
 *   <li>三八面体用注册表查，不读 {@code SBItems} 的字段——那是 {@code @ObjectHolder} 注入的
 *       {@code null} 占位，直接引用在部分加载顺序下会拿到 null。</li>
 *   <li>创造模式不扣物品，但杀敌数照扣（杀敌数在刀上，创造也改不了「白拿」这件事，这里按常规处理）。</li>
 * </ul>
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

        // 拿了三八面体就一定不让这次攻击砸到台子：成不成都是「摸一下」。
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
