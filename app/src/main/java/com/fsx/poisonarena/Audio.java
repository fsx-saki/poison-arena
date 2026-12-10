package com.fsx.poisonarena;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * 音频中枢：BGM（A → B 循环 → 对局 C）＋音效（角色普攻/技能、选中语音、通用音效）。
 *
 * BGM 规则（来自素材说明）：
 *  - 回到主界面：先 1 秒内把当前音乐渐弱到静音，再用 3 秒从静音渐强播 A；
 *  - A 放完一遍立刻接 B，B 循环到对局倒数结束；
 *  - 对局开始立刻切 C（不渐变），C 循环到退出；
 *  - B 的首尾用 1 秒交叉淡化处理过（bgm_b_loop.ogg），循环点不突兀。
 *
 * 音效：SoundPool 负责叠加（新的一发不影响上一发），按住连射时同一角色
 * 至少间隔 0.1 秒才再响一次；选中语音用单独 MediaPlayer，点新角色会掐掉旧的。
 */
public final class Audio {

    // ---- 角色资源表（下标 = World 里的角色 id）----
    static final int[] SEL = {
            R.raw.sel_xueying, R.raw.sel_zhadanbing, R.raw.sel_naiwa, R.raw.sel_laomushi,
            R.raw.sel_jiangbanya, R.raw.sel_suanniao, R.raw.sel_dagou, R.raw.sel_hajimi,
            R.raw.sel_dingdongji, R.raw.sel_kunkun, R.raw.sel_gugugaga, R.raw.sel_dafeiyu
    };
    static final int[] ATK = {
            R.raw.atk_xueying, R.raw.atk_zhadanbing, R.raw.atk_naiwa, R.raw.atk_laomushi,
            R.raw.atk_jiangbanya, 0, R.raw.atk_dagou, R.raw.atk_hajimi,
            0, R.raw.atk_kunkun, R.raw.atk_gugugaga, R.raw.atk_dafeiyu
    };

    static final int[] atkId = new int[ATK.length];
    static int genericId, boomId, splashId, hitId, clickId, bId;

    static SoundPool pool;
    static MediaPlayer bgmA, bgmC, voice;
    static int bStream = -1;

    static SharedPreferences prefs;
    static int bgmPct = 60, sfxPct = 80;

    /** 0=空闲 1=主界面（A→B） 2=对局（C） */
    static int mode = 0;
    static float level = 1f;          // BGM 当前渐变量 0~1
    static int fadeTok = 0;
    static boolean aDone;
    static final Handler h = new Handler(Looper.getMainLooper());

    static final long[] lastAtk = new long[ATK.length];
    static Runnable aToB;
    /** 正在响的一次性音效流，进对局时统一停掉（BGM 的 B 流不在这里） */
    static final java.util.ArrayList<Integer> sfxStreams = new java.util.ArrayList<>();

    private Audio() {
    }

    // ---------------- 初始化 / 生命周期 ----------------

    public static void init(Context ctx) {
        if (pool != null) return;
        appCtx = ctx.getApplicationContext();
        prefs = ctx.getSharedPreferences("pa", Context.MODE_PRIVATE);
        bgmPct = prefs.getInt("bgm", 60);
        sfxPct = prefs.getInt("sfx", 80);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        pool = new SoundPool.Builder().setMaxStreams(16).setAudioAttributes(attrs).build();

        for (int i = 0; i < ATK.length; i++)
            atkId[i] = ATK[i] == 0 ? 0 : pool.load(ctx, ATK[i], 1);
        genericId = pool.load(ctx, R.raw.sfx_shot, 1);
        boomId = pool.load(ctx, R.raw.sfx_boom, 1);
        splashId = pool.load(ctx, R.raw.sfx_splash, 1);
        hitId = pool.load(ctx, R.raw.sfx_hit, 1);
        clickId = pool.load(ctx, R.raw.sfx_click, 1);
        bId = pool.load(ctx, R.raw.bgm_b_loop, 1);
    }

    public static void onPause() {
        cancelAToB();
        try { if (bgmA != null && bgmA.isPlaying()) bgmA.pause(); } catch (Throwable ignored) {}
        try { if (bgmC != null && bgmC.isPlaying()) bgmC.pause(); } catch (Throwable ignored) {}
        try { if (voice != null && voice.isPlaying()) voice.pause(); } catch (Throwable ignored) {}
        if (pool != null) pool.autoPause();
    }

