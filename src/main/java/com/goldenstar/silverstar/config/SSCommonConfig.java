package com.goldenstar.silverstar.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 本模组通用配置：开关影响服务端逻辑，多人以服务端文件为准、单人以存档实例文件为准，
 * 位置 {@code config/silverstar-common.toml}。
 *
 * <p>不用 SERVER 类型：SERVER 按世界存档分别保存，换世界就要重设一遍；玩法微调适合整台实例统一，所以放 COMMON。</p>
 */
public final class SSCommonConfig {
    private SSCommonConfig() {
    }

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    /** 原版骷髅被玩家击杀后是否照常掉落弓。默认关闭。 */
    private static final ForgeConfigSpec.BooleanValue SKELETON_DROPS_BOW = BUILDER
            .comment(
                    "原版骷髅被玩家击杀后是否掉落弓。",
                    "false（默认）：不掉落弓；骨头、箭与身上的装备照常掉落。",
                    "true：保持原版行为，按战利品表掉落弓。",
                    "只判定 minecraft:skeleton。流浪者、凋灵骷髅以及其它模组的骷髅类生物不受影响。",
                    "只认玩家造成的击杀：玩家射出的箭、玩家造成的魔法伤害同样计入。",
                    "修改后立即生效，无需重启游戏。")
            .define("skeletonDropsBow", false);

    /** 交给 Forge 注册的那份规格。 */
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    /** 原版骷髅被玩家击杀后是否掉落弓；每次调用重读，Forge 检测文件变化会自行重载。 */
    public static boolean skeletonDropsBow() {
        return SKELETON_DROPS_BOW.get();
    }
}
