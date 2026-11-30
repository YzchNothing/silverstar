package com.goldenstar.silverstar.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 拖尾的几何数学：把一串中心点变成两条能画出「带子」的边。
 *
 * <p>这一份是从秘法涡流的 {@code Help.TrailHelp} 搬过来的（作者 Luoee 已授权），
 * 方法一一对应，只是去掉了我们用不到的那几个重载。要点：</p>
 * <ul>
 *   <li>{@link #smoothDirections}：每个点的方向取「前一段 + 后一段」再归一化，
 *       相当于一次顺滑，避免折线拐角处出现亮斑。</li>
 *   <li>{@link #perpendicularSets}：给每个方向找两两正交的垂线组，
 *       渲染时每条垂线画一片，两片错开就成了立体的带子。</li>
 *   <li>{@link #trailWidth}：尾部（{@code t} 接近 1）用 smoothstep 收窄到几乎为零，
 *       头粗尾细，看起来才像被甩出来的。</li>
 * </ul>
 */
public final class StarBallTrail {

    /** 紫梦渐变：深紫 → 紫 → 淡紫 → 粉 → 极浅粉 → 回到深紫。 */
    private static final int[] PURPLE_DREAM = {
            0x6A0572, 0xA663CC, 0xC996CC, 0xE8B4CB, 0xFFCCD5, 0x6A0572
    };

    private StarBallTrail() {
    }

    /** 带子在某处的半宽：整体乘 max，尾部一段（长度 tail）收到 1%。 */
    public static float trailWidth(float t, float tail, float max) {
        float width = max * Math.max(0.01F, t);
        if (t >= 1.0F - tail && tail != 0.0F) {
            float k = (t - (1.0F - tail)) / 0.05F;
            float fade = Math.max(1.0F - smoothStep(k), 0.01F);
            width *= fade;
        }
        return width;
    }

    private static float smoothStep(float t) {
        t = Math.max(0.0F, Math.min(1.0F, t));
        return t * t * (3.0F - 2.0F * t);
    }

    /** 沿带子的透明度：前 30% 渐入，之后保持；消散时整体压暗。 */
    public static float alpha(float t, boolean dying) {
        float peak = dying ? 0.3F : 0.8F;
        if (t > 0.3F) {
            return peak;
        }
        return (t / 0.3F) * peak;
    }

    /** 每个点的平滑方向（首尾各用单侧差分）。 */
    public static List<Vec3> smoothDirections(List<Vec3> points) {
        List<Vec3> out = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            Vec3 dir;
            if (i == 0) {
                dir = points.get(1).subtract(points.get(0)).normalize();
            } else if (i == points.size() - 1) {
                dir = points.get(i).subtract(points.get(i - 1)).normalize();
            } else {
                Vec3 back = points.get(i).subtract(points.get(i - 1)).normalize();
                Vec3 fwd = points.get(i + 1).subtract(points.get(i)).normalize();
                Vec3 sum = back.add(fwd);
                dir = sum.lengthSqr() < 0.001D ? back : sum.normalize();
            }
            out.add(dir);
        }
        return out;
    }

    /** 每个方向配 count 条互相错开的垂线（渲染时一条画一片）。 */
    public static List<Vec3[]> perpendicularSets(List<Vec3> dirs, int count) {
        List<Vec3[]> out = new ArrayList<>(dirs.size());
        for (Vec3 dir : dirs) {
            Vec3 up = Math.abs(dir.y) > 0.99D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            Vec3 a = up.cross(dir).normalize();
            Vec3 b = dir.cross(a).normalize();
            Vec3[] set = new Vec3[count];
            for (int i = 0; i < count; i++) {
                double angle = i * Math.PI / count;
                set[i] = a.scale(Math.cos(angle)).add(b.scale(Math.sin(angle))).normalize();
            }
            out.add(set);
        }
        return out;
    }

    public static Vec3 lerp(Vec3 a, Vec3 b, float t) {
        return new Vec3(
                Mth.lerp(t, a.x, b.x),
                Mth.lerp(t, a.y, b.y),
                Mth.lerp(t, a.z, b.z));
    }

    /** 给方向找一个垂直向量（退化时换一条基准轴）。 */
    public static Vec3 perpendicular(Vec3 dir) {
        Vec3 up = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 cross = dir.cross(up);
        if (cross.lengthSqr() < 0.001D) {
            cross = dir.cross(new Vec3(1.0D, 0.0D, 0.0D));
        }
        return cross.normalize();
    }

    /** 渐变取色：沿 PURPLE_DREAM 环走一圈，t 在 0..1 之间并首尾相接。 */
    public static float[] gradient(float t) {
        float u = t * (PURPLE_DREAM.length - 1);
        int i = (int) Math.floor(u);
        float f = u - i;
        i = Math.max(0, Math.min(i, PURPLE_DREAM.length - 2));
        float[] a = rgb(PURPLE_DREAM[i]);
        float[] b = rgb(PURPLE_DREAM[i + 1]);
        return new float[]{
                Mth.lerp(f, a[0], b[0]),
                Mth.lerp(f, a[1], b[1]),
                Mth.lerp(f, a[2], b[2])
        };
    }

    private static float[] rgb(int hex) {
        return new float[]{
                ((hex >> 16) & 0xFF) / 255.0F,
                ((hex >> 8) & 0xFF) / 255.0F,
                (hex & 0xFF) / 255.0F
        };
    }

    /** 写一个顶点：位置 + 颜色 + UV + overlay + 光照 + 法线（格式是 NEW_ENTITY，与原作 TrailHelp 一致）。 */
    public static void vertex(VertexConsumer vc, Matrix4f pose, Matrix3f normal,
                              Vec3 pos, float[] rgb, float alpha, float u, float v, int light) {
        vc.vertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
                .color(rgb[0], rgb[1], rgb[2], alpha)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(normal, 0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}
