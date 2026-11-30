package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.entity.StarMeteorArrowEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * 主箭的渲染：拖尾头宽 0.6、5 颗立方体（边长 0.9/0.75/0.6/0.45/0.3）。
 * 数值来自原作 {@code NebulaBowArrowRenderer}（{@code TRAIL_HEAD_WIDTH=0.6f}、
 * {@code CUBE_COUNT=5}、{@code BASE_CUBE_SIZE=0.9f}、{@code CUBE_SIZE_REDUCTION=0.15f}）。
 */
public class StarMeteorArrowRenderer extends MeteorRenderer<StarMeteorArrowEntity> {

    public StarMeteorArrowRenderer(EntityRendererProvider.Context context) {
        super(context, 0.6F, 5, 0.9F, 0.15F);
    }
}
