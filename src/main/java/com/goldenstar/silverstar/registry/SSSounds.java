package com.goldenstar.silverstar.registry;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 本模组音效：两条都是秘法涡流「元式」的 ogg 改名而来——{@code star_shot_shoot}（原作 {@code van_sh_shoot}）
 * 与 {@code star_shot_hit}（原作 {@code van_sh_attack_entity}，音量 20）。
 *
 * <p>ogg 放在 {@code assets/silverstar/sounds/*.ogg}，{@code sounds.json} 做「名字 → 文件」映射；
 * 这里登记的名字必须与它一致，否则游戏既不报错也不响。</p>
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
