# -*- coding: utf-8 -*-
"""从形状遮罩里抠出一圈描边，给天上的裂缝画轮廓用。

做法就是形态学的「原图减去腐蚀过的图」：往里缩几像素再减，剩下的正好是边界那一条带。
输出白色 RGB + 边缘 alpha，颜色由游戏里的顶点色决定，所以这里不用管配色。

输入  src/main/resources/assets/silverstar/textures/misc/sky_rift_mask.png
输出  src/main/resources/assets/silverstar/textures/misc/sky_rift_edge.png
     docs/裂口描边-预览.png
"""
from PIL import Image, ImageFilter

ROOT = r"D:\GoldenStar\mod构建\SilverStar"
MASK = ROOT + r"\src\main\resources\assets\silverstar\textures\misc\sky_rift_mask.png"
EDGE = ROOT + r"\src\main\resources\assets\silverstar\textures\misc\sky_rift_edge.png"
CHECK = ROOT + r"\docs\裂口描边-预览.png"

INSET = 3          # 描边有多粗（像素）
MIN_ALPHA = 40     # 低于这个透明度不算"有东西"，免得在虚边外面也描一圈


def main():
    mask = Image.open(MASK).convert("RGBA")
    a = mask.getchannel("A")

    # 腐蚀：收缩 INSET 像素后仍然不透明的部分
    eroded = a.filter(ImageFilter.MinFilter(INSET * 2 + 1))
    eroded = eroded.point(lambda v: 255 if v >= MIN_ALPHA else 0)

    edge = Image.new("L", a.size)
    edge.putdata([max(0, o - e) for o, e in zip(a.getdata(), eroded.getdata())])

    out = Image.new("RGBA", a.size, (255, 255, 255, 0))
    out.putalpha(edge)
    out.save(EDGE)
    print("saved", EDGE)

    # 预览：深底 + 淡本体 + 亮描边
    prev = Image.new("RGBA", a.size, (6, 8, 14, 255))
    body = Image.new("RGBA", a.size, (26, 38, 64, 0))
    body.putalpha(a.point(lambda v: v // 3))
    prev.alpha_composite(body)
    glow = Image.new("RGBA", a.size, (198, 236, 255, 0))
    glow.putalpha(edge)
    prev.alpha_composite(glow)
    prev.convert("RGB").save(CHECK)
    print("saved", CHECK)


if __name__ == "__main__":
    main()