    public static void onResume() {
        if (pool != null) pool.autoResume();
        try {
            if (mode == 2 && bgmC != null) bgmC.start();
            else if (mode == 1 && bgmA != null && !aDone) { bgmA.start(); scheduleAToB(); }
        } catch (Throwable ignored) {}
        if (mode == 1 && aDone && bStream == -1) startB();
        applyVolume();
    }

    public static void onDestroy() {
        stopAll();
    }

    // ---------------- 音量 ----------------

    public static int bgmVolume() { return bgmPct; }
    public static int sfxVolume() { return sfxPct; }

    public static void setVolumes(int bgm, int sfx) {
        bgmPct = Math.max(0, Math.min(100, bgm));
        sfxPct = Math.max(0, Math.min(100, sfx));
        if (prefs != null) prefs.edit().putInt("bgm", bgmPct).putInt("sfx", sfxPct).apply();
        applyVolume();
    }

    static void applyVolume() {
        float v = level * bgmPct / 100f;
        try { if (bgmA != null) bgmA.setVolume(v, v); } catch (Throwable ignored) {}
        try { if (bgmC != null) bgmC.setVolume(v, v); } catch (Throwable ignored) {}
        try { if (bStream != -1 && pool != null) pool.setVolume(bStream, v, v); } catch (Throwable ignored) {}
    }

    // ---------------- BGM ----------------

    public static void menuMusic() {
        if (mode == 1) {                 // 已经在主界面，别把 A 从头再放一遍
            return;
        }
        mode = 1;
        aDone = false;
        boolean playing = bStream != -1
                || (bgmA != null && bgmA.isPlaying())
                || (bgmC != null && bgmC.isPlaying());
        stopB();
        if (!playing) {                 // 冷启动：直接进 A 的 3 秒渐强
            stopSources();
            level = 0f;
            startA();
            fadeIn(3000);
            return;
        }
        final int tok = ++fadeTok;
        final float from = level;
        final long t0 = SystemClock.uptimeMillis();
        h.post(new Runnable() {
            public void run() {
                if (tok != fadeTok) return;
                float k = Math.min(1f, (SystemClock.uptimeMillis() - t0) / 800f);
                level = from * (1f - k);
                applyVolume();
                if (k < 1f) { h.postDelayed(this, 30); return; }
                stopSources();
                startA();
                fadeIn(3000);
            }
        });
    }

