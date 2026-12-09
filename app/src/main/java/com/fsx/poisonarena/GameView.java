package com.fsx.poisonarena;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

    // ---------- 特效（pixelfx 精灵表，MIT） ----------
    // cell = 烘焙时每帧宽度（tools/bake_fx.py 里的 tw）。帧数由 bm.width / cell 现算，
    // 这样重新烘帧数变了也不会画错（以前写死 frames，改帧数后只画出半帧）。
    static final class FxDef {
        final int res, cell;
        final float fps, ww, wh, lift;
        final boolean add;      // 加法混合（发光类）

        FxDef(int res, int cell, float fps, float ww, float wh, boolean add, float lift) {
            this.res = res;
            this.cell = cell;
            this.fps = fps;
            this.ww = ww;
            this.wh = wh;
            this.add = add;
            this.lift = lift;
        }
    }

    static final int FX_BOOM = 0, FX_FIRE = 1, FX_HOLY = 2, FX_SHOUT = 3, FX_RIPPLE = 4,
            FX_DEATH = 5, FX_SHIELD = 6, FX_IMPACT = 7, FX_SPARK = 8,
            FX_MUZZLE = 9, FX_MUZZLE_SG = 10, FX_SPLASH = 11,
            FX_SLASH = 12, FX_FAN = 13, FX_RING = 14, FX_SMOKE = 15, FX_STAR = 16, FX_TRACE = 17,
            FX2_SLASH = 18, FX2_GLOW = 19, FX2_RING = 20, FX2_SMOKE = 21, FX2_STAR = 22, FX2_TRACE = 23;
    static final FxDef[] FXDEF = {
            new FxDef(R.drawable.fx_boom, 160, 21f, 300f, 250f, true, 0.12f),
            new FxDef(R.drawable.fx_fire, 128, 24f, 168f, 134f, true, 0.02f),
            new FxDef(R.drawable.fx_holy, 144, 20f, 208f, 185f, true, 0.06f),
            new FxDef(R.drawable.fx_shout, 144, 20f, 290f, 298f, true, 0.00f),
            new FxDef(R.drawable.fx_ripple, 128, 17f, 156f, 58f, false, 0.0f),
            new FxDef(R.drawable.fx_death, 110, 20f, 140f, 79f, true, 0.04f),
            new FxDef(R.drawable.fx_shield_block, 96, 22f, 118f, 84f, true, 0.08f),
            new FxDef(R.drawable.fx_bullet_impact, 96, 28f, 92f, 61f, true, 0.10f),
            new FxDef(R.drawable.fx_hit_spark, 72, 26f, 88f, 73f, true, 0.10f),
            new FxDef(R.drawable.fx_muzzle_rifle, 96, 34f, 104f, 74f, true, 0.14f),
            new FxDef(R.drawable.fx_muzzle_shotgun, 120, 30f, 132f, 73f, true, 0.12f),
            new FxDef(R.drawable.fx_splash, 100, 24f, 104f, 58f, false, 0.0f),
            // Kenney Particle Pack（CC0）：单帧贴图，fps = 1/存活时长
            new FxDef(R.drawable.fx2_slash, 512, 3.8f, 210f, 210f, true, 0.02f),
            new FxDef(R.drawable.fx2_glow, 512, 4.2f, 200f, 200f, true, 0.02f),
            new FxDef(R.drawable.fx2_ring, 512, 3.4f, 260f, 260f, true, 0.0f),
            new FxDef(R.drawable.fx2_smoke, 512, 2.8f, 170f, 170f, false, 0.08f),
            new FxDef(R.drawable.fx2_star, 512, 4.5f, 90f, 90f, true, 0.10f),
            new FxDef(R.drawable.fx2_trace, 512, 3.0f, 180f, 180f, true, 0.0f),
    };
    static final int FXMAX = 48;
    final Bitmap[] fxBmp = new Bitmap[FXDEF.length];
    final Bitmap[] memeBmp = new Bitmap[World.MEME_PIC.length];
    Bitmap fishBmp;
    final int[] fxKind = new int[FXMAX];
    final float[] fxX = new float[FXMAX], fxY = new float[FXMAX];
    final float[] fxT = new float[FXMAX], fxSc = new float[FXMAX], fxRot = new float[FXMAX];
    final int[] fxCol = new int[FXMAX];
    final java.util.HashMap<Integer, android.graphics.PorterDuffColorFilter> tintCache =
            new java.util.HashMap<>();
    int fxN;
    final Paint fxPaint = new Paint();
    static final android.graphics.PorterDuffXfermode ADD_MODE =
            new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD);
    long lastMuzzleMs, lastSplashMs;
    final int[] bcount = new int[Proto.MAXP], bcountPrev = new int[Proto.MAXP];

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
    long hitStopUntil;
    // 伤害飘字
    static final int MAXDN = 24;
    int dnN;
    float[] dnX = new float[MAXDN], dnY = new float[MAXDN], dnLife = new float[MAXDN];
    int[] dnVal = new int[MAXDN];
    int[] dnCol = new int[MAXDN];
    float killT;
    final float[] hitFlashArr = new float[Proto.MAXP];
    float skillReadyT, sumReadyT;
    float predX, predY;
    boolean predInit;
    long lastFrameMs;

    Snap prev, cur;
    int myId = -1;

    // 小地图：96×96 的位图，只在换图时重建
    Bitmap miniBmp;
    int miniVer = Integer.MIN_VALUE;

    // 输入
    final Input in = new Input();
    int movePtr = -1, aimPtr = -1, shieldPtr = -1;
    int skillPtr = -1, sumPtr = -1;       // 按住技能键拖方向
    float skDragX, skDragY, sumDragX, sumDragY;
    // 松手事件不能"这一帧没赶上 33ms 发包就丢掉"：先挂着，真正发出去才清
    boolean pendSkill, pendSum;
    boolean pendDirValid;
    float pendDirX, pendDirY;
    float skillDenyT, sumDenyT;            // 冷却中点了技能键的提示

    /** 自己当前角色（没有快照时按步枪算） */
    int myWeapon() {
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        if (mi < 0) return World.W_RIFLE;
        return Math.abs(cur.weapon[mi]) % World.WEAPONS.length;
    }
    float mySkillCd() {
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        return mi >= 0 ? Math.max(0f, cur.skillCd[mi]) : 0f;
    }

    float mySumCd() {
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        return mi >= 0 ? Math.max(0f, cur.sumCd[mi]) : 0f;
    }

    float mvAnchorX, mvAnchorY, aimAnchorX, aimAnchorY;
    float mvKnobX, mvKnobY, aimKnobX, aimKnobY;
    float knobR;
    boolean shieldHeld;
    float skillFlashT, sumFlashT;   // 按下反馈
    // 单发武器：松手开火，之后把这一帧的朝向保持住，避免移动改向
    long fireUntil;
    float lastAimX, lastAimY;
    boolean lastAimValid;

    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final android.graphics.Rect srcR = new android.graphics.Rect();
    final RectF dstR = new RectF();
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
        knobR = 58 * dp;
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        fxPaint.setFilterBitmap(true);
        fxPaint.setAntiAlias(true);
        for (int i = 0; i < FXDEF.length; i++) {
            try {
                fxBmp[i] = BitmapFactory.decodeResource(ctx.getResources(), FXDEF[i].res);
            } catch (Throwable e) {
                android.util.Log.w("PIXFX", "decode fail " + i + " " + e);
            }
        }
        try {
            fishBmp = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.fish_weapon);
        } catch (Throwable e) {
            android.util.Log.w("PIXFX", "fish decode fail " + e);
        }
        for (int i = 0; i < memeBmp.length; i++) {
            try {
                int rid = ctx.getResources().getIdentifier(World.MEME_PIC[i], "drawable", ctx.getPackageName());
                if (rid != 0) memeBmp[i] = BitmapFactory.decodeResource(ctx.getResources(), rid);
            } catch (Throwable e) {
                android.util.Log.w("PIXFX", "meme decode fail " + i + " " + e);
            }
        }
    }

    void spawnFx(int kind, float wx, float wy, float scale, float rotDeg) {
        spawnFx(kind, wx, wy, scale, rotDeg, 0);
    }

    void spawnFx(int kind, float wx, float wy, float scale, float rotDeg, int tint) {
        if (kind < 0 || kind >= FXDEF.length) return;
        if (fxBmp[kind] == null) return;
        int i;
        if (fxN < FXMAX) i = fxN++;
        else i = (int) (SystemClock.uptimeMillis() % FXMAX);   // 满了就顶掉最旧的
        fxKind[i] = kind;
        fxX[i] = wx;
        fxY[i] = wy;
        fxT[i] = 0f;
        fxSc[i] = scale;
        fxRot[i] = rotDeg;
        fxCol[i] = tint;
    }

    void drawFx(Canvas c, float dt) {
        for (int i = fxN - 1; i >= 0; i--) {
            FxDef d = FXDEF[fxKind[i]];
            fxT[i] += dt;
            Bitmap bm = fxBmp[fxKind[i]];
            if (bm == null) { fxN--; if (i != fxN) moveFx(i, fxN); continue; }
            int frames = Math.max(1, bm.getWidth() / d.cell);
            int frame = (int) (fxT[i] * d.fps);
            if (frame >= frames) {
                fxN--;
                if (i != fxN) moveFx(i, fxN);
                continue;
            }
            float ww = d.ww * s * fxSc[i], wh = d.wh * s * fxSc[i];
            float cx = sx(fxX[i]), cy = sy(fxY[i]) - wh * d.lift;
            c.save();
            if (fxRot[i] != 0f) c.rotate(fxRot[i], cx, cy);
            srcR.set(frame * d.cell, 0, frame * d.cell + d.cell, bm.getHeight());
            dstR.set(cx - ww / 2, cy - wh / 2, cx + ww / 2, cy + wh / 2);
            fxPaint.setXfermode(d.add ? ADD_MODE : null);
            if (fxCol[i] != 0) {
                Integer key = fxCol[i];
                android.graphics.PorterDuffColorFilter f = tintCache.get(key);
                if (f == null) {
                    f = new android.graphics.PorterDuffColorFilter(fxCol[i],
                            android.graphics.PorterDuff.Mode.SRC_IN);
                    tintCache.put(key, f);
                }
                fxPaint.setColorFilter(f);
            } else {
                fxPaint.setColorFilter(null);
            }
            c.drawBitmap(bm, srcR, dstR, fxPaint);
            fxPaint.setColorFilter(null);
            fxPaint.setXfermode(null);
            c.restore();
        }
    }

    void moveFx(int from, int to) {
        fxKind[from] = fxKind[to];
        fxX[from] = fxX[to];
        fxY[from] = fxY[to];
        fxT[from] = fxT[to];
        fxSc[from] = fxSc[to];
        fxRot[from] = fxRot[to];
        fxCol[from] = fxCol[to];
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
            muzzleFromBullets(sn);
            detectCasts(prev, cur);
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
        skillFlashT = Math.max(0f, skillFlashT - 0.033f);
        sumFlashT = Math.max(0f, sumFlashT - 0.033f);
        skillDenyT = Math.max(0f, skillDenyT - 0.033f);
        sumDenyT = Math.max(0f, sumDenyT - 0.033f);
        skillReadyT = Math.max(0f, skillReadyT - 0.033f);
        sumReadyT = Math.max(0f, sumReadyT - 0.033f);
        killT = Math.max(0f, killT - 0.033f);
        in.mx = curVel(0);
        in.my = curVel(1);
        float ax = aimXDir(), ay = aimYDir();
        boolean aimingNow = Math.abs(ax) + Math.abs(ay) > 0.01f;
        if (aimingNow) {
            lastAimX = ax;
            lastAimY = ay;
            lastAimValid = true;
        }
        if (now < fireUntil) {
            ax = lastAimX;
            ay = lastAimY;
        }
        boolean dirCast = (pendSkill || pendSum) && pendDirValid;
        if (dirCast) {
            ax = pendDirX;
            ay = pendDirY;
        }
        in.ax = ax;
        in.ay = ay;
        in.aimSnap = dirCast || aimPtr >= 0;
        boolean sh = false;
        in.shield = false;
        in.summoner = pendSum ? 1 : 0;
        in.skill = pendSkill ? 1 : 0;
        int myW = myWeapon();
        boolean holdToCast = weaponHold();            // 奶蛙/大狗叫/大肥鱼：按住蓄力
        in.fire = !sh && ((weaponAuto() && aimPtr >= 0)
                || (holdToCast && aimPtr >= 0) || now < fireUntil);
        // 自己的枪口火焰 + 涉水水花（本地即时反馈）
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        if (mi >= 0 && cur.alive[mi]) {
            int w = Math.abs(cur.weapon[mi]) % World.WEAPONS.length;
            boolean auto = World.WEAPONS[w].auto;
            if (in.fire && !in.shield && now - lastMuzzleMs > (auto ? 110 : 260)) {
                lastMuzzleMs = now;
                float ang = cur.facing[mi];
                float mx = predX + (float) Math.cos(ang) * World.PLAYER_R * 1.1f;
                float my = predY + (float) Math.sin(ang) * World.PLAYER_R * 1.1f;
                if (w == World.W_FROG) {
                    // 蓄力时的光点在角色身上画，不放枪口火
                } else if (w == World.W_FLAME) {
                    spawnFx(FX_FIRE, mx, my, 0.52f, screenDeg(ang));
                } else if (w == World.W_PRIEST) {
                    spawnFx(FX_HOLY, mx, my, 0.30f, 0f);
                } else {
                    boolean sg = w == World.W_SHOTGUN || w == World.W_GRENADE;
                    spawnFx(sg ? FX_MUZZLE_SG : FX_MUZZLE, mx, my, 1f, screenDeg(ang));
                }
            }
            boolean moving = Math.abs(in.mx) + Math.abs(in.my) > 0.15f;
            if (moving && MapData.inWater(predX, predY) && now - lastSplashMs > 380) {
                lastSplashMs = now;
                spawnFx(FX_SPLASH, predX, predY, 0.85f, 0f);
            }
        }
        if (now - lastInput > 33) {
            lastInput = now;
            session.sendInput(in);
            // 只有真的发出去才清事件：否则快速松手会被 33ms 节流吞掉（技能按了没反应）
            pendSkill = pendSum = false;
            pendDirValid = false;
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
        float v = Math.min(1f, l / knobR * 1.45f);
        return dx / l * v;
    }

    float aimYDir() {
        if (aimPtr < 0) return 0;
        float dx = aimKnobX - aimAnchorX, dy = aimKnobY - aimAnchorY;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < knobR * 0.15f) return 0;
        float v = Math.min(1f, l / knobR * 1.45f);
        return dy / l * v;
    }

    /** 别的玩家开枪：靠子弹数量变化反推，闪一下枪口（同时暴露位置） */
    void muzzleFromBullets(Snap sn) {
        java.util.Arrays.fill(bcount, 0);
        for (int i = 0; i < sn.nb; i++) {
            int o = sn.bowner[i] & 0xFF;
            if (o >= 0 && o < bcount.length) bcount[o]++;
        }
        for (int i = 0; i < sn.n; i++) {
            int id = sn.id[i];
            if (id == myId || id < 0 || id >= bcount.length) continue;
            if (bcount[id] > bcountPrev[id]) {
                int w = Math.abs(sn.weapon[i]) % World.WEAPONS.length;
                boolean sg = w == World.W_SHOTGUN || w == World.W_GRENADE || w == World.W_FLAME;
                if (w == World.W_FROG) continue;
                float ang = sn.facing[i];
                float mx = sn.px[i] + (float) Math.cos(ang) * World.PLAYER_R * 1.1f;
                float my = sn.py[i] + (float) Math.sin(ang) * World.PLAYER_R * 1.1f;
                spawnFx(sg ? FX_MUZZLE_SG : FX_MUZZLE, mx, my, 1f, screenDeg(ang));
            }
        }
        System.arraycopy(bcount, 0, bcountPrev, 0, bcount.length);
    }

    float screenDeg(float ang) {
        return (float) Math.toDegrees(Math.atan2(Math.sin(ang) * TILT, Math.cos(ang)));
    }

    /** 冷却突然涨上去 = 刚放了一个技能，补一圈施法特效 */
    void detectCasts(Snap a, Snap b) {
        if (a == null || b == null) return;
        for (int i = 0; i < b.n; i++) {
            int j = a.indexOf(b.id[i]);
            if (j < 0) continue;
            int col = b.color[i];
            if (b.skillCd[i] - a.skillCd[j] > 0.5f) {
                spawnFx(FX_RING, b.px[i], b.py[i], 0.85f, 0f, (col & 0xFFFFFF) | 0x88000000);
                spawnFx(FX_FAN, b.px[i], b.py[i], 0.75f, 0f, (col & 0xFFFFFF) | 0x66000000);
            }
            if (b.sumCd[i] - a.sumCd[j] > 0.5f) {
                spawnFx(FX_SHIELD, b.px[i], b.py[i], 1.0f, 0f);
            }
            if (b.skillCd[i] <= 0.01f && a.skillCd[j] > 0.01f) {
                if (b.id[i] == myId) skillReadyT = 0.9f;
            }
            if (b.sumCd[i] <= 0.01f && a.sumCd[j] > 0.01f) {
                if (b.id[i] == myId) sumReadyT = 0.9f;
            }
        }
    }

    void handleEvents(Snap sn) {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < sn.ne; i++) {
            int k = sn.ek[i];
            float ex = sn.ex[i], ey = sn.ey[i];
            int who = sn.ea[i];
            if (k == World.EV_HIT) {
                if (who < 0) {
                    spawnFx(FX_IMPACT, ex, ey, 0.80f + frand(i * 7) * 0.35f, frand(i * 13) * 360f);
                } else {
                    spawnFx(FX_SPARK, ex, ey, 0.85f + frand(i * 5) * 0.3f, frand(i * 11) * 360f);
                    spawnFx(FX_STAR, ex, ey, 0.55f + frand(i * 7) * 0.2f, frand(i * 23) * 360f, 0xFFFFE082);
                }
                spark(ex, ey, 0xFFFFD54F, 5);
                int hi = sn.indexOf(who);
                if (hi >= 0) hitFlashArr[hi] = 0.14f;
                if (who == myId || distSq(ex, ey, predX, predY) < 260f * 260f)
                    hitStopUntil = Math.max(hitStopUntil, now + 45);
                if (who == myId) {
                    hurtFlash = Math.max(hurtFlash, 0.32f);
                    buzz(22);
                }
            } else if (k == World.EV_BLOCK) {
                int pi = sn.indexOf(who);
                float fa = pi >= 0 ? sn.facing[pi] : 0f;
                spawnFx(FX_SHIELD, ex, ey, 1.0f, screenDeg(fa));
                spark(ex, ey, 0xFF4DD0E1, 8);
                if (who == myId) buzz(14);
            } else if (k == World.EV_DEATH) {
                spawnFx(FX_DEATH, ex, ey, 1.15f, 0f);
                spark(ex, ey, 0xFFFF5252, 14);
                shake = Math.min(18f, shake + 7f);
                hitStopUntil = Math.max(hitStopUntil, now + 90);
                if (who == myId) buzz(140);
            } else if (k == World.EV_BOOM) {
                float rr2 = Math.max(40, Math.abs(who));
                spawnFx(FX_BOOM, ex, ey, 0.62f + rr2 / 150f, 0f);
                addBoom(ex, ey, rr2 * 1.10f, 0xFFFFB74D, 0.30f);
                addBoom(ex, ey, rr2 * 0.58f, 0xFFFFF176, 0.18f);
                spark(ex, ey, 0xFFFFB74D, 18);
                scorch(ex, ey, rr2 * 0.9f);
                flash = Math.min(0.28f, flash + 0.12f);
                float d2 = distSq(ex, ey, predX, predY);
                shake = Math.min(24f, shake + 12f * Math.max(0.2f, 1f - d2 / 900000f));
            } else if (k == World.EV_WAVE) {
                float r = Math.max(60, Math.abs(who));
                spawnFx(FX_SHOUT, ex, ey, 0.45f + r / 520f, 0f);
                spawnFx(FX_FAN, ex, ey, r / 260f, 0f, 0x88FFD9A0);
                addBoom(ex, ey, r * 0.55f, 0xFFCE93D8, 0.26f);
                spark(ex, ey, 0xFFE1BEE7, 6);
                if (distSq(ex, ey, predX, predY) < (r + 220) * (r + 220)) shake = Math.min(14f, shake + 3f);
            } else if (k == World.EV_WAVE_HIT) {
                spawnFx(FX_SPARK, ex, ey, 0.75f, frand(i * 17) * 360f);
                spark(ex, ey, 0xFFCE93D8, 8);
                if (who == myId) {
                    hurtFlash = Math.max(hurtFlash, 0.26f);
                    buzz(30);
                }
            } else if (k == World.EV_MARK) {
                spawnFx(FX_SPARK, ex, ey, 0.5f, frand(i * 3) * 360f);
                spark(ex, ey, 0xFFFFD54F, 4);
            } else if (k == World.EV_JUDGE) {
                spawnFx(FX_HOLY, ex, ey, 0.78f, 0f);
                spawnFx(FX_RING, ex, ey, 0.9f, 0f, 0x99FFD54F);
                addBoom(ex, ey, 84f, 0xFFFFD54F, 0.28f);
                spark(ex, ey, 0xFFFFF176, 12);
                shake = Math.min(18f, shake + 6f);
                hitStopUntil = Math.max(hitStopUntil, now + 60);
                if (who == myId) buzz(60);
            } else if (k == World.EV_BURN) {
                spawnFx(FX_FIRE, ex, ey, 0.62f + Math.abs(who) / 400f, 0f);
                addBoom(ex, ey, Math.max(56, Math.abs(who)) * 0.8f, 0xFFFF7043, 0.18f);
                spark(ex, ey, 0xFFFF8A65, 6);
            } else if (k == World.EV_STUN) {
                spawnFx(FX_SMOKE, ex, ey, 0.7f, frand(i * 21) * 360f, 0x99B7DF6A);
                spark(ex, ey, 0xFFFFF176, 8);
                if (who == myId) { buzz(40); hurtFlash = Math.max(hurtFlash, 0.18f); }
            } else if (k == World.EV_HEAL) {
                spark(ex, ey, 0xFF81C784, 3);
            } else if (k == World.EV_SPLASH) {
                float rr3 = Math.max(80f, Math.abs(who));
                spawnFx(FX_RIPPLE, ex, ey, rr3 / 120f, 0f);
                spawnFx(FX_RING, ex, ey, rr3 / 190f, 0f, 0xAA7FD8FF);
                spawnFx(FX_SPLASH, ex, ey, rr3 / 110f, 0f);
                spawnFx(FX_TRACE, ex, ey, 1.1f, 0f, 0x889FE8FF);
                spark(ex, ey, 0xFF9FE8FF, 14);
                spark(ex, ey, 0xFFFFFFFF, 6);
            } else if (k == World.EV_DMG) {
                if (who > 0 && dnN < MAXDN) {
                    dnX[dnN] = ex + (frand(i * 9) - 0.5f) * 26f;
                    dnY[dnN] = ey - 10f;
                    dnVal[dnN] = who;
                    dnCol[dnN] = who >= 25 ? 0xFFFFB74D : 0xFFFFE0E0;
                    dnLife[dnN] = 0.85f;
                    dnN++;
                }
            } else if (k == World.EV_HEALNUM) {
                if (who > 0 && dnN < MAXDN) {
                    dnX[dnN] = ex;
                    dnY[dnN] = ey - 12f;
                    dnVal[dnN] = -who;
                    dnCol[dnN] = 0xFF7CF5B0;
                    dnLife[dnN] = 0.95f;
                    dnN++;
                }
            } else if (k == World.EV_KILL) {
                if (who == myId) {
                    killT = 1.3f;
                    shake = Math.min(22f, shake + 9f);
                    flash = Math.min(0.3f, flash + 0.10f);
                }
                spawnFx(FX_STAR, ex, ey, 1.1f, 0f, 0xFFFFD54F);
                spark(ex, ey, 0xFFFFD54F, 10);
            } else if (k == World.EV_VFX) {
                playVfx(who, ex, ey);
            } else if (k == World.EV_POISON) {
                if (who == myId) hurtFlash = Math.max(hurtFlash, 0.25f);
            }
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
    float shieldBtnX() { return w - 208 * dp; }

    float shieldBtnY() { return h - 226 * dp; }

    float shieldBtnR() { return 38 * dp; }

    float skillBtnX() { return w - 222 * dp; }

    float skillBtnY() { return h - 112 * dp; }

    float skillBtnR() { return 46 * dp; }

    /** 右半屏按键命中：热区放大到 1.35 倍半径，多个都命中时取最近的那个，避免互相抢 */
    static final int HIT_NONE = 0, HIT_SUM = 1, HIT_SKILL = 2, HIT_ATK = 3;

    int pickRightButton(float x, float y) {
        float best = 1.35f;
        int hit = HIT_NONE;
        float d = (float) Math.hypot(x - shieldBtnX(), y - shieldBtnY()) / shieldBtnR();
        if (d < best) { best = d; hit = HIT_SUM; }
        d = (float) Math.hypot(x - skillBtnX(), y - skillBtnY()) / skillBtnR();
        if (d < best) { best = d; hit = HIT_SKILL; }
        d = (float) Math.hypot(x - atkBtnX(), y - atkBtnY()) / atkBtnR();
        if (d < best) { best = d; hit = HIT_ATK; }
        return hit;
    }

    float atkBtnX() { return w - 96 * dp; }

    float atkBtnY() { return h - 118 * dp; }

    float atkBtnR() { return 64 * dp; }

    /** 蓄力型普攻：按住攒劲，松手放（不用走「松手打一发」的 120ms 窗口） */
    boolean weaponHold() {
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        int w = mi >= 0 ? Math.abs(cur.weapon[mi]) % World.WEAPONS.length : 0;
        int sp = World.WEAPONS[w].special;
        return sp == World.SP_WAVE || sp == World.SP_SHOUT || sp == World.SP_SLASH;
    }

    /** 当前角色是不是按住连射 */
    boolean weaponAuto() {
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        int w = mi >= 0 ? Math.abs(cur.weapon[mi]) % World.WEAPONS.length : 0;
        return World.WEAPONS[w].auto;
    }

    /** 技能键松手：拖动超过阈值就按拖的方向放，否则按当前朝向 */
    void castFromDrag(float dx, float dy, boolean isSkill) {
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        pendDirValid = len > 10 * dp;      // 每次松手重新判断，别把上一次的方向带过来
        if (pendDirValid) {
            pendDirX = dx / len;
            pendDirY = dy / len;
        }
        if (isSkill) {
            pendSkill = true;
            if (mySkillCd() > 0.12f) skillDenyT = 0.55f;
        } else {
            pendSum = true;
            if (mySumCd() > 0.12f) sumDenyT = 0.55f;
        }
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
                    int hit = pickRightButton(x, y);
                    if (hit == HIT_SUM) {
                        sumPtr = id;
                        sumDragX = sumDragY = 0f;
                        sumFlashT = 0.18f;
                    } else if (hit == HIT_SKILL) {
                        skillPtr = id;
                        skDragX = skDragY = 0f;
                        skillFlashT = 0.18f;
                    } else if (aimPtr < 0) {
                        aimPtr = id;
                        boolean onAtk = hit == HIT_ATK;
                        aimAnchorX = onAtk ? atkBtnX() : x;
                        aimAnchorY = onAtk ? atkBtnY() : y;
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
                    } else if (pid == skillPtr) {
                        skDragX = px - skillBtnX();
                        skDragY = py - skillBtnY();
                    } else if (pid == sumPtr) {
                        sumDragX = px - shieldBtnX();
                        sumDragY = py - shieldBtnY();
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
                if (id == aimPtr) {
                    aimPtr = -1;
                    if (!weaponAuto() && !weaponHold()) {
                        // 单发：松手就打。前摇越长留的时间越久，
                        // 保证服务端在「起手那一刻」读到的是松手时的方向和力度
                        float wu = World.WEAPONS[myWeapon()].windup;
                        fireUntil = SystemClock.uptimeMillis() + 120 + (long) (wu * 1000f);
                        if (!lastAimValid) {
                            lastAimX = 0;
                            lastAimY = 0;
                        }
                    }
                }
                if (id == shieldPtr) {
                    shieldPtr = -1;
                    shieldHeld = false;
                }
                if (id == skillPtr) {
                    castFromDrag(skDragX, skDragY, true);
                    skillPtr = -1;
                }
                if (id == sumPtr) {
                    castFromDrag(sumDragX, sumDragY, false);
                    sumPtr = -1;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                movePtr = aimPtr = shieldPtr = -1;
                skillPtr = sumPtr = -1;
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
                if (MapData.inWater(predX, predY)) sp *= World.WATER_MUL;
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
            // 狙击手：瞄准时镜头往枪口方向偏移，看得更远
            int ownW = Math.abs(sn.weapon[mi]) % World.WEAPONS.length;
            if (alive && ownW == World.W_SNIPER && (aimPtr >= 0 || nowMs < fireUntil)) {
                float adx = aimXDir(), ady = aimYDir();
                float al = (float) Math.sqrt(adx * adx + ady * ady);
                if (al > 0.05f) {
                    float k = Math.min(1f, al * 1.6f);
                    ix += adx / al * 200f * k;
                    iy += ady / al * 200f * k;
                }
            }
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
        drawScorch(c, 1f / 60f);
        drawFires(c, sn, true);
        drawAimLine(c, sn, mi, a);
        drawPoison(c, sn);
        if (mi >= 0 && sn.alive[mi]) drawRangePreview(c, sn, mi);
        drawEntities(c, sn, a, dt, mi);
        drawFires(c, sn, false);
        drawParticles(c, 0.016f);
        drawArcs(c, sn);
        drawDamageNums(c, 0.016f);
        c.restore();

        // 咕咕嘎嘎的反制：眼前一黑
        if (mi >= 0 && sn.blind[mi]) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCC05070A);
            c.drawRect(0, 0, w, h, paint);
            paint.setColor(0x99FFFFFF);
            text.setTextSize(15 * dp);
            c.drawText("眼前一黑", w / 2f, h * 0.22f, text);
        }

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

    float viewX0() { return camX - w / (2 * s); }
    float viewX1() { return camX + w / (2 * s); }
    float viewY0() { return camY - h / (2 * s * TILT); }
    float viewY1() { return camY + h / (2 * s * TILT); }

    int tileX0(float x) { return Math.max(0, (int) Math.floor((x + World.HALF) / MapData.TILE)); }
    int tileY0(float y) { return Math.max(0, (int) Math.floor((y + World.HALF) / MapData.TILE)); }

    /** 地面：按格子铺（地板 / 水 / 草），墙和角色在实体阶段按 y 排序画 */
    void drawGround(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF0E151B);
        c.drawRect(0, 0, w, h, paint);

        int tx0 = tileX0(viewX0()), tx1 = Math.min(MapData.W - 1, tileX0(viewX1()) + 1);
        int ty0 = tileY0(viewY0()), ty1 = Math.min(MapData.H - 1, tileY0(viewY1()) + 1);
        float ts = MapData.TILE * s;
        byte[] tl = MapData.tile;

        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int t = tl[ty * MapData.W + tx];
                if (t == MapData.T_WALL) continue;   // 墙在实体阶段画
                float x0 = sx(tx * MapData.TILE - World.HALF);
                float y0 = sy(ty * MapData.TILE - World.HALF);
                float x1 = x0 + ts, y1 = y0 + ts * TILT;
                if (t == MapData.T_WATER) {
                    paint.setColor(0xFF12344C);
                    c.drawRect(x0, y0, x1, y1, paint);
                    paint.setColor(0x1A5FB6E0);
                    if (((tx * 3 + ty * 5) & 3) == 0) c.drawRect(x0, y0, x1, y1, paint);
                } else if (t == MapData.T_GRASS) {
                    paint.setColor(0xFF152B1D);
                    c.drawRect(x0, y0, x1, y1, paint);
                } else {
                    paint.setColor(((tx + ty) & 1) == 0 ? 0xFF131C24 : 0xFF111A21);
                    c.drawRect(x0, y0, x1, y1, paint);
                }
            }
        }

        // 水面波纹（少量，别太花）
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 1.1f * s));
        paint.setColor(0x444EA3C8);
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                if (tl[ty * MapData.W + tx] != MapData.T_WATER) continue;
                if (((tx * 7 + ty * 11) & 3) != 0) continue;
                float x0 = sx(tx * MapData.TILE - World.HALF);
                float y0 = sy(ty * MapData.TILE - World.HALF);
                float x1 = x0 + ts, y1 = y0 + ts * TILT;
                rect.set(x0 + 6, y0 + 10, x1 - 6, y1 - 4);
                c.drawArc(rect, 200, 70, false, paint);
            }
        }

        // 地图外框
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(0x33FFFFFF);
        rect.set(sx(-World.HALF), sy(-World.HALF), sx(World.HALF), sy(World.HALF));
        c.drawRect(rect, paint);

        drawFieldFrame(c);
    }

    /**
     * 边界内限制框：框里是能走的地方，框外那圈缓冲带只给镜头看。
     * 以前人贴到地图最边上会踩到渲染越界，现在从玩法上就进不去。
     */
    void drawFieldFrame(Canvas c) {
        float ox0 = sx(-World.HALF), oy0 = sy(-World.HALF);
        float ox1 = sx(World.HALF), oy1 = sy(World.HALF);
        float ix0 = sx(-World.FIELD), iy0 = sy(-World.FIELD);
        float ix1 = sx(World.FIELD), iy1 = sy(World.FIELD);

        // 缓冲带压暗 + 斜纹，一眼看出「这不是路」
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x88070B0E);
        c.drawRect(ox0, oy0, ox1, iy0, paint);
        c.drawRect(ox0, iy1, ox1, oy1, paint);
        c.drawRect(ox0, iy0, ix0, iy1, paint);
        c.drawRect(ix1, iy0, ox1, iy1, paint);
        hatchBand(c, ox0, oy0, ox1, iy0);
        hatchBand(c, ox0, iy1, ox1, oy1);
        hatchBand(c, ox0, iy0, ix0, iy1);
        hatchBand(c, ix1, iy0, ox1, iy1);

        // 限制线：橙色虚线
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, 2.6f * s));
        paint.setColor(0xCCFFB300);
        paint.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{18 * dp, 12 * dp}, 0f));
        c.drawRect(ix0, iy0, ix1, iy1, paint);
        paint.setPathEffect(null);

        // 四角括号，画得更重一点
        paint.setStrokeWidth(Math.max(3f, 5f * s));
        paint.setColor(0xFFFFC107);
        float k = Math.min(ix1 - ix0, iy1 - iy0) * 0.10f;
        float kk = k * TILT;
        c.drawLine(ix0, iy0, ix0 + k, iy0, paint);
        c.drawLine(ix0, iy0, ix0, iy0 + kk, paint);
        c.drawLine(ix1, iy0, ix1 - k, iy0, paint);
        c.drawLine(ix1, iy0, ix1, iy0 + kk, paint);
        c.drawLine(ix0, iy1, ix0 + k, iy1, paint);
        c.drawLine(ix0, iy1, ix0, iy1 - kk, paint);
        c.drawLine(ix1, iy1, ix1 - k, iy1, paint);
        c.drawLine(ix1, iy1, ix1, iy1 - kk, paint);
    }

    /** 一条缓冲带里的斜纹（只在这条带子里画，别糊到场地里） */
    void hatchBand(Canvas c, float x0, float y0, float x1, float y1) {
        float hh = y1 - y0;
        if (x1 - x0 < 1f || hh < 1f) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, 2f * s));
        paint.setColor(0x33FF8A65);
        c.save();
        c.clipRect(x0, y0, x1, y1);
        for (float d = x0 - hh; d < x1; d += 26 * dp) {
            c.drawLine(d, y0, d + hh, y1, paint);
        }
        c.restore();
    }

    // ---------- 拖动时的地面范围指示 ----------
    void gCircle(Canvas c, float wx, float wy, float r, int fill, int line) {
        float rx = r * s, ry = r * s * TILT;
        float cx = sx(wx), cy = sy(wy);
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        c.drawOval(rect, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f);
        paint.setColor(line);
        c.drawOval(rect, paint);
    }

    void gFan(Canvas c, float wx, float wy, float angDeg, float r, float halfDeg, int fill, int line) {
        float rx = r * s, ry = r * s * TILT;
        float cx = sx(wx), cy = sy(wy);
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        c.drawArc(rect, angDeg - halfDeg, halfDeg * 2f, true, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f);
        paint.setColor(line);
        c.drawArc(rect, angDeg - halfDeg, halfDeg * 2f, true, paint);
    }

    void gLine(Canvas c, float wx, float wy, float angDeg, float len, float width, int fill, int line) {
        double a = Math.toRadians(angDeg);
        float ux = (float) Math.cos(a), uy = (float) Math.sin(a) * TILT;
        float ex = sx(wx + (float) Math.cos(a) * len), ey = sy(wy + (float) Math.sin(a) * len);
        float x0 = sx(wx), y0 = sy(wy);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width * s);
        paint.setColor(fill);
        paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0, y0, ex, ey, paint);
        paint.setStrokeWidth(2f);
        paint.setColor(line);
        c.drawLine(x0, y0, ex, ey, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 拖动中：把这一下的作用范围画在地上 */
    void drawRangePreview(Canvas c, Snap sn, int mi) {
        int kind = Math.abs(sn.weapon[mi]) % World.WEAPONS.length;
        float px = predInit ? predX : sn.px[mi];
        float py = predInit ? predY : sn.py[mi];
        float faceDeg = (float) Math.toDegrees(sn.facing[mi]);
        int fillA = 0x33FFFFFF, lineA = 0xAAFFFFFF;

        if (aimPtr >= 0 || skDragLen() > 0f || sumDragLen() > 0f) {
            // 攻击
            if (aimPtr >= 0) {
                float adx = aimXDir(), ady = aimYDir();
                float al = (float) Math.sqrt(adx * adx + ady * ady);
                float ang = al > 0.05f ? (float) Math.toDegrees(Math.atan2(ady, adx)) : faceDeg;
                float pow = sn.charge[mi];
                int fill = 0x33FF8A65, line = 0xCCFF8A65;
                switch (kind) {
                    case World.W_RIFLE: gLine(c, px, py, ang, 820f, 8f, fill, line); break;
                    case World.W_SNIPER: gLine(c, px, py, ang, 1200f, 4f, fill, line); break;
                    case World.W_SHOTGUN: gFan(c, px, py, ang, 620f, 22f, fill, line); break;
                    case World.W_GRENADE: {
                        float d = World.LOB_MIN + (World.LOB_MAX - World.LOB_MIN) * Math.min(1f, al < 0.18f ? 0.62f : al);
                        gCircle(c, px + (float) Math.cos(Math.toRadians(ang)) * d,
                                py + (float) Math.sin(Math.toRadians(ang)) * d, 110f, fill, line);
                        break;
                    }
                    case World.W_FLAME: gCircle(c, px + (float) Math.cos(Math.toRadians(ang)) * 300f,
                            py + (float) Math.sin(Math.toRadians(ang)) * 300f, 96f, fill, line); break;
                    case World.W_FROG: gFan(c, px, py, ang, 250f + 250f * pow, 26f, fill, line); break;
                    case World.W_PRIEST: gLine(c, px, py, ang, 640f, 6f, fill, line); break;
                    case World.W_SAUCE: {
                        float d = World.LOB_MIN + (World.LOB_MAX - World.LOB_MIN) * Math.min(1f, al < 0.18f ? 0.62f : al);
                        gCircle(c, px + (float) Math.cos(Math.toRadians(ang)) * d,
                                py + (float) Math.sin(Math.toRadians(ang)) * d, 62f, fill, line);
                        break;
                    }
                    case World.W_GARLIC: gLine(c, px, py, ang, 760f, 10f, fill, line); break;
                    case World.W_DOGE: gFan(c, px, py, ang, sn.combo[mi] >= 3 ? 280f : 170f, 72f, fill, line); break;
                    case World.W_HAJIMI: if (sn.combo[mi] >= 3) gCircle(c, px, py, 200f, fill, line);
                            else gFan(c, px, py, ang, 95f, 45f, fill, line); break;
                    case World.W_PING: gLine(c, px, py, ang, 700f, 8f, fill, line); break;
                    case World.W_BALL: gLine(c, px, py, ang, 520f, 8f, fill, line); break;
                    case World.W_PENGUIN: gLine(c, px, py, ang, 167f, 44f, fill, line); break;
                    case World.W_FISH: gFan(c, px, py, ang, 120f + 80f * pow, 62f, fill, line); break;
                    default: break;
                }
            }
            // 技能：形状 / 半径全部来自 Skills 注册表，数据改了预览自动跟着变
            if (skDragLen() > 0f) {
                float ang = skDragLen() > 10 * dp
                        ? (float) Math.toDegrees(Math.atan2(skDragY, skDragX)) : faceDeg;
                previewSkill(c, Skills.of(kind), px, py, ang, 0x33FFC857, 0xCCFFC857);
            }
            // 召唤师
            if (sumDragLen() > 0f) {
                int sm = sn.summoner[mi] % 4;
                int fill = 0x336FC3FF, line = 0xCC6FC3FF;
                if (sm == World.SUM_FLASH)
                    gLine(c, px, py, faceDeg, 260f, 30f, fill, line);
                else if (sm == World.SUM_STUN) gCircle(c, px, py, 180f, fill, line);
                else gCircle(c, px, py, 90f, fill, line);
            }
        }
    }

    /** 技能作用范围预览：只认 mode / shape / range，不认具体角色 */
    void previewSkill(Canvas c, Skill s, float px, float py, float angDeg, int fill, int line) {
        if (s == null) return;
        double rad = Math.toRadians(angDeg);
        float ux = (float) Math.cos(rad), uy = (float) Math.sin(rad);
        switch (s.mode) {
            case Skill.MODE_PROJECTILE: {
                if (s.shape == Skill.SHAPE_RADIAL) {
                    float r = s.speed * s.life;
                    gCircle(c, px, py, r, fill, line);
                    for (int i = 0; i < 8; i++) {
                        float aa = i * 45f;
                        gLine(c, px, py, aa, r, 6f, fill, line);
                    }
                } else if (s.shots <= 1) {
                    gLine(c, px, py, angDeg, s.speed * s.life, 6f, fill, line);
                } else {
                    float half = (float) Math.toDegrees(s.spread * (s.shots - 1) / 2f) + 4f;
                    gFan(c, px, py, angDeg, s.speed * s.life, half, fill, line);
                }
                break;
            }
            case Skill.MODE_LOB:
            case Skill.MODE_ZONE: {
                float r = s.mode == Skill.MODE_LOB ? s.radius : s.zoneR;
                int n = Math.max(1, s.shots);
                for (int i = 0; i < n; i++) {
                    float d = s.range + i * s.rangeStep;
                    float aa = angDeg + (s.mode == Skill.MODE_LOB
                            ? (i - (n - 1) / 2f) * (float) Math.toDegrees(s.spread) : 0f);
                    double a2 = Math.toRadians(aa);
                    gCircle(c, px + (float) Math.cos(a2) * d, py + (float) Math.sin(a2) * d,
                            r, fill, line);
                }
                break;
            }
            case Skill.MODE_BLINK:
            case Skill.MODE_DASH: {
                float len = s.mode == Skill.MODE_DASH ? s.speed * s.dashT * Math.max(1, s.shots) : s.range;
                gLine(c, px, py, angDeg, len, 30f, fill, line);
                float r = s.radius > 0f ? s.radius : 60f;
                gCircle(c, px + ux * len, py + uy * len, r, fill, line);
                break;
            }
            case Skill.MODE_AREA:
            default: {
                if (s.shape == Skill.SHAPE_FAN) {
                    gFan(c, px, py, angDeg, s.range, s.half, fill, line);
                } else if (s.shape == Skill.SHAPE_POINT) {
                    gCircle(c, px + ux * s.range, py + uy * s.range, s.range, fill, line);
                } else {
                    gCircle(c, px, py, s.range, fill, line);
                }
                break;
            }
        }
    }

    /** Fx 库的贴图种类 → 实际贴图序号 */
    static int fxTex(int sprite) {
        switch (sprite) {
            case Fx.S_GLOW: return FX2_GLOW;
            case Fx.S_RING: return FX2_RING;
            case Fx.S_SMOKE: return FX2_SMOKE;
            case Fx.S_STAR: return FX2_STAR;
            case Fx.S_SLASH: return FX2_SLASH;
            case Fx.S_TRACE: return FX2_TRACE;
            case Fx.S_RIPPLE: return FX_RIPPLE;
            case Fx.S_BOOM: return FX_BOOM;
            case Fx.S_SPARK: return FX_SPARK;
            default: return -1;
        }
    }

    /** 播一个 Fx 库特效：服务端只说「哪个特效、多大」，配方在这里统一查 */
    void playVfx(int packed, float wx, float wy) {
        int id = Fx.idOf(packed);
        float sc = Fx.scaleOf(packed);
        Fx.Spec sp = Fx.of(id);
        int tex = fxTex(sp.sprite);
        if (tex >= 0) spawnFx(tex, wx, wy, sp.scale * sc, frand(id * 31 + 7) * 360f, sp.color);
        if (id == Fx.WATER) {
            spawnFx(FX_SPLASH, wx, wy, 0.85f * sc, 0f);
            spawnFx(FX_RIPPLE, wx, wy, 1.1f * sc, 0f, 0xAA9FE8FF);
        } else if (id == Fx.SHOCK) {
            spawnFx(FX_SHOUT, wx, wy, 0.8f + 0.5f * sc, 0f);
            addBoom(wx, wy, 180f * sc, 0xFFE1BEE7, 0.26f);
        } else if (id == Fx.HEAL) {
            addBoom(wx, wy, 140f * sc, 0xFF7CF5B0, 0.3f);
        } else if (id == Fx.CAST) {
            addBoom(wx, wy, 120f * sc, 0xFFFFC857, 0.22f);
        }
        if (sp.sparks > 0) spark(wx, wy, sp.color2, Math.max(2, (int) (sp.sparks * sc)));
    }

    float skDragLen() { return skillPtr >= 0 ? (float) Math.sqrt(skDragX * skDragX + skDragY * skDragY) : 0f; }

    float sumDragLen() { return sumPtr >= 0 ? (float) Math.sqrt(sumDragX * sumDragX + sumDragY * sumDragY) : 0f; }

    void drawZone(Canvas c, Snap sn) {
        float zx = sx(sn.zoneX), zy = sy(sn.zoneY);
        float rx = sn.zoneR * s, ry = sn.zoneR * s * TILT;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x224FD8FF);
        rect.set(zx - rx, zy - ry, zx + rx, zy + ry);
        c.drawOval(rect, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setColor(0xAA4FD8FF);
        c.drawOval(rect, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(0x66FFFFFF);
        rect.inset(6f, 6f);
        c.drawOval(rect, paint);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(12 * dp);
        text.setColor(0xAA9EE9FF);
        c.drawText("据点", zx, zy - ry - 8 * dp, text);
    }

    void drawPoison(Canvas c, Snap sn) {
        if (sn.mode == World.MODE_CAPTURE) { drawZone(c, sn); return; }
        if (sn.mode != World.MODE_POISON) return;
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

    /** 火焰法师留下的火场：glow=true 画地面光晕（在墙/草之下），false 画火舌（盖在草上） */
    void drawFires(Canvas c, Snap sn, boolean glow) {
        float t = (SystemClock.uptimeMillis() % 100000) / 1000f;
        for (int i = 0; i < sn.nF; i++) {
            float gx = sx(sn.fx[i]), gy = sy(sn.fy[i]);
            float rx = sn.fr[i] * s, ry = sn.fr[i] * s * TILT;
            float p = Math.max(0f, Math.min(1f, sn.fp[i]));
            float pulse = 0.88f + 0.12f * (float) Math.sin(t * 5.5f + i);

            if (sn.fr[i] < 0f) {
                // 酱汁 / 气味：一摊褐色的东西，踩上去黏脚。只在地面这一层画，
                // 不然第二遍（盖草那层）会把酱糊到人身上
                if (!glow) continue;
                float R = -sn.fr[i] * s;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((int) (70 + 40 * p) << 24 | 0xFF7B4A20);
                rect.set(gx - R * 1.06f, gy - R * 0.78f * TILT, gx + R * 1.06f, gy + R * 0.78f * TILT);
                c.drawOval(rect, paint);
                paint.setColor((int) (110 + 50 * p) << 24 | 0xFFA9762F);
                rect.set(gx - R * 0.72f, gy - R * 0.52f * TILT, gx + R * 0.72f, gy + R * 0.52f * TILT);
                c.drawOval(rect, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 1.6f * s));
                paint.setColor((int) (60 + 60 * p) << 24 | 0xFF5A3212);
                rect.set(gx - R, gy - R * 0.74f * TILT, gx + R, gy + R * 0.74f * TILT);
                c.drawOval(rect, paint);
                continue;
            }

            if (!glow) {
                // ---- 火舌 + 火星（画在草丛之上，保证看得见） ----
                paint.setStrokeCap(Paint.Cap.ROUND);
                int n = 11;
                for (int k = 0; k < n; k++) {
                    float a1 = (k * 2.399f) + t * 1.3f + i * 0.7f;
                    float rr1 = (0.15f + 0.72f * frand(i * 31 + k * 7)) * sn.fr[i];
                    float fx1 = sn.fx[i] + (float) Math.cos(a1) * rr1;
                    float fy1 = sn.fy[i] + (float) Math.sin(a1) * rr1 * 0.75f;
                    float flick = 0.55f + 0.45f * (float) Math.sin(t * 11f + k * 1.9f);
                    float h = (20f + 20f * frand(i * 17 + k * 13)) * s * flick;
                    paint.setStrokeWidth(Math.max(2f, 4.2f * s * flick));
                    paint.setColor(0xE6FF8A3D);
                    c.drawLine(sx(fx1), sy(fy1), sx(fx1), sy(fy1) - h, paint);
                    paint.setStrokeWidth(Math.max(1f, 2.2f * s * flick));
                    paint.setColor(0xFFFFE082);
                    c.drawLine(sx(fx1), sy(fy1), sx(fx1) - h * 0.12f, sy(fy1) - h * 0.62f, paint);
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
                paint.setStyle(Paint.Style.FILL);
                for (int k = 0; k < 5; k++) {
                    float ph = (t * (0.6f + 0.5f * frand(i * 7 + k)) + frand(i * 13 + k * 5)) % 1f;
                    float ex1 = sn.fx[i] + (frand(i * 23 + k * 3) - 0.5f) * sn.fr[i] * 1.1f;
                    float ey1 = sn.fy[i] - ph * 70f;
                    int al = (int) (200 * (1f - ph));
                    if (al <= 4) continue;
                    paint.setColor((al << 24) | 0xFFFFB74D);
                    c.drawCircle(sx(ex1), sy(ey1) - ph * 14f * s, Math.max(1f, 2f * s), paint);
                }
                continue;
            }

            // 从外到内三层光晕，越靠中心越亮
            paint.setStyle(Paint.Style.FILL);
            float[] rr = { 1.0f, 0.72f, 0.44f };
            int[] cc = { 0x33FF5722, 0x55FF7043, 0x88FFA726 };
            for (int k = 0; k < 3; k++) {
                paint.setColor(((int) ((cc[k] >>> 24) * p) << 24) | (cc[k] & 0xFFFFFF));
                rect.set(gx - rx * rr[k] * pulse, gy - ry * rr[k] * pulse,
                        gx + rx * rr[k] * pulse, gy + ry * rr[k] * pulse);
                c.drawOval(rect, paint);
            }

            // 边缘焦环
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 2.2f * s));
            paint.setColor(((int) (90 + 110 * p) << 24) | 0xFF7043);
            rect.set(gx - rx * pulse, gy - ry * pulse, gx + rx * pulse, gy + ry * pulse);
            c.drawOval(rect, paint);

        }
    }

    /** 狙击手瞄准线：虚线，遇墙截断 */
    void drawAimLine(Canvas c, Snap sn, int mi, float a) {
        if (mi < 0 || !sn.alive[mi]) return;
        int w = Math.abs(sn.weapon[mi]) % World.WEAPONS.length;
        if (w != World.W_SNIPER) return;
        float ang = sn.facing[mi];
        float x0 = predInit ? predX : interpX(mi, a, false);
        float y0 = predInit ? predY : interpY(mi, a, false);
        float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
        float max = Math.min(World.WEAPONS[w].range(), 1900f);
        float len = max;
        for (float t = 40f; t < max; t += 16f) {
            if (MapData.solid(x0 + dx * t, y0 + dy * t)) {
                len = t;
                break;
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, 1.7f * s));
        for (float t = 44f; t < len; t += 44f) {
            float t2 = Math.min(len, t + 26f);
            float k = 1f - t / Math.max(1f, len);
            int al = (int) (35 + 105 * k);
            paint.setColor((al << 24) | 0x80D8FF);
            c.drawLine(sx(x0 + dx * t), sy(y0 + dy * t),
                    sx(x0 + dx * t2), sy(y0 + dy * t2), paint);
        }
        // 末端小准星
        float ex = x0 + dx * len, ey = y0 + dy * len;
        paint.setStrokeWidth(Math.max(1.2f, 1.4f * s));
        paint.setColor(0x6680D8FF);
        c.drawCircle(sx(ex), sy(ey), 7 * s, paint);
    }

    void drawEntities(Canvas c, Snap sn, float a, float dt, int viewer) {
        // 排序：地面 y 小的先画（远 -> 近）。玩家 >=0，墙用 -(tileIndex+1) 编码
        int n = sn.n;
        int tx0 = Math.max(0, tileX0(viewX0()) - 1);
        int tx1 = Math.min(MapData.W - 1, tileX0(viewX1()) + 1);
        int ty0 = Math.max(0, tileY0(viewY0()) - 1);
        int ty1 = Math.min(MapData.H - 1, tileY0(viewY1()) + 2);
        int maxWalls = (tx1 - tx0 + 1) * (ty1 - ty0 + 1);
        int need = n + Math.max(0, maxWalls);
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
        byte[] tl = MapData.tile;
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int ti = ty * MapData.W + tx;
                if (tl[ti] != MapData.T_WALL) continue;
                order[m] = -(ti + 1);
                key[m] = ty * MapData.TILE - World.HALF + MapData.TILE * 0.5f;
                m++;
            }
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
            if (o >= 0) drawPlayer(c, sn, o, a, viewer);
            else drawWall(c, -o - 1);
        }
        drawPhantoms(c, sn);
        drawBullets(c, sn);
        drawLobs(c, sn, viewer, a);
        drawBooms(c, dt);
        drawGrass(c, sn, a, viewer);
        drawWaves(c, sn);      // 冲击波画在草上，保证推过去的时候看得见
        drawFx(c, dt);
    }

    /** 叮咚鸡虚影：半透明的黄色小音波影子，跟着主人跑 */
    void drawPhantoms(Canvas c, Snap sn) {
        if (sn.nPh <= 0) return;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < sn.nPh; i++) {
            float x = sx(sn.phX[i]);
            float y = sy(sn.phY[i]);
            float life = sn.phLife[i];
            float fade = Math.min(1f, Math.max(0f, life / 0.7f));
            float pulse = 0.9f + 0.10f * (float) Math.sin(now * 0.009f + i * 1.7f);
            y += (float) Math.sin(now * 0.005f + i) * 3 * s;
            float rr = World.PLAYER_R * s * 0.88f;
            int a = (int) (150 * fade);

            // 脚下一圈微光
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((a / 2) << 24 | 0x00FFF0A0);
            rect.set(x - rr * 1.2f, y - rr * 0.5f, x + rr * 1.2f, y + rr * 0.5f);
            c.drawOval(rect, paint);

            // 身体 + 头
            paint.setColor(a << 24 | 0x00FFF3C4);
            rect.set(x - rr * 0.72f, y - rr * 1.7f * pulse, x + rr * 0.72f, y);
            c.drawRoundRect(rect, rr * 0.5f, rr * 0.5f, paint);
            paint.setColor((int) (a * 1.15f) << 24 | 0x00FFFBE6);
            c.drawCircle(x, y - rr * 1.75f * pulse, rr * 0.6f, paint);

            // 两圈音波，说明是「声音的分身」
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, 1.8f * s));
            paint.setColor((int) (a * 0.8f) << 24 | 0x00FFE082);
            for (int k = 1; k <= 2; k++) {
                float rk = rr * (1.1f + 0.42f * k) * pulse;
                rect.set(x - rk, y - rk * TILT - rr * 0.9f, x + rk, y + rk * TILT - rr * 0.9f);
                c.drawOval(rect, paint);
            }
        }
    }

    /** 草丛盖在角色上面：里面的人被遮住，只有同块草丛 / 刚开枪时露出来 */
    void drawGrass(Canvas c, Snap sn, float a, int viewer) {
        int vPatch = -1;
        if (viewer >= 0 && viewer < sn.n) {
            float vx = sn.id[viewer] == myId && predInit ? predX : interpX(viewer, a, false);
            float vy = sn.id[viewer] == myId && predInit ? predY : interpY(viewer, a, false);
            vPatch = MapData.patchAt(vx, vy);
        }
        int tx0 = tileX0(viewX0()), tx1 = Math.min(MapData.W - 1, tileX0(viewX1()) + 1);
        int ty0 = tileY0(viewY0()), ty1 = Math.min(MapData.H - 1, tileY0(viewY1()) + 1);
        float ts = MapData.TILE * s;
        byte[] tl = MapData.tile;
        int[] pt = MapData.patch;

        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int ti = ty * MapData.W + tx;
                if (tl[ti] != MapData.T_GRASS) continue;
                boolean inside = vPatch >= 0 && pt[ti] == vPatch;
                float x0 = sx(tx * MapData.TILE - World.HALF);
                float y0 = sy(ty * MapData.TILE - World.HALF);
                float x1 = x0 + ts, y1 = y0 + ts * TILT;

                paint.setStyle(Paint.Style.FILL);
                paint.setColor(inside ? 0x661B3A26 : 0xC01B3A26);
                c.drawRect(x0, y0, x1, y1, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.2f, 1.6f * s));
                paint.setColor(inside ? 0xAA2E6B3C : 0xDD3E8A4E);
                for (int k = 0; k < 4; k++) {
                    float r1 = frand(ti * 31 + k * 7);
                    float r2 = frand(ti * 17 + k * 13);
                    float r3 = frand(ti * 7 + k * 29);
                    float bx = x0 + (0.15f + 0.7f * r1) * ts;
                    float by = y0 + (0.3f + 0.6f * r2) * ts * TILT;
                    float hgt = (9 + r3 * 12) * s;
                    c.drawLine(bx, by, bx + (r1 - 0.5f) * 6 * s, by - hgt, paint);
                }
            }
        }
    }

    float frand(int seed) {
        int x = seed * 1103515245 + 12345;
        x = (x >>> 16) & 0x7FFF;
        return x / 32767f;
    }

    /** 一格墙：顶面 + 正面，正好是一格的大小 */
    void drawWall(Canvas c, int ti) {
        int tx = ti % MapData.W, ty = ti / MapData.W;
        float wx0 = tx * MapData.TILE - World.HALF;
        float wy0 = ty * MapData.TILE - World.HALF;
        float x0 = sx(wx0), x1 = sx(wx0 + MapData.TILE);
        float y0 = sy(wy0), y1 = sy(wy0 + MapData.TILE);
        float hgt = (58 + ((tx * 7 + ty * 13) % 3) * 10) * s;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55000000);
        rect.set(x0 + 3, y1 - hgt + 8, x1 + 3, y1 + 8);
        c.drawRect(rect, paint);
        // 正面
        paint.setColor(0xFF2B3946);
        c.drawRect(x0, y1 - hgt, x1, y1, paint);
        // 顶面
        paint.setColor(0xFF46596C);
        c.drawRect(x0, y0 - hgt, x1, y1 - hgt, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 1.1f * s));
        paint.setColor(0x44FFFFFF);
        c.drawRect(x0, y0 - hgt, x1, y1 - hgt, paint);
        paint.setColor(0x33000000);
        c.drawLine(x0, y1 - hgt, x1, y1 - hgt, paint);
    }

    void drawPlayer(Canvas c, Snap sn, int i, float a, int viewer) {
        boolean own = sn.id[i] == myId;
        float x = interpX(i, a, false);
        float y = interpY(i, a, false);
        if (!own && viewer >= 0 && viewer < sn.n && !own && !sn.reveal[i]) {
            int tg = MapData.patchAt(x, y);
            if (tg >= 0) {
                float vx = sn.id[viewer] == myId && predInit ? predX : interpX(viewer, a, false);
                float vy = sn.id[viewer] == myId && predInit ? predY : interpY(viewer, a, false);
                if (MapData.patchAt(vx, vy) != tg) return;
            }
        }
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
        int kind = Math.abs(sn.weapon[i]) % World.WEAPONS.length;
        float bodyW = kind == World.W_SNIPER ? 0.72f : kind == World.W_GRENADE ? 1.12f
                : kind == World.W_SHOTGUN ? 1.04f : kind == World.W_FROG ? 1.26f
                : kind == World.W_FLAME ? 0.94f : 0.9f;
        float bh = 66 * s * (kind == World.W_SNIPER ? 1.10f : kind == World.W_GRENADE ? 0.94f
                : kind == World.W_FROG ? 0.80f : 1f);

        // 起飞：整个人抬起来一点，影子缩小，看得出「飞在天上」
        float fly = sn.fly[i] && alive ? 1f : 0f;
        float lift = fly * (rr * 0.95f + (float) Math.sin(SystemClock.uptimeMillis() * 0.006f) * rr * 0.12f);

        // 影子
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fly > 0f ? 0x44000000 : 0x66000000);
        float shr = fly > 0f ? 0.72f : 1f;
        rect.set(pxs - rr * 1.15f * shr, pys - rr * 0.62f * shr,
                pxs + rr * 1.15f * shr, pys + rr * 0.62f * shr);
        c.drawOval(rect, paint);
        pys -= lift;

        if (alive && own) {
            // 自己的朝向指示：脚下一小段弧光，避免抢戏
            float ang = sn.facing[i];
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 3.0f * s));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(withAlpha(col, 0xCC));
            rect.set(pxs - rr * 1.55f, pys - rr * 1.0f, pxs + rr * 1.55f, pys + rr * 1.0f);
            c.drawArc(rect, (float) Math.toDegrees(ang) - 26f, 52f, false, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }

        // 前摇进度圈 / 蓄力圈（画在脚下，别挡脸）
        float castK = sn.cast[i];
        if (alive && castK > 0.01f) {
            float p0 = Math.min(1f, Math.max(0f, castK));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 3f * s));
            paint.setColor(withAlpha(col, 0xDD));
            rect.set(pxs - rr * 1.35f, pys - rr * 1.35f * TILT,
                    pxs + rr * 1.35f, pys + rr * 1.35f * TILT);
            c.drawArc(rect, -90f, 360f * (1f - p0), false, paint);
        }
        float chgK = sn.charge[i];
        if (alive && chgK > 0.02f) {
            float pulse = 1f + 0.10f * (float) Math.sin(SystemClock.uptimeMillis() * 0.012f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((int) (60 + 130 * chgK) << 24 | 0xFFFFD54F);
            c.drawCircle(pxs, pys - rr * 0.5f, rr * (0.9f + 0.9f * chgK) * pulse, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 3.2f * s));
            paint.setColor(0xFFFFF59D);
            rect.set(pxs - rr * 1.5f, pys - rr * 1.5f * TILT,
                    pxs + rr * 1.5f, pys + rr * 1.5f * TILT);
            c.drawArc(rect, -90f, 360f * chgK, false, paint);
        }

        // 身体
        int bodyCol = alive ? col : 0xFF4A4F57;
        if (World.isMeme(kind)) {
            float grow = 1f;
            if (kind == World.W_FISH) {
                // 白色临时血越多，整条鱼越大；没有临时血时回到正常大小
                grow = 1f + 0.55f * Math.min(1f, Math.max(0f, sn.tempHp[i]) / 40f);
            }
            drawMemeSprite(c, kind, pxs, pys, rr, alive, sn.facing[i], grow);
            if (kind == World.W_FISH && alive) drawFishWeapon(c, sn, i, pxs, pys, rr);
        } else {
            paint.setStyle(Paint.Style.FILL);
            rect.set(pxs - rr * 0.86f * bodyW, pys - bh, pxs + rr * 0.86f * bodyW, pys);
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
        }

        // 武器（不同角色外形不同）
        drawWeapon(c, sn.weapon[i], pxs, pys, sn.facing[i], rr, alive);

        // 名字 / 血条
        float top = pys - bh - rr * 0.9f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xAA000000);
        c.drawRect(pxs - rr * 0.95f, top + 1, pxs + rr * 0.95f, top + 6 * dp, paint);
        paint.setColor(alive ? 0xFF3DDC84 : 0xFF666666);
        float mhp = sn.dummy[i] ? 300f : 100f;
        c.drawRect(pxs - rr * 0.95f, top + 1, pxs - rr * 0.95f + rr * 1.9f * Math.min(1f, sn.hp[i] / mhp), top + 6 * dp, paint);

        text.setTextSize(12 * dp);
        text.setColor(own ? 0xFFFFFFFF : 0xFFDCE3EA);
        String nm = sn.name[i] == null ? "" : sn.name[i];
        c.drawText(nm, pxs, top - 6 * dp, text);

        // 印记层数 / 击晕
        if (alive && sn.mark[i] > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFD54F);
            int mk = Math.min(3, sn.mark[i]);
            for (int k = 0; k < mk; k++) {
                float mx = pxs + (k - (mk - 1) / 2f) * (11 * dp);
                float myy = top - 20 * dp;
                path.reset();
                path.moveTo(mx, myy - 5 * dp);
                path.lineTo(mx + 4 * dp, myy);
                path.lineTo(mx, myy + 5 * dp);
                path.lineTo(mx - 4 * dp, myy);
                path.close();
                c.drawPath(path, paint);
            }
        }
        if (alive && sn.stun[i] > 0f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 2f * s));
            paint.setColor(0xFFFFF176);
            float t = (SystemClock.uptimeMillis() % 1000) / 1000f;
            for (int k = 0; k < 3; k++) {
                float aa = t * 6.28f + k * 2.09f;
                float cx1 = pxs + (float) Math.cos(aa) * rr * 1.1f;
                float cy1 = top - 26 * dp + (float) Math.sin(aa) * 5 * dp;
                c.drawCircle(cx1, cy1, 3 * dp, paint);
            }
        }

        // 缴械：头上一圈灰色锁链 + 小字，自己也能一眼看到「能打了」
        if (alive && sn.disarm[i] > 0f) {
            float t = (SystemClock.uptimeMillis() % 1800) / 1800f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 2.2f * s));
            paint.setColor(0xAA9E9E9E);
            rect.set(pxs - rr * 1.25f, top - 30 * dp - rr * 0.55f * TILT,
                    pxs + rr * 1.25f, top - 30 * dp + rr * 0.55f * TILT);
            c.drawArc(rect, t * 360f, 250f, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFCFCFCF);
            c.drawCircle(pxs + (float) Math.cos(t * 6.283f) * rr * 1.25f,
                    top - 30 * dp + (float) Math.sin(t * 6.283f) * rr * 0.55f * TILT,
                    3 * dp, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(11 * dp);
            text.setColor(0xFFBDBDBD);
            c.drawText("缴械", pxs, top - 38 * dp, text);
        }

        // 受击白闪（叠加混合，盖在立绘上）
        if (alive && i < hitFlashArr.length && hitFlashArr[i] > 0.01f) {
            float hk = hitFlashArr[i] / 0.14f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(((int) (170 * hk) << 24) | 0xFFFFFF);
            paint.setXfermode(ADD_MODE);
            c.drawCircle(pxs, pys - rr * 1.35f, rr * 1.45f, paint);
            paint.setXfermode(null);
        }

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

    /** 榴弹落点警示 + 空中弹体 + 自己瞄准时的落点预览 */
    /** 梗角色：整张抠好的贴图当立牌，带一点点呼吸 */
    /** 大肥鱼手里的咸鱼：平时挂在右手边，蓄力变大，挥砍时绕身转一圈 */
    void drawFishWeapon(Canvas c, Snap sn, int i, float pxs, float pys, float rr) {
        if (fishBmp == null || fishBmp.isRecycled()) return;
        float chg = sn.charge[i];
        float st = sn.swingT[i], sm = sn.swingMax[i];
        float base = sn.facing[i];
        float fw, fh, cx, cy, deg;
        paint.setAlpha(255);
        paint.setFilterBitmap(false);
        if (st > 0.01f && sm > 0.01f) {
            float k = 1f - st / sm;                     // 0 → 1 挥砍进度
            float ang = base - 1.15f + 2.30f * k;       // 从身后抡到身前
            float rad = rr * (1.2f + 0.35f * k);
            cx = pxs + (float) Math.cos(ang) * rad;
            cy = pys + (float) Math.sin(ang) * rad * TILT - rr * 0.30f;
            float sc = 1.10f + 0.55f * (sn.swingCh[i] / 100f);
            fw = rr * 2.9f * sc;
            deg = screenDeg(ang);
        } else {
            float side = base + 2.55f * (Math.cos(base) > 0 ? 1f : -1f);
            float rad = rr * 0.95f;
            cx = pxs + (float) Math.cos(side) * rad;
            cy = pys + rr * 0.15f + (float) Math.sin(side) * rad * TILT;
            fw = rr * (1.55f + 1.25f * chg);
            deg = screenDeg(side) + 8f;
        }
        fh = fw * fishBmp.getHeight() / fishBmp.getWidth();
        if (st > 0.01f && sm > 0.01f) {
            // 挥砍拖影
            for (int g = 2; g >= 1; g--) {
                float kk = 1f - st / sm;
                float ag = base - 1.15f + 2.30f * Math.max(0f, kk - g * 0.09f);
                float gw = rr * (1.2f + 0.35f * Math.max(0f, kk - g * 0.09f));
                float gx = pxs + (float) Math.cos(ag) * gw;
                float gy = pys + (float) Math.sin(ag) * gw * TILT - rr * 0.30f;
                paint.setAlpha(g == 2 ? 60 : 110);
                c.save();
                c.rotate(screenDeg(ag), gx, gy);
                rect.set(gx - fw / 2f, gy - fh / 2f, gx + fw / 2f, gy + fh / 2f);
                c.drawBitmap(fishBmp, null, rect, paint);
                c.restore();
            }
            paint.setAlpha(255);
        }
        c.save();
        c.rotate(deg, cx, cy);
        rect.set(cx - fw / 2f, cy - fh / 2f, cx + fw / 2f, cy + fh / 2f);
        c.drawBitmap(fishBmp, null, rect, paint);
        c.restore();
    }

    void drawMemeSprite(Canvas c, int kind, float pxs, float pys, float rr,
                        boolean alive, float facing) {
        drawMemeSprite(c, kind, pxs, pys, rr, alive, facing, 1f);
    }

    void drawMemeSprite(Canvas c, int kind, float pxs, float pys, float rr,
                        boolean alive, float facing, float grow) {
        int idx = World.memeIndex(kind);
        if (idx < 0 || idx >= memeBmp.length) return;
        Bitmap bm = memeBmp[idx];
        if (bm == null || bm.isRecycled()) return;
        float factor = kind == World.W_SAUCE ? 2.6f : 3.35f;   // 酱板鸭是趴着的，别顶太高
        float th = rr * factor * Math.max(0.4f, grow);
        float tw = th * bm.getWidth() / bm.getHeight();
        float bob = (float) Math.sin(SystemClock.uptimeMillis() * 0.004f + kind) * rr * 0.05f;
        float left = pxs - tw / 2f;
        float top = pys - th * 0.94f + bob;
        rect.set(left, top, left + tw, top + th);
        paint.setAlpha(alive ? 255 : 120);
        paint.setFilterBitmap(true);
        if (Math.cos(facing) > 0.15f) {
            c.save();
            c.scale(-1f, 1f, pxs, 0f);
            c.drawBitmap(bm, null, rect, paint);
            c.restore();
        } else {
            c.drawBitmap(bm, null, rect, paint);
        }
        paint.setAlpha(255);
    }

    void drawLobs(Canvas c, Snap sn, int viewer, float a) {
        float ar = World.WEAPONS[World.W_GRENADE].aoeR;
        for (int i = 0; i < sn.nG; i++) {
            float tx = sn.gtx[i], ty = sn.gty[i];
            float p = sn.gp[i];
            float rx = ar * s, ry = ar * s * TILT;
            float gx = sx(tx), gy = sy(ty);
            // 落点范围
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x2EFFB74D);
            rect.set(gx - rx, gy - ry, gx + rx, gy + ry);
            c.drawOval(rect, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, (2.5f + 2.5f * p) * s));
            paint.setColor(0xFFFFC46B);
            c.drawOval(rect, paint);
            // 收缩的倒计时圈
            float k = 0.15f + 0.85f * p;
            rect.set(gx - rx * k, gy - ry * k, gx + rx * k, gy + ry * k);
            paint.setStrokeWidth(Math.max(1.5f, 2.5f * s));
            paint.setColor(0xCCFFF3C4);
            c.drawOval(rect, paint);
            // 空中的弹体
            float hgt = (float) Math.sin(Math.PI * Math.min(1f, p)) * 170f * s;
            float bx = sx(sn.gx[i]), by = sy(sn.gy[i]);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33000000);
            c.drawOval(bx - 9 * s, by - 4 * s, bx + 9 * s, by + 4 * s, paint);
            paint.setColor(0xFFDCEDC8);
            c.drawCircle(bx, by - hgt, 7 * s, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(0xFF33691E);
            c.drawCircle(bx, by - hgt, 7 * s, paint);
        }

        // 自己拿榴弹瞄准时的落点预览
        int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        if (mi >= 0 && aimPtr >= 0 && sn.alive[mi]
                && Math.abs(sn.weapon[mi]) % World.WEAPONS.length == World.W_GRENADE) {
            float mag = Math.min(1f, (float) Math.sqrt(in.ax * in.ax + in.ay * in.ay));
            float dist = World.LOB_MIN + (World.LOB_MAX - World.LOB_MIN) * mag;
            float tx = predX + (float) Math.cos(sn.facing[mi]) * dist;
            float ty = predY + (float) Math.sin(sn.facing[mi]) * dist;
            float rx = ar * s, ry = ar * s * TILT;
            float gx = sx(tx), gy = sy(ty);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 2f * s));
            paint.setColor(0x88A5D6A7);
            for (int k = 0; k < 12; k += 2) {
                rect.set(gx - rx, gy - ry, gx + rx, gy + ry);
                c.drawArc(rect, k * 30, 15, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33A5D6A7);
            c.drawCircle(gx, gy, 4 * s, paint);
            // 投掷线
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0x33A5D6A7);
            c.drawLine(sx(predX), sy(predY), gx, gy, paint);
        }
    }

    // ---- 冲击环 / 焦痕 / 粒子基础件 ----
    final float[] boomX = new float[16], boomY = new float[16];
    final float[] boomT = new float[16], boomR = new float[16], boomDur = new float[16];
    final int[] boomC = new int[16];
    int boomN;

    void addBoom(float x, float y, float r) {
        addBoom(x, y, r, 0xFFA5D6A7, 0.42f);
    }

    void addBoom(float x, float y, float r, int color) {
        addBoom(x, y, r, color, 0.42f);
    }

    void addBoom(float x, float y, float r, int color, float dur) {
        if (boomN >= boomX.length) return;
        boomX[boomN] = x;
        boomY[boomN] = y;
        boomT[boomN] = dur;
        boomDur[boomN] = dur;
        boomR[boomN] = r;
        boomC[boomN] = color;
        boomN++;
    }

    float distSq(float x0, float y0, float x1, float y1) {
        float dx = x1 - x0, dy = y1 - y0;
        return dx * dx + dy * dy;
    }

    /** 奶蛙冲击波：一道横向的能量墙往前推，带几道渐隐的残影 */
    void drawWaves(Canvas c, Snap sn) {
        for (int i = 0; i < sn.nW; i++) {
            float ang = sn.wang[i];
            float cx0 = sn.wwx[i], cy0 = sn.wwy[i];
            float dist = sn.wdist[i];
            float halfW = sn.whalf[i];
            float reach = Math.max(1f, sn.wreach[i]);
            float cx = (float) Math.cos(ang), cy = (float) Math.sin(ang);
            float px = -cy, py = cx;          // 垂直方向（波墙的横向）
            float fade = Math.max(0.15f, 1f - dist / reach);

            // 后面几道残影
            for (int k = 3; k >= 1; k--) {
                float d0 = Math.max(0f, dist - k * 34f);
                float w0 = halfW * (1f + k * 0.10f);
                int al = (int) ((46 - k * 11) * fade);
                if (al <= 0) continue;
                path.reset();
                path.moveTo(sx(cx0 + cx * d0 + px * w0), sy(cy0 + cy * d0 + py * w0));
                path.lineTo(sx(cx0 + cx * (d0 + 14) + px * w0), sy(cy0 + cy * (d0 + 14) + py * w0));
                path.lineTo(sx(cx0 + cx * (d0 + 14) - px * w0), sy(cy0 + cy * (d0 + 14) - py * w0));
                path.lineTo(sx(cx0 + cx * d0 - px * w0), sy(cy0 + cy * d0 - py * w0));
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((al << 24) | 0xFFE082);
                c.drawPath(path, paint);
            }

            // 主波墙：外层亮黄 + 内芯近白，两层叠出厚度
            float[] offs = {0f, 9f};
            int[] cols = {0xB3FFD54F, 0xE6FFFDE7};
            float[] widths = {1f, 0.66f};
            for (int k = 0; k < 2; k++) {
                float w0 = halfW * widths[k];
                float d0 = dist + offs[k];
                path.reset();
                path.moveTo(sx(cx0 + cx * d0 + px * w0), sy(cy0 + cy * d0 + py * w0));
                path.lineTo(sx(cx0 + cx * (d0 + 11) + px * w0), sy(cy0 + cy * (d0 + 11) + py * w0));
                path.lineTo(sx(cx0 + cx * (d0 + 11) - px * w0), sy(cy0 + cy * (d0 + 11) - py * w0));
                path.lineTo(sx(cx0 + cx * d0 - px * w0), sy(cy0 + cy * d0 - py * w0));
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(cols[k]);
                c.drawPath(path, paint);
            }

            // 波头两端的气泡
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99FFF59D);
            for (int k = -1; k <= 1; k += 2) {
                float ex = cx0 + cx * dist + px * halfW * k;
                float ey = cy0 + cy * dist + py * halfW * k;
                c.drawCircle(sx(ex), sy(ey), 7 * s * fade + 3 * s, paint);
            }
        }
    }

    /** 冲击环：外环扩散 + 内环余波 + 中心闪光 */
    void drawBooms(Canvas c, float dt) {
        for (int i = boomN - 1; i >= 0; i--) {
            boomT[i] -= dt;
            if (boomT[i] <= 0) {
                boomN--;
                boomX[i] = boomX[boomN];
                boomY[i] = boomY[boomN];
                boomT[i] = boomT[boomN];
                boomR[i] = boomR[boomN];
                boomC[i] = boomC[boomN];
                boomDur[i] = boomDur[boomN];
                continue;
            }
            float dur = Math.max(0.08f, boomDur[i]);
            float k = 1f - boomT[i] / dur;
            float cx = sx(boomX[i]), cy = sy(boomY[i]);
            int col = boomC[i] & 0xFFFFFF;

            float rr2 = boomR[i] * (0.30f + 0.70f * k) * s;
            int alpha = (int) (215 * (1f - k));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 4.2f * s * (1f - k * 0.6f)));
            paint.setColor((alpha << 24) | col);
            rect.set(cx - rr2, cy - rr2 * TILT, cx + rr2, cy + rr2 * TILT);
            c.drawOval(rect, paint);

            float k2 = Math.max(0f, k - 0.12f);
            float rr3 = boomR[i] * (0.16f + 0.52f * k2) * s;
            paint.setStrokeWidth(Math.max(1.2f, 2.4f * s));
            paint.setColor(((int) (150 * (1f - k)) << 24) | col);
            rect.set(cx - rr3, cy - rr3 * TILT, cx + rr3, cy + rr3 * TILT);
            c.drawOval(rect, paint);

            if (k < 0.5f) {
                float f = 1f - k / 0.5f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(((int) (130 * f) << 24) | 0xFFFFE0B2);
                float fr = boomR[i] * (0.45f - 0.25f * k) * s;
                rect.set(cx - fr, cy - fr * TILT, cx + fr, cy + fr * TILT);
                c.drawOval(rect, paint);
            }
        }
    }

    // ---- 爆炸焦痕 ----
    final float[] scorX = new float[10], scorY = new float[10], scorR = new float[10], scorT = new float[10];
    int scorN;

    void scorch(float x, float y, float r) {
        int i;
        if (scorN < scorX.length) i = scorN++;
        else i = 0;
        scorX[i] = x;
        scorY[i] = y;
        scorR[i] = r;
        scorT[i] = 2.4f;
    }

    void drawScorch(Canvas c, float dt) {
        for (int i = scorN - 1; i >= 0; i--) {
            scorT[i] -= dt;
            if (scorT[i] <= 0) {
                scorN--;
                if (i != scorN) {
                    scorX[i] = scorX[scorN];
                    scorY[i] = scorY[scorN];
                    scorR[i] = scorR[scorN];
                    scorT[i] = scorT[scorN];
                }
                continue;
            }
            float k = scorT[i] / 2.4f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(((int) (95 * k) << 24) | 0x120A06);
            rect.set(sx(scorX[i]) - scorR[i] * s, sy(scorY[i]) - scorR[i] * s * TILT,
                    sx(scorX[i]) + scorR[i] * s, sy(scorY[i]) + scorR[i] * s * TILT);
            c.drawOval(rect, paint);
        }
    }

    /** 手柄震动（没有音效，全靠这一下） */
    void buzz(int ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) getContext()
                    .getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        } catch (Throwable ignored) {
        }
    }

    /** 手里的武器：不同类型的轮廓一眼能分出来 */
    void drawWeapon(Canvas c, int kind, float pxs, float pys, float ang, float rr, boolean alive) {
        if (!alive) return;
        kind = Math.abs(kind) % World.WEAPONS.length;
        float cxs = pxs + (float) Math.cos(ang) * rr * 0.42f;
        float cys = pys - rr * 1.62f + (float) Math.sin(ang) * rr * 0.30f;
        float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang) * TILT;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < 0.01f) return;
        dx /= l;
        dy /= l;

        float len, thick;
        int metal = 0xFF313B47;
        int tipCol;
        if (World.isMeme(kind)) return;         // 梗角色贴图里自带宽窄，不再画枪
        if (kind == World.W_FROG) return;      // 奶蛙不放枪，靠嘴
        if (kind == World.W_FLAME || kind == World.W_PRIEST) {
            // 法杖 + 顶端宝珠
            len = rr * 1.5f; thick = rr * 0.15f;
            tipCol = kind == World.W_FLAME ? 0xFFFF7043 : 0xFFFFD54F;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(thick);
            paint.setColor(0xFF4E4034);
            c.drawLine(cxs, cys, cxs + dx * len, cys + dy * len, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33FFE0B2);
            c.drawCircle(cxs + dx * len, cys + dy * len, rr * 0.42f, paint);
            paint.setColor(tipCol);
            c.drawCircle(cxs + dx * len, cys + dy * len, rr * 0.22f, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
            return;
        }
        if (kind == World.W_SNIPER) {
            len = rr * 1.9f; thick = rr * 0.17f; tipCol = 0xFF80D8FF;
        } else if (kind == World.W_SHOTGUN) {
            len = rr * 1.05f; thick = rr * 0.36f; tipCol = 0xFFFFAB91;
        } else if (kind == World.W_GRENADE) {
            len = rr * 0.95f; thick = rr * 0.46f; tipCol = 0xFFA5D6A7;
        } else {
            len = rr * 1.35f; thick = rr * 0.24f; tipCol = 0xFFFFE082;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(thick);
        paint.setColor(metal);
        c.drawLine(cxs, cys, cxs + dx * len, cys + dy * len, paint);
        paint.setStrokeWidth(Math.max(2f, 2f * s));
        paint.setColor(tipCol);
        c.drawLine(cxs + dx * len * 0.62f, cys + dy * len * 0.62f,
                cxs + dx * len, cys + dy * len, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    void drawBullets(Canvas c, Snap sn) {
        float now = (SystemClock.uptimeMillis() % 2000) / 1000f;
        for (int i = 0; i < sn.nb; i++) {
            int kind = Math.abs(sn.bkind[i]) % World.WEAPONS.length;
            float x = sx(sn.bx[i]), y = sy(sn.by[i]);
            float vx = sn.bvx[i] * s, vy = sn.bvy[i] * s * TILT;
            float l = (float) Math.sqrt(vx * vx + vy * vy);
            float ux = l > 1 ? vx / l : 1f, uy = l > 1 ? vy / l : 0f;
            float ph = now + i * 0.37f;

            if (kind == World.W_BALL) {
                // 篮球：橙皮 + 两道黑缝 + 拖尾
                float rad = 7.2f * s;
                if (l > 1) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(5f * s);
                    paint.setColor(0x33FF9800);
                    c.drawLine(x - vx * 0.02f, y - vy * 0.02f, x, y, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFD97706);
                c.drawCircle(x, y, rad, paint);
                paint.setColor(0xFFFBBF24);
                c.drawCircle(x - rad * 0.22f, y - rad * 0.22f, rad * 0.62f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 1.6f * s));
                paint.setColor(0xCC3A1D05);
                c.drawCircle(x, y, rad, paint);
                c.save();
                c.rotate((float) Math.toDegrees(Math.atan2(uy, ux)), x, y);
                c.drawLine(x - rad, y, x + rad, y, paint);
                c.drawLine(x, y - rad, x, y + rad, paint);
                c.restore();
                continue;
            }

            if (kind == World.W_SAUCE) {
                // 油：一串沿飞行方向的褐色油珠，看着像喷出去的
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                for (int k = 0; k < 3; k++) {
                    float t0 = k * 0.30f;
                    float px0 = x - ux * (10 + 14 * k) * s, py0 = y - uy * (10 + 14 * k) * s;
                    paint.setStrokeWidth((5.5f - k) * s);
                    paint.setColor(k == 0 ? 0xCC8B5A2B : k == 1 ? 0x998B5A2B : 0x558B5A2B);
                    c.drawLine(px0, py0, px0 - ux * 8 * s, py0 - uy * 8 * s, paint);
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xDDC08552);
                c.drawCircle(x, y, 4.6f * s, paint);
                continue;
            }

            if (kind >= World.W_SAUCE) {
                // 蒜头弹：白蒜绿苗；哈气：一团白雾；叮咚：黄音波条
                int core = kind == World.W_GARLIC ? 0xFFE8F5C8
                        : kind == World.W_HAJIMI ? 0xFFFFF3E0
                        : kind == World.W_PING ? 0xFFFFF59D
                        : kind == World.W_PENGUIN ? 0xFFB3E5FC : 0xFFFFE0B2;
                float rad = (kind == World.W_GARLIC ? 5.0f : 4.2f) * s;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((core & 0x00FFFFFF) | 0x33000000);
                c.drawCircle(x, y, rad * 2.2f, paint);
                paint.setColor(core);
                c.drawCircle(x, y, rad, paint);
                if (kind == World.W_PING) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1.5f, 2f * s));
                    paint.setColor(0xAAFFF59D);
                    c.save();
                    c.rotate((float) Math.toDegrees(Math.atan2(uy, ux)), x, y);
                    for (int k = 1; k <= 2; k++) {
                        c.drawArc(x - rad * 3f * k, y - rad * 1.6f * k,
                                x + rad * 3f * k, y + rad * 1.6f * k, -70f, 140f, false, paint);
                    }
                    c.restore();
                } else if (kind == World.W_GARLIC) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1f, 1.5f * s));
                    paint.setColor(0xFF7CB342);
                    c.drawLine(x, y - rad, x, y - rad * 2.1f, paint);
                }
                continue;
            }

            if (kind == World.W_FLAME) {
                // 火球：外焰橙红 → 内焰亮黄 → 白热核心，后面拖一串火舌
                float pulse = 1f + 0.14f * (float) Math.sin(ph * 17f);
                float rad = 6.4f * s * pulse;
                for (int k = 3; k >= 1; k--) {
                    float d = k * 13f * s;
                    float rr2 = rad * (1f - k * 0.18f);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor((int) (70 - k * 18) << 24 | 0xFFFF7043);
                    c.drawCircle(x - ux * d, y - uy * d, rr2 * 1.25f, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x55FF7043);
                c.drawCircle(x, y, rad * 2.5f, paint);
                paint.setColor(0xCCFF9800);
                c.drawCircle(x, y, rad * 1.55f, paint);
                paint.setColor(0xFFFFE082);
                c.drawCircle(x, y, rad, paint);
                paint.setColor(0xFFFFFDE7);
                c.drawCircle(x - ux * rad * 0.28f, y - uy * rad * 0.28f, rad * 0.45f, paint);
                continue;
            }

            if (kind == World.W_PRIEST) {
                // 圣光弹：只有光，没有实体 —— 白金色光球 + 十字光芒
                float spin = ph * 90f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x33FFD54F);
                c.drawCircle(x, y, 15 * s, paint);
                paint.setColor(0x66FFF59D);
                c.drawCircle(x, y, 8 * s, paint);
                paint.setColor(0xFFFFFDE7);
                c.drawCircle(x, y, 4.2f * s, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.2f, 1.6f * s));
                paint.setColor(0x99FFE082);
                c.save();
                c.rotate(spin, x, y);
                c.drawLine(x - 13 * s, y, x + 13 * s, y, paint);
                c.drawLine(x, y - 13 * s, x, y + 13 * s, paint);
                c.restore();
                // 拖尾
                if (l > 1) {
                    paint.setColor(0x44FFF9C4);
                    paint.setStrokeWidth(3f * s);
                    c.drawLine(x - ux * 26 * s, y - uy * 26 * s, x, y, paint);
                }
                continue;
            }

            int core;
            float rad;
            float trailK;
            if (kind == World.W_SNIPER) {
                core = 0xFFB3E5FC; rad = 4.2f; trailK = 0.055f;
            } else if (kind == World.W_SHOTGUN) {
                core = 0xFFFFCCBC; rad = 3.4f; trailK = 0.016f;
            } else if (kind == World.W_GRENADE) {
                core = 0xFFDCEDC8; rad = 7.5f; trailK = 0.018f;
            } else {
                core = 0xFFFFF3C4; rad = 4.6f; trailK = 0.022f;
            }
            int glow = (core & 0x00FFFFFF) | 0x33000000;
            if (l > 1) {
                paint.setStrokeWidth(kind == World.W_SNIPER ? 2.5f : 4f * s);
                paint.setColor(glow);
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(x - vx * trailK, y - vy * trailK, x, y, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(glow);
            c.drawCircle(x, y, rad * s * (kind == World.W_GRENADE ? 2.4f : 2.1f), paint);
            paint.setColor(core);
            c.drawCircle(x, y, rad * s, paint);
            if (kind == World.W_GRENADE) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2f);
                paint.setColor(0xAA33691E);
                c.drawCircle(x, y, rad * s, paint);
            }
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

    void drawArcs(Canvas c, Snap sn) {
        for (int i = 0; i < sn.nA; i++) {
            float life = 0.35f;
            float k = Math.min(1f, sn.aT[i] / life);
            float grow = 0.55f + 0.45f * k;
            float rx = sn.aR[i] * s * grow, ry = sn.aR[i] * s * TILT * grow;
            float cxp = sx(sn.aX[i]), cyp = sy(sn.aY[i]);
            int al = (int) (150 * (1f - k));
            rect.set(cxp - rx, cyp - ry, cxp + rx, cyp + ry);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((al << 24) | 0xFFD0A0);
            c.drawArc(rect, sn.aAng[i] - sn.aHalf[i], sn.aHalf[i] * 2f, true, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setColor(((al + 60) << 24) | 0xFFF0D8);
            c.drawArc(rect, sn.aAng[i] - sn.aHalf[i], sn.aHalf[i] * 2f, true, paint);
        }
    }

    void drawDamageNums(Canvas c, float dt) {
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = dnN - 1; i >= 0; i--) {
            dnLife[i] -= dt;
            if (dnLife[i] <= 0f) {
                dnN--;
                dnX[i] = dnX[dnN]; dnY[i] = dnY[dnN];
                dnLife[i] = dnLife[dnN]; dnVal[i] = dnVal[dnN]; dnCol[i] = dnCol[dnN];
                continue;
            }
            dnY[i] -= 42f * dt;
            float k = Math.min(1f, dnLife[i] / 0.55f);
            int al = (int) (255 * k);
            int v = Math.abs(dnVal[i]);
            text.setTextSize((15 + Math.min(9, v / 6)) * dp);
            text.setColor((al << 24) | (dnCol[i] & 0xFFFFFF));
            c.drawText((dnVal[i] < 0 ? "+" : "") + v, sx(dnX[i]), sy(dnY[i]), text);
        }
    }

    int capMine = 0, capBest = -1;
    float capPulse;
    final int[] capIdx = new int[Proto.MAXP];

    /** 据点争夺（单人）：自己的分 + 右侧按攒分排行 */
    /** 小地图外框（右上角），据点排行要靠它让位 */
    void miniRect(RectF out) {
        float size = 88 * dp, m = 12 * dp;
        out.set(w - size - m, m, w - m, m + size);
    }

    void ensureMiniMap(int ver) {
        if (miniBmp != null && miniVer == ver) return;
        int W = MapData.W, H = MapData.H;
        if (miniBmp == null) miniBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        int[] px = new int[W * H];
        byte[] t = MapData.tile;
        for (int i = 0; i < t.length && i < px.length; i++) {
            int c;
            switch (t[i]) {
                case MapData.T_GRASS: c = 0xFF24422D; break;
                case MapData.T_WATER: c = 0xFF1B4257; break;
                case MapData.T_WALL: c = 0xFF4A5A63; break;
                default: c = 0xFF17222B;
            }
            px[i] = c;
        }
        miniBmp.setPixels(px, 0, W, 0, 0, W, H);
        miniVer = ver;
    }

    /** 小地图：地图底图 + 毒圈/据点圈 + 所有人（自己高亮） */
    void drawMiniMap(Canvas c, Snap sn, int mi) {
        if (sn.mapVer != miniVer) ensureMiniMap(sn.mapVer);
        miniRect(rect);
        float x0 = rect.left, y0 = rect.top, size = rect.width();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB3000000);
        c.drawRoundRect(x0 - 3 * dp, y0 - 3 * dp, x0 + size + 3 * dp, y0 + size + 3 * dp,
                6 * dp, 6 * dp, paint);

        if (miniBmp != null) {
            srcR.set(0, 0, MapData.W, MapData.H);
            dstR.set(x0, y0, x0 + size, y0 + size);
            paint.setAlpha(235);
            c.drawBitmap(miniBmp, srcR, dstR, paint);
            paint.setAlpha(255);
        }

        float cx0 = x0 + size / 2f, cy0 = y0 + size / 2f;
        float k = size / (2f * World.HALF);

        // 圈
        paint.setStyle(Paint.Style.STROKE);
        if (sn.mode == World.MODE_POISON && sn.radius > 0) {
            paint.setStrokeWidth(1.4f * dp);
            paint.setColor(0xCCFF4D6D);
            c.drawCircle(cx0 + sn.cx * k, cy0 + sn.cy * k, Math.max(1.5f * dp, sn.radius * k), paint);
        }
        if (sn.mode == World.MODE_CAPTURE) {
            paint.setStrokeWidth(1.4f * dp);
            paint.setColor(0xCC4FD8FF);
            c.drawCircle(cx0 + sn.zoneX * k, cy0 + sn.zoneY * k, Math.max(1.5f * dp, sn.zoneR * k), paint);
        }

        // 人
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < sn.n && i < Proto.MAXP; i++) {
            if (!sn.alive[i]) continue;
            float px = cx0 + sn.px[i] * k, py = cy0 + sn.py[i] * k;
            boolean me = i == mi;
            if (me) {
                paint.setColor(0x66FFFFFF);
                c.drawCircle(px, py, 5.4f * dp, paint);
            }
            paint.setColor(me ? 0xFFFFFFFF : PALETTE[Math.abs(sn.color[i]) % PALETTE.length]);
            c.drawCircle(px, py, (me ? 3.2f : 2.3f) * dp, paint);
        }

        // 边界限制框
        float fk = size / (2f * World.HALF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * dp);
        paint.setColor(0x99FFB300);
        c.drawRect(cx0 - World.FIELD * fk, cy0 - World.FIELD * fk,
                cx0 + World.FIELD * fk, cy0 + World.FIELD * fk, paint);

        // 外框
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * dp);
        paint.setColor(0x66FFFFFF);
        c.drawRoundRect(x0, y0, x0 + size, y0 + size, 4 * dp, 4 * dp, paint);
    }

    void drawCaptureHud(Canvas c, Snap sn, int mi) {
        int mine = mi >= 0 ? sn.cap[mi] : 0;
        int best = 0;
        for (int i = 0; i < sn.n && i < Proto.MAXP; i++)
            if (sn.cap[i] > best) best = sn.cap[i];
        if (best != capBest && best != capMine) capPulse = 1f;
        capMine = mine;
        capBest = best;
        capPulse = Math.max(0f, capPulse - 0.02f);

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(11 * dp);
        text.setColor(0xFF7E8A96);
        c.drawText("据点争夺 · 单人", w / 2, 22 * dp, text);
        text.setTextSize(36 * dp);
        text.setColor(0xFF4FD8FF);
        c.drawText(String.valueOf(mi >= 0 ? capMine : best), w / 2, 66 * dp, text);
        text.setTextSize(11 * dp);
        text.setColor(0xFF8EE6FF);
        c.drawText(mi >= 0 ? "我的据点分，先到 60" : "场上最高分，先到 60", w / 2, 84 * dp, text);

        // 自己的进度条
        float bw = 180 * dp, bx = w / 2 - bw / 2, by = 90 * dp, bh = 4 * dp;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x33000000);
        c.drawRoundRect(bx, by, bx + bw, by + bh, bh / 2, bh / 2, paint);
        float f = Math.min(1f, (mi >= 0 ? capMine : best) / 60f);
        paint.setColor(0xFF4FD8FF);
        if (f > 0) c.drawRoundRect(bx, by, bx + bw * f, by + bh, bh / 2, bh / 2, paint);

        // 排行：按据点分
        int n = Math.min(sn.n, Proto.MAXP);
        for (int i = 0; i < n; i++) capIdx[i] = i;
        for (int i = 1; i < n; i++) {
            int v = capIdx[i], j = i - 1;
            while (j >= 0 && less(capIdx[j], v, sn)) {
                capIdx[j + 1] = capIdx[j];
                j--;
            }
            capIdx[j + 1] = v;
        }

        float rowY = 116 * dp, rowH = 19 * dp;
        float right = w - 16 * dp;
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(10 * dp);
        text.setColor(0xFF6F7B88);
        c.drawText("据点分", right, rowY, text);
        for (int i = 0; i < n && i < 8; i++) {
            int k = capIdx[i];
            float y = rowY + (i + 1) * rowH;
            boolean me = k == mi;
            text.setTextSize(12 * dp);
            text.setColor(me ? 0xFFFFFFFF : 0xFFC3CCD6);
            String nm = sn.name[k] == null ? "" : sn.name[k];
            if (nm.length() > 6) nm = nm.substring(0, 6) + "…";
            String row = nm + "  " + sn.cap[k] + "分";
            c.drawText(row, right, y, text);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PALETTE[Math.abs(sn.color[k]) % PALETTE.length]);
            float dotR = 3f * dp;
            c.drawCircle(right - text.measureText(row) - 9 * dp, y - 4 * dp, dotR, paint);
        }
    }

    boolean less(int a, int b, Snap sn) {
        if (sn.cap[a] != sn.cap[b]) return sn.cap[a] < sn.cap[b];
        if (sn.kills[a] != sn.kills[b]) return sn.kills[a] < sn.kills[b];
        return sn.dmg[a] < sn.dmg[b];
    }

    void drawHud(Canvas c, Snap sn, int mi) {
        // 存活 / 时间
        int alive = 0;
        for (int i = 0; i < sn.n && i < hitFlashArr.length; i++)
            hitFlashArr[i] = Math.max(0f, hitFlashArr[i] - 0.016f);
        for (int i = 0; i < sn.n; i++) if (sn.alive[i]) alive++;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(15 * dp);
        text.setColor(0xFFE6EDF3);
        if (sn.mode == World.MODE_TRAINING) {
            c.drawText("训练营", 20 * dp, 32 * dp, text);
            text.setColor(0xFF9AA4B2);
            c.drawText("木桩随便打，没有毒圈", 20 * dp, 54 * dp, text);
        } else {
            c.drawText("存活 " + alive + " / " + sn.n, 20 * dp, 32 * dp, text);
            text.setColor(0xFF9AA4B2);
            c.drawText(fmt(sn.time), 20 * dp, 54 * dp, text);
        }

        if (killT > 0.01f) {
            int al = (int) (255 * Math.min(1f, killT / 0.4f));
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize((26 + 10 * (1f - Math.min(1f, killT / 1.3f))) * dp);
            text.setColor((al << 24) | 0xFFFFD54F);
            c.drawText("击杀！", w / 2, h * 0.26f, text);
        }

        // 毒圈状态（顶部中间）
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(15 * dp);
        text.setColor(0xFFFF8FA3);
        String st;
        if (sn.state == World.COUNTDOWN_S) st = "即将开始";
        else if (sn.mode == World.MODE_DEATH)
            st = "无限复活 · " + (int) Math.ceil(Math.max(0, World.MATCH_MAX - sn.time)) + "s";
        else if (sn.mode == World.MODE_TRAINING) st = "训练营 · 无限冷却";
        else if (sn.mode == World.MODE_CAPTURE) st = null;      // 据点比分单独画
        else if (sn.phaseMode == 1) st = "毒圈收缩中 " + (int) Math.ceil(sn.phaseLeft) + "s";
        else st = "毒圈 " + (int) Math.ceil(sn.phaseLeft) + "s 后收缩";
        if (st != null) c.drawText(st, w / 2, 32 * dp, text);
        text.setTextSize(12 * dp);
        if (sn.mode == World.MODE_CAPTURE) {
            drawCaptureHud(c, sn, mi);
        } else if (sn.mode == World.MODE_POISON) {
            text.setColor(0x99FF8FA3);
            c.drawText("圈外 -" + (int) Math.ceil(sn.dps) + " HP/s", w / 2, 52 * dp, text);
        } else {
            text.setColor(0x998FA2B5);
            c.drawText(sn.mode == World.MODE_DEATH ? "死 3 秒后复活，比击杀" : "木桩随便打，技能不用等", w / 2, 52 * dp, text);
        }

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
            float tp = sn.tempHp[mi];
            if (tp > 0.2f) {
                float tw2 = bw * Math.min(0.4f, tp / 100f);
                paint.setColor(0xCC9FE8FF);
                c.drawRoundRect(bx + fw, by + 3 * dp, bx + fw + tw2, by + bh - 3 * dp,
                        (bh - 6 * dp) / 2, (bh - 6 * dp) / 2, paint);
            }
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(12 * dp);
            text.setColor(0xFFE6EDF3);
            c.drawText((int) Math.ceil(hp) + " HP", bx + 8 * dp, by + 11 * dp, text);
            text.setColor(0xFF9AA4B2);
            c.drawText("伤害 " + sn.dmg[mi] + " · 击杀 " + sn.kills[mi]
                    + " · " + World.weaponName(sn.weapon[mi]), bx, by + bh + 15 * dp, text);
            float myX = sn.alive[mi] && predInit ? predX : sn.px[mi];
            float myY = sn.alive[mi] && predInit ? predY : sn.py[mi];
            boolean hid = MapData.patchAt(myX, myY) >= 0;
            boolean wet = MapData.inWater(myX, myY);
            boolean shd = sn.shield[mi] && sn.alive[mi];
            boolean stunned = sn.stun[mi] > 0f;
            boolean burning = false;
            for (int fi = 0; fi < sn.nF; fi++) {
                if (distSq(myX, myY, sn.fx[fi], sn.fy[fi]) < sn.fr[fi] * sn.fr[fi]) { burning = true; break; }
            }
            StringBuilder stb = new StringBuilder();
            if (stunned) stb.append("眩晕中");
            if (sn.mark[mi] > 0) stb.append(stb.length() > 0 ? " · " : "").append("审判 ").append(sn.mark[mi]).append(" 层");
            if (hid) stb.append(stb.length() > 0 ? " · " : "").append("草丛中·隐蔽");
            if (wet) stb.append(stb.length() > 0 ? " · " : "").append("涉水·减速");
            if (burning) stb.append(stb.length() > 0 ? " · " : "").append("燃烧中");
            if (sn.invul[mi]) stb.append(stb.length() > 0 ? " · " : "").append("无敌");
            else if (shd) stb.append(stb.length() > 0 ? " · " : "").append("举盾格挡");
            if (sn.disarm[mi] > 0f) stb.append(stb.length() > 0 ? " · " : "").append("缴械");
            if (sn.combo[mi] > 0) stb.append(stb.length() > 0 ? " · " : "").append("连击 ").append(sn.combo[mi]).append("/3");
            if (sn.streak[mi] > 1) stb.append(stb.length() > 0 ? " · " : "").append("连中 x").append(sn.streak[mi]);
            if (stb.length() > 0) {
                text.setColor(stunned ? 0xFFFFF176 : burning ? 0xFFFF8A65
                        : sn.mark[mi] > 0 ? 0xFFFFD54F : hid ? 0xFF7BD88F : wet ? 0xFF6EC6E8 : 0xFF4DD0E1);
                c.drawText(stb.toString(), bx, by + 48 * dp, text);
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
                if (sn.mode != World.MODE_POISON && sn.respawnT[mi] > 0f)
                    c.drawText("还有 " + Math.max(1, (int) Math.ceil(sn.respawnT[mi])) + " 秒复活",
                            w / 2, h * 0.42f + 30 * dp, text);
                else
                    c.drawText("观战中，打完看排名", w / 2, h * 0.42f + 30 * dp, text);
            }
        }

        if (sn.state == World.COUNTDOWN_S || sn.state == World.PLAYING) drawMiniMap(c, sn, mi);
    }

    void drawControls(Canvas c) {
        // 左摇杆
        float bx = movePtr >= 0 ? mvAnchorX : 110 * dp;
        float by = movePtr >= 0 ? mvAnchorY : h - 108 * dp;
        float kx = movePtr >= 0 ? mvKnobX : bx;
        float ky = movePtr >= 0 ? mvKnobY : by;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x1A16D0A0);
        c.drawCircle(bx, by, knobR, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(0x5516D0A0);
        c.drawCircle(bx, by, knobR, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6616D0A0);
        c.drawCircle(kx, ky, knobR * 0.42f, paint);

        // 瞄准摇杆（右侧空白处按下即出现，只瞄准不开火）
        if (aimPtr >= 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x1AFF8A65);
            c.drawCircle(aimAnchorX, aimAnchorY, knobR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(0x55FF8A65);
            c.drawCircle(aimAnchorX, aimAnchorY, knobR, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x55FF8A65);
            c.drawCircle(aimKnobX, aimKnobY, knobR * 0.40f, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(11 * dp);
            text.setColor(0x88FFFFFF);
            c.drawText("瞄准", aimAnchorX, aimAnchorY - knobR - 10 * dp, text);
        }

        // 角色技能 + 召唤师技能（右上角两个圆钮，点一下就放）
        int mi0 = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
        int kk = myWeapon();
        int sk = mi0 >= 0 ? (int) Math.abs(cur.weapon[mi0]) % World.WEAPONS.length : kk;
        int sumk = mi0 >= 0 ? cur.summoner[mi0] : 0;
        float skCd = mi0 >= 0 ? cur.skillCd[mi0] : 0f;
        float sumCd = mi0 >= 0 ? cur.sumCd[mi0] : 0f;
        float skMax = World.SKILL_CD[sk], sumMax = World.SUM_CD[sumk];

        boolean disarmed = mi0 >= 0 && cur.disarm[mi0] > 0f;
        drawSkillBtn(c, skillBtnX(), skillBtnY(), skillBtnR(), World.SKILL_NAME[sk],
                skCd, skMax, skillFlashT > 0f ? 0.35f : 0f, 0xFFFFC857, disarmed);
        drawSkillBtn(c, shieldBtnX(), shieldBtnY(), shieldBtnR(), World.SUM_NAME[sumk],
                sumCd, sumMax, sumFlashT > 0f ? 0.35f : 0f, 0xFF6FC3FF, disarmed);
        if (skillReadyT > 0f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f + 3f * skillReadyT);
            paint.setColor(((int) (200 * skillReadyT) << 24) | 0xFFF5C8);
            c.drawCircle(skillBtnX(), skillBtnY(), skillBtnR() * (1.1f + 0.25f * (1f - skillReadyT)), paint);
        }
        if (sumReadyT > 0f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f + 3f * sumReadyT);
            paint.setColor(((int) (200 * sumReadyT) << 24) | 0x8FE8FF);
            c.drawCircle(shieldBtnX(), shieldBtnY(), shieldBtnR() * (1.1f + 0.25f * (1f - sumReadyT)), paint);
        }
        if (skillDenyT > 0f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setColor(((int) (220 * skillDenyT) << 24) | 0xFF5252);
            c.drawCircle(skillBtnX(), skillBtnY(), skillBtnR() * 1.08f, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(11 * dp);
            text.setColor(((int) (230 * skillDenyT) << 24) | 0xFF8A8A);
            c.drawText("冷却中", skillBtnX(), skillBtnY() - skillBtnR() - 8 * dp, text);
        }
        if (sumDenyT > 0f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setColor(((int) (220 * sumDenyT) << 24) | 0xFF5252);
            c.drawCircle(shieldBtnX(), shieldBtnY(), shieldBtnR() * 1.08f, paint);
        }

        // 普攻按钮（固定右下角，按住可拖方向）
        float ax0 = atkBtnX(), ay0 = atkBtnY(), ar0 = atkBtnR();
        boolean atkLock = disarmed;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(atkLock ? 0x44202428 : aimPtr >= 0 ? 0x55FF8A65 : 0x33FF8A65);
        c.drawCircle(ax0, ay0, ar0, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(atkLock ? 0x889E9E9E : aimPtr >= 0 ? 0xCCFF8A65 : 0x66FF8A65);
        c.drawCircle(ax0, ay0, ar0, paint);

        // 普攻冷却：后摇已经取消，但每把武器还有射击间隔，转一圈说明还要等多久
        int wp0 = mi0 >= 0 ? Math.abs(cur.weapon[mi0]) % World.WEAPONS.length : 0;
        boolean atkAuto = World.WEAPONS[wp0].auto;
        float fcd = mi0 >= 0 ? cur.fireCd[mi0] : 0f;
        float atkChg = mi0 >= 0 ? cur.charge[mi0] : 0f;
        if (!atkLock && atkAuto && fcd > 0.01f) {
            // 连射：射击间隔确实挡着，画剩余时间
            World.Weapon w0 = World.WEAPONS[wp0];
            float fmax = Math.max(0.05f, w0.cd + w0.windup);
            float k = Math.min(1f, fcd / fmax);
            android.graphics.RectF fr = new android.graphics.RectF(
                    ax0 - ar0, ay0 - ar0, ax0 + ar0, ay0 + ar0);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x77000000);
            c.drawArc(fr, -90f, 360f * k, true, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f * dp);
            paint.setColor(0xAAFFD9C8);
            c.drawArc(fr, -90f, 360f * k, false, paint);
        }
        if (!atkLock && !atkAuto && atkChg > 0.02f) {
            // 蓄力：转一圈说明攒到哪了，松手就放
            android.graphics.RectF fr = new android.graphics.RectF(
                    ax0 - ar0, ay0 - ar0, ax0 + ar0, ay0 + ar0);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4f * dp);
            paint.setColor(0xCCFFD54F);
            c.drawArc(fr, -90f, 360f * Math.min(1f, atkChg), false, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(10 * dp);
            text.setColor(0xAAFFE082);
            c.drawText("蓄力", ax0, ay0 - ar0 - 8 * dp, text);
        }

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(17 * dp);
        text.setColor(atkLock ? 0xFF9E9E9E : aimPtr >= 0 ? 0xFFFFD9C8 : 0xFFB98C7C);
        c.drawText(atkLock ? "缴械" : wp0 == World.W_SAUCE ? "喷油" : weaponAuto() ? "连射" : "普攻",
                ax0, ay0 + 6 * dp, text);
        if (atkLock) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4f * dp);
            paint.setColor(0xAA9E9E9E);
            float d = ar0 * 0.55f;
            c.drawLine(ax0 - d, ay0 - d, ax0 + d, ay0 + d, paint);
        }

        // 技能拖动：按住的钮加一圈高亮，再画方向箭头（松手就放）
        if (skillPtr >= 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f);
            paint.setColor(0xCCFFC857);
            c.drawCircle(skillBtnX(), skillBtnY(), skillBtnR() * 1.18f, paint);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(10 * dp);
            text.setColor(0xCCFFD98A);
            c.drawText("松开释放", skillBtnX(), skillBtnY() + skillBtnR() + 14 * dp, text);
            drawDirHint(c, skillBtnX(), skillBtnY(), skDragX, skDragY, 0xFFFFC857);
        }
        if (sumPtr >= 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f);
            paint.setColor(0xCC6FC3FF);
            c.drawCircle(shieldBtnX(), shieldBtnY(), shieldBtnR() * 1.18f, paint);
            drawDirHint(c, shieldBtnX(), shieldBtnY(), sumDragX, sumDragY, 0xFF6FC3FF);
        }

        // 开火提示（右半屏任意处拖动即可瞄准/开火）
        if (true) {
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(12 * dp);
            text.setColor(0x66FF8A80);
            boolean auto = weaponAuto();
            int mi = cur == null || myId < 0 ? -1 : cur.indexOf(myId);
            int wp = mi >= 0 ? Math.abs(cur.weapon[mi]) % World.WEAPONS.length : 0;
            String tip;
            if (auto) tip = "按住连射";
            else if (wp == World.W_GRENADE) tip = "拖动定落点，松手扔";
            else if (wp == World.W_FROG) tip = "按住攒劲，松手推波";
            else if (wp == World.W_FLAME) tip = "按住起手，松手甩火球";
            else if (wp == World.W_PRIEST) tip = "圣光叠印记，三层引爆";
            else if (wp == World.W_SAUCE) tip = "按住喷油，技能起飞三秒";
            else if (wp == World.W_DOGE) tip = "按住蓄力，松手汪，越蓄越大";
            else if (wp == World.W_PENGUIN) tip = "滑铲撞人带晕，别停";
            else if (wp == World.W_FISH) tip = "抡咸鱼近身斩，满血泡水攒临时血";
            else if (wp == World.W_BALL) tip = "扔篮球，拐角弹更疼";
            else if (wp == World.W_GARLIC) tip = "蒜头不打血，只缴械";
            else tip = "松手开火";
            c.drawText(tip, w - 250 * dp, h - 300 * dp, text);
        }
    }

    void drawSkillBtn(Canvas c, float x, float y, float r, String name,
                      float cd, float max, float flash, int color) {
        drawSkillBtn(c, x, y, r, name, cd, max, flash, color, false);
    }

    /** lock = 被缴械：整个钮压灰、打叉，告诉玩家「不是没冷却，是放不出来」 */
    void drawSkillBtn(Canvas c, float x, float y, float r, String name,
                      float cd, float max, float flash, int color, boolean lock) {
        boolean ready = cd <= 0.01f && !lock;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ready ? (color & 0xFFFFFF) | 0x66000000 : 0x66303842);
        c.drawCircle(x, y, r, paint);
        if (flash > 0f) {
            paint.setColor(0x66FFFFFF);
            c.drawCircle(x, y, r * (1f + flash), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(ready ? color : 0x553A4550);
        c.drawCircle(x, y, r, paint);

        if (max > 0f && cd > 0.01f) {
            // 冷却：压暗扇形 + 外圈剩余弧 + 圈内秒数，一眼看得见还差多久
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            android.graphics.RectF rr = new android.graphics.RectF(x - r, y - r, x + r, y + r);
            c.drawArc(rr, -90f, 360f * (cd / max), true, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f * dp);
            paint.setColor((color & 0xFFFFFF) | 0xAA000000);
            c.drawArc(rr, -90f, 360f * (1f - cd / max), false, paint);
            rr.inset(2 * dp, 2 * dp);
            paint.setStrokeWidth(2f * dp);
            paint.setColor(0x33FFFFFF);
            c.drawArc(rr, -90f, 360f * (1f - cd / max), false, paint);
        }
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(ready ? 19 * dp : 16 * dp);
        text.setColor(ready ? 0xFFFFFFFF : 0xFF9AA6B4);
        c.drawText(name, x, y + (ready ? 7 * dp : 1 * dp), text);
        if (lock) {
            // 灰 + 一道斜杠，比冷却更明显
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xAA20262C);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4f * dp);
            paint.setColor(0xCC9E9E9E);
            float d = r * 0.62f;
            c.drawLine(x - d, y - d, x + d, y + d, paint);
            text.setColor(0xFFCFCFCF);
        } else if (!ready) {
            text.setTextSize(17 * dp);
            text.setColor(0xFFFFFFFF);
            c.drawText(String.valueOf((int) Math.ceil(cd)), x, y + 22 * dp, text);
        }
    }

    void drawDirHint(Canvas c, float bx, float by, float dx, float dy, int col) {
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 10f) return;
        float ux = dx / len, uy = dy / len;
        float ex = bx + ux * Math.min(len, 170 * dp);
        float ey = by + uy * Math.min(len, 170 * dp);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setColor(col);
        c.drawLine(bx, by, ex, ey, paint);
        // 箭头
        double a = Math.atan2(uy, ux);
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            double aa = a + Math.PI + sgn * 0.38;
            c.drawLine(ex, ey, ex + (float) Math.cos(aa) * 22 * dp,
                    ey + (float) Math.sin(aa) * 22 * dp, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor((col & 0xFFFFFF) | 0x55000000);
        c.drawCircle(bx, by, Math.min(len, 170 * dp), paint);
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
            c.drawText("左手走位，右半屏拖动瞄准开火，右上角两个钮是技能", w / 2, h * 0.30f + 36 * dp, text);
        } else if (sn.time < 4f && sn.state == World.PLAYING) {
            text.setTextSize(14 * dp);
            text.setColor(0x66FFFFFF);
            c.drawText("左手走位，右半屏拖动瞄准开火，右上角两个钮是技能", w / 2, h * 0.72f, text);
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
