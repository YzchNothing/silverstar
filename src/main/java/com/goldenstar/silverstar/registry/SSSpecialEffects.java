package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.se.Afterglow;
import com.goldenstar.silverstar.se.GoldShards;
import com.goldenstar.silverstar.se.OneLeft;
import com.goldenstar.silverstar.se.PhantomStormFinale;
import com.goldenstar.silverstar.se.SetsunaVerdict;
import com.goldenstar.silverstar.se.SongOfTheDead;
import com.goldenstar.silverstar.se.StarEclipse;
import mods.flammpfeil.slashblade.registry.specialeffects.SpecialEffect;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 特殊效果（SE）注册表：注册名就是刀数据文件 {@code special_effects} 里的名字，三处必须一致——
 * 这里的 {@code "one_left"}、刀 JSON 的 {@code "silverstar:one_left"}、语言文件的 {@code se.silverstar.one_left}。
 */
public final class SSSpecialEffects {
    public static final DeferredRegister<SpecialEffect> SPECIAL_EFFECT =
            DeferredRegister.create(SpecialEffect.REGISTRY_KEY, Silverstar.MODID);

    /** 唯余其一：按击杀数堆第二段伤害，每三刀翻倍一次。 */
    public static final RegistryObject<SpecialEffect> ONE_LEFT =
            SPECIAL_EFFECT.register("one_left", OneLeft::new);

    /** 星蚀：给目标叠星痕，连击引爆、死亡传染。 */
    public static final RegistryObject<SpecialEffect> STAR_ECLIPSE =
            SPECIAL_EFFECT.register("star_eclipse", StarEclipse::new);

    /** 余温：命中盖「余温」印记，带印记目标追加伤害并刷新；印记目标被打死时回血、把印记递给周围。 */
    public static final RegistryObject<SpecialEffect> AFTERGLOW =
            SPECIAL_EFFECT.register("afterglow", Afterglow::new);

    /** 碎金：残光（按目标已掉血量追加）+ 三段追伤（后续 1/3/5 tick 各追一段）。 */
    public static final RegistryObject<SpecialEffect> GOLD_SHARDS =
            SPECIAL_EFFECT.register("gold_shards", GoldShards::new);

    /** 幻刃风暴·终焉：每斩出一刀，额外多一道幻影刃（照抄 SJAP 幻刃风暴，只换了门槛与伤害口径）。 */
    public static final RegistryObject<SpecialEffect> PHANTOM_STORM_FINALE =
            SPECIAL_EFFECT.register("phantom_storm_finale", PhantomStormFinale::new);

    /** 刹那裁定：每一刀附加 75% 的星辰伤害，挨到的人减帧（每 3 刻只动 1 刻）。 */
    public static final RegistryObject<SpecialEffect> SETSUNA_VERDICT =
            SPECIAL_EFFECT.register("setsuna_verdict", SetsunaVerdict::new);

    /** 亡者之歌：只搬唯余其一的追加伤害那一半（每 600 杀 +15%，不封顶），不翻倍、不拆伤害类型。 */
    public static final RegistryObject<SpecialEffect> SONG_OF_THE_DEAD =
            SPECIAL_EFFECT.register("song_of_the_dead", SongOfTheDead::new);

    private SSSpecialEffects() {
    }
}
