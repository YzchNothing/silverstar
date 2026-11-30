package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.entity.StarBallEntity;
import com.goldenstar.silverstar.entity.StarBurstEntity;
import com.goldenstar.silverstar.entity.StarMeteorArrowEntity;
import com.goldenstar.silverstar.entity.StarMeteorEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组的实体注册表。
 *
 * <p>目前只有一颗星弹（{@code silverstar:star_ball}）。碰撞箱先按 1.5 格注册，
 * 实际大小由实体自己的 {@code hitboxSize} 决定（{@link StarBallEntity#getDimensions}）。
 * <ul>
 *   <li>{@code updateInterval(1)}：每刻同步一次位置。弹体 2.6 格/刻，慢了会看到跳格。</li>
 *   <li>{@code clientTrackingRange(8)}：8 个区块内都同步，比原版箭矢远得多。</li>
 * </ul>
 */
public final class SSEntities {

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Silverstar.MODID);

    public static final RegistryObject<EntityType<StarBallEntity>> STAR_BALL =
            ENTITIES.register("star_ball", () -> EntityType.Builder
                    .<StarBallEntity>of(StarBallEntity::new, MobCategory.MISC)
                    .sized(1.5F, 1.5F)
                    .clientTrackingRange(8)
                    .updateInterval(1)
                    .build("star_ball"));

    /**
     * 星弹炸开后的那团幻境。
     *
     * <p>碰撞箱给 8×8：它不参与任何碰撞（{@code noPhysics}、{@code canBeCollidedWith=false}），
     * 但「要不要渲染这个实体」的距离判定是拿碰撞箱边长算的——
     * {@code Entity.shouldRenderAtSqrDistance} 里 {@code d = 边长 × 64 × 视距}，
     * 给 0.01 就等于「必须站在 8 格内才画」，而且 F3+B 看不出东西。
     * 原作中间那颗球本来就占八格左右，这里对齐它。</p>
     */
    public static final RegistryObject<EntityType<StarBurstEntity>> STAR_BURST =
            ENTITIES.register("star_burst", () -> EntityType.Builder
                    .<StarBurstEntity>of(StarBurstEntity::new, MobCategory.MISC)
                    .sized(2.5F, 2.5F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("star_burst"));

    /**
     * 星陨：从二十格高空砸下来的那种小弹体（原作的箭雨子箭）。
     *
     * <p>碰撞箱 0.9 是因为它是“实体”，撞到东西就炸；渲染距离按 {@code d < 4096}（64 格）判，
     * 见 {@link com.goldenstar.silverstar.entity.StarMeteorEntity#shouldRenderAtSqrDistance}。</p>
     */
    public static final RegistryObject<EntityType<StarMeteorEntity>> STAR_METEOR =
            ENTITIES.register("star_meteor", () -> EntityType.Builder
                    .<StarMeteorEntity>of(StarMeteorEntity::new, MobCategory.MISC)
                    .sized(0.9F, 0.9F)
                    .clientTrackingRange(8)
                    .updateInterval(1)
                    .build("star_meteor"));

    /**
     * 星陨主箭：在施放者头顶生成、竖直下坠，撞到地面才召唤箭雨（原作的星云之弓主箭）。
     *
     * <p>不参与实体命中（{@code canHitEntity} 恒 false），只认方块。</p>
     */
    public static final RegistryObject<EntityType<StarMeteorArrowEntity>> STAR_METEOR_ARROW =
            ENTITIES.register("star_meteor_arrow", () -> EntityType.Builder
                    .<StarMeteorArrowEntity>of(StarMeteorArrowEntity::new, MobCategory.MISC)
                    .sized(0.9F, 0.9F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("star_meteor_arrow"));

    private SSEntities() {
    }
}
