#!/usr/bin/env python3
"""网络梗贴图 → 游戏可用的扁平小人图。

用法：
    ~/venvs/imgcut/bin/python tools/style_meme.py 素材/哈基米.png hajimi --preview
    ~/venvs/imgcut/bin/python tools/style_meme.py --all        # 按 PRESETS 批量

流程：
  1. 纯色底（绿幕/白底）用颜色漫水抠，细节一点不糊；复杂底才上 rembg
  2. 只留主体连通块、填小洞、收 1px 去绿边、羽化
  3. 风格化：中值平滑 → 减色（和原图混合，保留柔和过渡）→ 强边压暗 → 提饱和
  4. 沿 alpha 外沿描深色轮廓（局内草丛里也能立住）
  5. 输出 drawable-nodpi/meme_<slug>.png（512 高立绘）
"""
import os
import sys
from collections import deque

import numpy as np
from PIL import Image, ImageFilter

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "..", "app", "src", "main", "res", "drawable-nodpi")
# 模型总把某块背景一起带进来时，直接按归一化坐标抹掉（x0,y0,x1,y1）
ERASE = {}
PRESETS = [
    ("/home/fsx/素材/哈基米.png", "hajimi"),
    ("/home/fsx/素材/大狗.png", "dagou"),
    ("/home/fsx/素材/叮咚鸡.png", "dingdongji"),
    ("/home/fsx/素材/酱板鸭.png", "jiangbanya"),
    ("/home/fsx/素材/咕咕嘎嘎.png", "gugugaga"),
    ("/home/fsx/素材/大肥鱼.png", "dafeiyu"),
    ("/home/fsx/素材/奶蛙.png", "naiwa"),
]
_session = None
# 绿幕/白底分辨不出来的（雪地白企鹅、庭院石板）强制走模型
FORCE_MODEL = {"gugugaga", "naiwa"}


# ---------- 抠图 ----------

def border_of(img):
    a = np.asarray(img.convert("RGB")).astype(np.int16)
    ring = np.concatenate([a[:2].reshape(-1, 3), a[-2:].reshape(-1, 3),
                           a[:, :2].reshape(-1, 3), a[:, -2:].reshape(-1, 3)])
    med = np.median(ring, axis=0)
    return float(np.abs(ring - med).mean()), med


def key_out(img, med, tol=46):
    """四边往里漫水，颜色近似底色的都判为背景（绿幕/白底都走这条）"""
    rgb = np.asarray(img.convert("RGB")).astype(np.int16)
    h, w = rgb.shape[:2]
    near = np.abs(rgb - med.astype(np.int16)).sum(axis=2) < tol
    outside = np.zeros((h, w), bool)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            if near[y, x] and not outside[y, x]:
                outside[y, x] = True
                q.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if near[y, x] and not outside[y, x]:
                outside[y, x] = True
                q.append((y, x))
    while q:
        y, x = q.popleft()
        for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
            if 0 <= ny < h and 0 <= nx < w and near[ny, nx] and not outside[ny, nx]:
                outside[ny, nx] = True
                q.append((ny, nx))
    out = img.convert("RGBA")
    al = np.asarray(out.getchannel("A")).copy()
    al[outside] = 0
    out.putalpha(Image.fromarray(al))
    return out


def model_out(img, strong=False):
    global _session
    from rembg import new_session, remove
    if _session is None:
        _session = new_session("isnet-general-use" if strong else "u2netp")
    return remove(img, session=_session, alpha_matting=True,
                  alpha_matting_foreground_threshold=245,
                  alpha_matting_background_threshold=8,
                  alpha_matting_erode_size=6)


def cut(img, slug=""):
    dev, med = border_of(img)
    if slug in FORCE_MODEL:
        print("    （直接上 isnet）")
        return model_out(img, strong=False)
    if dev < 30:
        return key_out(img, med)
    print("    （复杂背景，走 rembg）")
    return model_out(img, strong=True)


# ---------- 蒙版整理 ----------

