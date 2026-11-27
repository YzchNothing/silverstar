# -*- coding: utf-8 -*-
"""B → A：把「游戏里想看到的形状」反算成「该喂给 mod 的遮罩贴图」。

用法：
    python tools/rift_warp.py 想要的形状.png
    python tools/rift_warp.py 想要的形状.png -o 输出遮罩.png --fov 110

输入 B：你在游戏里看到的那块天空（一张屏幕截图就算）。
        程序假定它是「准星正对裂缝中心」时拍的。
输出 A：一张按「方位角 × 仰角」排好的遮罩贴图，直接替换
        src/main/resources/assets/silverstar/textures/misc/sky_rift_mask.png 即可。

原理：B 是屏幕像素，A 是天空角度，两者由透视关系换算：
    tan(水平/2) = tan(垂直 FOV/2) × 宽/高
    x_屏幕 = ( tan(方位角 - 中心方位) / tan(水平/2) × 0.5 + 0.5 ) × 宽
    y_屏幕 = ( 0.5 - tan(仰角 - 中心仰角) / tan(垂直/2) × 0.5 ) × 高
A 覆盖的范围正好是 B 那张屏幕能看到的全部角度，所以不会裁掉东西。
"""
import argparse
import math

import numpy as np
from PIL import Image


def parse_args():
    ap = argparse.ArgumentParser(description="把想要的屏幕形状 B 反算成天空遮罩 A")
    ap.add_argument("b", help="输入：想要的形状（B），一般是一张游戏截图")
    ap.add_argument("-o", "--out", default=None, help="输出：遮罩 A（默认 输入名_mask.png）")
    ap.add_argument("--fov", type=float, default=110.0,
                    help="B 若是游戏截图，填当时的 FOV；配合 --from-screenshot 使用")
    ap.add_argument("--ang-width", type=float, default=100.0,
                    help="不想按整屏算时，直接指定这块形状横跨多少度（默认 100）")
    ap.add_argument("--from-screenshot", action="store_true",
                    help="把 B 当成整张游戏截图（占满视野）；不加则按 --ang-width 缩放")
    ap.add_argument("--center-az", type=float, default=180.0, help="基准视角方位角（默认 180 = 正南）")
    ap.add_argument("--center-elev", type=float, default=30.0, help="基准视角仰角（默认 30）")
    ap.add_argument("--width", type=int, default=1024, help="A 的宽度，默认 1024")
    ap.add_argument("--height", type=int, default=512, help="A 的高度，默认 512")
    ap.add_argument("--check", default=None, help="可选：把 A 再投回屏幕存一张核对图")
    return ap.parse_args()


def main():
    args = parse_args()
    out_path = args.out or (args.b.rsplit(".", 1)[0] + "_mask.png")

    src = Image.open(args.b).convert("RGBA")
    b = np.asarray(src, dtype=np.float32)[:, :, 3] / 255.0
    bh, bw = b.shape

    aspect = bw / float(bh)
    if args.from_screenshot:
        # B 是一整张游戏截图：它自己就铺满整个视野
        tan_v = math.tan(math.radians(args.fov * 0.5))
        tan_h = tan_v * aspect
    else:
        # B 是一张画稿：按「横跨 --ang-width 度」摆到天上，形状不变形，
        # 纵向按 B 自己的宽高比来，所以看起来和画稿一模一样（只是大小不同）。
        tan_h = math.tan(math.radians(args.ang_width * 0.5))
        tan_v = tan_h * bh / float(bw)

    # A 的覆盖范围 = 这张屏幕能看到的角度范围
    az_half = math.degrees(math.atan(tan_h))
    el_half = math.degrees(math.atan(tan_v))
    az_lo, az_hi = args.center_az - az_half, args.center_az + az_half
    el_lo, el_hi = args.center_elev - el_half, args.center_elev + el_half

    print("B %dx%d  aspect=%.3f" % (bw, bh, aspect))
    print("横跨 %.1f°，纵向 %.1f°" % (2 * az_half, 2 * el_half))
    print("A 覆盖 方位 %.1f..%.1f 仰角 %.1f..%.1f" % (az_lo, az_hi, el_lo, el_hi))

    w, h = args.width, args.height
    a = np.zeros((h, w), dtype=np.float32)
    for y in range(h):
        elev = el_hi + (el_lo - el_hi) * (y / (h - 1.0))
        py = (0.5 - math.tan(math.radians(elev - args.center_elev)) / tan_v * 0.5) * bh
        y0 = int(min(max(py, 0), bh - 1.001))
        fy = py - y0
        for x in range(w):
            az = az_lo + (az_hi - az_lo) * (x / (w - 1.0))
            px = (math.tan(math.radians(az - args.center_az)) / tan_h * 0.5 + 0.5) * bw
            x0 = int(min(max(px, 0), bw - 1.001))
            fx = px - x0
            a[y, x] = (b[y0, x0] * (1 - fx) * (1 - fy)
                       + b[y0, x0 + 1] * fx * (1 - fy)
                       + b[y0 + 1, x0] * (1 - fx) * fy
                       + b[y0 + 1, x0 + 1] * fx * fy)

    rgba = np.zeros((h, w, 4), dtype=np.uint8)
    rgba[:, :, :3] = 255
    rgba[:, :, 3] = (np.clip(a, 0, 1) * 255).astype(np.uint8)
    Image.fromarray(rgba, "RGBA").save(out_path)
    print("saved", out_path)

    # 顺手把「这张 A 覆盖的角度范围」写出来：游戏那边要按同样的范围去贴，
    # 两边对不上形状就又歪了。
    side = out_path.rsplit(".", 1)[0] + ".json"
    with open(side, "w", encoding="utf-8") as f:
        f.write('{\n  "azLo": %.4f,\n  "azHi": %.4f,\n  "elLo": %.4f,\n  "elHi": %.4f\n}\n'
                % (az_lo, az_hi, el_lo, el_hi))
    print("saved", side)

    if args.check:
        # 把 A 按同一套参数投回屏幕，应该和 B 重合
        sim = np.zeros((bh, bw), dtype=np.float32)
        for y in range(bh):
            ny = (0.5 - y / (bh - 1.0)) * 2.0 * tan_v
            elev = args.center_elev + math.degrees(math.atan(ny))
            v = (elev - el_hi) / (el_lo - el_hi) * (h - 1)
            yi = int(min(max(v, 0), h - 1))
            for x in range(bw):
                nx = (x / (bw - 1.0) - 0.5) * 2.0 * tan_h
                az = args.center_az + math.degrees(math.atan(nx))
                u = (az - az_lo) / (az_hi - az_lo) * (w - 1)
                xi = int(min(max(u, 0), w - 1))
                sim[y, x] = a[yi, xi]
        img = np.zeros((bh, bw, 3), dtype=np.uint8)
        img[:, :, 0] = (sim * 200).astype(np.uint8)
        img[:, :, 1] = (sim * 240).astype(np.uint8)
        img[:, :, 2] = (sim * 255).astype(np.uint8)
        Image.fromarray(img).save(args.check)
        print("saved", args.check)


if __name__ == "__main__":
    main()
