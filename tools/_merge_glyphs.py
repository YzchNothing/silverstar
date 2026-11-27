from PIL import Image
import os
src = r"D:\GoldenStar\_av"
outs = [Image.open(os.path.join(src, "cosmic_%d.png" % i)).convert("RGBA") for i in range(10)]
w, h = outs[0].size
print("strip size", w, h)
atlas = Image.new("RGBA", (w * 10, h), (0, 0, 0, 0))
for i, im in enumerate(outs):
    atlas.paste(im, (i * w, 0))
dst = r"src\main\resources\assets\silverstar\textures\item\cosmic_glyphs.png"
atlas.save(dst)
print("saved", dst, atlas.size)
