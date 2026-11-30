package com.goldenstar.silverstar.recipe;

import com.google.gson.JsonObject;
import com.goldenstar.silverstar.Silverstar;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.init.SBItems;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.Util;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.IIngredientSerializer;

import javax.annotation.Nullable;
import java.util.stream.Stream;

/**
 * 「一把杀敌数 ≥ N 的拔刀剑」这种配方材料。
 *
 * <p><b>为什么不用拔刀剑自带的 {@code slashblade:blade}</b>：它能写 {@code kill}（是“≥”，
 * 正好合用），但名字那一关是死的——不写 {@code name} 就要求刀名<b>为空</b>，写了就要求名字
 * <b>完全相等</b>，没法表达「任意拔刀剑」。所以「任意刀 + 杀敌门槛」这一格只能自己写。</p>
 *
 * <p><b>为什么能混进拔刀剑的 {@code shaped_blade} 配方</b>：{@code SlashBladeShapedRecipe}
 * 继承自原版 {@code ShapedRecipe}，格子匹配就是逐格调 {@link Ingredient#test(ItemStack)}，
 * 换成我们自己的 Ingredient 子类以后照样能配。成品那边仍然是原版逻辑：把 9 格里所有
 * 拔刀剑的杀敌 / 刀魂 / 精炼累加过去。</p>
 *
 * <p>JSON 两种写法（{@code name} 省略 = 任意刀）：</p>
 * <pre>{@code
 * { "type": "silverstar:blade", "min_kill": 1000 }
 * { "type": "silverstar:blade", "min_kill": 0, "name": "slashblade:koseki" }
 * }</pre>
 *
 * <p>注意：{@code CraftingHelper.register} 必须在 <b>mod 加载期</b>调（见 {@code Silverstar} 构造器里的
 * {@code FMLCommonSetupEvent}）——数据包解析配方时这条 type 必须已经在表里，否则整个配方文件报错。</p>
 */
public class BladeIngredient extends Ingredient {
    /** 注册用的 id：JSON 里写成 {@code "type": "silverstar:blade"}。 */
    public static final ResourceLocation ID = new ResourceLocation(Silverstar.MODID, "blade");

    private final int minKill;
    /** 要求的刀名（{@code silverstar:silver_star} 这种资源 id）；{@code null} = 任意拔刀剑。 */
    @Nullable
    private final ResourceLocation bladeId;

    protected BladeIngredient(int minKill, @Nullable ResourceLocation bladeId) {
        super(Stream.of(new Ingredient.ItemValue(sample(minKill, bladeId))));
        this.minKill = minKill;
        this.bladeId = bladeId;
    }

    /** 只给配方书的展示用：一把杀敌数刚好到门槛的拔刀剑。 */
    private static ItemStack sample(int minKill, @Nullable ResourceLocation bladeId) {
        ItemStack stack = new ItemStack(SBItems.slashblade);
        stack.getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            state.setKillCount(minKill);
            if (bladeId != null) {
                state.setTranslationKey(Util.makeDescriptionId("item", bladeId));
            }
        });
        return stack;
    }

    @Override
    public boolean test(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ItemSlashBlade)) {
            return false;
        }
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) {
            return false;
        }
        if (state.getKillCount() < this.minKill) {
            return false;
        }
        // 刀名存的是语言键（item.xxx.yyy），不是资源 id，所以两边都要换一次。
        return this.bladeId == null
                || Util.makeDescriptionId("item", this.bladeId).equals(state.getTranslationKey());
    }

    /**
     * 必须为 false：我们的匹配不是「堆叠相等」，原版那条按 {@code ItemValue} 快速比对的捷径会算错。
     */
    @Override
    public boolean isSimple() {
        return false;
    }

    @Override
    public IIngredientSerializer<? extends Ingredient> getSerializer() {
        return Serializer.INSTANCE;
    }

    @Override
    public com.google.gson.JsonElement toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("type", ID.toString());
        json.addProperty("min_kill", this.minKill);
        if (this.bladeId != null) {
            json.addProperty("name", this.bladeId.toString());
        }
        return json;
    }

    /** 在 mod 加载期把这个 type 登记进 Forge 的材料表。 */
    public static void register() {
        CraftingHelper.register(ID, Serializer.INSTANCE);
    }

    public static class Serializer implements IIngredientSerializer<BladeIngredient> {
        public static final Serializer INSTANCE = new Serializer();

        @Override
        public BladeIngredient parse(FriendlyByteBuf buffer) {
            int minKill = buffer.readVarInt();
            ResourceLocation name = buffer.readBoolean() ? buffer.readResourceLocation() : null;
            return new BladeIngredient(minKill, name);
        }

        @Override
        public BladeIngredient parse(JsonObject json) {
            int minKill = GsonHelper.getAsInt(json, "min_kill", 0);
            ResourceLocation name = json.has("name")
                    ? new ResourceLocation(GsonHelper.getAsString(json, "name"))
                    : null;
            return new BladeIngredient(minKill, name);
        }

        @Override
        public void write(FriendlyByteBuf buffer, BladeIngredient ingredient) {
            buffer.writeVarInt(ingredient.minKill);
            buffer.writeBoolean(ingredient.bladeId != null);
            if (ingredient.bladeId != null) {
                buffer.writeResourceLocation(ingredient.bladeId);
            }
        }
    }
}
