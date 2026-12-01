package com.goldenstar.silverstar.entity;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 星陨的拖尾记账：一串轨迹点，头点永远跟着实体，其余点按最大间距往后拉。
 * <p>照抄秘法涡流 {@code NebulaBowArrowLow.updateTrail()} 两条规矩：头点直接写实体位置；其余点离前一点
 * 超过 {@code spacing} 就沿方向收回到 {@code spacing} 处——轨迹长短只取决于飞了多远，与帧率无关。</p>
 * <p>主箭与雨点共用，间距分别是 1.5 与 0.75（原作数值）。</p>
 */
public final class MeteorTrail {

    private final List<Vec3> points;
    private final List<Vec3> prev;
    private final double spacing;
    private boolean initialized;

    public MeteorTrail(int size, double spacing) {
        this.points = new ArrayList<>(Collections.nCopies(size, Vec3.ZERO));
        this.prev = new ArrayList<>(Collections.nCopies(size, Vec3.ZERO));
        this.spacing = spacing;
    }

    public boolean isInitialized() {
        return this.initialized;
    }

    public List<Vec3> points() {
        return this.points;
    }

    public List<Vec3> previous() {
        return this.prev;
    }

    /** 第一次记账：所有点都放在出生位置。 */
    public void init(Vec3 at) {
        for (int i = 0; i < this.points.size(); i++) {
            this.points.set(i, at);
            this.prev.set(i, at);
        }
        this.initialized = true;
    }

    /** 每刻记账：head 通常是实体当前位置（消散时是冻结的落点）。 */
    public void update(Vec3 head) {
        if (!this.initialized) {
            return;
        }
        for (int i = 0; i < this.points.size(); i++) {
            this.prev.set(i, this.points.get(i));
        }
        this.points.set(0, head);
        for (int i = 1; i < this.points.size(); i++) {
            Vec3 behind = this.points.get(i - 1);
            Vec3 point = this.points.get(i);
            double dist = point.distanceTo(behind);
            if (dist > this.spacing && dist > 1.0E-4D) {
                point = behind.add(point.subtract(behind).normalize().scale(this.spacing));
            }
            this.points.set(i, point);
        }
    }

    /** 消散记账：头点冻住，其余点从尾巴往前收拢。
     *  照抄 {@code NebulaBowArrowLow.updateTrail()} 的 dying 分支：{@code t = min(progress + 序号比例 * 0.5, 1)}，
     *  每点朝前一个点挪 {@code t * 0.3}，再按最大间距钳一次。 */
    public void updateDying(Vec3 head, float progress) {
        if (!this.initialized) {
            return;
        }
        for (int i = 0; i < this.points.size(); i++) {
            this.prev.set(i, this.points.get(i));
        }
        this.points.set(0, head);
        int last = this.points.size() - 1;
        for (int i = last; i >= 1; i--) {
            Vec3 behind = this.points.get(i - 1);
            Vec3 point = this.points.get(i);
            float ratio = (float) i / (float) last;
            float t = Math.min(progress + ratio * 0.5F, 1.0F);
            point = point.add(behind.subtract(point).scale(t * 0.3F));
            double dist = point.distanceTo(behind);
            if (dist > this.spacing && dist > 1.0E-4D) {
                point = behind.add(point.subtract(behind).normalize().scale(this.spacing));
            }
            this.points.set(i, point);
        }
    }
}
