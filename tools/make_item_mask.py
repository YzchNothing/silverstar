"""从原版物品贴图生成「遮罩」贴图。

遮罩的用途：星空层要知道「哪些像素属于这把剑」。原版贴图里剑是实心的、其余是透明的，
所以直接把 alpha 放大成 255、RGB 全白就是遮罩——着色器拿它的 a 当开关。

用法：
    python tools/make_item_mask.py <原版 png> <输出 png>

默认参数没写死在命令行里，直接改下面的常量也行。
"""

import sys
import zipfile
import io
import numpy as np
from PIL import Image

MC_JAR = r"C:\Users\Administrator\.gradle\caches\forge_gradle\minecraft_repo\versions\1.20.1\client-extra.jar"
MC_PATH = "assets/minecraft/textures/item/diamond_sword.png"

OUT_DEFAULT = r"src\main\resources\assets\silverstar\textures\item\cosmic_demo_mask.png"


def load_vanilla() -> Image.Image:
    with zipfile.ZipFile(MC_JAR) as z:
        data = z.read(MC_PATH)
    return Image.open(io.BytesIO(data)).convert("RGBA")


def build_mask(src: Image.Image, scale: int = 4) -> Image.Image:
    """alpha>0 的地方涂白，其余透明。放大 scale 倍让着色器采样更细。"""
    a = np.asarray(src)[:, :, 3]
    mask = np.zeros(a.shape, np.uint8)
    mask[a > 8] = 255
    img = Image.fromarray(mask, mode="L").resize(
        (a.shape[1] * scale, a.shape[0] * scale), Image.NEAREST
    )
    out = Image.new("RGBA", img.size, (255, 255, 255, 0))
    out.putalpha(img)
    return out


def main() -> None:
    src_path = sys.argv[1] if len(sys.argv) > 1 else None
    out_path = sys.argv[2] if len(sys.argv) > 2 else OUT_DEFAULT
    src = Image.open(src_path).convert("RGBA") if src_path else load_vanilla()
    mask = build_mask(src)
    mask.save(out_path)
    alpha = np.asarray(mask)[:, :, 3]
    print("source %dx%d -> mask %dx%d, opaque %.1f%%"
          % (src.width, src.height, mask.width, mask.height,
             100.0 * (alpha > 0).mean()))
    print("saved", out_path)


if __name__ == "__main__":
    main()
