package com.example.flappybird;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Classic Flappy Bird on a SurfaceView. World is a fixed 768 units tall; width follows the screen. */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    // ---- World / tuning ----
    private static final float WORLD_H = 768f;
    private static final float GROUND_Y = 670f;          // top of ground strip
    private static final float MAX_FALL = 900f;
    private static final float PIPE_SCALE = 1.2f;
    private static final float BIRD_SCALE = 1.25f;
    private static final float BIRD_X = 120f;
    private static final float READY_BIRD_Y = 305f;

    // ---- Difficulty (set by setDifficulty) ----
    private static final String[] DIFF_NAMES = {"EASY", "NORMAL", "HARD"};
    private int diff = 1;
    private float SPEED = 190f;          // scroll speed (units/sec)
    private float GRAVITY = 1900f;
    private float FLAP_VELOCITY = -590f;
    private float PIPE_GAP = 215f;
    private float PIPE_SPACING = 310f;
    private float PIPE_BOB = 0f;         // vertical pipe movement amplitude
    private float PIPE_BOB_SPEED = 2f;   // radians/sec
    private final RectF[] diffRects = {new RectF(), new RectF(), new RectF()};

    private enum State { READY, PLAYING, DEAD }

    private static class Pipe {
        float x, gapY;      // gapY = centre of the gap
        float baseY, phase;
        boolean scored;
    }

    private Thread thread;
    private volatile boolean running;
    private SurfaceHolder holder;

    private Bitmap bg, ground, pipeBottom, pipeTop, restart;
    private final Bitmap[] bird = new Bitmap[3];
    private final int[] wingSeq = {0, 1, 2, 1};

    private final Paint spritePaint = new Paint();       // no filtering = crisp pixels
    private final Paint textPaint = new Paint();
    private final Paint strokePaint = new Paint();
    private Typeface bodyFace, pixelFace;
    private final Paint flashPaint = new Paint();
    private final Paint uiShapePaint = new Paint();       // crisp pixel-art shapes
    private final Paint dimPaint = new Paint();
    private final Path pixelPath = new Path();
    private final Matrix matrix = new Matrix();
    private final RectF dst = new RectF();

    // ---- Pixel-art UI palette ----
    private static final int C_DARK = Color.rgb(58, 42, 40);
    private static final int C_DARK2 = Color.rgb(42, 31, 34);
    private static final int C_CREAM = Color.rgb(255, 249, 234);
    private static final int C_PANEL = Color.rgb(255, 246, 222);
    private static final int C_ROW = Color.rgb(244, 231, 203);
    private static final int C_ROW_BORDER = Color.rgb(96, 71, 56);
    private static final int C_MUTED = Color.rgb(126, 95, 74);
    private static final int C_GRAY_BASE = Color.rgb(122, 118, 132);
    private static final int C_GRAY_HI = Color.rgb(164, 160, 176);
    private static final int C_GRAY_LO = Color.rgb(84, 80, 94);
    private static final int C_ORANGE_BASE = Color.rgb(242, 160, 39);
    private static final int C_ORANGE_HI = Color.rgb(255, 211, 92);
    private static final int C_ORANGE_LO = Color.rgb(185, 106, 27);
    private static final int C_RED_BASE = Color.rgb(216, 65, 50);
    private static final int C_RED_HI = Color.rgb(244, 107, 86);
    private static final int C_RED_LO = Color.rgb(145, 34, 27);
    private static final int C_GREEN_BASE = Color.rgb(124, 193, 66);
    private static final int C_GREEN_HI = Color.rgb(182, 230, 107);
    private static final int C_GREEN_LO = Color.rgb(77, 140, 39);

    private float scale = 1f, worldW = 432f;
    private State state = State.READY;
    private final ArrayList<Pipe> pipes = new ArrayList<>();
    private final Random rng = new Random();

    private float birdY, birdVY, birdAngle;
    private float bgOffset, groundOffset, animTime, deadTime, flash;
    private int score, best;
    private boolean newBest;
    private final SharedPreferences prefs;
    private final RectF restartRect = new RectF();

    // ---- Leaderboard / identity ----
    private static final String KEY_PLAYER_ID = "player_id";
    private static final String KEY_NICKNAME = "nickname";
    private final String playerId;
    private volatile String nickname;

    // ---- Settings ----
    private static final String KEY_SOUND = "sound_enabled";
    private static final String KEY_VIBRATION = "vibration_enabled";
    private volatile boolean soundEnabled;
    private volatile boolean vibrationEnabled;
    private volatile boolean settingsOpen;
    private final RectF settingsRect = new RectF();
    private final RectF soundSettingRect = new RectF();
    private final RectF vibrationSettingRect = new RectF();
    private final RectF nicknameSettingRect = new RectF();
    private final RectF settingsCheckRect = new RectF();
    private final RectF settingsCloseRect = new RectF();
    private final RectF toggleTrackRect = new RectF();
    private final Paint settingsBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint settingsBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint settingsIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint settingsKnobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayPaint = new Paint();
    private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint panelStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint panelShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint togglePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint toggleBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // ---- Ranks overlay ----
    private static final float RANKS_ROW_H = 30f;
    private static final float RANKS_ROW_GAP = 3f;
    private static final int RANKS_VISIBLE_ROWS = 10;
    private static final float RANKS_LIST_H = RANKS_VISIBLE_ROWS * RANKS_ROW_H
            + (RANKS_VISIBLE_ROWS - 1) * RANKS_ROW_GAP;
    private volatile boolean ranksOpen;
    private volatile int ranksMode;
    private volatile boolean ranksLoading;
    private volatile boolean ranksOffline;
    private volatile List<Leaderboard.Entry> ranksEntries = Collections.emptyList();
    private volatile float ranksScroll;
    private int ranksRequestId;
    private float ranksTouchStartY;
    private float ranksDragStartScroll;
    private boolean ranksDragging;
    private final RectF ranksRect = new RectF();
    private final RectF ranksListRect = new RectF();
    private final RectF[] ranksTabRects = {new RectF(), new RectF(), new RectF()};
    private final RectF ranksRetryRect = new RectF();
    private final RectF ranksCloseRect = new RectF();

    // ---- Audio / haptics ----
    private SoundPool sounds;
    private int sFlap, sPoint, sHit, sDie;
    private Vibrator vibrator;

    public interface GameStateListener {
        void onReady();
    }

    public interface SettingsListener {
        void onEditNickname();
    }

    private GameStateListener stateListener;
    private SettingsListener settingsListener;

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
        prefs = context.getSharedPreferences("flappy", Context.MODE_PRIVATE);
        playerId = ensurePlayerId();
        nickname = prefs.getString(KEY_NICKNAME, null);
        if (nickname != null) {
            nickname = nickname.trim();
            if (nickname.isEmpty() || nickname.length() > Leaderboard.MAX_NAME_LENGTH) {
                nickname = null;
            }
        }
        soundEnabled = prefs.getBoolean(KEY_SOUND, true);
        vibrationEnabled = prefs.getBoolean(KEY_VIBRATION, true);
        setDifficulty(prefs.getInt("diff", 1), false);

        settingsBgPaint.setColor(Color.argb(175, 84, 56, 71));
        settingsBorderPaint.setColor(Color.argb(230, 255, 255, 255));
        settingsBorderPaint.setStyle(Paint.Style.STROKE);
        settingsBorderPaint.setStrokeWidth(2.5f);
        settingsIconPaint.setColor(Color.WHITE);
        settingsIconPaint.setStyle(Paint.Style.STROKE);
        settingsIconPaint.setStrokeWidth(2.6f);
        settingsIconPaint.setStrokeCap(Paint.Cap.ROUND);
        settingsKnobPaint.setColor(Color.WHITE);
        settingsKnobPaint.setStyle(Paint.Style.FILL);

        spritePaint.setFilterBitmap(false);
        spritePaint.setAntiAlias(false);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        try {
            bodyFace = Typeface.createFromAsset(context.getAssets(), "fonts/PixelifySans-Bold.ttf");
        } catch (Exception e) {
            bodyFace = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);
        }
        pixelFace = bodyFace;
        textPaint.setTypeface(bodyFace);
        textPaint.setAntiAlias(true);
        textPaint.setTextScaleX(0.78f);
        labelPaint.setColor(C_DARK);
        labelPaint.setTypeface(bodyFace);
        labelPaint.setAntiAlias(true);
        labelPaint.setTextScaleX(0.78f);
        strokePaint.setTextScaleX(0.78f);
        uiShapePaint.setAntiAlias(false);
        dimPaint.setColor(Color.argb(76, 18, 28, 38));
        overlayPaint.setColor(Color.argb(170, 18, 28, 38));
        panelPaint.setColor(Color.rgb(255, 248, 232));
        panelStrokePaint.setColor(Color.rgb(84, 56, 71));
        panelStrokePaint.setStyle(Paint.Style.STROKE);
        panelStrokePaint.setStrokeWidth(5f);
        panelShadowPaint.setColor(Color.argb(75, 0, 0, 0));
        rowPaint.setColor(Color.rgb(240, 246, 250));
        togglePaint.setStyle(Paint.Style.FILL);
        toggleBorderPaint.setColor(Color.rgb(84, 56, 71));
        toggleBorderPaint.setStyle(Paint.Style.STROKE);
        toggleBorderPaint.setStrokeWidth(2.5f);
        strokePaint.set(textPaint);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(Color.rgb(84, 56, 71));
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        flashPaint.setColor(Color.WHITE);

        loadAssets();
        initAudio(context);
        resetGame();
    }

    private void initAudio(Context context) {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        sounds = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build();
        sFlap = loadSound("flap.wav");
        sPoint = loadSound("point.wav");
        sHit = loadSound("hit.wav");
        sDie = loadSound("die.wav");
        vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }

    private int loadSound(String name) {
        try (AssetFileDescriptor afd = getContext().getAssets().openFd(name)) {
            return sounds.load(afd, 1);
        } catch (IOException e) {
            return 0;
        }
    }

    private void play(int id) {
        if (!soundEnabled) return;
        if (sounds != null && id != 0) sounds.play(id, 1f, 1f, 1, 0, 1f);
    }

    private void vibrate(long ms) {
        if (!vibrationEnabled) return;
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            vibrator.vibrate(ms);
        }
    }

    private void setDifficulty(int d, boolean save) {
        diff = d;
        switch (d) {
            case 0: // EASY: slower, wide gaps, gentle gravity
                SPEED = 160f; GRAVITY = 1700f; FLAP_VELOCITY = -570f;
                PIPE_GAP = 250f; PIPE_SPACING = 330f; PIPE_BOB = 0f;
                break;
            case 2: // HARD: fast, tight gaps, heavier bird, moving pipes
                SPEED = 235f; GRAVITY = 2100f; FLAP_VELOCITY = -610f;
                PIPE_GAP = 185f; PIPE_SPACING = 285f; PIPE_BOB = 40f;
                break;
            default: // NORMAL
                SPEED = 190f; GRAVITY = 1900f; FLAP_VELOCITY = -590f;
                PIPE_GAP = 215f; PIPE_SPACING = 310f; PIPE_BOB = 0f;
                break;
        }
        best = prefs.getInt("best" + d, 0);
        if (save) prefs.edit().putInt("diff", d).apply();
    }

    private Bitmap load(String name) {
        try (InputStream is = getContext().getAssets().open(name)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            return BitmapFactory.decodeStream(is, null, o);
        } catch (IOException e) {
            throw new RuntimeException("Missing asset " + name, e);
        }
    }

    private void loadAssets() {
        bg = load("bg.png");
        ground = load("ground.png");
        restart = load("restart.png");
        bird[0] = load("bird1.png");
        bird[1] = load("bird2.png");
        bird[2] = load("bird3.png");
        pipeBottom = load("pipe.png");
        Matrix flip = new Matrix();
        flip.preScale(1, -1);
        pipeTop = Bitmap.createBitmap(pipeBottom, 0, 0, pipeBottom.getWidth(), pipeBottom.getHeight(), flip, false);
    }

    // ---- Game logic ----
    private void resetGame() {
        pipes.clear();
        birdY = READY_BIRD_Y;
        birdVY = 0;
        birdAngle = 0;
        score = 0;
        deadTime = 0;
        flash = 0;
        newBest = false;
        state = State.READY;
        if (stateListener != null) stateListener.onReady();
    }

    public void setGameStateListener(GameStateListener listener) {
        stateListener = listener;
    }

    public void setSettingsListener(SettingsListener listener) {
        settingsListener = listener;
    }

    public boolean isReady() {
        return state == State.READY && !settingsOpen && !ranksOpen;
    }

    private String ensurePlayerId() {
        String id = prefs.getString(KEY_PLAYER_ID, null);
        if (id == null || id.trim().isEmpty()) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString(KEY_PLAYER_ID, id).apply();
        }
        return id;
    }

    public boolean hasNickname() {
        return nickname != null && !nickname.isEmpty();
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String name) {
        if (name == null) return;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > Leaderboard.MAX_NAME_LENGTH) return;
        nickname = trimmed;
        prefs.edit().putString(KEY_NICKNAME, trimmed).apply();
        resubmitSavedBests();
    }

    /** Re-sends the stored personal best for every difficulty on startup. */
    public void resubmitSavedBests() {
        if (!hasNickname()) return;
        for (int i = 0; i < 3; i++) {
            int saved = prefs.getInt("best" + i, 0);
            if (saved > 0) {
                Leaderboard.submitScore(playerId, nickname, i, saved, null);
            }
        }
    }

    public boolean isSoundEnabled() {
        return soundEnabled;
    }

    public boolean isVibrationEnabled() {
        return vibrationEnabled;
    }

    public void setSoundEnabled(boolean enabled) {
        soundEnabled = enabled;
        prefs.edit().putBoolean(KEY_SOUND, enabled).apply();
    }

    public void setVibrationEnabled(boolean enabled) {
        vibrationEnabled = enabled;
        prefs.edit().putBoolean(KEY_VIBRATION, enabled).apply();
    }

    private void openSettings() {
        if (settingsOpen) return;
        settingsOpen = true;
    }

    private void openRanks() {
        if (ranksOpen) return;
        ranksOpen = true;
        loadRanks(diff);
    }

    private void loadRanks(int mode) {
        ranksMode = mode;
        ranksLoading = true;
        ranksOffline = false;
        ranksEntries = Collections.emptyList();
        ranksScroll = 0f;
        ranksDragging = false;
        final int requestId = ++ranksRequestId;
        Leaderboard.topScores(mode, result -> post(() -> {
            if (!ranksOpen || requestId != ranksRequestId) return;
            ranksLoading = false;
            if (result == null) {
                ranksOffline = true;
                ranksEntries = Collections.emptyList();
            } else {
                ranksOffline = false;
                ranksEntries = result;
            }
        }));
    }

    public boolean closeRanksIfOpen() {
        if (!ranksOpen) return false;
        ranksOpen = false;
        ranksDragging = false;
        ranksRequestId++;
        if (stateListener != null) stateListener.onReady();
        return true;
    }

    private float maxRanksScroll() {
        int count = ranksEntries.size();
        if (count <= RANKS_VISIBLE_ROWS) return 0f;
        float contentH = count * RANKS_ROW_H + (count - 1) * RANKS_ROW_GAP;
        return Math.max(0f, contentH - RANKS_LIST_H);
    }

    private void checkForUpdatesFromSettings() {
        settingsOpen = false;
        if (!(getContext() instanceof Activity)) return;
        UpdateChecker.checkManually((Activity) getContext(), this);
    }

    public boolean closeSettingsIfOpen() {
        if (!settingsOpen) return false;
        onSettingsClosed();
        return true;
    }

    private void onSettingsClosed() {
        settingsOpen = false;
        if (stateListener != null) stateListener.onReady();
    }

    private void spawnPipe(float x) {
        Pipe p = new Pipe();
        p.x = x;
        float margin = 110f + PIPE_BOB;
        p.baseY = margin + PIPE_GAP / 2f + rng.nextFloat() * (GROUND_Y - 2 * margin - PIPE_GAP);
        p.phase = rng.nextFloat() * 6.28f;
        p.gapY = p.baseY;
        pipes.add(p);
    }

    private void flap() {
        birdVY = FLAP_VELOCITY;
        play(sFlap);
        vibrate(12);
    }

    private float pipeW() { return pipeBottom.getWidth() * PIPE_SCALE; }
    private float pipeH() { return pipeBottom.getHeight() * PIPE_SCALE; }

    private void update(float dt) {
        if (settingsOpen || ranksOpen) return;
        animTime += dt;
        if (flash > 0) flash = Math.max(0, flash - dt * 3f);

        if (state != State.DEAD) {
            groundOffset = (groundOffset + SPEED * dt) % ground.getWidth();
            bgOffset = (bgOffset + SPEED * 0.25f * dt) % bg.getWidth();
        }

        switch (state) {
            case READY:
                birdY = READY_BIRD_Y + (float) Math.sin(animTime * 5f) * 8f;
                break;

            case PLAYING:
                birdVY = Math.min(MAX_FALL, birdVY + GRAVITY * dt);
                birdY += birdVY * dt;
                birdAngle = birdVY < 0 ? -25f : Math.min(90f, -25f + birdVY / MAX_FALL * 140f);
                if (birdY < 0) { birdY = 0; birdVY = 0; }

                // move pipes
                for (Pipe p : pipes) {
                    p.x -= SPEED * dt;
                    if (PIPE_BOB > 0) p.gapY = p.baseY + PIPE_BOB * (float) Math.sin(animTime * PIPE_BOB_SPEED + p.phase);
                }
                Iterator<Pipe> it = pipes.iterator();
                while (it.hasNext()) if (it.next().x + pipeW() < -10) it.remove();
                float last = pipes.isEmpty() ? worldW : pipes.get(pipes.size() - 1).x;
                while (last < worldW + PIPE_SPACING) {
                    last += PIPE_SPACING;
                    spawnPipe(last);
                }

                // scoring + collisions
                float bw = bird[0].getWidth() * BIRD_SCALE, bh = bird[0].getHeight() * BIRD_SCALE;
                RectF hit = new RectF(BIRD_X - bw / 2 + 6, birdY - bh / 2 + 6, BIRD_X + bw / 2 - 6, birdY + bh / 2 - 6);
                boolean dead = false;
                for (Pipe p : pipes) {
                    if (!p.scored && p.x + pipeW() < BIRD_X - bw / 2) {
                        p.scored = true;
                        score++;
                        play(sPoint);
                        vibrate(25);
                    }
                    RectF top = new RectF(p.x, p.gapY - PIPE_GAP / 2 - pipeH(), p.x + pipeW(), p.gapY - PIPE_GAP / 2);
                    RectF bottom = new RectF(p.x, p.gapY + PIPE_GAP / 2, p.x + pipeW(), p.gapY + PIPE_GAP / 2 + pipeH());
                    if (RectF.intersects(hit, top) || RectF.intersects(hit, bottom)) dead = true;
                }
                if (hit.bottom >= GROUND_Y) { birdY = GROUND_Y - bh / 2 + 6; dead = true; }
                if (dead) die();
                break;

            case DEAD:
                deadTime += dt;
                if (birdY + 20 < GROUND_Y) {
                    birdVY = Math.min(MAX_FALL, birdVY + GRAVITY * dt);
                    birdY += birdVY * dt;
                    birdAngle = Math.min(90f, birdAngle + 400f * dt);
                } else {
                    birdY = GROUND_Y - 20;
                }
                break;
        }
    }

    private void sDieDelayed() {
        postDelayed(new Runnable() {
            @Override public void run() { play(sDie); }
        }, 180);
    }

    private void die() {
        state = State.DEAD;
        play(sHit);
        sDieDelayed();
        vibrate(180);
        flash = 1f;
        deadTime = 0;
        birdVY = Math.max(birdVY, 0);
        newBest = score > 0 && score > best;
        if (score > best) {
            best = score;
            prefs.edit().putInt("best" + diff, best).apply();
        }
        if (hasNickname()) {
            Leaderboard.submitScore(playerId, nickname, diff, score, null);
        }
    }

    // ---- Rendering ----
    private void drawBitmap(Canvas c, Bitmap b, float x, float y, float sx, float sy) {
        dst.set(x, y, x + b.getWidth() * sx, y + b.getHeight() * sy);
        c.drawBitmap(b, null, dst, spritePaint);
    }

    private void drawText(Canvas c, String s, float x, float y, float size) {
        textPaint.setTextSize(size);
        strokePaint.setTextSize(size);
        strokePaint.setStrokeWidth(size / 6f);
        c.drawText(s, x, y, strokePaint);
        c.drawText(s, x, y, textPaint);
    }

    // ---- Pixel-art UI helpers ----
    private Path pixelPath(RectF r, float cut) {
        float maxCut = Math.min(r.width(), r.height()) * 0.45f;
        cut = Math.max(0f, Math.min(cut, maxCut));
        float h = cut / 2f;
        pixelPath.reset();
        pixelPath.moveTo(r.left + cut, r.top);
        pixelPath.lineTo(r.right - cut, r.top);
        pixelPath.lineTo(r.right - cut, r.top + h);
        pixelPath.lineTo(r.right - h, r.top + h);
        pixelPath.lineTo(r.right - h, r.top + cut);
        pixelPath.lineTo(r.right, r.top + cut);
        pixelPath.lineTo(r.right, r.bottom - cut);
        pixelPath.lineTo(r.right - h, r.bottom - cut);
        pixelPath.lineTo(r.right - h, r.bottom - h);
        pixelPath.lineTo(r.right - cut, r.bottom - h);
        pixelPath.lineTo(r.right - cut, r.bottom);
        pixelPath.lineTo(r.left + cut, r.bottom);
        pixelPath.lineTo(r.left + cut, r.bottom - h);
        pixelPath.lineTo(r.left + h, r.bottom - h);
        pixelPath.lineTo(r.left + h, r.bottom - cut);
        pixelPath.lineTo(r.left, r.bottom - cut);
        pixelPath.lineTo(r.left, r.top + cut);
        pixelPath.lineTo(r.left + h, r.top + cut);
        pixelPath.lineTo(r.left + h, r.top + h);
        pixelPath.lineTo(r.left + cut, r.top + h);
        pixelPath.close();
        return pixelPath;
    }

    private float centeredBaseline(Paint p, float centerY) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    private float fitTextSize(String s, float preferred, float maxWidth) {
        if (s == null || s.isEmpty() || maxWidth <= 0f) return preferred;
        textPaint.setTypeface(bodyFace);
        textPaint.setTextScaleX(0.78f);
        textPaint.setTextSize(preferred);
        float width = textPaint.measureText(s);
        if (width <= maxWidth) return preferred;
        return Math.max(9f, preferred * maxWidth / width);
    }

    private float fitHeadingSize(String s, float preferred, float maxWidth) {
        if (s == null || s.isEmpty() || maxWidth <= 0f) return preferred;
        textPaint.setTypeface(pixelFace);
        textPaint.setTextScaleX(0.78f);
        textPaint.setTextSize(preferred);
        float width = textPaint.measureText(s);
        textPaint.setTypeface(bodyFace);
        textPaint.setTextScaleX(0.78f);
        if (width <= maxWidth) return preferred;
        return Math.max(9f, preferred * maxWidth / width);
    }

    private void drawPlainText(Canvas c, String s, float cx, float baseline, float size, int color) {
        textPaint.setShader(null);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextScaleX(0.78f);
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        c.drawText(s, cx, baseline, textPaint);
    }

    private void drawPlainTextLeft(Canvas c, String s, float x, float baseline, float size, int color) {
        textPaint.setShader(null);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextScaleX(0.78f);
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        c.drawText(s, x, baseline, textPaint);
    }

    private void drawPlainTextRight(Canvas c, String s, float x, float baseline, float size, int color) {
        textPaint.setShader(null);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setTextScaleX(0.78f);
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        c.drawText(s, x, baseline, textPaint);
    }

    private void drawPixelText(Canvas c, String s, float cx, float baseline, float size,
                               int fillColor, int outlineColor, float outlineW,
                               int shadowColor, float shadowDx, float shadowDy) {
        textPaint.setShader(null);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextScaleX(0.78f);
        textPaint.setTextSize(size);
        strokePaint.setShader(null);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setTextAlign(Paint.Align.CENTER);
        strokePaint.setTextScaleX(0.78f);
        strokePaint.setTextSize(size);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        if (shadowColor != 0) {
            strokePaint.setColor(shadowColor);
            strokePaint.setStrokeWidth(outlineW);
            c.drawText(s, cx + shadowDx, baseline + shadowDy, strokePaint);
            textPaint.setColor(shadowColor);
            c.drawText(s, cx + shadowDx, baseline + shadowDy, textPaint);
        }
        strokePaint.setColor(outlineColor);
        strokePaint.setStrokeWidth(outlineW);
        c.drawText(s, cx, baseline, strokePaint);
        textPaint.setColor(fillColor);
        c.drawText(s, cx, baseline, textPaint);
    }

    private void drawPixelGradientText(Canvas c, String s, float cx, float baseline, float size,
                                       int topColor, int midColor, int bottomColor,
                                       int outlineColor, float outlineW,
                                       int shadowColor, float shadowDx, float shadowDy,
                                       boolean pixelHeading) {
        Typeface tf = bodyFace;
        float sx = 0.78f;
        textPaint.setTypeface(tf);
        strokePaint.setTypeface(tf);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextScaleX(sx);
        textPaint.setTextSize(size);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setTextAlign(Paint.Align.CENTER);
        strokePaint.setTextScaleX(sx);
        strokePaint.setTextSize(size);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        if (shadowColor != 0) {
            textPaint.setShader(null);
            strokePaint.setShader(null);
            strokePaint.setColor(shadowColor);
            strokePaint.setStrokeWidth(outlineW);
            c.drawText(s, cx + shadowDx, baseline + shadowDy, strokePaint);
            textPaint.setColor(shadowColor);
            c.drawText(s, cx + shadowDx, baseline + shadowDy, textPaint);
        }
        strokePaint.setShader(null);
        strokePaint.setColor(outlineColor);
        strokePaint.setStrokeWidth(outlineW);
        c.drawText(s, cx, baseline, strokePaint);
        float yTop = baseline - size * 0.76f;
        float yBottom = baseline + size * 0.02f;
        LinearGradient g = new LinearGradient(0f, yTop, 0f, yBottom,
                new int[]{topColor, midColor, bottomColor},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        textPaint.setShader(g);
        textPaint.setColor(Color.WHITE);
        c.drawText(s, cx, baseline, textPaint);
        textPaint.setShader(null);
        textPaint.setTypeface(bodyFace);
        strokePaint.setTypeface(bodyFace);
        textPaint.setTextScaleX(0.78f);
        strokePaint.setTextScaleX(0.78f);
    }

    private void drawPixelButton(Canvas c, RectF r, String label,
                                 int base, int highlight, int shadow, boolean selected, float textSize) {
        float cut = Math.min(6f, r.height() * 0.14f);
        float bw = Math.max(2f, Math.min(3f, r.height() * 0.065f));
        RectF sh = new RectF(r.left, r.top + 3.5f, r.right, r.bottom + 3.5f);
        uiShapePaint.setStyle(Paint.Style.FILL);
        uiShapePaint.setColor(Color.argb(88, 26, 18, 22));
        c.drawPath(pixelPath(sh, cut), uiShapePaint);
        if (selected) {
            RectF sel = new RectF(r.left - 2.5f, r.top - 2.5f, r.right + 2.5f, r.bottom + 2.5f);
            uiShapePaint.setColor(Color.rgb(255, 249, 232));
            c.drawPath(pixelPath(sel, cut + 2f), uiShapePaint);
        }
        uiShapePaint.setColor(C_DARK2);
        c.drawPath(pixelPath(r, cut), uiShapePaint);
        RectF in = new RectF(r.left + bw, r.top + bw, r.right - bw, r.bottom - bw);
        Path inner = pixelPath(in, Math.max(1f, cut - bw * 0.5f));
        uiShapePaint.setColor(base);
        c.drawPath(inner, uiShapePaint);
        c.save();
        c.clipPath(inner);
        float hiH = Math.max(2f, in.height() * 0.30f);
        uiShapePaint.setColor(highlight);
        c.drawRect(in.left, in.top, in.right, in.top + hiH, uiShapePaint);
        float loH = Math.max(2f, in.height() * 0.22f);
        uiShapePaint.setColor(shadow);
        c.drawRect(in.left, in.bottom - loH, in.right, in.bottom, uiShapePaint);
        uiShapePaint.setColor(Color.argb(38, 255, 255, 255));
        c.drawRect(in.left, in.top, in.left + 2.5f, in.bottom, uiShapePaint);
        uiShapePaint.setColor(Color.argb(38, 30, 20, 20));
        c.drawRect(in.right - 2.5f, in.top, in.right, in.bottom, uiShapePaint);
        c.restore();
        if (label != null && !label.isEmpty()) {
            float size = fitTextSize(label, textSize, r.width() - bw * 2f - 12f);
            textPaint.setTextSize(size);
            float baseline = centeredBaseline(textPaint, r.centerY());
            drawPixelText(c, label, r.centerX(), baseline, size,
                    selected ? Color.rgb(255, 252, 240) : Color.rgb(255, 250, 236),
                    C_DARK2, Math.max(2f, size * 0.11f),
                    Color.argb(110, 28, 18, 20), 1f, 1.6f);
        }
    }

    private void drawDifficultyButton(Canvas c, RectF r, int idx, boolean selected, float textSize) {
        if (idx == 0) {
            drawPixelButton(c, r, DIFF_NAMES[0], C_GRAY_BASE, C_GRAY_HI, C_GRAY_LO, selected, textSize);
        } else if (idx == 1) {
            drawPixelButton(c, r, DIFF_NAMES[1], C_ORANGE_BASE, C_ORANGE_HI, C_ORANGE_LO, selected, textSize);
        } else {
            drawPixelButton(c, r, DIFF_NAMES[2], C_RED_BASE, C_RED_HI, C_RED_LO, selected, textSize);
        }
    }

    private void drawPixelPanel(Canvas c, RectF r, int fill, int border,
                                float borderW, float drop, float cut) {
        if (drop > 0f) {
            RectF sh = new RectF(r.left, r.top + drop, r.right, r.bottom + drop);
            uiShapePaint.setStyle(Paint.Style.FILL);
            uiShapePaint.setColor(Color.argb(76, 20, 14, 18));
            c.drawPath(pixelPath(sh, cut), uiShapePaint);
        }
        uiShapePaint.setStyle(Paint.Style.FILL);
        uiShapePaint.setColor(border);
        c.drawPath(pixelPath(r, cut), uiShapePaint);
        RectF in = new RectF(r.left + borderW, r.top + borderW, r.right - borderW, r.bottom - borderW);
        Path inner = pixelPath(in, Math.max(1f, cut - borderW));
        uiShapePaint.setColor(fill);
        c.drawPath(inner, uiShapePaint);
        c.save();
        c.clipPath(inner);
        uiShapePaint.setColor(Color.argb(115, 255, 255, 255));
        c.drawRect(in.left, in.top, in.right, in.top + 2.5f, uiShapePaint);
        uiShapePaint.setColor(Color.argb(55, 110, 80, 55));
        c.drawRect(in.left, in.bottom - 3.5f, in.right, in.bottom, uiShapePaint);
        c.restore();
    }

    private void drawSettingsIcon(Canvas c, RectF r) {
        float left = r.left + 11f;
        float right = r.right - 11f;
        float cy = r.centerY();
        float span = right - left;
        uiShapePaint.setStyle(Paint.Style.FILL);
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * 10f;
            uiShapePaint.setColor(C_DARK2);
            c.drawRect(left - 1.5f, y - 3f, right + 1.5f, y + 3f, uiShapePaint);
            uiShapePaint.setColor(Color.rgb(255, 250, 236));
            c.drawRect(left, y - 1.2f, right, y + 1.2f, uiShapePaint);
            float kx = i == -1 ? left + span * 0.68f : i == 0 ? left + span * 0.34f : left + span * 0.54f;
            uiShapePaint.setColor(C_DARK2);
            c.drawRect(kx - 4.5f, y - 5f, kx + 4.5f, y + 5f, uiShapePaint);
            uiShapePaint.setColor(Color.rgb(255, 250, 236));
            c.drawRect(kx - 2.5f, y - 3f, kx + 2.5f, y + 3f, uiShapePaint);
        }
    }

    private static final int[][][] CLOUD_SPANS = {
            {{5, 8}, {10, 12}},
            {{3, 9}, {10, 13}},
            {{1, 12}, {13, 15}},
            {{0, 14}},
            {{0, 16}},
            {{1, 15}}
    };
    private static final int[] CLOUD_COLORS = {
            Color.rgb(246, 252, 248), Color.rgb(242, 250, 246),
            Color.rgb(234, 247, 241), Color.rgb(225, 242, 235),
            Color.rgb(211, 235, 226), Color.rgb(190, 224, 214)
    };

    private void drawPixelCloud(Canvas c, float x, float y, float block) {
        uiShapePaint.setStyle(Paint.Style.FILL);
        for (int row = 0; row < CLOUD_SPANS.length; row++) {
            uiShapePaint.setColor(CLOUD_COLORS[row]);
            for (int[] span : CLOUD_SPANS[row]) {
                c.drawRect(x + span[0] * block, y + row * block,
                        x + span[1] * block, y + (row + 1) * block, uiShapePaint);
            }
        }
    }

    private void drawGameOver(Canvas c) {
        c.drawRect(0, 0, worldW, WORLD_H, dimPaint);
        float overSize = fitHeadingSize("GAME OVER", 72f, worldW * 0.80f);
        drawPixelGradientText(c, "GAME OVER", worldW / 2f, 202f, overSize,
                Color.rgb(255, 249, 208), Color.rgb(255, 190, 76), Color.rgb(232, 82, 42),
                C_DARK, Math.max(3.5f, overSize * 0.07f), Color.rgb(108, 52, 32),
                overSize * 0.035f, overSize * 0.05f, true);

        RectF tag = new RectF(worldW / 2f - 64f, 220f, worldW / 2f + 64f, 252f);
        drawDifficultyButton(c, tag, diff, false, fitTextSize("NORMAL", 24f, tag.width() - 16f));

        float pw = Math.min(worldW - 76f, 312f);
        RectF panel = new RectF((worldW - pw) / 2f, 274f, (worldW + pw) / 2f, 424f);
        drawPixelPanel(c, panel, C_PANEL, C_DARK, 4f, 5f, 9f);

        float midX = worldW / 2f;
        float halfW = pw / 2f;
        uiShapePaint.setColor(Color.argb(85, 122, 92, 72));
        c.drawRect(midX - 1f, panel.top + 22f, midX + 1f, panel.bottom - 22f, uiShapePaint);

        drawPlainText(c, "SCORE", panel.left + halfW / 2f, panel.top + 42f, 24f, C_MUTED);
        drawPlainText(c, newBest ? "NEW BEST" : "BEST", panel.right - halfW / 2f,
                panel.top + 42f, 24f, newBest ? Color.rgb(224, 126, 26) : C_MUTED);

        float valueBaseline = panel.top + 112f;
        drawPlainText(c, String.valueOf(score), panel.left + halfW / 2f, valueBaseline + 3f,
                62f, Color.rgb(224, 198, 156));
        drawPlainText(c, String.valueOf(score), panel.left + halfW / 2f, valueBaseline,
                62f, C_DARK);
        drawPlainText(c, String.valueOf(best), panel.right - halfW / 2f, valueBaseline + 3f,
                62f, Color.rgb(224, 198, 156));
        drawPlainText(c, String.valueOf(best), panel.right - halfW / 2f, valueBaseline,
                62f, C_DARK);

        float bw = 220f, bh = 58f;
        restartRect.set(midX - bw / 2f, 458f, midX + bw / 2f, 458f + bh);
        drawPixelButton(c, restartRect, "RESTART", C_GREEN_BASE, C_GREEN_HI, C_GREEN_LO,
                true, 38f);
    }

    private void render(Canvas c) {
        c.drawColor(Color.rgb(82, 191, 202));
        c.save();
        c.scale(scale, scale);

        // background (tiled, slow parallax); sits so its bottom meets the world bottom
        for (float x = -bgOffset; x < worldW; x += bg.getWidth()) drawBitmap(c, bg, x, 0, 1f, 1f);

        // pixel-art clouds drifting slowly across the sky (wrapped so a cloud is always on screen)
        float cloudScale = Math.max(0.78f, Math.min(1f, worldW / 432f));
        float hiBlock = 9f * cloudScale;
        float hiW = 16f * hiBlock;
        float highWrap = worldW + hiW + 40f;
        float highShift = (bgOffset * 0.05f) % highWrap;
        float cloudX = worldW - hiW - 8f - highShift;
        drawPixelCloud(c, cloudX, 246f, hiBlock);
        drawPixelCloud(c, cloudX + highWrap, 246f, hiBlock);
        float loBlock = 7.5f * cloudScale;
        float loW = 16f * loBlock;
        float lowWrap = worldW + loW + 40f;
        float lowShift = (bgOffset * 0.04f) % lowWrap;
        float cloudX2 = -4f - lowShift;
        drawPixelCloud(c, cloudX2, 344f, loBlock);
        drawPixelCloud(c, cloudX2 + lowWrap, 344f, loBlock);

        // pipes
        for (Pipe p : pipes) {
            drawBitmap(c, pipeTop, p.x, p.gapY - PIPE_GAP / 2 - pipeH(), PIPE_SCALE, PIPE_SCALE);
            drawBitmap(c, pipeBottom, p.x, p.gapY + PIPE_GAP / 2, PIPE_SCALE, PIPE_SCALE);
        }

        // ground
        for (float x = -groundOffset; x < worldW; x += ground.getWidth()) drawBitmap(c, ground, x, GROUND_Y, 1f, 1f);

        // bird
        int frame = state == State.DEAD ? 1 : wingSeq[(int) (animTime * 12) % wingSeq.length];
        Bitmap b = bird[frame];
        c.save();
        c.translate(BIRD_X, birdY);
        c.rotate(birdAngle);
        drawBitmap(c, b, -b.getWidth() * BIRD_SCALE / 2f, -b.getHeight() * BIRD_SCALE / 2f, BIRD_SCALE, BIRD_SCALE);
        c.restore();

        // HUD
        if (state == State.READY) {
            float titleSize = fitHeadingSize("FLAPPY BIRD", 72f, worldW * 0.80f);
            drawPixelGradientText(c, "FLAPPY BIRD", worldW / 2f, 212f, titleSize,
                    Color.rgb(255, 252, 232), Color.rgb(255, 233, 150), Color.rgb(247, 180, 66),
                    C_DARK, Math.max(3.5f, titleSize * 0.07f), Color.rgb(128, 73, 35),
                    titleSize * 0.035f, titleSize * 0.05f, true);
            float tapSize = fitTextSize("Tap to start", 48f, worldW - 40f);
            drawPixelText(c, "Tap to start", worldW / 2f, 468f, tapSize,
                    Color.rgb(255, 250, 236), C_DARK, Math.max(3.5f, tapSize * 0.08f),
                    Color.rgb(95, 62, 44), tapSize * 0.045f, tapSize * 0.07f);
            String bestLabel = "Best  " + best;
            float bestSize = fitTextSize(bestLabel, 36f, worldW - 40f);
            drawPixelText(c, bestLabel, worldW / 2f, 522f, bestSize,
                    Color.rgb(255, 250, 236), C_DARK, Math.max(3.5f, bestSize * 0.10f),
                    Color.rgb(95, 62, 44), bestSize * 0.05f, bestSize * 0.07f);

            // RANKS button (top-left)
            ranksRect.set(22f, 24f, 140f, 80f);
            drawPixelButton(c, ranksRect, "RANKS", C_GRAY_BASE, C_GRAY_HI, C_GRAY_LO,
                    false, 32f);

            // difficulty selector
            float margin = 38f, gap = 10f, bh = 51f, by = 555f;
            float bw = (worldW - 2f * margin - 2f * gap) / 3f;
            float diffTextSize = fitTextSize("NORMAL", 31f, bw - 18f);
            for (int i = 0; i < 3; i++) {
                diffRects[i].set(margin + i * (bw + gap), by,
                        margin + i * (bw + gap) + bw, by + bh);
                drawDifficultyButton(c, diffRects[i], i, i == diff, diffTextSize);
            }
        } else if (state == State.PLAYING || deadTime <= 0.4f) {
            String scoreLabel = String.valueOf(score);
            float hudSize = fitTextSize(scoreLabel, 78f, worldW * 0.5f);
            drawPixelGradientText(c, scoreLabel, worldW / 2f, 132f, hudSize,
                    Color.rgb(255, 250, 230), Color.rgb(255, 222, 130), Color.rgb(246, 166, 55),
                    C_DARK, Math.max(4f, hudSize * 0.08f), Color.rgb(128, 73, 35),
                    hudSize * 0.04f, hudSize * 0.06f, false);
        }

        if (state == State.DEAD && deadTime > 0.4f) {
            drawGameOver(c);
        }

        // Settings button (top-right)
        settingsRect.set(worldW - 22f - 52f, 24f, worldW - 22f, 80f);
        drawPixelButton(c, settingsRect, "", C_GRAY_BASE, C_GRAY_HI, C_GRAY_LO,
                false, 1f);
        drawSettingsIcon(c, settingsRect);

        if (flash > 0) {
            flashPaint.setAlpha((int) (flash * 200));
            c.drawRect(0, 0, worldW, WORLD_H, flashPaint);
        }
        if (settingsOpen) drawSettingsOverlay(c);
        if (ranksOpen) drawRanksOverlay(c);
        c.restore();
    }

    private void drawSettingsOverlay(Canvas c) {
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);

        float panelW = Math.min(worldW - 36f, 316f);
        float panelH = 430f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(56f, (WORLD_H - panelH) / 2f - 16f);

        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        drawPixelPanel(c, panel, C_PANEL, C_DARK, 4f, 5f, 9f);

        drawPlainText(c, "SETTINGS", worldW / 2f, py + 55f, 38f, Color.rgb(224, 196, 150));
        drawPlainText(c, "SETTINGS", worldW / 2f, py + 52f, 38f, C_DARK);

        float rowX = px + 22f;
        float rowW = panelW - 44f;
        float rowH = 58f;
        float firstY = py + 72f;
        soundSettingRect.set(rowX, firstY, rowX + rowW, firstY + rowH);
        vibrationSettingRect.set(rowX, firstY + rowH + 10f, rowX + rowW, firstY + 2 * rowH + 10f);
        drawSettingRow(c, soundSettingRect, "SOUND", soundEnabled);
        drawSettingRow(c, vibrationSettingRect, "VIBRATION", vibrationEnabled);

        nicknameSettingRect.set(rowX, firstY + 2 * (rowH + 10f), rowX + rowW,
                firstY + 3 * rowH + 20f);
        drawNicknameRow(c, nicknameSettingRect);

        settingsCheckRect.set(rowX, py + 280f, rowX + rowW, py + 326f);
        drawPixelButton(c, settingsCheckRect, "CHECK FOR UPDATES", C_GRAY_BASE, C_GRAY_HI,
                C_GRAY_LO, false, 21f);

        settingsCloseRect.set(rowX, py + 340f, rowX + rowW, py + 394f);
        drawPixelButton(c, settingsCloseRect, "DONE", C_GREEN_BASE, C_GREEN_HI,
                C_GREEN_LO, true, 32f);
    }

    private void drawSettingRow(Canvas c, RectF rect, String label, boolean enabled) {
        drawPixelPanel(c, rect, C_ROW, C_ROW_BORDER, 2.5f, 0f, 7f);

        labelPaint.setColor(C_DARK);
        labelPaint.setTextScaleX(0.78f);
        labelPaint.setTextSize(26f);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        c.drawText(label, rect.left + 18f, centeredBaseline(labelPaint, rect.centerY()), labelPaint);

        float tw = 78f, th = 36f;
        float tx = rect.right - 16f - tw;
        float ty = rect.centerY() - th / 2f;
        toggleTrackRect.set(tx, ty, tx + tw, ty + th);
        drawPixelPanel(c, toggleTrackRect,
                enabled ? C_GREEN_BASE : Color.rgb(150, 144, 154),
                C_DARK, 2.5f, 0f, 6f);

        float kx = enabled ? tx + tw - th / 2f : tx + th / 2f;
        RectF knob = new RectF(kx - 12f, rect.centerY() - 12f, kx + 12f, rect.centerY() + 12f);
        drawPixelPanel(c, knob, C_CREAM, C_DARK, 2.4f, 0f, 4f);
    }

    private void drawNicknameRow(Canvas c, RectF rect) {
        drawPixelPanel(c, rect, C_ROW, C_ROW_BORDER, 2.5f, 0f, 7f);
        labelPaint.setColor(C_DARK);
        labelPaint.setTextScaleX(0.78f);
        labelPaint.setTextSize(26f);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        c.drawText("NICKNAME", rect.left + 18f, centeredBaseline(labelPaint, rect.centerY()), labelPaint);
        String name = hasNickname() ? nickname : "Set name";
        labelPaint.setTextSize(20f);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(name, rect.right - 16f, centeredBaseline(labelPaint, rect.centerY()), labelPaint);
    }

    private void drawRanksOverlay(Canvas c) {
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);
        ranksListRect.setEmpty();

        float panelW = Math.min(worldW - 36f, 328f);
        float panelH = 560f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(48f, (WORLD_H - panelH) / 2f - 10f);

        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        drawPixelPanel(c, panel, C_PANEL, C_DARK, 4f, 5f, 9f);

        drawPlainText(c, "RANKS", worldW / 2f, py + 55f, 38f, Color.rgb(224, 196, 150));
        drawPlainText(c, "RANKS", worldW / 2f, py + 52f, 38f, C_DARK);

        // Difficulty tabs.
        float tabX = px + 22f;
        float tabW = (panelW - 44f - 16f) / 3f;
        float tabY = py + 74f;
        float tabH = 42f;
        float tabTextSize = fitTextSize("NORMAL", Math.min(23f, tabW * 0.265f), tabW - 16f);
        for (int i = 0; i < 3; i++) {
            ranksTabRects[i].set(tabX + i * (tabW + 8f), tabY,
                    tabX + i * (tabW + 8f) + tabW, tabY + tabH);
            drawDifficultyButton(c, ranksTabRects[i], i, i == ranksMode, tabTextSize);
        }

        // Loading / offline / empty / list states.
        if (ranksLoading) {
            drawPlainText(c, "Loading...", worldW / 2f, py + 300f, 28f, C_DARK);
        } else if (ranksOffline) {
            drawPlainText(c, "OFFLINE", worldW / 2f, py + 268f, 32f, C_DARK);
            drawPlainText(c, "Couldn't load scores", worldW / 2f, py + 306f, 24f, C_MUTED);
            ranksRetryRect.set(px + 22f, py + 336f, px + panelW - 22f, py + 384f);
            drawPixelButton(c, ranksRetryRect, "TAP TO RETRY", C_ORANGE_BASE, C_ORANGE_HI,
                    C_ORANGE_LO, false, 26f);
        } else if (ranksEntries.isEmpty()) {
            drawPlainText(c, "NO SCORES YET", worldW / 2f, py + 300f, 28f, C_DARK);
        } else {
            float rowX = px + 22f;
            float rowW = panelW - 44f;
            float listTop = py + 128f;
            float listBottom = listTop + RANKS_LIST_H;
            ranksListRect.set(rowX, listTop, rowX + rowW, listBottom);

            float maxScroll = maxRanksScroll();
            if (ranksScroll > maxScroll) ranksScroll = maxScroll;
            if (ranksScroll < 0f) ranksScroll = 0f;

            c.save();
            c.clipRect(ranksListRect);
            int count = ranksEntries.size();
            for (int i = 0; i < count; i++) {
                float y = listTop + i * (RANKS_ROW_H + RANKS_ROW_GAP) - ranksScroll;
                if (y + RANKS_ROW_H <= listTop || y >= listBottom) continue;
                Leaderboard.Entry entry = ranksEntries.get(i);
                RectF row = new RectF(rowX, y, rowX + rowW, y + RANKS_ROW_H);
                drawPixelPanel(c, row, C_ROW, C_ROW_BORDER, 1.8f, 0f, 5f);
                textPaint.setTextSize(19f);
                float baseline = centeredBaseline(textPaint, row.centerY());
                drawPlainTextLeft(c, String.valueOf(i + 1), row.left + 12f, baseline, 19f, C_MUTED);
                drawPlainTextLeft(c, entry.name, row.left + 40f, baseline, 19f, C_DARK);
                drawPlainTextRight(c, String.valueOf(entry.score), row.right - 12f,
                        baseline, 19f, C_DARK);
            }
            c.restore();

            if (maxScroll > 0f) {
                float trackX = rowX + rowW + 7f;
                float trackTop = listTop;
                float trackH = RANKS_LIST_H;
                uiShapePaint.setColor(Color.argb(70, 96, 71, 56));
                c.drawRect(trackX, trackTop, trackX + 4f, trackTop + trackH, uiShapePaint);
                float contentH = RANKS_LIST_H + maxScroll;
                float thumbH = Math.max(28f, trackH * (RANKS_LIST_H / contentH));
                float thumbY = trackTop + (ranksScroll / maxScroll) * (trackH - thumbH);
                uiShapePaint.setColor(C_ROW_BORDER);
                c.drawRect(trackX, thumbY, trackX + 4f, thumbY + thumbH, uiShapePaint);
            }
        }

        ranksCloseRect.set(px + 22f, py + panelH - 85f, px + panelW - 22f,
                py + panelH - 35f);
        drawPixelButton(c, ranksCloseRect, "CLOSE", C_GREEN_BASE, C_GREEN_HI,
                C_GREEN_LO, true, 32f);
    }

    // ---- Input ----
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        float wx = e.getX() / scale, wy = e.getY() / scale;
        if (ranksOpen && action != MotionEvent.ACTION_DOWN) {
            if (ranksDragging) {
                if (action == MotionEvent.ACTION_MOVE) {
                    float dy = wy - ranksTouchStartY;
                    float max = maxRanksScroll();
                    ranksScroll = Math.max(0f,
                            Math.min(max, ranksDragStartScroll - dy));
                } else if (action == MotionEvent.ACTION_UP
                        || action == MotionEvent.ACTION_CANCEL) {
                    ranksDragging = false;
                }
            }
            return true;
        }
        if (action != MotionEvent.ACTION_DOWN) return true;
        if (settingsOpen) {
            if (soundSettingRect.contains(wx, wy)) {
                setSoundEnabled(!soundEnabled);
                if (soundEnabled) play(sFlap);
            } else if (vibrationSettingRect.contains(wx, wy)) {
                setVibrationEnabled(!vibrationEnabled);
                if (vibrationEnabled) vibrate(18);
            } else if (nicknameSettingRect.contains(wx, wy)) {
                if (settingsListener != null) settingsListener.onEditNickname();
            } else if (settingsCheckRect.contains(wx, wy)) {
                checkForUpdatesFromSettings();
            } else if (settingsCloseRect.contains(wx, wy)) {
                onSettingsClosed();
            }
            return true;
        }
        if (ranksOpen) {
            for (int i = 0; i < 3; i++) {
                if (ranksTabRects[i].contains(wx, wy)) {
                    if (i != ranksMode) loadRanks(i);
                    return true;
                }
            }
            if (ranksOffline && ranksRetryRect.contains(wx, wy)) {
                loadRanks(ranksMode);
            } else if (ranksCloseRect.contains(wx, wy)) {
                closeRanksIfOpen();
            } else if (ranksListRect.contains(wx, wy)
                    && ranksEntries.size() > RANKS_VISIBLE_ROWS) {
                ranksDragging = true;
                ranksTouchStartY = wy;
                ranksDragStartScroll = ranksScroll;
            }
            return true;
        }
        if (settingsRect.contains(wx, wy)) {
            openSettings();
            return true;
        }
        switch (state) {
            case READY:
                if (ranksRect.contains(wx, wy)) {
                    openRanks();
                    return true;
                }
                for (int i = 0; i < 3; i++) {
                    if (diffRects[i].contains(wx, wy)) {
                        if (i != diff) setDifficulty(i, true);
                        return true;
                    }
                }
                state = State.PLAYING;
                flap();
                break;
            case PLAYING:
                flap();
                break;
            case DEAD:
                if (deadTime > 0.4f && restartRect.contains(wx, wy)) resetGame();
                break;
        }
        return true;
    }

    // ---- Loop / lifecycle ----
    @Override
    public void run() {
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float dt = Math.min(0.033f, (now - last) / 1e9f);
            last = now;
            update(dt);
            Canvas c = null;
            try {
                c = holder.lockCanvas();
                if (c != null) synchronized (holder) { render(c); }
            } finally {
                if (c != null) holder.unlockCanvasAndPost(c);
            }
            try { Thread.sleep(4); } catch (InterruptedException ignored) { }
        }
    }

    public void resume() {
        if (running || !holder.getSurface().isValid()) return;
        running = true;
        thread = new Thread(this, "game");
        thread.start();
    }

    public void pause() {
        running = false;
        if (thread != null) {
            try { thread.join(); } catch (InterruptedException ignored) { }
            thread = null;
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder h) { resume(); }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hgt) {
        scale = hgt / WORLD_H;
        worldW = w / scale;
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) { pause(); }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (sounds != null) { sounds.release(); sounds = null; }
    }
}
