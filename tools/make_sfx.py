#!/usr/bin/env python3
"""生成补齐用的简单音效（pyfxr / sfxr 参数），输出到 res/raw/*.ogg。

说明里的角色音与 BGM 由真人素材转码（见 README「音效」一节），这里只补
没有素材的部分：通用普攻、爆炸、水声、命中、UI 点击。

    uv pip install --system pyfxr
    python3 tools/make_sfx.py
"""
import os
import subprocess
import tempfile

import pyfxr

OUT = "app/src/main/res/raw"

# pyfxr 参数见 https://pyfxr.readthedocs.io/en/stable/generating.html
# wave_type: 0 方波 1 锯齿 2 正弦 3 噪声
SFX = {
    # 没有专属音效的普攻（叮咚鸡 / 蒜鸟）：短促的“啾”
    "sfx_shot": dict(wave_type=1, p_base_freq=0.62, p_freq_limit=0.08,
                     p_freq_ramp=-0.42, p_duty=0.35, p_duty_ramp=-0.1,
                     p_env_attack=0.0, p_env_sustain=0.07, p_env_decay=0.13,
                     p_env_punch=0.25, p_lpf_freq=0.9, p_hpf_freq=0.05),
    # 爆炸：低频噪声 + 长衰减
    "sfx_boom": dict(wave_type=3, p_base_freq=0.24, p_freq_limit=0.02,
                     p_freq_ramp=-0.32, p_env_attack=0.0, p_env_sustain=0.22,
                     p_env_decay=0.48, p_env_punch=0.6, p_lpf_freq=0.45,
                     p_lpf_resonance=0.2, p_pha_offset=0.25, p_pha_ramp=-0.2),
    # 涉水：高频噪声“哗”
    "sfx_splash": dict(wave_type=3, p_base_freq=0.5, p_freq_limit=0.85,
                       p_freq_ramp=0.35, p_env_attack=0.0, p_env_sustain=0.12,
                       p_env_decay=0.3, p_env_punch=0.1, p_lpf_freq=0.8,
                       p_hpf_freq=0.12),
    # 命中：闷响
    "sfx_hit": dict(wave_type=3, p_base_freq=0.28, p_freq_limit=0.04,
                    p_freq_ramp=-0.25, p_env_attack=0.0, p_env_sustain=0.03,
                    p_env_decay=0.09, p_env_punch=0.5, p_lpf_freq=0.5),
    # UI 点击
    "sfx_click": dict(wave_type=0, p_base_freq=0.78, p_duty=0.18,
                      p_env_attack=0.0, p_env_sustain=0.01, p_env_decay=0.04,
                      p_hpf_freq=0.2),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as td:
        for name, params in SFX.items():
            wav = os.path.join(td, name + ".wav")
            pyfxr.sfx(**params).save(wav)
            dst = os.path.join(OUT, name + ".ogg")
            subprocess.run(["ffmpeg", "-y", "-v", "error", "-i", wav,
                            "-ac", "1", "-ar", "44100",
                            "-c:a", "libvorbis", "-q:a", "4", dst], check=True)
            print("ok", dst)


if __name__ == "__main__":
    main()
