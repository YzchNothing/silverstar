package com.goldenstar.silverstar.client;

import net.minecraft.client.Minecraft;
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
    /** 物品四边形已经烘焙成 0~1 方块空间，中心是 0.5 而不是 8。 */
    private static final float CENTRE = 0.5F;

    public CosmicItemModel(BakedModel original) {
        this(original, false);
    }

    public CosmicItemModel(BakedModel original, boolean neoMode) {
        super(original);
        this.neoMode = neoMode;
    }

    /** true = 照搬模式：本体照原样画，上面只叠一层「遮罩决定 alpha」的 cosmic_neo。 */
    private final boolean neoMode;

    /**
     * 关键一步：原版在画物品前会先问模型"这个视角该怎么摆"（{@code applyTransform}），
     * 拿到返回值继续往下画。默认实现会把活交给里层模型、并<b>返回里层模型本身</b>——
     * 于是我们的包装在这一步就被换掉了，后面的三层也就没人问。
     *
     * <p>所以这里做两件事：照样把姿势改正（交给里层模型做），但把自己还回去。</p>
     */
    @Override
    public BakedModel applyTransform(net.minecraft.world.item.ItemDisplayContext context,
                                     com.mojang.blaze3d.vertex.PoseStack poseStack,
                                     boolean leftHand) {
        originalModel.applyTransform(context, poseStack, leftHand);
        return this;
    }

    /** 诊断开关：true = 不画钻石剑本体，只留我们的两层，用来看特效本身长什么样。 */
    private static final boolean HIDE_ORIGINAL = true;

    @Override
    public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
        List<BakedQuad> quads = originalModel.getQuads(null, null, RandomSource.create(42L),
                ModelData.EMPTY, null);
        if (neoMode) {
            // 照搬模式：本体照原样（对方那张剑贴图），上面叠一层 cosmic_neo；
            // 那一层的 UV 不是「0~1」也不是本体贴图，而是遮罩 sprite 在图集里的矩形——
            // 对方的着色器正是拿 texCoord0 直接当遮罩来采样的。
            return List.of(
                    originalModel,
                    new Layer(originalModel, maskRemap(quads), CosmicItemRender.neoType()));
        }
        if (HIDE_ORIGINAL) {
            return List.of(
                    new Layer(originalModel, remap(quads, 1.0F, 0.0F, 1.01F), CosmicItemRender.neoType()),
                    new Layer(originalModel, remap(quads, 1.10F, 0.020F, 2.20F), CosmicItemRender.glowType()));
        }
        return List.of(
                originalModel,
                new Layer(originalModel, remap(quads, 1.0F, 0.0F, 1.01F), CosmicItemRender.neoType()),
                new Layer(originalModel, remap(quads, 1.10F, 0.020F, 2.20F), CosmicItemRender.glowType()));
    }

    /**
     * 把四边形的顶点 UV 换成「在贴图里占多少比例」，顺便整体放大、并沿法线往外推一点。
     *
     * <p>原版四边形顶点是 {@code int[]}，每个顶点 8 个 int：位置 3 个（float 的位）、颜色 1 个、
     * UV 2 个（同样是 float 的位）、光照 1 个、法线 1 个。</p>
     *
     * <p>沿法线外推是必需的：我们的层和本体是同一份几何，深度完全相同，谁盖谁取决于批次顺序
     * （第一人称时本体常常后画，于是把彩虹整个压住，只在模型缝隙里露出来）。往外推一点点，
     * 深度上就永远压在剑身外面。</p>
     */
    private static List<BakedQuad> remap(List<BakedQuad> source, float scale, float push, float zScale) {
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

                int packed = src[base + 6];
                float nx = (byte) (packed & 0xFF) / 127.0F;
                float ny = (byte) ((packed >> 8) & 0xFF) / 127.0F;
                float nz = (byte) ((packed >> 16) & 0xFF) / 127.0F;

                float px = Float.intBitsToFloat(src[base]);
                float py = Float.intBitsToFloat(src[base + 1]);
                float pz = Float.intBitsToFloat(src[base + 2]);

                float qx = CENTRE + (px - CENTRE) * scale + nx * push;
                float qy = CENTRE + (py - CENTRE) * scale + ny * push;
                float qz = CENTRE + (pz - CENTRE) * zScale + nz * push;

                dst[base] = Float.floatToRawIntBits(qx);
                dst[base + 1] = Float.floatToRawIntBits(qy);
                dst[base + 2] = Float.floatToRawIntBits(qz);
            }
            out.add(new BakedQuad(dst, quad.getTintIndex(), quad.getDirection(), sprite, quad.isShade()));
        }
        return out;
    }

    /**
     * 把四边形 UV 换成「遮罩贴图在图集里的那块矩形」。
     *
     * <p>本体贴图与遮罩是两张不同的图，但它们在图集里各占一块矩形；先把顶点 UV 还原成
     * 0~1 的贴图局部坐标，再映射到遮罩那块矩形上，着色器就用它当遮罩了。</p>
     */
    private static List<BakedQuad> maskRemap(List<BakedQuad> source) {
        TextureAtlasSprite maskSprite = Minecraft.getInstance()
                .getTextureAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS)
                .apply(CosmicItemRender.NEO_MASK_SPRITE);
        float mu0 = maskSprite.getU0();
        float mu1 = maskSprite.getU1();
        float mv0 = maskSprite.getV0();
        float mv1 = maskSprite.getV1();

        List<BakedQuad> out = new ArrayList<>(source.size());
        for (BakedQuad quad : source) {
            int[] src = quad.getVertices();
            int[] dst = src.clone();
            TextureAtlasSprite sprite = quad.getSprite();
            float u0 = sprite.getU0();
            float v0 = sprite.getV0();
            float du = Math.max(sprite.getU1() - u0, 1.0E-6F);
            float dv = Math.max(sprite.getV1() - v0, 1.0E-6F);
            for (int v = 0; v < 4; v++) {
                int base = v * 8;
                float u = (Float.intBitsToFloat(src[base + 4]) - u0) / du;
                float vv = (Float.intBitsToFloat(src[base + 5]) - v0) / dv;
                dst[base + 4] = Float.floatToRawIntBits(mu0 + (mu1 - mu0) * u);
                dst[base + 5] = Float.floatToRawIntBits(mv0 + (mv1 - mv0) * vv);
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
