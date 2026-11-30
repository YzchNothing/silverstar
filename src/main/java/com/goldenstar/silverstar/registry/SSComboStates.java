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
 * 「天堂陨落」用到的连段状态。
 *
 * <p>剑技本身只负责把玩家切到这个状态，动作全在 {@code tickAction} 里每 tick 跑一次。</p>
 *
 * <p>两个容易搞混的单位，改参数前务必记住：</p>
 * <ul>
 *   <li>{@code startAndEnd} 是<b>动画帧</b>，决定这个状态活多久、动作播到第几帧；</li>
 *   <li>{@code timeout} 是<b>毫秒</b>，超过它就会切到 {@code nextOfTimeout} 指定的状态。</li>
 * </ul>
 *
 * <p>{@code nextOfTimeout} 必须显式给。<b>SlashBlade 不会兜底</b>，不给就保持 null，
 * 一旦超时立刻 NPE 崩游戏——这个错我们真踩过。</p>
 */
public final class SSComboStates {
    public static final DeferredRegister<ComboState> COMBO_STATES =
            DeferredRegister.create(ComboState.REGISTRY_KEY, Silverstar.MODID);

    public static final RegistryObject<ComboState> PARADISE_FALLS = COMBO_STATES.register("paradise_falls",
            () -> ComboState.Builder.newInstance()
                    // 普通版：借原版「次元斩」那一整段 —— 1900 拔刀蓄力 → 1923 斩出 → 1928 收刀 → 1963 结束。
                    // 63 帧约合 42 tick（2.1 秒），人体动作也登记成同一段（见 PlayerAnimRegister）。
                    // motionLoc 取原版动作文件，让“这段帧号属于谁”自洽。
                    .startAndEnd(1900, 1963)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .speed(1.0f)
                    .timeout(2600)
                    .addTickAction(ParadiseFalls::tick)
                    .next(entity -> ComboStateRegistry.STANDBY.getId())
                    .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                    .build());

    /**
     * 完美版：借原版「完美次元斩」那一段 —— 1923 直接斩出（跳过 23 帧拔刀蓄力）→ 1963 结束。
     * 40 帧约合 27 tick（1.3 秒）。
     */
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

    /**
     * 「余烬」：借原版连段 C 那一段（400~488 帧，约 59 tick / 2 秒）。
     * 斩击落在第 30 tick，命中后目标身上留一层三秒后结算的余温。
     */
    public static final RegistryObject<ComboState> EMBER = COMBO_STATES.register("ember",
            () -> ComboState.Builder.newInstance()
                    .startAndEnd(400, 488)
                    .motionLoc(DefaultResources.ExMotionLocation)
                    .priority(10)
                    .speed(1.0f)
                    .timeout(2900)
                    .addTickAction(Ember::tick)
                    // next 指回自己 = 这段动作期间“不许打断”。
                    // 原版所有剑技段都是这么写的：progressCombo 看到 next == cur 直接返回 NONE，
                    // 左键挥刀被挡；doChargeAction 也有同形态的保护，蓄力同样被挡。
                    // 什么时候放开？由 Ember 在第 36 tick（伤害结算那一刻）主动切回待机。
                    .next(entity -> new net.minecraft.resources.ResourceLocation(
                            com.goldenstar.silverstar.Silverstar.MODID, "ember"))
                    .nextOfTimeout(entity -> ComboStateRegistry.NONE.getId())
                    .build());

    /**
     * 新剑技「星击」：帧段与收尾**照抄**原版强化连段 {@code combo_a4_ex}，只换掉第 14 刻那一刀。
     *
     * <p>帧段 800~839、第 22 帧接 {@code combo_a5ex}、超时接 {@code combo_a4_ex_end}、命中僵直也给，
     * 都与原版一致。上一版我自作主张改了收尾方式，会把动作从中间截断——那才是不好看的原因。</p>
     *
     * <p><b>唯一有意偏离原版的是 {@code priority}：原版 100，这里用 10</b>（和「余烬」「天堂陨落」一致）。
     * 原因在 {@code ISlashBladeState.doChargeAction} 的最后一关：
     * {@code current.getPriority() > 新状态.getPriority()} 才允许切换。
     * 用 100 的话，上挑 {@code combo_a5ex}、收尾 {@code combo_a4_ex_end} 这些 priority 也是 100 的状态里
     * 松手等于白按（得等整段约 2 秒演完）；用 10 就能像别的剑技一样随时接上。</p>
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
     * 「终幕·星河欲转千帆舞」：帧段**照抄**原版强化连段 {@code combo_a5ex}（900~1013，三刀 15/17/19，
     * 第 13~17 刻摆 posture），收尾也照抄它的 {@code combo_a5ex_end}（1013~1061，收刀动作）。
     *
     * <p>{@code next} 指回自己 = 整段动作期间左键与蓄力都打不断，满足「从释放到光幕出现，任何动作都不能打断」。
     * 幕在第 25 刻开，动作到第 75 刻左右自然走完，随后切收刀。</p>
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