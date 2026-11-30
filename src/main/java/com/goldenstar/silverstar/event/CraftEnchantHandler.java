package com.goldenstar.silverstar.event;

import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.slashblade.EnchantmentDefinition;
import mods.flammpfeil.slashblade.registry.slashblade.SlashBladeDefinition;
import net.minecraft.core.Registry;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;

/**
 * 合成出的刀保留定义里的附魔等级。
 *
 * <p>拔刀剑的 {@code SlashBladeShapedRecipe#updateEnchantment}（1.1.23 第 67-93 行）会把每条附魔
 * 合并成 {@code min(max(输入等级, 成品等级), 原版上限)}，所以只要材料刀身上带着同一条附魔，
 * 定义里写的超限等级就会被压到原版上限（力量 50 → 5、锋利 16 → 5、耐久 10 → 3）。
 * 拿纯银星（力量 20）当材料锻阿努比斯时正好踩中这个坑。</p>
 *
 * <p>规则（2026-11-30 定）：逐条附魔把「材料刀身上的等级合计」和「定义里的等级」比一比，
 * 材料合计更小 ⇒ 说明这几件材料根本撑不到定义值、被削纯属合并规则副作用 ⇒ 写回定义值；
 * 材料合计不小于定义值 ⇒ 玩家喂的刀确实更强，尊重原版合并结果，什么都不做。</p>
 *
 * <p>只处理能对上 {@code named_blades} 注册表定义的刀，测试刀等无定义的一律跳过。</p>
 */
@Mod.EventBusSubscriber(modid = Silverstar.MODID)
public final class CraftEnchantHandler {

    private CraftEnchantHandler() {
    }

    @SubscribeEvent
    public static void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        ItemStack result = event.getCrafting();
        if (result.isEmpty() || !(result.getItem() instanceof ItemSlashBlade)) {
            return;
        }

        ISlashBladeState state = result.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) {
            return;
        }
        String translationKey = state.getTranslationKey();
        if (translationKey == null || translationKey.isEmpty()) {
            return;
        }

        SlashBladeDefinition definition = findDefinition(event, translationKey);
        if (definition == null || definition.getEnchantments().isEmpty()) {
            return;
        }

        Map<Enchantment, Integer> materialLevels = sumMaterialLevels(event.getInventory());

        for (EnchantmentDefinition entry : definition.getEnchantments()) {
            Enchantment enchantment = ForgeRegistries.ENCHANTMENTS.getValue(entry.getEnchantmentID());
            if (enchantment == null) {
                continue;
            }
            int materialSum = materialLevels.getOrDefault(enchantment, 0);
            if (materialSum < entry.getEnchantmentLevel()) {
                result.enchant(enchantment, entry.getEnchantmentLevel());
            }
        }
    }

    /** 在 named_blades 注册表里找 translationKey 对得上的定义（没对上就返回 null）。 */
    private static SlashBladeDefinition findDefinition(PlayerEvent.ItemCraftedEvent event, String translationKey) {
        Registry<SlashBladeDefinition> registry =
                SlashBlade.getSlashBladeDefinitionRegistry(event.getEntity().level());
        for (SlashBladeDefinition candidate : registry) {
            if (translationKey.equals(candidate.getTranslationKey())) {
                return candidate;
            }
        }
        return null;
    }

    /** 把合成格里所有拔刀剑的附魔按条累加；非刀物品不参与。 */
    private static Map<Enchantment, Integer> sumMaterialLevels(Container inventory) {
        Map<Enchantment, Integer> levels = new HashMap<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof ItemSlashBlade)) {
                continue;
            }
            EnchantmentHelper.getEnchantments(stack)
                    .forEach((enchantment, level) -> levels.merge(enchantment, level, Integer::sum));
        }
        return levels;
    }
}
