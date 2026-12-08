package com.fsx.poisonarena;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.os.Vibrator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.List;

/**
 * 2.5D 俯视渲染 + 触屏输入.
 * 世界坐标 -> 屏幕：X 直投，Y 垂直压缩 TILT，高度沿屏幕竖直方向抬升（伪 2.5D）。
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    public static final float TILT = 0.78f;

    public interface Listener {
        void onMatchOver();

        void onDisconnected(String msg);
    }

    static final int[] PALETTE = {
            0xFF4FC3F7, 0xFFFF7043, 0xFF66BB6A, 0xFFFFD54F,
            0xFFBA68C8, 0xFF4DD0E1, 0xFFF06292, 0xFFA1887F
    };

    final Session session;
    final Listener listener;
    Thread thread;
    volatile boolean running;
    boolean overSent;
    boolean errSent;

    float w, h, s, dp;
    float camX, camY;
    boolean camInit;
    float shake, flash, hurtFlash;
    float predX, predY;
    boolean predInit;
    long lastFrameMs;

    Snap prev, cur;
    int myId = -1;

    // 输入
    final Input in = new Input();
    int movePtr = -1, aimPtr = -1, shieldPtr = -1;
    float mvAnchorX, mvAnchorY, aimAnchorX, aimAnchorY;
    float mvKnobX, mvKnobY, aimKnobX, aimKnobY;
    float knobR;
    boolean shieldHeld;

    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final RectF rect = new RectF();

    // 粒子
    static final int PMAX = 160;
    final float[] pX = new float[PMAX], pY = new float[PMAX], pVX = new float[PMAX],
            pVY = new float[PMAX], pLife = new float[PMAX];
    final int[] pK = new int[PMAX];
    int pN;
    int[] orderBuf;
    float[] keyBuf;

    public GameView(Context ctx, Session session, Listener l) {
        super(ctx);
        this.session = session;
        this.listener = l;
        getHolder().addCallback(this);
        setKeepScreenOn(true);
        setFocusable(true);
        myId = session.myId();
        dp = ctx.getResources().getDisplayMetrics().density;
        knobR = 76 * dp;
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
    }

    // ---------- 生命周期 ----------
    public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        w = getWidth();
        h = getHeight();
        s = h / (840f * TILT);
        thread = new Thread(this, "pa-render");
        thread.setDaemon(true);
        thread.start();
    }

    public void surfaceChanged(SurfaceHolder holder, int f, int ww, int hh) {
        w = ww;
        h = hh;
        s = h / (840f * TILT);
    }

    public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        try { if (thread != null) thread.join(500); } catch (InterruptedException ignored) {}
    }

    public void stop() {
        running = false;
    }

    public void run() {
        while (running) {
            long t0 = SystemClock.uptimeMillis();
            poll();
            Canvas c = null;
            try {
                c = getHolder().lockCanvas();
                if (c != null) renderFrame(c);
            } catch (Exception ignored) {
            } finally {
                if (c != null) {
                    try { getHolder().unlockCanvasAndPost(c); } catch (Exception ignored) {}
                }
            }
            long cost = SystemClock.uptimeMillis() - t0;
            long sleep = 15 - cost;
            if (sleep > 0) SystemClock.sleep(sleep);
        }
    }

    // ---------- 拉取快照 ----------
    void poll() {
        Snap sn = session.snap();
        if (sn != null && sn != cur) {
            prev = cur;
            cur = sn;
            if (myId < 0) myId = session.myId();
            handleEvents(sn);
        }
        String err = session.error();
        if (err != null && !errSent) {
            errSent = true;
            final String m = err;
            post(new Runnable() {
                public void run() { if (listener != null) listener.onDisconnected(m); }
            });
        }
        if (!overSent && session.isOver()) {
            overSent = true;
            post(new Runnable() {
                public void run() { if (listener != null) listener.onMatchOver(); }
            });
        }
        long now = SystemClock.uptimeMillis();
        in.mx = curVel(0);
        in.my = curVel(1);
        in.ax = aimXDir();
        in.ay = aimYDir();
        in.shield = shieldHeld || shieldPtr >= 0;
        if (now - lastInput > 33) {
            lastInput = now;
            session.sendInput(in);
        }
    }

    long lastInput;

    float curVel(int axis) {
        if (movePtr < 0) return 0;
        float dx = mvKnobX - mvAnchorX, dy = mvKnobY - mvAnchorY;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < knobR * 0.12f) return 0;
        float v = Math.min(1f, l / knobR);
        return axis == 0 ? dx / l * v : dy / l * v;
    }

    float aimXDir() {
        if (aimPtr < 0) return 0;
        float dx = aimKnobX - aimAnchorX, dy = aimKnobY - aimAnchorY;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < knobR * 0.15f) return 0;
        return dx / l;
    }

    float aimYDir() {
        if (aimPtr < 0) return 0;
        float dx = aimKnobX - aimAnchorX, dy = aimKnobY - aimAnchorY;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < knobR * 0.15f) return 0;
        return dy / l;
    }

    void handleEvents(Snap sn) {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < sn.ne; i++) {
            int k = sn.ek[i];
            float ex = sn.ex[i], ey = sn.ey[i];
            int who = sn.ea[i];
            if (k == World.EV_HIT) {
                spark(ex, ey, 0xFFFFD54F, 5);
                if (who == myId) {
                    hurtFlash = Math.max(hurtFlash, 0.32f);
                    buzz(22);
                }
            } else if (k == World.EV_BLOCK) {
                spark(ex, ey, 0xFF4DD0E1, 8);
                if (who == myId) buzz(14);
            } else if (k == World.EV_DEATH) {
                spark(ex, ey, 0xFFFF5252, 14);
                shake = Math.min(18f, shake + 7f);
                if (who == myId) buzz(140);
            } else if (k == World.EV_POISON) {
                if (who == myId) hurtFlash = Math.max(hurtFlash, 0.25f);
            }
        }
    }

    void buzz(int ms) {
        try {
            Vibrator v = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) v.vibrate(ms);
        } catch (Exception ignored) {
        }
    }

    void spark(float x, float y, int color, int n) {
        for (int i = 0; i < n && pN < PMAX; i++) {
            int j = pN++;
            pX[j] = x;
            pY[j] = y;
            double a = Math.random() * Math.PI * 2;
            float sp = 120 + (float) Math.random() * 340;
            pVX[j] = (float) Math.cos(a) * sp;
            pVY[j] = (float) Math.sin(a) * sp;
            pLife[j] = 0.32f + (float) Math.random() * 0.25f;
            pK[j] = color;
        }
    }

    // ---------- 触摸 ----------
    float shieldBtnX() { return w - 92 * dp; }

    float shieldBtnY() { return h - 92 * dp; }

    float shieldBtnR() { return 66 * dp; }

    boolean onShieldBtn(float x, float y) {
        float dx = x - shieldBtnX(), dy = y - shieldBtnY();
        return dx * dx + dy * dy < shieldBtnR() * shieldBtnR() * 1.25f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        float x = e.getX(idx), y = e.getY(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (x > w * 0.52f) {
                    if (onShieldBtn(x, y) && shieldPtr < 0) {
                        shieldPtr = id;
                        shieldHeld = true;
                    } else if (aimPtr < 0) {
                        aimPtr = id;
                        aimAnchorX = x;
                        aimAnchorY = y;
                        aimKnobX = x;
                        aimKnobY = y;
                    }
                } else if (movePtr < 0) {
                    movePtr = id;
                    mvAnchorX = x;
                    mvAnchorY = y;
                    mvKnobX = x;
                    mvKnobY = y;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int pid = e.getPointerId(i);
                    float px = e.getX(i), py = e.getY(i);
                    if (pid == movePtr) {
                        float dx = px - mvAnchorX, dy = py - mvAnchorY;
                        float l = (float) Math.sqrt(dx * dx + dy * dy);
                        if (l > knobR) {
                            dx = dx / l * knobR;
                            dy = dy / l * knobR;
                        }
                        mvKnobX = mvAnchorX + dx;
                        mvKnobY = mvAnchorY + dy;
                    } else if (pid == aimPtr) {
                        float dx = px - aimAnchorX, dy = py - aimAnchorY;
                        float l = (float) Math.sqrt(dx * dx + dy * dy);
                        if (l > knobR) {
                            dx = dx / l * knobR;
                            dy = dy / l * knobR;
                        }
                        aimKnobX = aimAnchorX + dx;
                        aimKnobY = aimAnchorY + dy;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id == movePtr) movePtr = -1;
                if (id == aimPtr) aimPtr = -1;
                if (id == shieldPtr) {
                    shieldPtr = -1;
                    shieldHeld = false;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                movePtr = aimPtr = shieldPtr = -1;
                shieldHeld = false;
                break;
            default:
                break;
        }
        return true;
    }

    // ---------- 投影 ----------
    float sx(float x) { return (x - camX) * s + w / 2f; }

    float sy(float y) { return (y - camY) * s * TILT + h / 2f; }

    // ---------- 渲染 ----------
    void renderFrame(Canvas c) {
        if (w <= 0) {
            w = c.getWidth();
            h = c.getHeight();
            s = h / (840f * TILT);
        }
        Snap sn = cur;
        if (sn == null) {
            c.drawColor(0xFF0B0F14);
            text.setTextSize(20 * dp);
            text.setColor(0xFF9AA4B2);
            c.drawText("连接中…", w / 2, h / 2, text);
            return;
        }
        // 帧间隔（渲染慢时也不能让镜头/预测飞掉）
        long nowMs = SystemClock.uptimeMillis();
        float dt = lastFrameMs == 0 ? 0.016f : (nowMs - lastFrameMs) / 1000f;
        lastFrameMs = nowMs;
        if (dt < 0.001f) dt = 0.001f;
        if (dt > 0.10f) dt = 0.10f;

        float a = alpha();
        int mi = myId >= 0 ? sn.indexOf(myId) : -1;
        float ix = camX, iy = camY;
        if (mi >= 0) {
            float sxp = interpX(mi, a, false);
            float syp = interpY(mi, a, false);
            boolean alive = sn.alive[mi];
            if (!predInit || !alive) {
                predX = sxp;
                predY = syp;
                predInit = alive;
            } else {
                // 本地预测：立即响应摇杆，再向服务器位置收敛
                float sp = sn.shield[mi] ? World.SPEED_SHIELD : World.SPEED;
                float cxv = curVel(0), cyv = curVel(1);
                predX += cxv * sp * dt;
                predY += cyv * sp * dt;
                float k = Math.min(1f, dt * 9f);
                predX += (sxp - predX) * k;
                predY += (syp - predY) * k;
                // 偏差过大直接对齐（被盾/障碍/死亡打断）
                if (Math.abs(sxp - predX) > 220f || Math.abs(syp - predY) > 220f) {
                    predX = sxp;
                    predY = syp;
                }
            }
            ix = alive ? predX : sxp;
            iy = alive ? predY : syp;
        }
        if (!camInit) {
            camX = ix;
            camY = iy;
            camInit = true;
        } else {
            float k = Math.min(1f, dt * 9f);
            camX += (ix - camX) * k;
            camY += (iy - camY) * k;
            if (Math.abs(ix - camX) > 420f || Math.abs(iy - camY) > 420f) {
                camX = ix;
                camY = iy;
            }
        }
        // 限制视野不出地图
        float halfW = w / (2 * s), halfH = h / (2 * s * TILT);
        float limX = World.HALF - halfW;
        float limY = World.HALF - halfH;
        if (limX > 0) camX = Math.max(-limX, Math.min(limX, camX));
        if (limY > 0) camY = Math.max(-limY, Math.min(limY, camY));

        c.drawColor(0xFF0A0E13);

        c.save();
        if (shake > 0.2f) {
            c.translate((float) (Math.random() - 0.5) * shake, (float) (Math.random() - 0.5) * shake);
        }
        drawGround(c);
        drawPoison(c, sn);
        drawEntities(c, sn, a);
        drawParticles(c, 0.016f);
        c.restore();

        // 画面反馈
        flash = Math.max(0, flash - 0.05f);
        hurtFlash = Math.max(0, hurtFlash - 0.055f);
        shake *= 0.85f;
        if (hurtFlash > 0.01f) {
            paint.setColor(Color.argb((int) (110 * hurtFlash) + 20, 255, 40, 60));
            c.drawRect(0, 0, w, h, paint);
        }
        drawHud(c, sn, mi);
        boolean controlling = mi < 0 || sn.alive[mi];
        if (controlling) drawControls(c);
        drawCenterMsg(c, sn);
    }

    float alpha() {
        if (prev == null || cur == null) return 1f;
        float interval = Math.max(16f, Math.min(120f, cur.recvAt - prev.recvAt));
        float t = (SystemClock.uptimeMillis() - cur.recvAt) / interval;
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        return t;
    }

    float interpX(int i, float a, boolean own) {
        int j = prev == null ? -1 : prev.indexOf(cur.id[i]);
        float x = cur.px[i];
        if (j >= 0) x = prev.px[j] + (cur.px[i] - prev.px[j]) * a;
        if (own && j >= 0 && cur.recvAt > prev.recvAt) {
            float iv = Math.max(0.02f, (cur.recvAt - prev.recvAt) / 1000f);
            float k = (SystemClock.uptimeMillis() - cur.recvAt) / 1000f;
            if (k > 0.12f) k = 0.12f;
            x += (cur.px[i] - prev.px[j]) * (k / iv);
        }
        return x;
    }

    float interpY(int i, float a, boolean own) {
        int j = prev == null ? -1 : prev.indexOf(cur.id[i]);
        float y = cur.py[i];
        if (j >= 0) y = prev.py[j] + (cur.py[i] - prev.py[j]) * a;
        if (own && j >= 0 && cur.recvAt > prev.recvAt) {
            float iv = Math.max(0.02f, (cur.recvAt - prev.recvAt) / 1000f);
            float k = (SystemClock.uptimeMillis() - cur.recvAt) / 1000f;
            if (k > 0.12f) k = 0.12f;
            y += (cur.py[i] - prev.py[j]) * (k / iv);
        }
        return y;
    }

    void drawGround(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF11181F);
        c.drawRect(0, 0, w, h, paint);

        // 网格
        float wx0 = camX - w / (2 * s), wx1 = camX + w / (2 * s);
        float wy0 = camY - h / (2 * s * TILT), wy1 = camY + h / (2 * s * TILT);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 0.7f * s));
        paint.setColor(0x14FFFFFF);
        float step = 100f;
        int gy = (int) Math.floor(wy0 / step);
        int gx = (int) Math.floor(wx0 / step);
        for (int i = gx; i <= gx + 40; i++) {
            float x = i * step;
            c.drawLine(sx(x), 0, sx(x), h, paint);
            if (x > wx1) break;
        }
        for (int i = gy; i <= gy + 40; i++) {
            float y = i * step;
            c.drawLine(0, sy(y), w, sy(y), paint);
            if (y > wy1) break;
        }
        // 地图边界
        paint.setColor(0x33FFFFFF);
        paint.setStrokeWidth(2f);
        rect.set(sx(-World.HALF), sy(-World.HALF), sx(World.HALF), sy(World.HALF));
        c.drawRect(rect, paint);
    }

    void drawPoison(Canvas c, Snap sn) {
        float cxs = sx(sn.cx), cys = sy(sn.cy);
        float rx = sn.radius * s, ry = sn.radius * s * TILT;
        // 圈外
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(0, 0, w, h, Path.Direction.CW);
        path.addOval(cxs - rx, cys - ry, cxs + rx, cys + ry, Path.Direction.CW);
        c.save();
        c.clipPath(path);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x9E4A1B5C);
        c.drawRect(0, 0, w, h, paint);
        paint.setColor(0x40000000);
        c.drawRect(0, 0, w, h, paint);
        c.restore();

        // 圈边
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(0x99FF4D6D);
        rect.set(cxs - rx, cys - ry, cxs + rx, cys + ry);
        c.drawOval(rect, paint);
        paint.setStrokeWidth(6f);
        paint.setColor(0x33FF4D6D);
        rect.inset(-4f, -4f);
        c.drawOval(rect, paint);
        // 下一个圈的预告
        if (sn.phaseMode == 1) {
            paint.setColor(0x55FFFFFF);
            paint.setStrokeWidth(2f);
            paint.setStyle(Paint.Style.STROKE);
        }
    }

    void drawEntities(Canvas c, Snap sn, float a) {
        // 排序：地面 y 小的先画（远 -> 近）
        int n = sn.n;
        int need = n + World.BOXES.length;
        if (orderBuf == null || orderBuf.length < need) {
            orderBuf = new int[need];
            keyBuf = new float[need];
        }
        int[] order = orderBuf;
        float[] key = keyBuf;
        int m = 0;
        for (int i = 0; i < n; i++) {
            order[m] = i;
            key[m] = interpY(i, a, false);
            m++;
        }
        for (int i = 0; i < World.BOXES.length; i++) {
            order[m] = n + i;
            key[m] = World.BOXES[i][1] + World.BOXES[i][3] / 2;
            m++;
        }
        for (int i = 1; i < m; i++) {
            int o = order[i];
            float k = key[i];
            int j = i - 1;
            while (j >= 0 && key[j] > k) {
                order[j + 1] = order[j];
                key[j + 1] = key[j];
                j--;
            }
            order[j + 1] = o;
            key[j + 1] = k;
        }
        for (int i = 0; i < m; i++) {
            int o = order[i];
            if (o < n) drawPlayer(c, sn, o, a);
            else drawBox(c, o - n);
        }
        drawBullets(c, sn);
    }

    void drawBox(Canvas c, int bi) {
        float[] b = World.BOXES[bi];
        float x0 = sx(b[0] - b[2] / 2), x1 = sx(b[0] + b[2] / 2);
        float y0 = sy(b[1] - b[3] / 2), y1 = sy(b[1] + b[3] / 2);
        float hh = b[4] * s;
        // 影子
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55000000);
        rect.set(x0 + 4, y0 + 6, x1 + 8, y1 + 10);
        c.drawRect(rect, paint);
        // 正面
        paint.setColor(0xFF2B3946);
        c.drawRect(x0, y1 - hh, x1, y1, paint);
        // 顶面
        paint.setColor(0xFF43596B);
        c.drawRect(x0, y0 - hh, x1, y1 - hh, paint);
        // 高光边
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 1.2f * s));
        paint.setColor(0x55FFFFFF);
        c.drawRect(x0, y0 - hh, x1, y1 - hh, paint);
        paint.setColor(0x33000000);
        c.drawLine(x0, y1 - hh, x1, y1 - hh, paint);
    }

    void drawPlayer(Canvas c, Snap sn, int i, float a) {
        boolean own = sn.id[i] == myId;
        float x = interpX(i, a, false);
        float y = interpY(i, a, false);
        if (own && predInit && sn.alive[i]) {
            x = predX;
            y = predY;
        }
        float pxs = sx(x), pys = sy(y);
        float rr = World.PLAYER_R * s;
        int col = PALETTE[Math.abs(sn.color[i]) % PALETTE.length];
        if (!own) col = blend(col, 0xFF808080, 0.12f);
        boolean alive = sn.alive[i];
        boolean shield = sn.shield[i] && alive;
        float bh = 66 * s;

        // 影子
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66000000);
        rect.set(pxs - rr * 1.15f, pys - rr * 0.62f, pxs + rr * 1.15f, pys + rr * 0.62f);
        c.drawOval(rect, paint);

        if (alive) {
            // 地面朝向箭头
            float ang = sn.facing[i];
            path.reset();
            float ax = x + (float) Math.cos(ang) * World.PLAYER_R * 1.4f;
            float ay = y + (float) Math.sin(ang) * World.PLAYER_R * 1.4f;
            path.moveTo(sx(ax), sy(ay));
            float bx = x + (float) Math.cos(ang + 2.5f) * World.PLAYER_R * 0.9f;
            float by = y + (float) Math.sin(ang + 2.5f) * World.PLAYER_R * 0.9f;
            path.lineTo(sx(bx), sy(by));
            float cx2 = x + (float) Math.cos(ang - 2.5f) * World.PLAYER_R * 0.9f;
            float cy2 = y + (float) Math.sin(ang - 2.5f) * World.PLAYER_R * 0.9f;
            path.lineTo(sx(cx2), sy(cy2));
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(col, 0x99));
            c.drawPath(path, paint);
        }

        // 身体
        int bodyCol = alive ? col : 0xFF4A4F57;
        paint.setStyle(Paint.Style.FILL);
        rect.set(pxs - rr * 0.86f, pys - bh, pxs + rr * 0.86f, pys);
        paint.setColor(bodyCol);
        c.drawRoundRect(rect, rr * 0.5f, rr * 0.5f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, 1.6f));
        paint.setColor(0xCC101820);
        c.drawRoundRect(rect, rr * 0.5f, rr * 0.5f, paint);
        // 头
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alive ? blend(bodyCol, 0xFFFFFFFF, 0.35f) : 0xFF63696F);
        c.drawCircle(pxs, pys - bh, rr * 0.72f, paint);

        // 名字 / 血条
        float top = pys - bh - rr * 0.9f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xAA000000);
        c.drawRect(pxs - rr * 0.95f, top + 1, pxs + rr * 0.95f, top + 6 * dp, paint);
        paint.setColor(alive ? 0xFF3DDC84 : 0xFF666666);
        c.drawRect(pxs - rr * 0.95f, top + 1, pxs - rr * 0.95f + rr * 1.9f * (sn.hp[i] / 100f), top + 6 * dp, paint);

        text.setTextSize(12 * dp);
        text.setColor(own ? 0xFFFFFFFF : 0xFFDCE3EA);
        String nm = sn.name[i] == null ? "" : sn.name[i];
        c.drawText(nm, pxs, top - 6 * dp, text);

        // 盾
        if (shield) {
            path.reset();
            float ang = sn.facing[i];
            float R = World.PLAYER_R * 2.1f;
            path.moveTo(sx(x), sy(y));
            int seg = 12;
            for (int k = 0; k <= seg; k++) {
                float aa = ang - World.SHIELD_ARC + (2 * World.SHIELD_ARC) * k / seg;
                path.lineTo(sx(x + (float) Math.cos(aa) * R), sy(y + (float) Math.sin(aa) * R));
            }
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x664DD0E1);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f);
            paint.setColor(0xE64DD0E1);
            c.drawPath(path, paint);
        }
    }

    void drawBullets(Canvas c, Snap sn) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < sn.nb; i++) {
            float x = sx(sn.bx[i]), y = sy(sn.by[i]);
            float vx = sn.bvx[i] * s, vy = sn.bvy[i] * s * TILT;
            float l = (float) Math.sqrt(vx * vx + vy * vy);
            if (l > 1) {
                paint.setStrokeWidth(4f);
                paint.setColor(0x88FFE082);
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(x - vx * 0.022f, y - vy * 0.022f, x, y, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33FFE082);
            c.drawCircle(x, y, 10, paint);
            paint.setColor(0xFFFFF3C4);
            c.drawCircle(x, y, 4.5f, paint);
        }
    }

    void drawParticles(Canvas c, float dt) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = pN - 1; i >= 0; i--) {
            pLife[i] -= dt;
            if (pLife[i] <= 0) {
                pN--;
                pX[i] = pX[pN];
                pY[i] = pY[pN];
                pVX[i] = pVX[pN];
                pVY[i] = pVY[pN];
                pLife[i] = pLife[pN];
                pK[i] = pK[pN];
                continue;
            }
            pX[i] += pVX[i] * dt;
            pY[i] += pVY[i] * dt;
            pVX[i] *= 0.92f;
            pVY[i] *= 0.92f;
            int alpha = (int) Math.min(255, pLife[i] * 600);
            paint.setColor((alpha << 24) | (pK[i] & 0xFFFFFF));
            c.drawCircle(sx(pX[i]), sy(pY[i]), 3.2f + 2f * pLife[i], paint);
        }
    }

    void drawHud(Canvas c, Snap sn, int mi) {
        // 存活 / 时间
        int alive = 0;
        for (int i = 0; i < sn.n; i++) if (sn.alive[i]) alive++;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(15 * dp);
        text.setColor(0xFFE6EDF3);
        c.drawText("存活 " + alive + " / " + sn.n, 20 * dp, 32 * dp, text);
        text.setColor(0xFF9AA4B2);
        c.drawText(fmt(sn.time), 20 * dp, 54 * dp, text);

        // 毒圈状态（顶部中间）
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(15 * dp);
        text.setColor(0xFFFF8FA3);
        String st;
        if (sn.state == World.COUNTDOWN_S) st = "即将开始";
        else if (sn.phaseMode == 1) st = "毒圈收缩中 " + (int) Math.ceil(sn.phaseLeft) + "s";
        else st = "毒圈 " + (int) Math.ceil(sn.phaseLeft) + "s 后收缩";
        c.drawText(st, w / 2, 32 * dp, text);
        text.setColor(0x99FF8FA3);
        text.setTextSize(12 * dp);
        c.drawText("圈外 -" + (int) Math.ceil(sn.dps) + " HP/s", w / 2, 52 * dp, text);

        // 自己状态（左上，避开左下摇杆）
        if (mi >= 0) {
            float hp = sn.hp[mi];
            float bw = 210 * dp, bh = 14 * dp;
            float bx = 20 * dp, by = 72 * dp;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xAA000000);
            c.drawRoundRect(bx, by, bx + bw, by + bh, bh / 2, bh / 2, paint);
            paint.setColor(hp > 50 ? 0xFF3DDC84 : hp > 25 ? 0xFFFFC107 : 0xFFFF5252);
            float fw = bw * (hp / 100f);
            if (fw > 0) c.drawRoundRect(bx, by, bx + fw, by + bh, bh / 2, bh / 2, paint);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(12 * dp);
            text.setColor(0xFFE6EDF3);
            c.drawText((int) Math.ceil(hp) + " HP", bx + 8 * dp, by + 11 * dp, text);
            text.setColor(0xFF9AA4B2);
            c.drawText("伤害 " + sn.dmg[mi] + " · 击杀 " + sn.kills[mi], bx + bw + 14 * dp, by + 11 * dp, text);
            if (sn.shield[mi] && sn.alive[mi]) {
                text.setColor(0xFF4DD0E1);
                c.drawText("举盾格挡中", bx, by + 30 * dp, text);
            }

            if (!sn.alive[mi]) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xD90A0E13);
                c.drawRoundRect(w / 2f - 165 * dp, h * 0.42f - 52 * dp,
                        w / 2f + 165 * dp, h * 0.42f + 44 * dp, 18 * dp, 18 * dp, paint);
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(34 * dp);
                text.setColor(0xEEFF5252);
                c.drawText("你已阵亡", w / 2, h * 0.42f, text);
                text.setTextSize(13 * dp);
                text.setColor(0x99FFFFFF);
                c.drawText("观战中 · 等这局结束出排行", w / 2, h * 0.42f + 30 * dp, text);
            }
        }
    }

    void drawControls(Canvas c) {
        // 左摇杆
        float bx = movePtr >= 0 ? mvAnchorX : 110 * dp;
        float by = movePtr >= 0 ? mvAnchorY : h - 108 * dp;
        float kx = movePtr >= 0 ? mvKnobX : bx;
        float ky = movePtr >= 0 ? mvKnobY : by;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x2216D0A0);
        c.drawCircle(bx, by, knobR, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(0x5516D0A0);
        c.drawCircle(bx, by, knobR, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6616D0A0);
        c.drawCircle(kx, ky, knobR * 0.42f, paint);

        // 瞄准摇杆
        if (aimPtr >= 0) {
            paint.setColor(0x22FF8A65);
            c.drawCircle(aimAnchorX, aimAnchorY, knobR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(0x55FF8A65);
            c.drawCircle(aimAnchorX, aimAnchorY, knobR, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x77FF8A65);
            c.drawCircle(aimKnobX, aimKnobY, knobR * 0.40f, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(11 * dp);
            text.setColor(0x88FFFFFF);
            c.drawText("瞄准 / 开火", aimAnchorX, aimAnchorY - knobR - 10 * dp, text);
        }

        // 盾按钮
        boolean on = shieldPtr >= 0 || shieldHeld;
        float sx0 = shieldBtnX(), sy0 = shieldBtnY(), sr = shieldBtnR();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? 0xCC4DD0E1 : 0x44224455);
        c.drawCircle(sx0, sy0, sr, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(on ? 0xFFFFFFFF : 0x884DD0E1);
        c.drawCircle(sx0, sy0, sr, paint);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(on ? 24 * dp : 22 * dp);
        text.setColor(on ? 0xFF06202A : 0xFFBFE9F2);
        c.drawText("盾", sx0, sy0 + 8 * dp, text);
    }

    void drawCenterMsg(Canvas c, Snap sn) {
        text.setTextAlign(Paint.Align.CENTER);
        if (sn.state == World.COUNTDOWN_S) {
            int n = (int) Math.ceil(Math.max(0, sn.countdown));
            text.setTextSize(56 * dp);
            text.setColor(0xFFFFD54F);
            c.drawText(n <= 0 ? "开始" : String.valueOf(n), w / 2, h * 0.30f, text);
            text.setTextSize(14 * dp);
            text.setColor(0xB3FFFFFF);
            c.drawText("左摇杆移动 · 右摇杆瞄准开火 · 右下按住举盾", w / 2, h * 0.30f + 36 * dp, text);
        } else if (sn.time < 4f && sn.state == World.PLAYING) {
            text.setTextSize(14 * dp);
            text.setColor(0x66FFFFFF);
            c.drawText("左摇杆移动 · 右摇杆瞄准开火 · 右下按住举盾", w / 2, h * 0.72f, text);
        }
    }

    float countdownOf(Snap sn) {
        return Math.max(0, sn.countdown);
    }

    static String fmt(float sec) {
        int t = (int) sec;
        int m = t / 60;
        int ss = t % 60;
        return (m < 10 ? "0" : "") + m + ":" + (ss < 10 ? "0" : "") + ss;
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    static int blend(int c1, int c2, float f) {
        int r = (int) (((c1 >> 16) & 0xFF) * (1 - f) + ((c2 >> 16) & 0xFF) * f);
        int g = (int) (((c1 >> 8) & 0xFF) * (1 - f) + ((c2 >> 8) & 0xFF) * f);
        int b = (int) ((c1 & 0xFF) * (1 - f) + (c2 & 0xFF) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
