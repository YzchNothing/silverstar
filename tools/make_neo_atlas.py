"""把「星屑字形」与「剑形遮罩」拼成一张贴图，供 cosmic_neo 着色器使用。

布局（160 x 128）：
    左上 160x64 : 10 段字形，每段 16x64（来自获授权的 cosmic_0..9.png，竖排 4 颗星）
    左下  64x64 : 剑形遮罩，白色实心 + alpha 形状

着色器里 mask 用 texture0.xy + uv * texture0.zw 采样，texture0 = (0, 0.5, 0.4, 0.5)。
星屑用 cosmicuvs[i] = (i*0.1, 0.0, (i+1)*0.1, 0.5)。
"""
import io
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC_GLYPHS = os.path.join(os.path.dirname(os.path.dirname(ROOT)), '_av')
MASK = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'silverstar', 'textures', 'item', 'cosmic_demo_mask.png')
OUT = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'silverstar', 'textures', 'item', 'cosmic_neo_atlas.png')

W, H = 160, 128
atlas = Image.new('RGBA', (W, H), (0, 0, 0, 0))

for i in range(10):
    g = Image.open(os.path.join(SRC_GLYPHS, 'cosmic_%d.png' % i)).convert('RGBA')
    if g.size != (16, 64):
        g = g.resize((16, 64), Image.NEAREST)
    atlas.paste(g, (i * 16, 0))

mask = Image.open(MASK).convert('RGBA')
if mask.size != (64, 64):
    mask = mask.resize((64, 64), Image.NEAREST)
white = Image.new('RGBA', (64, 64), (255, 255, 255, 0))
white.putalpha(mask.getchannel('A'))
atlas.paste(white, (0, 64), white)

atlas.save(OUT)
print('wrote', OUT, atlas.size)
