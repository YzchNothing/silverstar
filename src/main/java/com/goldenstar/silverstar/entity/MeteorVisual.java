package com.goldenstar.silverstar.entity;

/**
 * 主箭与雨点共用的渲染侧视图：渲染器只要轨迹、消散进度和刻数，不关心具体是哪个类。
 */
public interface MeteorVisual {

    MeteorTrail meteorTrail();

    /** 0~1 的消散进度。 */
    float meteorDeathProgress(float partialTick);
}
