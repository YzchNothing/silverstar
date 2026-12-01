package com.goldenstar.silverstar.event;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.registry.SSItems;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.entity.BladeStandEntity;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 「亡魂意志·赝品」仪式：台上放杀敌数 ≥ {@link #REQUIRED_KILLS} 的刀，用龙蛋 / 下界之星 / 下界合金锭
 * 分别左键台子（顺序随意、三样不消耗），三样敲齐掉一枚赝品，该刀永久标记「已领过」（一把刀只出一枚）。
 * 手持赝品左键台子：消耗一枚、台上刀 +{@link #KILLS_PER_WILL} 杀敌数，无次数上限。
 *
 * <p>每条分支都必须取消事件：刀挂台继承展示框，左键先发可取消的 {@link SlashBladeEvent.BladeStandAttackEvent}，
 * 没人取消就落回 {@code super.hurt()}，台上的刀会被打下来。进度写刀自己的 NBT（随刀走，换台/换玩家仍在），
 * 不写台子。优先度 {@link EventPriority#HIGH} 要抢在原版 {@code BlandStandEventHandler} 前取消；
 * 杀敌不足时静默（不记进度/不响/不掉）。附魔耀魂铁锭是原版复制 SA 的钥匙，这里不碰，无冲突。
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RevenantWillHandler {
    /** 仪式门槛：台上这把刀的杀敌数至少要到这个数，敲打才算数。 */
    public static final int REQUIRED_KILLS = 2000;

    /** 一枚赝品能给刀加多少杀敌数。 */
    public static final int KILLS_PER_WILL = 1000;

    /** 刀身上的进度位（三类材料各占一位）。 */
    private static final String STEP_TAG = "SilverStarReplicaStep";
    /** 刀身上「已经领过一枚」的标记，防止同一把刀刷材料。 */
    private static final String CLAIMED_TAG = "SilverStarReplicaClaimed";

    private static final int STEP_DRAGON_EGG = 1;
    private static final int STEP_NETHER_STAR = 1 << 1;
    private static final int STEP_NETHERITE_INGOT = 1 << 2;
    private static final int STEP_ALL = STEP_DRAGON_EGG | STEP_NETHER_STAR | STEP_NETHERITE_INGOT;

    private RevenantWillHandler() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBladeStandAttack(SlashBladeEvent.BladeStandAttackEvent event) {
        Entity attacker = event.getDamageSource().getEntity();
        if (!(attacker instanceof Player player)) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        boolean will = held.is(SSItems.REVENANT_WILL.get());
        int step = stepOf(held);
        if (!will && step == 0) {
            return;
        }

        // 拿着这几样东西时别让攻击落到台子上，否则原版会把台上的刀打下来。
        event.setCanceled(true);
        if (player.level().isClientSide()) {
            return;
        }

        ISlashBladeState state = event.getSlashBladeState();
        if (will) {
            useWill(event, player, held, state);
            return;
        }
        offerStep(event, player, step, state);
    }

    /** 手持赝品：消耗一枚、刀 +1000 杀敌数（不设上限）。 */
    private static void useWill(SlashBladeEvent.BladeStandAttackEvent event, Player player, ItemStack held,
                                ISlashBladeState state) {
        state.setKillCount(state.getKillCount() + KILLS_PER_WILL);
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        BladeStandEntity stand = event.getBladeStand();
        stand.level().playSound(null, stand.getX(), stand.getY(), stand.getZ(),
                SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    /** 手持三类材料之一：记一位进度，凑齐三样就掉赝品。 */
    private static void offerStep(SlashBladeEvent.BladeStandAttackEvent event, Player player, int step,
                                  ISlashBladeState state) {
        // 每次敲都重新查杀敌数：刀被用掉杀敌数之后，剩下的步骤就不作数了。
        if (state.getKillCount() < REQUIRED_KILLS) {
            return;
        }
        CompoundTag tag = event.getBlade().getOrCreateTag();
        if (tag.getBoolean(CLAIMED_TAG)) {
            return;
        }
        int done = tag.getInt(STEP_TAG);
        if ((done & step) != 0) {
            return;
        }
        done |= step;
        tag.putInt(STEP_TAG, done);

        BladeStandEntity stand = event.getBladeStand();
        if (done != STEP_ALL) {
            // 前两次：破坏紫水晶方块。
            stand.level().playSound(null, stand.getX(), stand.getY(), stand.getZ(),
                    SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 1.0F, 1.0F);
            return;
        }

        // 第三次：末影龙吼，台下掉一枚赝品。
        tag.putBoolean(CLAIMED_TAG, true);
        stand.level().playSound(null, stand.getX(), stand.getY(), stand.getZ(),
                SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 1.0F, 1.0F);
        dropAt(stand, new ItemStack(SSItems.REVENANT_WILL.get()));
    }

    /** 三类材料对应哪一位进度，其它物品返回 0。 */
    private static int stepOf(ItemStack held) {
        if (held.is(Items.DRAGON_EGG)) {
            return STEP_DRAGON_EGG;
        }
        if (held.is(Items.NETHER_STAR)) {
            return STEP_NETHER_STAR;
        }
        if (held.is(Items.NETHERITE_INGOT)) {
            return STEP_NETHERITE_INGOT;
        }
        return 0;
    }

    /** 在刀挂台的位置丢出产物，拾取延迟 10 刻（免得刚丢出来就被自己吸走）。 */
    private static void dropAt(BladeStandEntity stand, ItemStack stack) {
        ItemEntity drop = new ItemEntity(stand.level(), stand.getX(), stand.getY() + 0.5D, stand.getZ(), stack);
        drop.setPickUpDelay(10);
        stand.level().addFreshEntity(drop);
    }
}
