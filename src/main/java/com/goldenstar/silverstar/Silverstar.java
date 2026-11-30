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
 * 模组入口。
 *
 * <p>Forge 在游戏启动时扫到 {@link Mod} 注解，就会 new 一个这个类的实例。构造器里做的事只有一件：
 * 把本模组自定义的三类东西（剑技、连段状态、特殊效果）登记进 Forge 的注册表。</p>
 *
 * <p>为什么要“登记”而不是直接 new：这几类对象在拔刀剑里都是<b>注册表</b>管理的——注册表相当于一张
 * 名字到对象的对照表，游戏存档里只存名字（比如 {@code silverstar:paradise_falls}），读档时再按名字查回对象。
 * 不登记的话，存档里写了名字也查不到，刀就读不出来。{@code DeferredRegister} 是 Forge 提供的延迟登记器：
 * 构造器执行得太早，注册表还没准备好，所以先把要登记的东西排队，等 Forge 开表时统一放进去。</p>
 */
@Mod(Silverstar.MODID)
public class Silverstar {
    /** 模组 id，同时是资源路径的命名空间（{@code assets/silverstar/...}、{@code data/silverstar/...}）。 */
    public static final String MODID = "silverstar";

    public Silverstar() {
        // mod 事件总线：注册表、着色器、模型加载这类“游戏启动期”的事件都走它。
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        SSSlashArts.SLASH_ARTS.register(bus);
        SSComboStates.COMBO_STATES.register(bus);
        SSSpecialEffects.SPECIAL_EFFECT.register(bus);
        // 实体注册：星弹（/star ball）——弹体 + 拖尾的渲染在客户端另注册。
        com.goldenstar.silverstar.registry.SSEntities.ENTITIES.register(bus);

        // 音效注册：星弹出手 / 命中炸开（ogg 直接搬自秘法涡流，改名）。
        com.goldenstar.silverstar.registry.SSSounds.SOUNDS.register(bus);

        // 自己的物品表：目前只有「神秘▮▮恐怖」这枚材料（刀本身不是物品，全走 slashblade:slashblade）。
        com.goldenstar.silverstar.registry.SSItems.ITEMS.register(bus);

        // 配方材料类型：silverstar:blade（「杀敌数 ≥ N 的拔刀剑」，可选限定刀名）。
        // 必须在加载期登记进 Forge 的材料表——数据包解析配方时这条 type 得已经在那儿，
        // 晚了整个配方文件都会解析失败。
        bus.addListener((net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent event) ->
                event.enqueueWork(com.goldenstar.silverstar.recipe.BladeIngredient::register));

        // 网络通道：目前只有一条 S2C 消息（让天上裂开）。服务端要为客户端画的东西，
        // 只能由服务端通知；不注册的话客户端收不到包，别人就看不到自己放的 SA。
        com.goldenstar.silverstar.network.SSNetwork.register();

        // 人体动作：把「天堂陨落」登记进拔刀剑的动作表（只在装了 playerAnimator 的客户端生效）。
        bus.addListener(PlayerAnimCompat::onClientSetup);

        // 星空渲染参数：刀自己的 json 里写 render.star_render，资源重载时读进表里。
        // 注意：AddReloadListenerEvent 是「Forge 事件总线」的事件，不是 mod 总线，
        // 挂到 bus 上会在启动时抛 IllegalArgumentException（踩过一次，整局起不来）。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.AddReloadListenerEvent event) ->
                        event.addListener(com.goldenstar.silverstar.client.StarRender.Loader.INSTANCE));

        // 客户端配置：刀身是否也画成星空。注册成 CLIENT 类型，文件落在 config/silverstar-client.toml。
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SSConfig.SPEC);
    }
}
