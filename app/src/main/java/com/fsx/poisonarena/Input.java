package com.fsx.poisonarena;

/** 玩家一帧操作：移动摇杆 + 瞄准摇杆 + 举盾. */
public final class Input {
    public float mx, my;   // 移动方向 [-1,1]
    public float ax, ay;   // 瞄准方向 [-1,1]
    public boolean fire;   // 开火键
    public boolean shield; // 举盾键

    public void set(Input o) {
        mx = o.mx; my = o.my; ax = o.ax; ay = o.ay; fire = o.fire; shield = o.shield;
    }

    public void clear() {
        mx = 0; my = 0; ax = 0; ay = 0; fire = false; shield = false;
    }
}
