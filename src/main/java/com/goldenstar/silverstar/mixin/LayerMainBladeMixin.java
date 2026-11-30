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
 * <p>拔刀剑会给背包里的刀额外画一层“待命”模型：不在主手时，刀挂在角色的腰后。
 * 这一层走的是 {@code LayerMainBlade.renderStandbyBlade}，和手持时画的完全不是一条路。</p>
 *
 * <ul>
 *   <li><b>纯银星 / 金色星</b>（以后还有最终形态）：整层掐掉，它们的存在感交给左臂的星空壳
 *       ——{@code StarArmLayer}，所以身上不该再挂一把刀；</li>
 *   <li><b>测试刀 / mask 模式的刀</b>：不掐，正常按 {@code carry_type} 挂出来，用来对模型、贴图、收刀姿态。
 *       挂出来这一段会把 {@link StarOverlay#STANDBY} 置上，让刀身保持原版材质
 *       （否则待命模型又被星空整层替换，等于还是看不清刀形）；</li>
 *   <li><b>blade_mode = group 的刀（阿努比斯）</b>：不掐，也<b>不</b>置 STANDBY——它的刀身是
 *       「原版整组打底 + 叠一层云」，底下的刀形永远看得见，所以背在背后时同样上星空。</li>
 * </ul>
 *
 * <p>注意 handler 是实例方法：被注入的 {@code renderStandbyBlade} 是实例方法，
 * 写成 static 会在启动时报 “static modifier of handler method does not match target”。</p>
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
        // 有 star_render 的刀挂在腰后时默认还是用原版材质——否则待命模型看不清刀形。
        // 例外是 blade_mode = group 的刀（阿努比斯）：它的刀身只用「整组叠一层云」的画法，
        // 原版材质本来就完整保留在下面，不存在"被星空整层替换"的问题，所以背在背后也上星空。
        StarRender palette = StarRender.of(stack);
        StarOverlay.STANDBY.set(palette != null && !palette.bladeGroupMode());
    }

    @Inject(method = "renderStandbyBlade", at = @At("RETURN"))
    private void silverstar$resetStandby(PoseStack pose, MultiBufferSource buffers, int light,
                                         ItemStack stack, LivingEntity entity, CallbackInfo ci) {
        StarOverlay.STANDBY.remove();
    }
}
