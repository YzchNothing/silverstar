package com.goldenstar.silverstar.mixin;

import com.goldenstar.silverstar.client.StarDeferred;
import com.goldenstar.silverstar.client.StarOverlay;
import com.mojang.blaze3d.vertex.PoseStack;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Function;

/**
 * 让纯银星的刀身本体与刀鞘直接以星空材质出现：{@code BladeRenderState.renderOverrided} 是拔刀剑画模型的唯一出口，
 * 在它动手之前改用我们的 RenderType 重画并取消原调用——位置、大小、角度天然一致，不用自己算任何变换。
 *
 * <p>挡哪几层见 {@link StarOverlay#tryBladeStar}；附魔光（renderOverridedLuminous）与物品栏图标（item_blade）
 * 走别的方法或组名，不受影响。</p>
 *
 * <p>handler 必须 static：目标 {@code renderOverrided} 是静态方法，修饰符不一致会报
 * {@code 'static' modifier of handler method does not match target}。</p>
 *
 * <p>另一个职责：拦住刀鞘那一笔，把第一人称手里的云提前吐出——原版顺序 {@code blade → sheath}，
 * 云必须插在两者之间，否则会从鞘里透出来，见 {@link StarDeferred#flushHandCloudBeforeSheath()}。</p>
 */
@Mixin(BladeRenderState.class)
public class BladeRenderStateMixin {
    private static final String RENDER_OVERRIDED = SSDescriptors.OVERRIDED;

    /** 拔刀剑给刀鞘用的组名。 */
    private static final String SHEATH = "sheath";

    @Inject(method = RENDER_OVERRIDED, at = @At("HEAD"), cancellable = true)
    private static void silverstar$starBlade(ItemStack stack, WavefrontObject model, String target,
                                             ResourceLocation texture, PoseStack pose,
                                             MultiBufferSource buffers, int light,
                                             Function<ResourceLocation, RenderType> renderTypeGetter,
                                             boolean useGlint, CallbackInfo ci) {
        // 鞘要开始画了：先把手里那把刀的云落地，排在刃之后、鞘之前。只对「第一人称手里那把」有货，别处是空转。
        if (SHEATH.equals(target)) {
            StarDeferred.flushHandCloudBeforeSheath();
        }
        if (StarOverlay.tryBladeStar(stack, model, target, texture, pose, buffers, light)) {
            ci.cancel();
        }
    }
}
