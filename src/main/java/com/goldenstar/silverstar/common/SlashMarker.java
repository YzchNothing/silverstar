package com.goldenstar.silverstar.common;

import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 给「完美次元斩」额外斩出的那几刀打标记：它与玩家自己挥刀放的是同一种实体，光看实体分不出来，
 * 判据改成「它出生时同一施法者身边正好有次元斩的球」（{@link EntityJudgementCut}，24 格内搜索）。
 * 标记写进实体持久化数据，渲染端读到就用深蓝配色，与球旁风纹统一。
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public final class SlashMarker {
    /** 渲染那边按这个键读标记，两边必须是同一个字符串。 */
    public static final String BLUE_SLASH_TAG = "silverstar_blue_slash";

    /** 球存在的时间很短，抓它的搜索半径不必太大。 */
    private static final double SEARCH_RADIUS = 24.0;

    private SlashMarker() {
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof EntitySlashEffect slash)) {
            return;
        }
        if (slash.level().isClientSide()) {
            return;
        }
        Entity shooter = slash.getShooter();
        if (shooter == null) {
            return;
        }
        boolean fromJudgementCut = !slash.level()
                .getEntitiesOfClass(EntityJudgementCut.class,
                        slash.getBoundingBox().inflate(SEARCH_RADIUS),
                        cut -> cut.getShooter() == shooter)
                .isEmpty();
        if (fromJudgementCut) {
            slash.getPersistentData().putBoolean(BLUE_SLASH_TAG, true);
        }
    }
}
