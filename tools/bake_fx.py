#!/usr/bin/env python3
"""把 pixelfx（MIT，patch.gg / pixelfx-godot）的精灵表裁成游戏用的小图：

- 每帧先按区域亮度打分，选一段「真正有画面」的帧（跳过引信，砍掉长烟尾）
- 抽 keep 帧、按内容并集收紧裁剪、等比放大到目标格子
- 可选单色化（tint），把蓝色能量弹改成金色圣光、把烟花改成紫色大笑
- 调色板量化（PNG-8），一张几百 KB 的动图压到几 KB

用法：python3 tools/bake_fx.py [pixelfx 仓库路径]
输出：app/src/main/res/drawable-nodpi/fx_*.png（单行帧条，每帧 tw 宽 th 高）

注意：GameView 里的 FxDef.cell 必须等于这里的 tw，帧数由 bm.width / cell 现算，
改 keep 不用再同步 Java 常量（以前就是这里对不上，导致只画出半帧）。
"""
import json
import os
import sys

from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
SRC = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser("~/projects/pixelfx-godot-main/sheets")
OUT = os.path.join(ROOT, "..", "app", "src", "main", "res", "drawable-nodpi")

# name, 源效果, 起帧, 止帧, 抽几帧, 帧宽, 帧高, tint(RGB 或 None)
JOBS = [
    # 榴弹爆炸：电光 + 火球，砍掉后面一长串灰烟
    ("fx_boom", "explosions/big-explosion", 0, 64, 16, 160, 134, None),
    # 火球落地 / 火焰命中
    ("fx_fire", "explosions/small-explosion", 0, 44, 12, 128, 102, None),
    # 老牧师审判：蓝色能量炸开 → 染成金色
    ("fx_holy", "explosions/plasma-explosion", 0, 28, 12, 144, 128, (255, 214, 110)),
    # 奶蛙大笑：烟花炸开 → 染成紫色
    ("fx_shout", "explosions/firework-burst", 12, 56, 12, 144, 148, (196, 150, 255)),
    # 子弹落水
    ("fx_ripple", "water/ripples", 0, 40, 10, 128, 48, None),
    # 死亡碎裂：只要白闪 + 蓝碎片的段落
    ("fx_death", "spawn/shatter-death", 20, 72, 12, 110, 62, None),
    # ---- 以下几张原来就比较准，重新烘一遍保持同一套参数 ----
    ("fx_shield_block", "impacts/shield-block", 0, 14, 10, 96, 68, None),
    ("fx_bullet_impact", "impacts/bullet-impact", 0, 26, 10, 96, 64, None),
    ("fx_hit_spark", "impacts/hit-spark", 0, 22, 8, 72, 60, None),
    ("fx_muzzle_rifle", "projectiles/muzzle-pistol", 0, 12, 4, 96, 68, None),
    ("fx_muzzle_shotgun", "projectiles/muzzle-shotgun", 0, 16, 5, 120, 66, None),
    ("fx_splash", "water/splash", 0, 40, 12, 100, 56, None),
]


def bright_score(cell):
    """亮度分数：只数不太透明的像素，按亮度累加 —— 火焰亮、烟暗"""
    if not cell.getchannel("A").getbbox():
        return 0
    a = cell.getchannel("A").point(lambda v: 255 if v > 64 else 0)
    lum = cell.convert("L")
    masked = Image.composite(lum, Image.new("L", lum.size, 0), a)
    return sum(h * v for h, v in enumerate(masked.histogram()))


def tint_image(img, rgb):
    """按亮度上色：暗部走 tint，高光补白，保留一点原图的层次"""
    lum = img.convert("L")
    r, g, b = rgb
    out = Image.new("RGBA", img.size)
    px, lp = out.load(), lum.load()
    w, h = img.size
    src = img.load()
    for y in range(h):
        for x in range(w):
            a = src[x, y][3]
            if a < 24:
                continue
            v = lp[x, y] / 255.0
            hot = max(0.0, (v - 0.62) / 0.38)      # 最亮的部分往白色推
            rr = int(min(255, r * v + 255 * hot))
            gg = int(min(255, g * v + 255 * hot))
            bb = int(min(255, b * v + 255 * hot))
            px[x, y] = (rr, gg, bb, a)
    return out


def bake(name, src_id, f0, f1, keep, tw, th, tint=None):
    png = os.path.join(SRC, src_id + ".png")
    meta = json.load(open(os.path.join(SRC, src_id + ".json")))
    pf = meta["meta"]["pixelfx"]
    fw, fh = pf["frameSize"]
    cols = pf["columns"]
    n = pf["frames"]
    sheet = Image.open(png).convert("RGBA")

    def cell_of(fi):
        cx, cy = (fi % cols) * fw, (fi // cols) * fh
        return sheet.crop((cx, cy, cx + fw, cy + fh))

    f0 = max(0, min(n - 1, f0))
    f1 = max(f0 + 1, min(n, f1))
    span = [fi for fi in range(f0, f1) if bright_score(cell_of(fi)) > 0]
    if len(span) < 2:
        span = list(range(f0, f1))

    # 按选中帧的并集收紧裁剪框（长烟尾不参与，免得把火球缩得很小）
    union = None
    for fi in span:
        bb = cell_of(fi).getchannel("A").point(lambda v: 255 if v > 120 else 0).getbbox()
        if not bb:
            continue
        union = bb if union is None else (min(union[0], bb[0]), min(union[1], bb[1]),
                                          max(union[2], bb[2]), max(union[3], bb[3]))
    pad = 2
    ux0, uy0 = max(0, union[0] - pad), max(0, union[1] - pad)
    ux1, uy1 = min(fw, union[2] + pad), min(fh, union[3] + pad)
    cw, ch = ux1 - ux0, uy1 - uy0

    idxs = [span[round(i * (len(span) - 1) / max(1, keep - 1))] for i in range(keep)]
    out = Image.new("RGBA", (tw * keep, th), (0, 0, 0, 0))
    sc = min(tw / cw, th / ch)
    w2, h2 = max(1, int(cw * sc)), max(1, int(ch * sc))
    for k, fi in enumerate(idxs):
        cell = cell_of(fi).crop((ux0, uy0, ux1, uy1)).resize((w2, h2), Image.LANCZOS)
        # 关键：第 k 帧要贴到第 k 个格子里，不能都叠在 0 号位
        out.alpha_composite(cell, (k * tw + (tw - w2) // 2, (th - h2) // 2))

    if tint:
        out = tint_image(out, tint)

    # 量化会把全透明像素变成 alpha=1（整张图变成不透明的黑块），
    # 所以量化 RGB，再把原图的透明度按硬阈值盖回去
    rgb = out.convert("RGB").quantize(colors=200, method=Image.FASTOCTREE).convert("RGBA")
    mask = out.getchannel("A").point(lambda v: 255 if v > 90 else 0)
    rgb.putalpha(mask)
    os.makedirs(OUT, exist_ok=True)
    dst = os.path.join(OUT, name + ".png")
    rgb.save(dst, optimize=True)
    print(f"{name:18s} {keep:2d} 帧 {tw}x{th}  src {src_id:28s} 裁 {cw}x{ch}  {os.path.getsize(dst) // 1024} KB")


if __name__ == "__main__":
    for job in JOBS:
        bake(*job)
