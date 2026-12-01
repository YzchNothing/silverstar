package com.goldenstar.silverstar.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * 本模组的客户端配置（{@code config/silverstar-client.toml}，不进存档），只影响本机画面。
 *
 * <p>放客户端而非通用：星空渲染服务端不参与，通用配置会在服务端多生成一份不会被读的文件。</p>
 */
public final class SSConfig {
    private SSConfig() {
    }

    /** 星空手臂的三种模式，取值和配置文件里的数字一一对应。 */
    public static final int ARM_MODE_DEFAULT = 0;
    public static final int ARM_MODE_HOTBAR = 1;
    public static final int ARM_MODE_ALWAYS = 2;

    /** 左臂星空的颜色：自动（跟着触发的刀走）/ 固定青色（纯银星）/ 固定金色（金色星）。 */
    public static final int ARM_COLOR_AUTO = 0;
    public static final int ARM_COLOR_SILVER = 1;
    public static final int ARM_COLOR_GOLD = 2;

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    /** 刀身（以及刀鞘）是否同样应用星空渲染。默认关闭，仅保留刀光、斩击波等特效上的星空。 */
    private static final ForgeConfigSpec.BooleanValue BLADE_STAR_RENDER = BUILDER
            .comment(
                    "是否对刀身与刀鞘应用星空渲染。",
                    "false（默认）：刀身显示自身材质。",
                    "true：刀身同样应用星空，与刀光使用同一套算法。",
                    "修改后立即生效，无需重启游戏。")
            .define("bladeStarRender", false);

    /** 左臂星空壳的显示条件。 */
    private static final ForgeConfigSpec.IntValue ARM_RENDER_MODE = BUILDER
            .comment(
                    "左臂星空壳的显示条件。本模组的刀指纯银星与金色星。",
                    "0（默认）：快捷栏第 1 格为本模组的刀，且主手未持有本模组的刀时显示。",
                    "1：快捷栏第 1~9 格中任意一格持有本模组的刀时显示；"
                            + "此时若主手持有本模组的刀，左臂颜色跟随主手之刀。",
                    "2：无论背包内容如何，左臂始终显示星空；"
                            + "此时若主手持有本模组的刀，左臂颜色跟随主手之刀。",
                    "结论：取值不为 0 时，手持纯银星为青色、手持金色星为金色，"
                            + "优先于 armColorMode。",
                    "修改后立即生效，无需重启游戏。")
            .defineInRange("armRenderMode", ARM_MODE_DEFAULT, ARM_MODE_DEFAULT, ARM_MODE_ALWAYS);

    /**
     * 左臂星空颜色来源；仅 {@code armRenderMode} 为 1 或 2 时生效（这两种模式不读主手）。
     */
    private static final ForgeConfigSpec.IntValue ARM_COLOR_MODE = BUILDER
            .comment(
                    "左臂星空壳使用的颜色（仅当 armRenderMode 为 1 或 2 时生效）。",
                    "注意：主手持有本模组的刀时，颜色由主手之刀决定，本项不参与。",
                    "0（默认）：自动，按触发显示的刀决定颜色。",
                    "1：固定青色（纯银星）。",
                    "2：固定金色（金色星）。",
                    "修改后立即生效，无需重启游戏。")
            .defineInRange("armColorMode", ARM_COLOR_AUTO, ARM_COLOR_AUTO, ARM_COLOR_GOLD);

    /** 交给 Forge 注册的那份规格。 */
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    /** 配置文件自己；Forge 只会把文件写到这个位置。 */
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("silverstar-client.toml");

    /** 上次看到的文件修改时间（毫秒）；-1 表示还没看过。 */
    private static long cachedModified = -1L;

    /** 上次检查文件的时间（毫秒），用来把轮询限制在每秒两次。 */
    private static long lastCheck;

    /** 文件里那一行一行的键值对，文件没变就一直用它。 */
    private static final Map<String, String> parsed = new HashMap<>();

    /** 解析失败时的兜底：用 Forge 读到的值。 */
    private static boolean forgeBladeStar;
    private static int forgeArmMode = ARM_MODE_DEFAULT;
    private static int forgeArmColor = ARM_COLOR_AUTO;

    /**
     * 刀身星空开关：Forge 配置只在启动读一次，这里改为盯 {@code silverstar-client.toml} 的修改时间热解析，
     * 最多半秒生效。
     */
    public static boolean bladeStarRender() {
        refresh();
        String raw = parsed.get("bladeStarRender");
        if (raw != null) {
            if (raw.equalsIgnoreCase("true")) {
                return true;
            }
            if (raw.equalsIgnoreCase("false")) {
                return false;
            }
        }
        return forgeBladeStar;
    }

    /**
     * 左臂星空壳出现条件；与刀身开关共用同一次文件读取，同样热生效。
     */
    public static int armRenderMode() {
        refresh();
        String raw = parsed.get("armRenderMode");
        if (raw != null) {
            try {
                int mode = Integer.parseInt(raw);
                if (mode >= ARM_MODE_DEFAULT && mode <= ARM_MODE_ALWAYS) {
                    return mode;
                }
            } catch (NumberFormatException notANumber) {
                // 写坏了就用 Forge 那份，不要让渲染线程崩掉。
            }
        }
        return forgeArmMode;
    }

    /**
     * 左臂星空颜色：{@link #ARM_COLOR_AUTO} / {@link #ARM_COLOR_SILVER} / {@link #ARM_COLOR_GOLD}；同一套热加载，半秒内生效。
     */
    public static int armColorMode() {
        refresh();
        String raw = parsed.get("armColorMode");
        if (raw != null) {
            try {
                int mode = Integer.parseInt(raw);
                if (mode >= ARM_COLOR_AUTO && mode <= ARM_COLOR_GOLD) {
                    return mode;
                }
            } catch (NumberFormatException notANumber) {
                // 写坏了就用 Forge 那份。
            }
        }
        return forgeArmColor;
    }

    /** 半秒最多检查一次文件，其余时候直接用手上的缓存。 */
    private static void refresh() {
        long now = System.currentTimeMillis();
        if (cachedModified >= 0L && now - lastCheck < 500L) {
            return;
        }
        lastCheck = now;
        reloadIfChanged();
    }

    /** 文件修改时间变了就重新读一遍；读不到就退回 Forge 的值。 */
    private static void reloadIfChanged() {
        long modified;
        try {
            modified = Files.getLastModifiedTime(FILE).toMillis();
        } catch (IOException noFileYet) {
            cachedModified = -1L;
            parsed.clear();
            fromForge();
            return;
        }
        if (modified == cachedModified) {
            return;
        }
        cachedModified = modified;
        if (parseFile()) {
            return;
        }
        parsed.clear();
        fromForge();
    }

    /** 把 {@code key = value} 的行都收进 {@link #parsed}；整个文件读不动才返回 false。 */
    private static boolean parseFile() {
        List<String> lines;
        try {
            lines = Files.readAllLines(FILE, StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            return false;
        }
        parsed.clear();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("#") || line.isEmpty()) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                continue;
            }
            parsed.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return true;
    }

    /** Forge 内存里那份值；屏幕还没打开时可能抛异常，那就用默认值。 */
    private static void fromForge() {
        try {
            forgeBladeStar = BLADE_STAR_RENDER.get();
            forgeArmMode = ARM_RENDER_MODE.get();
            forgeArmColor = ARM_COLOR_MODE.get();
        } catch (IllegalStateException notLoadedYet) {
            forgeBladeStar = false;
            forgeArmMode = ARM_MODE_DEFAULT;
            forgeArmColor = ARM_COLOR_AUTO;
        }
    }
}