def blobs(mask, keep_ratio=0.0):
    h, w = mask.shape
    seen = np.zeros((h, w), bool)
    out = np.zeros((h, w), bool)
    sizes = []
    for y in range(h):
        for x in range(w):
            if mask[y, x] and not seen[y, x]:
                q = deque([(y, x)])
                seen[y, x] = True
                cells = []
                while q:
                    cy, cx = q.popleft()
                    cells.append((cy, cx))
                    for ny, nx in ((cy + 1, cx), (cy - 1, cx), (cy, cx + 1), (cy, cx - 1)):
                        if 0 <= ny < h and 0 <= nx < w and mask[ny, nx] and not seen[ny, nx]:
                            seen[ny, nx] = True
                            q.append((ny, nx))
                sizes.append((len(cells), cells))
    if not sizes:
        return mask
    big = max(s for s, _ in sizes)
    for n, cells in sizes:
        if n == big or (keep_ratio > 0 and n >= big * keep_ratio):
            for cy, cx in cells:
                out[cy, cx] = True
    return out


def fill_holes(mask, max_ratio=0.004):
    """填掉小的封闭孔洞（鼻孔、背景透出的缝），大的（比如手和身体的空隙）留着"""
    h, w = mask.shape
    outside = np.zeros((h, w), bool)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            if not mask[y, x] and not outside[y, x]:
                outside[y, x] = True
                q.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if not mask[y, x] and not outside[y, x]:
                outside[y, x] = True
                q.append((y, x))
    while q:
        y, x = q.popleft()
        for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
            if 0 <= ny < h and 0 <= nx < w and not mask[ny, nx] and not outside[ny, nx]:
                outside[ny, nx] = True
                q.append((ny, nx))
    holes = mask.copy()
    total = h * w
    seen = np.zeros((h, w), bool)
    for y in range(h):
        for x in range(w):
            if not outside[y, x] and not mask[y, x] and not seen[y, x]:
                qq = deque([(y, x)])
                seen[y, x] = True
                cells = []
                while qq:
                    cy, cx = qq.popleft()
                    cells.append((cy, cx))
                    for ny, nx in ((cy + 1, cx), (cy - 1, cx), (cy, cx + 1), (cy, cx - 1)):
                        if 0 <= ny < h and 0 <= nx < w and not outside[ny, nx] and not mask[ny, nx] and not seen[ny, nx]:
                            seen[ny, nx] = True
                            qq.append((ny, nx))
                if len(cells) < total * max_ratio:
                    for cy, cx in cells:
                        holes[cy, cx] = True
    return holes


# ---------- 风格化 ----------

def stylize(img, colors=22):
    rgb = img.convert("RGB")
    rgb = rgb.filter(ImageFilter.MedianFilter(5))
    rgb = rgb.filter(ImageFilter.GaussianBlur(0.8))
    q = rgb.quantize(colors=colors, method=Image.MEDIANCUT, dither=Image.NONE)
    flat = Image.blend(rgb, q.convert("RGB"), 0.62)
    a = np.asarray(flat).astype(np.int16)
    g = a.mean(axis=2)
    gx = np.abs(np.diff(g, axis=1, prepend=g[:, :1]))
    gy = np.abs(np.diff(g, axis=0, prepend=g[:1, :]))
    edge = np.asarray(Image.fromarray((((gx + gy) > 80) * 255).astype(np.uint8))
                      .filter(ImageFilter.MaxFilter(3))) > 0
    arr = np.asarray(flat).astype(np.float32)
    arr[edge] *= 0.42
    m = arr.mean(axis=2, keepdims=True)
    arr = m + (arr - m) * 1.18
    arr = (arr - 128) * 1.07 + 128
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8))


def silhouette(out, width=2, dark=0.26):
    al = np.asarray(out.getchannel("A"))
    solid = al > 120
    grown = np.asarray(Image.fromarray((solid * 255).astype(np.uint8))
                       .filter(ImageFilter.MaxFilter(width * 2 + 1))) > 0
    ring = grown & ~solid
    arr = np.asarray(out).astype(np.float32)
    arr[ring, :3] *= dark
    arr[ring, 3] = 255
    return Image.fromarray(arr.astype(np.uint8))


