package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.art.Ember;
import com.goldenstar.silverstar.art.ParadiseFalls;
import com.goldenstar.silverstar.art.StarShot;
import com.goldenstar.silverstar.art.ZhongMu;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.ability.StunManager;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 「天堂陨落」等剑技的连段状态；剑技只负责切状态，动作全在 {@code tickAction} 里每 tick 跑。
 *
 * <p>单位：{@code startAndEnd} 是动画帧，{@code timeout} 是毫秒。{@code nextOfTimeout} 必须显式给，
 * SlashBlade 不兜底，null 会在超时瞬间 NPE——踩过。</p>
 */
public final class SSComboStates {
    public static final DeferredRegister<ComboState> COMBO_STATES =
            DeferredRegister.create(ComboState.REGISTRY_KEY, Silverstar.MODID);

    public static final RegistryObject<ComboState> PARADISE_FALLS = COMBO_STATES.register("paradise_falls",
            () -> ComboState.Builder.newInstance()
                    // 借原版「次元斩」整段：1900 蓄力 → 1923 斩出 → 1928 收刀 → 1963 结束。
                    // 63 帧约 42 tick（2.1 秒）；motionLoc 取原版动作文件，帧号与动作自洽。
                    .startAndEnd(1900, 1963)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .speed(1.0f)
                    .timeout(2600)
                    .addTickAction(ParadiseFalls::tick)
                    .next(entity -> ComboStateRegistry.STANDBY.getId())
                    .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                    .build());

    /** 完美版：1923 直接斩出（跳过 23 帧蓄力）→ 1963 结束；40 帧约 27 tick（1.3 秒）。 */
    public static final RegistryObject<ComboState> PARADISE_FALLS_JUST = COMBO_STATES.register("paradise_falls_just",
            () -> ComboState.Builder.newInstance()
                    .startAndEnd(1923, 1963)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .speed(1.0f)
                    .timeout(1800)
                    .addTickAction(ParadiseFalls::tickJust)
                    .next(entity -> ComboStateRegistry.STANDBY.getId())
                    .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                    .build());

    /** 余烬：原版连段 C（400~488 帧，约 59 tick / 2 秒）；第 30 tick 斩击，命中留 3 秒后结算的余温。 */
    public static final RegistryObject<ComboState> EMBER = COMBO_STATES.register("ember",
            () -> ComboState.Builder.newInstance()
                    .startAndEnd(400, 488)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .speed(1.0f)
                    .timeout(2900)
                    .addTickAction(Ember::tick)
                    // next 指回自己 = 左键与蓄力都打不断（progressCombo / doChargeAction 会挡住）；
                    // 第 36 tick 伤害结算时由 Ember 主动切回待机。
                    .next(entity -> new net.minecraft.resources.ResourceLocation(
                            com.goldenstar.silverstar.Silverstar.MODID, "ember"))
                    .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                    .build());

    /**
     * 星击：帧段照抄原版 {@code combo_a4_ex}（800~839，第 22 帧接 {@code combo_a5ex}，超时接 {@code combo_a4_ex_end}），只换第 14 刻那一刀。
     *
     * <p>唯一偏离是 {@code priority} 用 10 而非原版 100：{@code doChargeAction} 要求新状态 priority 更低才允许切换，
     * 用 100 在 a5ex / a4_ex_end 里松手要等整段约 2 秒。</p>
     */
    public static final RegistryObject<ComboState> STAR_SHOT = COMBO_STATES.register("star_shot",
            () -> ComboState.Builder.newInstance()
                    .startAndEnd(800, 839)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .next(ComboState.TimeoutNext.buildFromFrame(22, entity -> SlashBlade.prefix("combo_a5ex")))
                    .nextOfTimeout(entity -> SlashBlade.prefix("combo_a4_ex_end"))
                    // 第 7 刻原样下劈（刀光+伤害），第 14 刻不出刀光、改放星弹。
                    .addTickAction(StarShot::tick)
                    .addHitEffect(StunManager::setStun)
                    .build());

    /**
     * 终幕：帧段照抄 {@code combo_a5ex}（900~1013，三刀 15/17/19，13~17 刻摆 posture），
     * 收尾接 {@code combo_a5ex_end}（1013~1061）；next 指回自己使整段不可打断，第 25 刻开，约 75 刻走完。
     */
    public static final RegistryObject<ComboState> ZHONG_MU = COMBO_STATES.register("zhong_mu",
            () -> ComboState.Builder.newInstance()
                    .startAndEnd(900, 1013)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .next(entity -> new net.minecraft.resources.ResourceLocation(
                            com.goldenstar.silverstar.Silverstar.MODID, "zhong_mu"))
                    .nextOfTimeout(entity -> SlashBlade.prefix("combo_a5ex_end"))
                    .addTickAction(ZhongMu::tick)
                    .addHitEffect(StunManager::setStun)
                    .build());

    private SSComboStates() {
    }
}