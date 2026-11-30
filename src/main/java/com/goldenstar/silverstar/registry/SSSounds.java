package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组的音效。
 *
 * <p>两条音效都是从秘法涡流的「元式」那边直接搬来的 ogg，只改了名字：</p>
 * <ul>
 *   <li>{@code star_shot_shoot} —— 星弹出手（原作 {@code van_sh_shoot}）。</li>
 *   <li>{@code star_shot_hit} —— 命中/炸开（原作 {@code van_sh_attack_entity}，他们用的是音量 20）。</li>
 * </ul>
 *
 * <p>声音本身放在 {@code assets/silverstar/sounds/*.ogg}，再由同目录的 {@code sounds.json}
 * 把「名字 → 文件」对应起来；这里登记的 {@link SoundEvent} 是代码里引用的那个名字。
 * 两处名字必须一致，否则游戏里既不报错也不响。</p>
 */
public final class SSSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, Silverstar.MODID);

    public static final RegistryObject<SoundEvent> STAR_SHOT_SHOOT =
            SOUNDS.register("star_shot_shoot", () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(Silverstar.MODID, "star_shot_shoot")));

    public static final RegistryObject<SoundEvent> STAR_SHOT_HIT =
            SOUNDS.register("star_shot_hit", () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(Silverstar.MODID, "star_shot_hit")));

    private SSSounds() {
    }
}