def process(src, slug, preview=False):
    im = Image.open(src).convert("RGBA")
    if max(im.size) < 1100:
        k = 1100 / max(im.size)
        im = im.resize((int(im.width * k), int(im.height * k)), Image.LANCZOS)
    cutimg = cut(im, slug)
    al = np.asarray(cutimg.getchannel("A"))
    mask = al > 90
    # 开运算：先腐蚀断掉细连接，只留主体，再膨胀回去 —— 去掉粘在身上的背景碎块
    core = blobs(np.asarray(Image.fromarray((mask * 255).astype(np.uint8))
                            .filter(ImageFilter.MinFilter(9))) > 90)
    core_img = Image.fromarray((core * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(9))
    mask = mask & (np.asarray(core_img) > 90)
    # 个别图模型会把天色/地面一起算进主体，按颜色定点剥掉（别用通用阈值，会把白肚子也吃掉）
    rgb = np.asarray(im.convert("RGB")).astype(np.int16)
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    v = rgb.max(axis=2)
    sat = rgb.max(axis=2) - rgb.min(axis=2)
    if slug == "dingdongji":
        mask = mask & ~((b > r + 14) & (b > g + 6) & (v < 120))          # 夜色
    if slug == "jiangbanya":
        mask = mask & ~((sat < 14) & (v > 158) & (r > 135))              # 灰白地面
    if slug == "naiwa":
        mask = mask & ~((sat < 28) & (v > 220))                          # 腿间白缝 + 地面阴影
    if slug in ERASE:
        h, w = mask.shape
        x0, y0, x1, y1 = ERASE[slug]
        mask[int(y0 * h):int(y1 * h), int(x0 * w):int(x1 * w)] = False
    mask = fill_holes(mask)
    mask = blobs(mask)
    m = Image.fromarray((mask * 255).astype(np.uint8))
    m = m.filter(ImageFilter.MedianFilter(5)).filter(ImageFilter.MinFilter(5))   # 收 2px，去掉绿边
    soft = m.filter(ImageFilter.GaussianBlur(1.1))
    out = stylize(cutimg)
    out = out.convert("RGBA")
    # 绿幕溢色：边缘一圈里「绿色明显压过红蓝」的像素往中性拉
    arr = np.asarray(out).astype(np.float32)
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    spill = (g > r + 18) & (g > b + 12) & (g > 70)
    arr[..., 1][spill] = (r[spill] + b[spill]) * 0.5 + 14
    out = Image.fromarray(arr.clip(0, 255).astype(np.uint8))
    out.putalpha(soft)
    out = silhouette(out, 2, 0.26)
    bb = np.asarray(out.getchannel("A")).__gt__(24)
    ys, xs = np.where(bb)
    if len(xs) == 0:
        raise SystemExit("抠空了")
    out = out.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))
    os.makedirs(OUT, exist_ok=True)
    big = out.resize((max(1, round(out.width * 512 / out.height)), 512), Image.LANCZOS)
    pad = Image.new("RGBA", (big.width + 12, big.height + 12), (0, 0, 0, 0))
    pad.alpha_composite(big, (6, 6))
    dst = os.path.join(OUT, f"meme_{slug}.png")
    pad.save(dst, optimize=True)
    print(f"  {slug}: 裁后 {out.size} → 立绘 {pad.size}，{os.path.getsize(dst) // 1024} KB")
    if preview:
        show = Image.new("RGBA", (pad.width + 20, pad.height + 20), (22, 22, 26, 255))
        show.alpha_composite(pad, (10, 10))
        show.save(f"/tmp/style_{slug}.png")
    return pad


def sheet(items, cols=6):
    cell = 250
    rows = (len(items) + cols - 1) // cols
    im = Image.new("RGBA", (cols * cell, rows * (cell + 26) + 30), (22, 22, 26, 255))
    from PIL import ImageDraw
    d = ImageDraw.Draw(im)
    for i, (slug, pad, cutw) in enumerate(items):
        k = min((cell - 16) / pad.width, (cell - 16) / pad.height, 1.0)
        p = pad.resize((max(1, int(pad.width * k)), max(1, int(pad.height * k))), Image.LANCZOS)
        x = (i % cols) * cell + (cell - p.width) // 2
        y = (i // cols) * (cell + 26) + (cell - p.height) // 2
        im.alpha_composite(p, (max(0, x), max(0, y)))
        d.text(((i % cols) * cell + 6, (i // cols) * (cell + 26) + cell + 2),
               f"{slug}  {pad.width}x{pad.height}", fill=(150, 220, 255, 255))
    im.save("/tmp/style_sheet.png")
    print("总览 → /tmp/style_sheet.png")


if __name__ == "__main__":
    if "--all" in sys.argv:
        items = []
        for src, slug in PRESETS:
            print(slug)
            pad = process(src, slug)
            items.append((slug, pad, 0))
        sheet(items)
    else:
        args = [a for a in sys.argv[1:] if not a.startswith("-")]
        process(args[0], args[1], preview=True)
