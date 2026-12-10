# 音效来源

| 内容 | 来源 | 许可 |
| --- | --- | --- |
| 角色选中语音 / 普攻技能音 / BGM A,B,C | 项目作者提供（`~/Documents/全部音效`） | 自用 |
| 通用普攻、爆炸、水声、命中、UI 点击 | `tools/make_sfx.py` 用 [pyfxr](https://github.com/lordmauve/pyfxr)（sfxr 参数）合成 | pyfxr: MIT，合成结果无第三方素材 |
| B 循环版 `bgm_b_loop.ogg` | 对 B 做 1 秒首尾交叉淡化（ffmpeg） | 同 B |

转码：ffmpeg → 单声道 44.1kHz OGG Vorbis（q4~5），全部放在 `app/src/main/res/raw/`。
