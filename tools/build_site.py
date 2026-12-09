#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把《神人与入机论》原文里的引文，按占位符填进卷本页面。

模板在 site/src/*.html，里面写 {{q7}} 这样的占位符；本脚本从
/home/fsx/Documents/神人与入机论.md 里取第 7 段引号内文字（“…”），
替换进去并断言每一条都能在原文中逐字找到 —— 引文不许手抄，只许引用。

用法：  python3 tools/build_site.py [--check]
        --check 只校验 site/*.html 里的引文是否仍与原文一致，不重新生成
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MD = Path("/home/fsx/Documents/神人与入机论.md")
SRC = ROOT / "site" / "src"
OUT = ROOT / "site"

# 占位符 -> 原文里第几个 “…” 引文
MAP = {
    "q0": 0, "q2": 2, "q3": 3, "q5": 5, "q6": 6, "q7": 7, "q8": 8, "q9": 9,
    "q17": 17, "q26": 26, "q27": 27, "q28": 28, "q34": 34, "q41": 41, "q42": 42,
}


def quotes():
    text = MD.read_text(encoding="utf-8")
    return re.findall(r"“(.*?)”", text, re.S)


def build():
    qs = quotes()
    for name, tpl_name in (("index.html", "index.html"), ("game.html", "game.html")):
        tpl = (SRC / tpl_name).read_text(encoding="utf-8")

        def sub(m):
            key = m.group(1)
            if key not in MAP:
                sys.exit("未知占位符 {{%s}}（%s）" % (key, tpl_name))
            q = qs[MAP[key]]
            if len(q) < 2:
                sys.exit("引文 %s 过短，可能取错：%r" % (key, q))
            return q

        out = re.sub(r"\{\{(\w+)\}\}", sub, tpl)
        left = re.findall(r"\{\{\w+\}\}", out)
        if left:
            sys.exit("还有没填的占位符：%s" % left)
        (OUT / name).write_text(out, encoding="utf-8")
        print("built site/%s  (%d 条引文)" % (name, len(MAP)))


def check():
    qs = quotes()
    expected = {k: qs[i] for k, i in MAP.items() if i < len(qs)}
    bad = 0
    for name in ("index.html", "game.html"):
        html = (OUT / name).read_text(encoding="utf-8")
        for key, q in expected.items():
            if q not in html:
                # 不是每页都用全部引文，只用检查用到的
                tpl = (SRC / name).read_text(encoding="utf-8")
                if "{{%s}}" % key in tpl:
                    print("✗ %s 缺少 %s 的引文" % (name, key))
                    bad += 1
    print("引文核对：" + ("全部与原文一致" if bad == 0 else "%d 处不符" % bad))
    return 1 if bad else 0


if __name__ == "__main__":
    if "--check" in sys.argv:
        sys.exit(check())
    build()
