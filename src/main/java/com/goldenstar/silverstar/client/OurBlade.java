package com.goldenstar.silverstar.client;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 「我们的刀」的唯一判定入口。
 *
 * <p>以前这件事散在 {@link StarOverlay} 里：{@code isSilverStarShooter}、{@code isGoldenStarShooter}，
 * 外加四个各管一段的 ThreadLocal 标记。每加一处用途（刀光、幻影剑、波刃、风纹、锁环、左臂……）
 * 就得记得在每处判断里都把金色星算进去，漏一处就会出现「金色星的某个特效还是蓝的」。
 *
 * <p>现在统一成这个枚举：先问出「是谁」，再按它去查表。新增用途时只需要认这一处。
 */
public enum OurBlade {
    /** 不是我们的刀。 */
    NONE,
    /** 纯银星：星域是冷白偏青。 */
    SILVER,
    /** 金色星：同一片星域，暖金。 */
    GOLD,
    /** 阿努比斯「星辰幻想」：深蓝底色、银白星子，左臂与刀身都走它自己那份调色板。 */
    FANTASY;

    /** 会不会走星域渲染（三把都算）。 */
    public boolean starry() {
        return this != NONE;
    }

    /** 是不是金色那一份程序。 */
    public boolean gold() {
        return this == GOLD;
    }

    /**
     * 这把刀该用哪套调色板（颜色本身在那把刀自己的 json 里）。
     *
     * <p>{@link #NONE} 也返回银：调用方本来都先判过 {@link #starry()}，这里的兜底只是为了让
     * 「查表」这件事永远有个确定的答案，不用到处写 null 判断。</p>
     */
    public StarRender palette() {
        if (this == GOLD) {
            return StarRender.ofTranslationKey(StarOverlay.GOLDEN_TRANSLATION_KEY);
        }
        if (this == FANTASY) {
            return StarRender.ofTranslationKey(StarOverlay.ANUBIS_TRANSLATION_KEY);
        }
        if (this == SILVER) {
            return StarRender.ofTranslationKey(StarOverlay.BLADE_TRANSLATION_KEY);
        }
        return StarRender.FALLBACK_SILVER;
    }

    /** 从一把刀（物品）判定：查它自己 json 里的 star_render。 */
    public static OurBlade of(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return NONE;
        }
        String key = stack.getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getTranslationKey())
                .orElse(null);
        return ofTranslationKey(key);
    }

    /** 从「放招的人」判定：看他主手拿的是哪把。 */
    public static OurBlade of(Entity shooter) {
        if (!(shooter instanceof LivingEntity living)) {
            return NONE;
        }
        return of(living.getMainHandItem());
    }

    /** 从刀状态里的 translationKey 判定：值来自刀自己的 json，不再写死在这里。 */
    public static OurBlade ofTranslationKey(String key) {
        StarRender render = StarRender.ofTranslationKey(key);
        if (render == null) {
            return NONE;
        }
        if ("fantasy".equals(render.family())) {
            return FANTASY;
        }
        return render.gold() ? GOLD : SILVER;
    }

    /**
     * 左臂星空只给「正式主刀」：纯银星、金色星，以及以后那把最终形态。
     *
     * <p>测试刀虽然也带 {@code star_render}（刀光、刀身照样是星空），但它们的作用是
     * 当对照物看模型、贴图、carry_type，左臂再套一层星空壳就没法看了，所以不走这一路。</p>
     *
     * <p><b>这里放的是 translationKey（lang 键），不是资源 id。</b>拔刀剑的
     * {@code getTranslationKey()} 返回的是 {@code item.silverstar.silver_star} 这种形如
     * 「item.&lt;命名空间&gt;.&lt;刀名&gt;」的字符串——我第一版写成了 {@code silverstar:silver_star}，
     * 结果两把正式刀一个都对不上，左臂壳不画、腰上的刀又没被取消，看起来就是
     * 「正式刀照样挂在腰间」。所以直接引用 {@link StarOverlay} 的常量，以后加最终形态只往这里补一行。</p>
     */
    private static final java.util.Set<String> ARM_CARRIERS = new java.util.HashSet<>(java.util.Arrays.asList(
            StarOverlay.BLADE_TRANSLATION_KEY,
            StarOverlay.GOLDEN_TRANSLATION_KEY
            // 阿努比斯「星辰幻想」不在这张表里：它的左臂改回原版 carry_type（ninja 收刀姿势）。
            // 原因见 cosmic_arm_fantasy.fsh 头注释 —— 涡流那套体积云是给"宏观、离得远"的方块写的，
            // 塞到一条只有几个像素宽的手臂上必然高频闪烁，减细节能压住但云就糊成贴图了。
            // 想再试一次的话，把这个常量加回来即可，着色器还留着。
    ));

    /**
     * 这把刀该不该在左臂套星空壳（只有正式主刀才算）。
     *
     * <p>这里必须判空再查表：拔刀剑物品可以不带 {@code BLADESTATE} 能力（没定义的空白刀），
     * bladeState 里也可能没有 {@code translationKey}，两种情况取出来都是 null。
     * 以前写成 {@code Set.of(...).contains(key)}，而 {@code Set.of} 生成的不可变集合
     * <b>不接受 null 查询</b>——内部会直接对 null 调 equals，于是整个渲染线程崩在
     * 「Rendering entity in world」。现在表换成 {@link java.util.HashSet}（可以吃 null），
     * 外面再加一道 {@code key == null} 早退，两道保险。</p>
     */
    public static boolean armCarrier(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String key = stack.getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getTranslationKey())
                .orElse(null);
        if (key == null) {
            return false;
        }
        return ARM_CARRIERS.contains(key);
    }

    /** 左臂版本的存在判定：既要是我们的刀，还得是正式主刀。 */
    public static OurBlade armOf(ItemStack stack) {
        return armCarrier(stack) ? of(stack) : NONE;
    }
}
