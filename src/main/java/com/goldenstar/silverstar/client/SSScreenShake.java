package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.Silverstar;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 镜头抖动。<b>逐行照搬</b>秘法涡流的 {@code Help.ScreenShakeHelper}（作者 Luoee 已授权），
 * 只把类名从 {@code ScreenShakeHelper} 换成 {@code SSScreenShake}、SRG 名换成官方名。
 *
 * <p>抖动数据存在静态表里，由客户端每刻递减、每帧读出来加到镜头角度上。</p>
 *
 * <p><b>和原作唯一的差别</b>：原作的触发点在服务端分支里，数据写进的是<b>服务端</b>的这张表，
 * 只有单人（集成服务器和客户端同一个 Java 进程）才会真的抖，多人服务器上不会。
 * 我们改成由 {@link com.goldenstar.silverstar.network.ShakePacket} 把参数发到客户端再调这里，
 * 这样单人和多人都会抖。抖动的公式一个字没改。</p>
 */
public final class SSScreenShake {

    private static final Map<UUID, ShakeData> ACTIVE = new ConcurrentHashMap<>();

    /** 一次抖动最多活多少刻（30 秒）。包里的值再离谱也不会把镜头钉死在抖动状态。 */
    private static final int MAX_TICKS = 600;

    private SSScreenShake() {
    }

    public static void shakeForPlayer(Player player, float intensity, int duration, ShakeType type) {
        shakeForPlayer(player, intensity, duration, type, 1.0F);
    }

    public static void shakeForPlayer(Player player, float intensity, int duration, ShakeType type, float frequency) {
        if (player == null || duration <= 0) {
            return;
        }
        // 时长换算成墙钟毫秒并封顶 30 秒：抖动的生死只认这个时间戳。
        // 以前靠「每刻 duration--」推进，只要刻没跑（暂停、切存档的空档、掉帧卡住的主线程），
        // 那条记录就永远减不到 0——「震动一直存在」就是这么来的。
        long now = Util.getMillis();
        long millis = Math.min(duration, MAX_TICKS) * 50L;
        intensity = Math.max(0.1F, Math.min(10.0F, intensity));
        frequency = Math.max(0.5F, Math.min(3.0F, frequency));
        UUID id = player.getUUID();
        ShakeData data = ACTIVE.get(id);
        if (data != null) {
            if (now >= data.endMillis) {
                // 旧的那条已经到期，直接覆盖，不在尸首上叠加。
                ACTIVE.put(id, new ShakeData(intensity, millis, type, frequency, now));
                return;
            }
            data.intensity = Math.min(10.0F, data.intensity + intensity * 0.5F);
            data.maxIntensity = Math.max(data.maxIntensity, intensity);
            // 新的结束时刻不能超过「现在 + 本次时长」，也不能超过总上限。
            long capped = Math.min(now + millis, data.startMillis + MAX_TICKS * 50L);
            data.endMillis = Math.max(data.endMillis, capped);
            data.totalMillis = Math.max(1L, data.endMillis - data.startMillis);
        } else {
            ACTIVE.put(id, new ShakeData(intensity, millis, type, frequency, now));
        }
    }

    /** 半径内的玩家都抖，边缘最轻（线性衰减，强度不到 0.1 就不抖）。 */
    public static void shakeInRadius(Vec3 center, double radius, float intensity, int duration, ShakeType type) {
        if (center == null || radius <= 0.0D) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player local = mc.player;
        if (local == null) {
            return;
        }
        double distance = local.position().distanceTo(center);
        if (distance > radius) {
            return;
        }
        float falloff = (float) (1.0D - distance / radius);
        float effective = intensity * falloff;
        if (effective > 0.1F) {
            shakeForPlayer(local, effective, duration, type, 1.0F);
        }
    }

    public static void stopShake(Player player) {
        if (player != null) {
            ACTIVE.remove(player.getUUID());
        }
    }

    public static void stopAllShakes() {
        ACTIVE.clear();
    }

    public static boolean isShaking(Player player) {
        return player != null && ACTIVE.containsKey(player.getUUID());
    }

    public static float getCurrentIntensity(Player player) {
        if (player == null) {
            return 0.0F;
        }
        ShakeData data = ACTIVE.get(player.getUUID());
        return data != null ? data.intensity : 0.0F;
    }