    static void startA() {
        try {
            if (bgmA == null) {
                bgmA = MediaPlayer.create(appCtx, R.raw.bgm_a);
                if (bgmA != null) bgmA.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    public void onCompletion(MediaPlayer mp) {
                        aDone = true;
                        if (mode == 1 && bStream == -1) startB();
                    }
                });
            }
            if (bgmA == null) return;
            bgmA.seekTo(0);
            bgmA.setLooping(false);
            bgmA.setVolume(0f, 0f);
            bgmA.start();
            aDone = false;
            scheduleAToB();
        } catch (Throwable ignored) {
        }
    }

    /** A 快到结尾时提前 90ms 起 B，盖住 MediaPlayer 收尾那一下空档。 */
    static void scheduleAToB() {
        cancelAToB();
        if (bgmA == null) return;
        int dur = bgmA.getDuration();
        int pos = bgmA.getCurrentPosition();
        long delay = Math.max(80L, dur - pos - 90L);
        aToB = new Runnable() {
            public void run() {
                aToB = null;
                if (mode == 1) startB();
            }
        };
        h.postDelayed(aToB, delay);
    }

    static void cancelAToB() {
        if (aToB != null) {
            h.removeCallbacks(aToB);
            aToB = null;
        }
    }

    static void startB() {
        if (pool == null || mode != 1) return;
        stopB();
        try {
            bStream = pool.play(bId, 0f, 0f, 1, -1, 1f);   // 优先级 1，别被音效挤掉
        } catch (Throwable e) {
            bStream = -1;
        }
        level = 1f;
        applyVolume();
    }

    static void stopB() {
        if (bStream != -1 && pool != null) {
            try { pool.stop(bStream); } catch (Throwable ignored) {}
        }
        bStream = -1;
    }

    public static void matchMusic() {
        if (mode == 2) return;
        mode = 2;
        fadeTok++;
        cancelAToB();
        stopOneShots();            // 进对局后只留 BGM
        final int fromB = bStream;
        bStream = -1;
        try { if (bgmA != null && bgmA.isPlaying()) bgmA.pause(); } catch (Throwable ignored) {}
        level = 1f;
        try {
            if (bgmC == null) {
                bgmC = MediaPlayer.create(appCtx, R.raw.bgm_c);
                if (bgmC != null) bgmC.setLooping(true);
            }
            if (bgmC != null) {
                bgmC.seekTo(0);
                bgmC.setVolume(0f, 0f);
                bgmC.start();
            }
        } catch (Throwable ignored) {}
        // C 在倒计时剩 0.5 秒时已经起来，这里让 C 快速跟上、B 的结尾叠着慢慢收掉
        fadeIn(260);
        if (fromB != -1 && pool != null) {
            final long t0 = SystemClock.uptimeMillis();
            h.post(new Runnable() {
                public void run() {
                    float k = Math.min(1f, (SystemClock.uptimeMillis() - t0) / 500f);
                    float v = (1f - k) * bgmPct / 100f;
                    try { pool.setVolume(fromB, v, v); } catch (Throwable ignored) {}
                    if (k < 1f) h.postDelayed(this, 25);
                    else try { pool.stop(fromB); } catch (Throwable ignored) {}
                }
            });
        }
    }

    static void fadeIn(long ms) {
        final int tok = ++fadeTok;
        final long t0 = SystemClock.uptimeMillis();
        h.post(new Runnable() {
            public void run() {
                if (tok != fadeTok) return;
                float k = Math.min(1f, (SystemClock.uptimeMillis() - t0) / (float) ms);
                level = k;
                applyVolume();
                if (k < 1f) h.postDelayed(this, 30);
            }
        });
    }

    static void stopSources() {
        try { if (bgmA != null) { bgmA.pause(); bgmA.seekTo(0); } } catch (Throwable ignored) {}
        try { if (bgmC != null) { bgmC.pause(); bgmC.seekTo(0); } } catch (Throwable ignored) {}
    }

    public static void stopAll() {
        fadeTok++;
        stopB();
        stopSources();
        try { if (voice != null) { voice.stop(); voice.release(); voice = null; } } catch (Throwable ignored) {}
    }

    // ---------------- 音效 ----------------

    /** 角色普攻 / 技能音效：同一个角色 0.1 秒内只响一次，允许和上一发叠加。 */
    public static void roleAttack(int role, float atten) {
        if (pool == null || sfxPct <= 0) return;
        int r = Math.abs(role) % ATK.length;
        long now = SystemClock.uptimeMillis();
        if (now - lastAtk[r] < 100) return;          // 按住连射的 0.1s 间隔
        lastAtk[r] = now;
        int sid = atkId[r] != 0 ? atkId[r] : genericId;
        play(sid, atten);
    }

    static long lastBoom, lastHit;

    public static void boom(float atten) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBoom < 120) return;      // 一次爆炸可能砸中好几个人，只响一下
        lastBoom = now;
        play(boomId, atten);
    }

    public static void splash(float atten) { play(splashId, atten); }

    public static void hit(float atten) {
        long now = SystemClock.uptimeMillis();
        if (now - lastHit < 70) return;
        lastHit = now;
        play(hitId, atten);
    }

    public static void click() { play(clickId, 0.7f); }

    static void play(int sid, float atten) {
        if (pool == null || sid == 0 || sfxPct <= 0) return;
        float v = Math.max(0f, Math.min(1f, atten)) * sfxPct / 100f;
        if (v <= 0.01f) return;
        try {
            int st = pool.play(sid, v, v, 0, 0, 1f);
            if (st != 0) {
                if (sfxStreams.size() > 24) sfxStreams.remove(0);
                sfxStreams.add(st);
            }
        } catch (Throwable ignored) {}
    }

    /** 进对局：BGM 之外的声音一律掐掉（选中语音、没播完的音效都停） */
    static void stopOneShots() {
        try {
            if (voice != null) {
                voice.stop();
                voice.release();
                voice = null;
            }
        } catch (Throwable ignored) {}
        if (pool != null) {
            for (int i = 0; i < sfxStreams.size(); i++) {
                try { pool.stop(sfxStreams.get(i)); } catch (Throwable ignored) {}
            }
        }
        sfxStreams.clear();
    }

    /** 选英雄语音：点新角色时把正在播的那条掐掉。 */
    public static void selectVoice(int role) {
        if (sfxPct <= 0) return;
        int r = Math.abs(role) % SEL.length;
        try {
            if (voice != null) {
                voice.stop();
                voice.release();
                voice = null;
            }
            voice = MediaPlayer.create(appCtx, SEL[r]);
            if (voice == null) return;
            float v = sfxPct / 100f;
            voice.setVolume(v, v);
            voice.start();
        } catch (Throwable ignored) {
        }
    }

    // Context 由 init 传进来，避免各处再传
    static Context appCtx;
}
