package com.goldenstar.silverstar;

import com.goldenstar.silverstar.client.PlayerAnimCompat;
import com.goldenstar.silverstar.config.SSConfig;
import com.goldenstar.silverstar.registry.SSComboStates;
import com.goldenstar.silverstar.registry.SSSlashArts;
import com.goldenstar.silverstar.registry.SSSpecialEffects;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * 模组入口：Forge 扫到 {@link Mod} 注解就 new 本类，构造器只负责把本模组的剑技、连段状态、特殊效果登记进注册表。
 *
 * <p>这些对象在拔刀剑里都由注册表管理：存档只存名字（如 {@code silverstar:paradise_falls}），读档时按名字查回对象，
 * 不登记就查不到、刀读不出来。{@code DeferredRegister} 是因为构造器跑得太早、注册表未就绪，先排队，等 Forge 开表统一放入。</p>
 */
@Mod(Silverstar.MODID)
public class Silverstar {
    /** 模组 id，同时是资源路径的命名空间（{@code assets/silverstar/...}、{@code data/silverstar/...}）。 */
    public static final String MODID = "silverstar";

    public Silverstar() {
        // mod 事件总线：注册表、着色器、模型加载这类启动期事件都走它。
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        SSSlashArts.SLASH_ARTS.register(bus);
        SSComboStates.COMBO_STATES.register(bus);
        SSSpecialEffects.SPECIAL_EFFECT.register(bus);
        // 实体注册：星弹——弹体与拖尾渲染在客户端另注册。
        com.goldenstar.silverstar.registry.SSEntities.ENTITIES.register(bus);

        // 音效注册：星弹出手 / 命中炸开（ogg 直接搬自秘法涡流，改名）。
        com.goldenstar.silverstar.registry.SSSounds.SOUNDS.register(bus);

        // 自己的物品表：神秘▮▮恐怖、锻刀石、亡魂意志·赝品（刀本身不是物品，全走 slashblade:slashblade）。
        com.goldenstar.silverstar.registry.SSItems.ITEMS.register(bus);

        // 网络通道：S2C 消息（裂痕、震屏、黑屏、减帧、天裂音效）。服务端要为客户端画的东西只能由它通知，
        // 不注册的话客户端收不到包，别人就看不到自己放的 SA。
        com.goldenstar.silverstar.network.SSNetwork.register();

        // 人体动作：把「天堂陨落」登记进拔刀剑的动作表（只在装了 playerAnimator 的客户端生效）。
        bus.addListener(PlayerAnimCompat::onClientSetup);

        // 星空渲染参数：刀自己的 json 里写 render.star_render，资源重载时读进表里。
        // AddReloadListenerEvent 是 Forge 事件总线事件，挂到 bus 上启动即抛 IllegalArgumentException（踩过一次，整局起不来）。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.AddReloadListenerEvent event) ->
                        event.addListener(com.goldenstar.silverstar.client.StarRender.Loader.INSTANCE));

        // 客户端配置：刀身是否也画成星空；CLIENT 类型，文件 config/silverstar-client.toml。
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SSConfig.SPEC);

        // 通用配置：玩法开关（目前是「骷髅被玩家击杀不掉弓」）；COMMON 类型，文件 config/silverstar-common.toml。
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON,
                com.goldenstar.silverstar.config.SSCommonConfig.SPEC);
    }
}
