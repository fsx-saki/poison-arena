#!/usr/bin/env python3
"""把 App 的梗角色贴图派生到网页目录。

唯一真源是 app/src/main/res/drawable-nodpi/meme_*.png；
网页版不单独维护素材，跑一遍这个脚本就同步。

规则：
  - 等比缩到高 260（宽度按比例），原图更矮就保持原样，不放大
  - 去掉 EXIF / ICC 等元数据
  - 输出 PNG，最大压缩
  - 文件名不变

用法：
  python3 tools/build_site_assets.py            # 生成
  python3 tools/build_site_assets.py --check    # 只检查，不写文件
"""
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/res/drawable-nodpi"
DST = ROOT / "site/assets"
H = 260


def render(src: Path) -> Image.Image:
    im = Image.open(src)
    im.load()
    im = im.convert("RGBA")                      # 统一格式，顺带丢掉元数据
    if im.height > H:
        w = max(1, round(im.width * H / im.height))
        im = im.resize((w, H), Image.LANCZOS)
    return im


def main() -> int:
    check = "--check" in sys.argv[1:]
    srcs = sorted(SRC.glob("meme_*.png"))
    if not srcs:
        print(f"没有找到贴图：{SRC}/meme_*.png")
        return 1

    DST.mkdir(parents=True, exist_ok=True)
    total = 0
    stale = []
    for src in srcs:
        im = render(src)
        dst = DST / src.name
        data = None
        if not check:
            im.save(dst, "PNG", optimize=True, compress_level=9)
            data = dst.read_bytes()
        elif dst.exists():
            data = dst.read_bytes()
        if data is None:
            print(f"  缺文件 {dst.name}")
            continue
        total += len(data)
        print(f"  {src.name:24s} {im.width}x{im.height}  {len(data) // 1024} KB")
        if check and dst.exists():
            old = Image.open(dst)
            if old.size != im.size:
                print(f"    尺寸过期：现有 {old.width}x{old.height}，应为 {im.width}x{im.height}")

    keep = {p.name for p in srcs}
    if DST.is_dir():
        stale = sorted(p.name for p in DST.glob("meme_*.png") if p.name not in keep)
    for name in stale:
        if check:
            print(f"  多余文件 {name}（源里已没有）")
        else:
            (DST / name).unlink()
            print(f"  删除多余 {name}")

    print(f"共 {len(srcs)} 张，{total / 1024:.0f} KB → {DST}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
