package com.goldenstar.silverstar.mixin;

import com.goldenstar.silverstar.client.OurBlade;
import com.goldenstar.silverstar.client.StarOverlay;
import com.goldenstar.silverstar.client.StarRender;

import mods.flammpfeil.slashblade.client.renderer.layers.LayerMainBlade;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import com.mojang.blaze3d.vertex.PoseStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 待命刀的取舍：正式主刀不挂在身上，测试刀照常按 {@code carry_type} 挂。
 *
 * <p>拔刀剑会给背包里的刀多画一层「待命」模型（不在主手时挂在腰后），走 {@code LayerMainBlade.renderStandbyBlade}，
 * 与手持绘制不是一条路：纯银星/金色星整层掐掉（存在感交给左臂星空壳 {@code StarArmLayer}）；测试刀/mask 模式的刀照常挂出，
 * 并置 {@link StarOverlay#STANDBY} 保持原版材质（否则待命模型又被星空整层替换、看不清刀形）；
 * {@code blade_mode = group} 的刀（阿努比斯）不掐也不置 STANDBY，因为它的刀身是「原版整组打底 + 叠一层云」，背着时同样上星空。</p>
 *
 * <p>handler 必须是实例方法：目标 {@code renderStandbyBlade} 是实例方法，static 会报
 * 「static modifier of handler method does not match target」。</p>
 */
@Mixin(LayerMainBlade.class)
public class LayerMainBladeMixin {

    @Inject(method = "renderStandbyBlade", at = @At("HEAD"), cancellable = true)
    private void silverstar$hideStandby(PoseStack pose, MultiBufferSource buffers, int light,
                                        ItemStack stack, LivingEntity entity, CallbackInfo ci) {
        if (OurBlade.armOf(stack) != OurBlade.NONE) {
            ci.cancel();
            return;
        }
        // 有 star_render 的刀挂在腰后默认用原版材质，免得待命模型看不清刀形；例外是 blade_mode = group 的刀（阿努比斯）：
        // 它的刀身只用「整组叠一层云」的画法，原版材质本就完整保留在下面，所以背在背后也上星空。
        StarRender palette = StarRender.of(stack);
        StarOverlay.STANDBY.set(palette != null && !palette.bladeGroupMode());
    }

    @Inject(method = "renderStandbyBlade", at = @At("RETURN"))
    private void silverstar$resetStandby(PoseStack pose, MultiBufferSource buffers, int light,
                                         ItemStack stack, LivingEntity entity, CallbackInfo ci) {
        StarOverlay.STANDBY.remove();
    }
}
