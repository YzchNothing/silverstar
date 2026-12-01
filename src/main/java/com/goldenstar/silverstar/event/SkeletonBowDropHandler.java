package com.goldenstar.silverstar.event;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.config.SSCommonConfig;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 玩法微调：原版骷髅被玩家击杀后不掉落弓。默认关闭，由 {@code config/silverstar-common.toml} 的
 * {@code skeletonDropsBow} 控制。
 *
 * <p>只认 {@link EntityType#SKELETON}，流浪者、凋灵骷髅与其它模组骷髅不受影响；只认玩家击杀
 * （箭与玩家施放的魔法伤害也返回玩家本人，射杀计入，驯服的狼击杀不计）；只从掉落里摘掉弓，
 * 骨头、箭、护甲原样保留。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public final class SkeletonBowDropHandler {
    private SkeletonBowDropHandler() {
    }

    @SubscribeEvent
    public static void onLivingDrops(LivingDropsEvent event) {
        if (SSCommonConfig.skeletonDropsBow()) {
            return;
        }
        if (event.getEntity().getType() != EntityType.SKELETON) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof Player)) {
            return;
        }
        event.getDrops().removeIf(drop -> drop.getItem().is(Items.BOW));
    }
}
