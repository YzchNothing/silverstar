"""生成星屑图集：16x64，竖排 4 颗白星，alpha 就是形状。

用法：python tools/make_cosmic_stars.py
输出：src/main/resources/assets/silverstar/textures/item/cosmic_stars.png
"""
import io
import os

from PIL import Image, ImageDraw

OUT = os.path.join("src", "main", "resources", "assets", "silverstar",
                   "textures", "item", "cosmic_stars.png")
TILE = 16
COUNT = 4


def tile_four_point(d, c):
    """四角星：十字 + 斜向短刺。"""
    x, y = c
    d.line([(x, y - 6), (x, y + 6)], fill=255)
    d.line([(x - 6, y), (x + 6, y)], fill=255)
    d.line([(x - 3, y - 3), (x + 3, y + 3)], fill=170)
    d.line([(x - 3, y + 3), (x + 3, y - 3)], fill=170)
    d.point((x, y), fill=255)


def tile_thin_cross(d, c):
    """细十字：竖长横短。"""
    x, y = c
    d.line([(x, y - 7), (x, y + 7)], fill=255)
    d.line([(x - 4, y), (x + 4, y)], fill=200)


def tile_six_point(d, c):
    """六角星：三条线交叉。"""
    x, y = c
    for dx, dy in ((0, 6), (5, 3), (5, -3)):
        d.line([(x - dx, y - dy), (x + dx, y + dy)], fill=255)


def tile_dot(d, c):
    """小方点：最细的一档。"""
    x, y = c
    d.rectangle([x - 1, y - 1, x + 1, y + 1], fill=255)
    d.point((x, y - 2), fill=180)
    d.point((x, y + 2), fill=180)


def main():
    img = Image.new("RGBA", (TILE, TILE * COUNT), (255, 255, 255, 0))
    draw = ImageDraw.Draw(img)
    for i, fn in enumerate((tile_four_point, tile_thin_cross, tile_six_point, tile_dot)):
        # 用一张单独的小图当 alpha 蒙版，再贴回来，保证 RGB 是纯白
        mask = Image.new("L", (TILE, TILE), 0)
        fn(ImageDraw.Draw(mask), (TILE // 2, TILE // 2))
        solid = Image.new("RGBA", (TILE, TILE), (255, 255, 255, 255))
        solid.putalpha(mask)
        img.paste(solid, (0, i * TILE))

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    img.save(OUT)
    print("wrote", OUT, img.size)


if __name__ == "__main__":
    main()