    private static Vec3 calculateShakeOffset(ShakeData data, long now) {
        Random random = new Random();
        // 进度按墙钟算：不管刻有没有跑、跑了多少，抖动都会在 endMillis 那一刻衰减到 0。
        double remain = Math.max(0L, data.endMillis - now);
        float progress = (float) Math.min(1.0D, 1.0D - remain / (double) data.totalMillis);
        float eased = (float) (1.0D - Math.pow(1.0D - (double) progress, 3.0D));
        float strength = data.intensity * (1.0F - eased);
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        float phase = (float) data.tickCounter * data.frequency;
        switch (data.type) {
            case RANDOM -> {
                x = (random.nextDouble() - 0.5D) * (double) strength * 2.0D;
                y = (random.nextDouble() - 0.5D) * (double) strength * 2.0D;
            }
            case HORIZONTAL -> x = Math.sin((double) phase * 0.5D) * (double) strength;
            case VERTICAL -> y = Math.sin((double) phase * 0.5D) * (double) strength;
            case CIRCULAR -> {
                x = Math.cos((double) phase * 0.3D) * (double) strength;
                y = Math.sin((double) phase * 0.3D) * (double) strength;
            }
            case EXPLOSION -> {
                float decay = (float) Math.exp((double) (-progress * 5.0F));
                x = (random.nextDouble() - 0.5D) * (double) strength * (double) decay * 3.0D;
                y = (random.nextDouble() - 0.5D) * (double) strength * (double) decay * 3.0D;
            }
            case PULSE -> {
                float pulse = (float) Math.sin((double) phase * 0.8D);
                if (pulse > 0.0F) {
                    x = (random.nextDouble() - 0.5D) * (double) strength * (double) pulse * 2.0D;
                    y = (random.nextDouble() - 0.5D) * (double) strength * (double) pulse * 2.0D;
                }
            }
            case WAVE -> {
                x = Math.sin((double) phase * 0.4D) * (double) strength;
                y = Math.cos((double) phase * 0.6D) * (double) strength * 0.5D;
            }
        }
        return new Vec3(x, y, z);
    }

    public static void shakeLightly(Player player, int duration) {
        shakeForPlayer(player, 0.5F, duration, ShakeType.RANDOM);
    }

    public static void shakeMedium(Player player, int duration) {
        shakeForPlayer(player, 1.5F, duration, ShakeType.RANDOM);
    }

    public static void shakeHeavy(Player player, int duration) {
        shakeForPlayer(player, 3.0F, duration, ShakeType.EXPLOSION);
    }

    @Mod.EventBusSubscriber(modid = Silverstar.MODID, value = Dist.CLIENT)
    public static final class ClientHandler {

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            // 不在世界里（标题界面、存档切换的空档）就整张表清空：这张表是按 UUID 记的，
            // 同一个玩家从旧存档换到新存档 UUID 不变，留下来的那条会接着抖——「跨存档抖动」就是这么来的。
            if (mc.player == null || mc.level == null) {
                ACTIVE.clear();
                return;
            }
            if (mc.isPaused()) {
                return;
            }
            UUID id = mc.player.getUUID();
            ShakeData data = ACTIVE.get(id);
            if (data != null) {
                // 到期判定只看墙钟；刻只用来推进相位。
                if (Util.getMillis() >= data.endMillis) {
                    ACTIVE.remove(id);
                    return;
                }
                data.tickCounter++;
            }
        }

        @SubscribeEvent
        public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) {
                return;
            }
            UUID id = mc.player.getUUID();
            ShakeData data = ACTIVE.get(id);
            if (data == null) {
                return;
            }
            long now = Util.getMillis();
            // 渲染这一侧也自己判一次到期：即使刻被卡住或者根本没跑，镜头也不会一直抖。
            if (now >= data.endMillis) {
                ACTIVE.remove(id);
                return;
            }
            Vec3 offset = calculateShakeOffset(data, now);
            event.setYaw(event.getYaw() + (float) offset.x);
            event.setPitch(event.getPitch() + (float) offset.y);
            event.setRoll(event.getRoll() + (float) offset.z);
        }
    }

    private static final class ShakeData {
        float intensity;
        float maxIntensity;
        /** 抖动开始的墙钟毫秒。 */
        long startMillis;
        /** 抖动结束的墙钟毫秒——到了就死，不再看刻数。 */
        long endMillis;
        /** 总时长（毫秒），用来算衰减进度。 */
        long totalMillis;
        ShakeType type;
        float frequency;
        int tickCounter;

        ShakeData(float intensity, long millis, ShakeType type, float frequency, long now) {
            this.intensity = intensity;
            this.maxIntensity = intensity;
            this.startMillis = now;
            this.totalMillis = Math.max(1L, millis);
            this.endMillis = now + this.totalMillis;
            this.type = type;
            this.frequency = frequency;
            this.tickCounter = 0;
        }
    }

    /** 顺序必须和包里的 {@code type} 序号一致（RANDOM = 0）。 */
    public enum ShakeType {
        RANDOM,
        HORIZONTAL,
        VERTICAL,
        CIRCULAR,
        EXPLOSION,
        PULSE,
        WAVE;

        public static ShakeType byId(int id) {
            ShakeType[] values = values();
            return id >= 0 && id < values.length ? values[id] : RANDOM;
        }
    }
}
