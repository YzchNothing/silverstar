package com.goldenstar.silverstar.client;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一件普通物品变成「宇宙刀」的模型包装。
 *
 * <p>原理只有一句话：原版画物品时，会问模型要<b>几层</b>（{@code getRenderPasses}），
 * 每层自己报一个渲染类型（{@code getRenderTypes}），然后照那个类型把层的顶点提交上去。
 * 所以我们给三层：</p>
 * <ol>
 *   <li>本体——原样交回原版模型（钻石剑的贴图与光影都还在）；</li>
 *   <li>星云——同样的几何、同样的轮廓，但换成我们自己的着色器，在剑身里现场算星云；</li>
 *   <li>柔光——同样的几何整体放大一点，着色器只画「轮廓外面那一圈」。</li>
 * </ol>
 *
 * <p>后两层拿到的是<b>遮罩贴图</b>，不是原版图集里的贴图：所以顶点 UV 要从原版图集的坐标
 * 换算成 0~1 的贴图局部坐标，否则采样会串到别的物品上去。</p>
 */
public final class CosmicItemModel extends BakedModelWrapper<BakedModel> {
    /** 原版物品模型的坐标是 0~16 的「纹素」空间，放大几何时以这个中心为基准。 */
    private static final float CENTRE = 8.0F;

    public CosmicItemModel(BakedModel original) {
        super(original);
    }

    @Override
    public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
        List<BakedQuad> quads = originalModel.getQuads(null, null, RandomSource.create(42L),
                ModelData.EMPTY, null);
        return List.of(
                originalModel,
                new Layer(originalModel, remap(quads, 1.0F), CosmicItemRender.nebulaType()),
                new Layer(originalModel, remap(quads, 1.09F), CosmicItemRender.glowType()));
    }

    /**
     * 把四边形的顶点 UV 换成「在贴图里占多少比例」，顺便可以整体放大。
     *
     * <p>原版四边形顶点是 {@code int[]}，每个顶点 8 个 int：位置 3 个（float 的位）、颜色 1 个、
     * UV 2 个（同样是 float 的位）、光照 1 个、法线 1 个。</p>
     */
    private static List<BakedQuad> remap(List<BakedQuad> source, float scale) {
        List<BakedQuad> out = new ArrayList<>(source.size());
        for (BakedQuad quad : source) {
            int[] src = quad.getVertices();
            int[] dst = src.clone();
            TextureAtlasSprite sprite = quad.getSprite();
            float u0 = sprite.getU0();
            float u1 = sprite.getU1();
            float v0 = sprite.getV0();
            float v1 = sprite.getV1();
            float du = Math.max(u1 - u0, 1.0E-6F);
            float dv = Math.max(v1 - v0, 1.0E-6F);

            for (int v = 0; v < 4; v++) {
                int base = v * 8;
                float u = Float.intBitsToFloat(src[base + 4]);
                float vv = Float.intBitsToFloat(src[base + 5]);
                dst[base + 4] = Float.floatToRawIntBits((u - u0) / du);
                dst[base + 5] = Float.floatToRawIntBits((vv - v0) / dv);

                if (scale != 1.0F) {
                    for (int axis = 0; axis < 2; axis++) {
                        float p = Float.intBitsToFloat(src[base + axis]);
                        dst[base + axis] = Float.floatToRawIntBits(CENTRE + (p - CENTRE) * scale);
                    }
                }
            }
            out.add(new BakedQuad(dst, quad.getTintIndex(), quad.getDirection(), sprite, quad.isShade()));
        }
        return out;
    }

    /** 单独一层：几何固定、渲染类型固定，其余全部交回原模型。 */
    private static final class Layer extends BakedModelWrapper<BakedModel> {
        private final List<BakedQuad> quads;
        private final RenderType type;

        private Layer(BakedModel base, List<BakedQuad> quads, RenderType type) {
            super(base);
            this.quads = quads;
            this.type = type;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand) {
            return side == null ? quads : List.of();
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand,
                                       ModelData data, RenderType renderType) {
            return side == null ? quads : List.of();
        }

        @Override
        public List<RenderType> getRenderTypes(ItemStack stack, boolean fabulous) {
            return List.of(type);
        }
    }
}
