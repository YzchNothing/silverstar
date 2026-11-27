# -*- coding: utf-8 -*-
"""把参考图 A 烘成一张「按角度排布」的遮罩，让游戏里投影出来的 B 正好等于 A。

为什么不能直接逐像素照抄：游戏里这东西是画在天空球上的，屏幕像素 ↔ 天空角度
是一条透视关系。A 是在某个视场角下画出来的，而游戏用另一个视场角去展示，
中间那段换算如果对不上，B 就会被拉扁或拉长。

Minecraft 的 FOV 滑块是**垂直**视场角，水平方向要按窗口宽高比换算：
    tan(水平/2) = tan(垂直/2) × 宽/高

输出：
  src/main/resources/assets/silverstar/textures/misc/sky_rift_mask.png
  docs/裂口遮罩-预览.png      （角度空间里长什么样）
  docs/裂口-屏幕模拟.png       （按游戏参数投到屏幕上，应该和 A 一模一样）
"""
import math

import numpy as np
from PIL import Image

SRC = (r"C:\Users\Administrator\.dsh\attachments\v1\objects\d3"
       r"\d3e51134dde567710bd682c0560eb5fef3ef903dd933dd66ced997909cd12378")
ROOT = r"D:\GoldenStar\mod构建\SilverStar"
OUT = ROOT + r"\src\main\resources\assets\silverstar\textures\misc\sky_rift_mask.png"
CHECK_ANGLE = ROOT + r"\docs\裂口遮罩-预览.png"
CHECK_SCREEN = ROOT + r"\docs\裂口-屏幕模拟.png"

FOV_V_DEG = 110.0        # 你游戏里的 FOV（Minecraft 这个是垂直视场角）
ASPECT = 2559.0 / 1437.0  # 你的窗口宽高比

CENTRE_AZ_DEG = 180.0    # 基准视角：正南
CENTRE_ELEV_DEG = 30.0   # 基准视角：仰角 30°

AZ_LO, AZ_HI = 110.0, 250.0      # 贴图覆盖的方位角范围
EL_LO, EL_HI = -10.0, 70.0       # 贴图覆盖的仰角范围

W, H = 1024, 384                 # 贴图分辨率（宽=方位，高=仰角）


def tangents():
    tan_v = math.tan(math.radians(FOV_V_DEG * 0.5))
    tan_h = tan_v * ASPECT
    return tan_h, tan_v


def sample_figure(src_a, px, py):
    """在参考图 A 上按双线性取 alpha。"""
    sh, sw = src_a.shape
    if not (0 <= px < sw - 1 and 0 <= py < sh - 1):
        return 0.0
    x0, y0 = int(px), int(py)
    fx, fy = px - x0, py - y0
    return (src_a[y0, x0] * (1 - fx) * (1 - fy)
            + src_a[y0, x0 + 1] * fx * (1 - fy)
            + src_a[y0 + 1, x0] * (1 - fx) * fy
            + src_a[y0 + 1, x0 + 1] * fx * fy)


def main():
    src = Image.open(SRC).convert("RGBA")
    src_a = np.asarray(src, dtype=np.float32)[:, :, 3] / 255.0
    sh, sw = src_a.shape
    tan_h, tan_v = tangents()
    print("figure %dx%d  fov_v=%.1f  aspect=%.4f  tan_h=%.4f tan_v=%.4f"
          % (sw, sh, FOV_V_DEG, ASPECT, tan_h, tan_v))

    # ① 逐格问：这个角度上，A 里有没有东西
    mask = np.zeros((H, W), dtype=np.float32)
    for y in range(H):
        elev = EL_HI + (EL_LO - EL_HI) * (y / (H - 1.0))
        ny = math.tan(math.radians(elev - CENTRE_ELEV_DEG)) / tan_v
        py = (0.5 - ny * 0.5) * sh
        for x in range(W):
            az = AZ_LO + (AZ_HI - AZ_LO) * (x / (W - 1.0))
            nx = math.tan(math.radians(az - CENTRE_AZ_DEG)) / tan_h
            px = (nx * 0.5 + 0.5) * sw
            mask[y, x] = sample_figure(src_a, px, py)

    mask = np.clip((mask - 0.25) / 0.5, 0.0, 1.0)

    rgba = np.zeros((H, W, 4), dtype=np.uint8)
    rgba[:, :, :3] = 255
    rgba[:, :, 3] = (mask * 255.0).astype(np.uint8)
    Image.fromarray(rgba, "RGBA").save(OUT)
    print("saved", OUT)

    # ② 角度空间的预览
    preview = Image.new("RGBA", (W, H), (6, 8, 14, 255))
    tint = np.zeros((H, W, 4), dtype=np.uint8)
    tint[:, :, 0], tint[:, :, 1], tint[:, :, 2] = 26, 38, 64
    tint[:, :, 3] = (mask * 255.0).astype(np.uint8)
    preview.alpha_composite(Image.fromarray(tint, "RGBA"))
    preview.convert("RGB").save(CHECK_ANGLE)
    print("saved", CHECK_ANGLE)

    # ③ 屏幕模拟：按游戏的视场角把角度往回投，结果应当和 A 对得上
    w2, h2 = 1600, 900
    out = np.zeros((h2, w2), dtype=np.float32)
    for y in range(h2):
        ny = (0.5 - y / (h2 - 1.0)) * 2.0 * tan_v
        for x in range(w2):
            nx = (x / (w2 - 1.0) - 0.5) * 2.0 * tan_h
            az = CENTRE_AZ_DEG + math.degrees(math.atan(nx))
            elev = CENTRE_ELEV_DEG + math.degrees(math.atan(ny))
            # 角度 → 贴图格（线性）
            u = (az - AZ_LO) / (AZ_HI - AZ_LO)
            v = (elev - EL_HI) / (EL_LO - EL_HI)
            if 0.0 <= u < 1.0 and 0.0 <= v < 1.0:
                xi, yi = int(u * (W - 1)), int(v * (H - 1))
                out[y, x] = mask[yi, xi]

    sim = np.zeros((h2, w2, 3), dtype=np.uint8)
    sim[:, :, 0] = 6
    sim[:, :, 1] = 8
    sim[:, :, 2] = 14
    for c, val in ((0, 26), (1, 38), (2, 64)):
        sim[:, :, c] = (sim[:, :, c] * (1 - out) + val * out).astype(np.uint8)
    Image.fromarray(sim).save(CHECK_SCREEN)
    print("saved", CHECK_SCREEN)


if __name__ == "__main__":
    main()
