"""生成「天空裂缝」用的遮罩贴图。

sky_rift.png: 沿 u 一条长带，v 方向横跨裂缝的宽度。中间全满（星星铺满），
              靠两条边时平滑淡出，边缘就不会是一条硬切线。
sky_void.png: 1×1 全白，用来给「裂缝内部那层暗底」当贴图（颜色由顶点色给）。
"""
import numpy as np
from PIL import Image
import os

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                   "src", "main", "resources", "assets", "silverstar", "textures", "misc")
os.makedirs(OUT, exist_ok=True)

W, H = 8, 512
v = (np.arange(H) + 0.5) / H
u = (np.arange(W) + 0.5) / W

# 中间 1，靠边平滑收到 0；宽度 0.16 让边缘是"糊"的，不是刀切
FADE = 0.16
low = np.clip(v / FADE, 0.0, 1.0)
high = np.clip((1.0 - v) / FADE, 0.0, 1.0)
band = np.minimum(low, high)
alpha = band * band * (3.0 - 2.0 * band)      # smoothstep

# u 方向轻微起伏，避免整条带子像尺子画的
wobble = 1.0 - 0.10 * np.exp(-((u - 0.5) / 0.4) ** 2)
alpha = np.clip(alpha[:, None] * wobble[None, :], 0.0, 1.0)

rgb = np.full((H, W, 3), 255, dtype=np.uint8)
a8 = np.round(alpha * 255).astype(np.uint8)
Image.fromarray(np.dstack([rgb, a8]), "RGBA").save(os.path.join(OUT, "sky_rift.png"))

Image.fromarray(np.full((1, 1, 4), 255, dtype=np.uint8), "RGBA").save(
    os.path.join(OUT, "sky_void.png"))

print("rift alpha: min", int(a8.min()), "max", int(a8.max()), "middle", int(a8[H // 2, 0]))
print(OUT)
