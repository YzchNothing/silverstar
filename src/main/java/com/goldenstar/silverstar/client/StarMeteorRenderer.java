package com.goldenstar.silverstar.client;

import com.goldenstar.silverstar.entity.StarMeteorEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * 雨点的渲染：拖尾头宽 0.2、3 颗立方体（边长 0.3/0.25/0.2）。
 * 数值全部来自原作 {@code NebulaBowArrowLowRenderer}。
 */
public class StarMeteorRenderer extends MeteorRenderer<StarMeteorEntity> {

    public StarMeteorRenderer(EntityRendererProvider.Context context) {
        super(context, 0.2F, 3, 0.3F, 0.05F);
    }
}
