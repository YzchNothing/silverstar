package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import com.goldenstar.silverstar.art.ZhongMuState;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 刀提示里的剑技名三态。
 *
 * <p>拔刀剑是在自己的 {@code appendHoverText} 里把剑技名塞进提示框的：
 * {@code Component.translatable("slashblade.tooltip.slash_art", sa.getDescription())}。
 * 那句 {@code getDescription()} 拿不到刀，所以判断「这把刀够不够格」只能在提示框事件里做——
 * 找到那一行（文字里含「一念」），整行换掉。</p>
 *
 * <ul>
 *   <li>刀没达标 → 不动，还是灰色的「一念▮▮▮终焉」；</li>
 *   <li>达标但终幕还在冷却 → 也不动，退回「一念▮▮▮终焉」——名字是刀的身份，
 *       可这一发还没转好，提示里就该老老实实显示它现在只是那门剑技；</li>
 *   <li>达标且冷却已转好 → 换成青色的「终幕·斩尽尘寰星作雨」，表示蓄满松手就能放。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT)
public final class SSBladeTooltip {

    /** 我们这门剑技的注册名。 */
    private static final ResourceLocation YI_NIAN =
            new ResourceLocation(Silverstar.MODID, "yi_nian_zhong_yan");

    /**
     * 用来认出「剑技那一行」的标记：**必须按本模组拼名字的方式拼一次**。
     *
     * <p>坑在这里：{@code SSSlashArts.getDescription()} 不是读 {@code slash_art.silverstar.yi_nian_zhong_yan}
     * 这条整串，而是把 {@code .prefix}、{@code .middle}、{@code .suffix} 三段接起来
     * （中间那段单独打了 {@code obfuscated} 样式，所以拆成三段）。整串那条 key 写的是「一念星辰终焉」，
     * 和实际拼出来的「一念 aa 终焉」不是同一串字符 —— 拿整串当代的标记就永远匹配不上，
     * 于是三态替换整个失效（表现：终幕条件全满足、终幕也放得出来，提示里却一直是一念星辰）。
     * 所以标记也用三段拼，长度、乱码字符、语言都自动跟得上。</p>
     */
    private static final String BASE_NAME_PREFIX = "slash_art.silverstar.yi_nian_zhong_yan.prefix";
    private static final String BASE_NAME_MIDDLE = "slash_art.silverstar.yi_nian_zhong_yan.middle";
    private static final String BASE_NAME_SUFFIX = "slash_art.silverstar.yi_nian_zhong_yan.suffix";

    /** 达标之后替换上去的名字（终幕·星河欲转千帆舞）。 */
    private static final String FINAL_NAME_KEY = "slash_art.silverstar.zhong_mu";

    private SSBladeTooltip() {
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof ItemSlashBlade)) {
            return;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null || !YI_NIAN.equals(state.getSlashArtsKey())) {
            return;
        }
        if (!ZhongMuState.isEnhanced(stack)) {
            return;
        }
        // 冷却中退回原名：终幕是"这一发已就绪"的标记，冷却没走完就不该冒充。
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !ZhongMuState.isReady(stack, mc.level.getGameTime())) {
            return;
        }
        List<Component> lines = event.getToolTip();
        // 和 SSSlashArts.getDescription() 用同样的拼法：三段接起来，才是提示框里那一行的真实文字。
        String marker = Component.translatable(BASE_NAME_PREFIX).getString()
                + Component.translatable(BASE_NAME_MIDDLE).getString()
                + Component.translatable(BASE_NAME_SUFFIX).getString();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).getString().contains(marker)) {
                lines.set(i, Component.translatable("slashblade.tooltip.slash_art",
                                Component.translatable(FINAL_NAME_KEY).withStyle(ChatFormatting.AQUA))
                        .withStyle(ChatFormatting.AQUA));
                return;
            }
        }
    }
}
