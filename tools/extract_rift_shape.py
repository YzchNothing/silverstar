# -*- coding: utf-8 -*-
"""把参考图的轮廓反算成「天上的方向」，输出给 SkyRift 用的 profile.json。

思路：把那幅图当成一张用 110° 水平视场拍下来的照片。
每个像素发一条射线求出方位角和仰角；逐列记下上沿、下沿的仰角，就是形状数据。

FOV_H   110°（水平视场，你定的）
CENTRE  正南 180°、仰角 30°（你定的）

输出：
  src/main/resources/assets/silverstar/rift_profile.json
  docs/裂口轮廓-核对.png   （用抽出来的数据重画一遍，叠在原图上核对）
"""
import json
import math

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SRC = (r"C:\Users\Administrator\.dsh\attachments\v1\objects\d3"
       r"\d3e51134dde567710bd682c0560eb5fef3ef903dd933dd66ced997909cd12378")
ROOT = r"D:\GoldenStar\mod构建\SilverStar"
OUT_JSON = ROOT + r"\src\main\resources\assets\silverstar\rift_profile.json"
CHECK = ROOT + r"\docs\裂口轮廓-核对.png"

COLUMNS = 1024
FOV_H_DEG = 110.0
CENTRE_AZ_DEG = 180.0     # 正南
CENTRE_ELEV_DEG = 30.0
BG_LEVEL = 236            # 亮度高于它算白底


def load_mask():
    """图是透明底的 PNG：alpha 大于阈值的地方才是形状。

    先做一次「开运算」（先腐蚀再膨胀，17×17）：把那些贴着本体的细须削掉。
    一条带子每列只能有一个上沿 / 下沿，须一旦和本体贴上，上沿就会跳到须的顶端，
    游戏里就变成一排三角形的锯齿——所以须在这里先去掉。
    """
    img = Image.open(SRC).convert("RGBA")
    a = np.asarray(img, dtype=np.float32)
    mask = a[:, :, 3] > 32.0
    # 去掉孤立点：3x3 邻域里至少 2 个邻居
    pad = np.pad(mask.astype(np.int32), 1, mode="constant")
    h, w = mask.shape
    neigh = sum(pad[dy:dy + h, dx:dx + w] for dy in range(3) for dx in range(3)) - mask
    mask = mask & (neigh >= 2)

    body = Image.fromarray((mask * 255).astype(np.uint8))
    body = body.filter(ImageFilter.MinFilter(17)).filter(ImageFilter.MaxFilter(17))
    return np.asarray(body) > 127


def column_spans(mask):
    """每列取「最长的一段连续像素」当本体。

    图里有些须是**和本体分开的**（悬在外面）。一条带子只能表示每列一个上下沿，
    所以整条带子只能跟着本体走；分开的须这一版先不要，否则会在须和本体之间
    糊出一片假的填充。
    """
    h, w = mask.shape
    top = np.full(w, np.nan)
    bot = np.full(w, np.nan)
    for x in range(w):
        col = mask[:, x].astype(np.int8)
        if not col.any():
            continue
        # 找出所有连续段
        diff = np.diff(np.concatenate(([0], col, [0])))
        starts = np.nonzero(diff == 1)[0]
        ends = np.nonzero(diff == -1)[0] - 1
        lengths = ends - starts + 1
        k = int(np.argmax(lengths))
        top[x] = starts[k]
        bot[x] = ends[k]
    return top, bot


def main():
    mask = load_mask()
    h, w = mask.shape
    print("figure %dx%d" % (w, h))

    top, bot = column_spans(mask)

    idx = np.arange(w)
    for arr in (top, bot):
        good = ~np.isnan(arr)
        arr[:] = np.interp(idx, idx[good], arr[good])

    # 少量列的上下沿会跳一下，三列中值滤波把它抹平
    def smooth(a):
        out = a.copy()
        for i in range(1, len(a) - 1):
            out[i] = np.median(a[i - 1:i + 2])
        return out

    # 更宽的窗口中值：须和本体接上的那几列会让上沿突然跳高，
    # 只占十几列的突起就是它造成的"锯齿"，这里一并抹掉。
    def median_window(a, k=17):
        pad = k // 2
        ap = np.pad(a, pad, mode="edge")
        return np.array([np.median(ap[i:i + k]) for i in range(len(a))])

    top = smooth(top)
    bot = smooth(bot)
    top = median_window(top)
    bot = median_window(bot)

    # 像素 → 方向（透视反算）
    tan_h = math.tan(math.radians(FOV_H_DEG) * 0.5)
    tan_v = tan_h * h / w

    def az_of(x):
        nx = (x / (w - 1.0) - 0.5) * 2.0
        return CENTRE_AZ_DEG + math.degrees(math.atan(nx * tan_h))

    def elev_of(y):
        ny = (0.5 - y / (h - 1.0)) * 2.0
        return CENTRE_ELEV_DEG + math.degrees(math.atan(ny * tan_v))

    xs = np.linspace(0, w - 1, COLUMNS)
    top_r = np.interp(xs, idx, top)
    bot_r = np.interp(xs, idx, bot)

    profile = {"columns": COLUMNS, "azimuth": [], "top": [], "bottom": []}
    for i in range(COLUMNS):
        profile["azimuth"].append(round(az_of(xs[i]), 4))
        profile["top"].append(round(elev_of(top_r[i]), 4))
        profile["bottom"].append(round(elev_of(bot_r[i]), 4))

    with open(OUT_JSON, "w", encoding="utf-8") as fh:
        json.dump(profile, fh, separators=(",", ":"))

    # 核对图：原图上把抽出来的上下沿标出来
    ref = Image.open(SRC).convert("RGB").copy()
    draw = ImageDraw.Draw(ref)
    for i in range(COLUMNS - 1):
        draw.line([(xs[i], top_r[i]), (xs[i + 1], top_r[i + 1])], fill=(255, 0, 0), width=3)
        draw.line([(xs[i], bot_r[i]), (xs[i + 1], bot_r[i + 1])], fill=(0, 160, 255), width=3)
    ref.save(CHECK)

    az = profile["azimuth"]
    tp = profile["top"]
    bt = profile["bottom"]
    print("azimuth %.1f .. %.1f deg (span %.1f)" % (az[0], az[-1], az[-1] - az[0]))
    print("top     %.1f .. %.1f deg" % (min(tp), max(tp)))
    print("bottom  %.1f .. %.1f deg" % (min(bt), max(bt)))
    print("saved", OUT_JSON)
    print("saved", CHECK)


if __name__ == "__main__":
    main()
