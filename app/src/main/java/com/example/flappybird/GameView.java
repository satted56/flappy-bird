package com.example.flappybird;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
    private static final float GROUND_Y = 600f;          // top of ground strip
    private static final float MAX_FALL = 900f;
    private static final float PIPE_SCALE = 1.2f;
    private static final float BIRD_SCALE = 1.25f;
    private static final float BIRD_X = 120f;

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
    private Bitmap bgNight, groundNight, pipeBottomNight, pipeTopNight;
    private final Bitmap[] bird = new Bitmap[3];
    private final int[] wingSeq = {0, 1, 2, 1};

    private final Paint spritePaint = new Paint();       // no filtering = crisp pixels
    private final Paint textPaint = new Paint();
    private final Paint strokePaint = new Paint();
    private final Paint flashPaint = new Paint();
    private final Matrix matrix = new Matrix();
    private final RectF dst = new RectF();

    private float scale = 1f, worldW = 432f;
    private State state = State.READY;
    private final ArrayList<Pipe> pipes = new ArrayList<>();
    private final Random rng = new Random();

    private float birdY, birdVY, birdAngle;
    private float bgOffset, groundOffset, animTime, deadTime, flash;
    private int score, best;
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
    private static final String KEY_NIGHT = "night_mode";
    private volatile boolean soundEnabled;
    private volatile boolean vibrationEnabled;
    private volatile boolean nightMode;
    private volatile boolean settingsOpen;
    private final RectF settingsRect = new RectF();
    private final RectF soundSettingRect = new RectF();
    private final RectF vibrationSettingRect = new RectF();
    private final RectF nightSettingRect = new RectF();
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
        if (!readBoolean("leaderboard_reset_v2", false)) {
            prefs.edit()
                    .remove(KEY_NICKNAME)
                    .remove(KEY_PLAYER_ID)
                    .remove("best0")
                    .remove("best1")
                    .remove("best2")
                    .putBoolean("leaderboard_reset_v2", true)
                    .apply();
        }
        playerId = ensurePlayerId();
        nickname = readString(KEY_NICKNAME, null);
        if (nickname != null) {
            nickname = nickname.trim();
            if (nickname.isEmpty() || nickname.length() > Leaderboard.MAX_NAME_LENGTH) {
                nickname = null;
            }
        }
        soundEnabled = readBoolean(KEY_SOUND, true);
        vibrationEnabled = readBoolean(KEY_VIBRATION, true);
        nightMode = readBoolean(KEY_NIGHT, false);
        setDifficulty(readInt("diff", 1), false);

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
        Typeface face;
        try {
            face = Typeface.createFromAsset(context.getAssets(), "fonts/Inter-Bold.ttf");
        } catch (Exception e) {
            face = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);
        }
        textPaint.setTypeface(face);
        textPaint.setAntiAlias(true);
        labelPaint.setColor(Color.rgb(84, 56, 71));
        labelPaint.setTypeface(face);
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
        best = readInt("best" + d, 0);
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

        try {
            bgNight = load("bg_night.png");
            groundNight = load("ground_night.png");
            pipeBottomNight = load("pipe_night.png");
            Matrix flipNight = new Matrix();
            flipNight.preScale(1, -1);
            pipeTopNight = Bitmap.createBitmap(pipeBottomNight, 0, 0,
                    pipeBottomNight.getWidth(), pipeBottomNight.getHeight(), flipNight, false);
        } catch (RuntimeException e) {
            bgNight = bg;
            groundNight = ground;
            pipeBottomNight = pipeBottom;
            pipeTopNight = pipeTop;
        }
    }

    private Bitmap activeBg() { return nightMode ? bgNight : bg; }
    private Bitmap activeGround() { return nightMode ? groundNight : ground; }
    private Bitmap activePipeBottom() { return nightMode ? pipeBottomNight : pipeBottom; }
    private Bitmap activePipeTop() { return nightMode ? pipeTopNight : pipeTop; }

    // ---- Game logic ----
    private void resetGame() {
        pipes.clear();
        birdY = GROUND_Y / 2f - 20f;
        birdVY = 0;
        birdAngle = 0;
        score = 0;
        deadTime = 0;
        flash = 0;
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
        String id = readString(KEY_PLAYER_ID, null);
        if (id == null || id.trim().isEmpty()) {
            String androidId = null;
            try {
                androidId = Settings.Secure.getString(getContext().getContentResolver(),
                        Settings.Secure.ANDROID_ID);
            } catch (Exception ignored) {
            }
            if (androidId != null && !androidId.trim().isEmpty()) {
                id = UUID.nameUUIDFromBytes(("flappybird:" + androidId)
                        .getBytes(StandardCharsets.UTF_8)).toString();
            } else {
                id = UUID.randomUUID().toString();
            }
            prefs.edit().putString(KEY_PLAYER_ID, id).apply();
        }
        return id;
    }

    private boolean readBoolean(String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (ClassCastException e) {
            prefs.edit().remove(key).apply();
            return def;
        }
    }

    private int readInt(String key, int def) {
        try {
            return prefs.getInt(key, def);
        } catch (ClassCastException e) {
            prefs.edit().remove(key).apply();
            return def;
        }
    }

    private String readString(String key, String def) {
        try {
            return prefs.getString(key, def);
        } catch (ClassCastException e) {
            prefs.edit().remove(key).apply();
            return def;
        }
    }

    public boolean hasNickname() {
        return nickname != null && !nickname.isEmpty();
    }

    public String getNickname() {
        return nickname;
    }

    public void claimNickname(String name, Leaderboard.Callback<Leaderboard.NameResult> callback) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > Leaderboard.MAX_NAME_LENGTH) {
            if (callback != null) callback.onResult(Leaderboard.NameResult.ERROR);
            return;
        }
        Leaderboard.claimName(playerId, trimmed, result -> {
            if (result == Leaderboard.NameResult.OK) {
                nickname = trimmed;
                prefs.edit().putString(KEY_NICKNAME, trimmed).apply();
                resubmitSavedBests();
            }
            if (callback != null) callback.onResult(result);
        });
    }

    /** Re-sends the stored personal best for every difficulty on startup. */
    public void resubmitSavedBests() {
        if (!hasNickname()) return;
        for (int i = 0; i < 3; i++) {
            int saved = readInt("best" + i, 0);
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

    public boolean isNightMode() {
        return nightMode;
    }

    public void setNightMode(boolean enabled) {
        nightMode = enabled;
        prefs.edit().putBoolean(KEY_NIGHT, enabled).apply();
        vibrate(18);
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

    private float pipeW() { return activePipeBottom().getWidth() * PIPE_SCALE; }
    private float pipeH() { return activePipeBottom().getHeight() * PIPE_SCALE; }

    private void update(float dt) {
        if (settingsOpen || ranksOpen) return;
        animTime += dt;
        if (flash > 0) flash = Math.max(0, flash - dt * 3f);

        if (state != State.DEAD) {
            groundOffset = (groundOffset + SPEED * dt) % activeGround().getWidth();
            bgOffset = (bgOffset + SPEED * 0.25f * dt) % activeBg().getWidth();
        }

        switch (state) {
            case READY:
                birdY = (GROUND_Y / 2f - 20f) + (float) Math.sin(animTime * 5f) * 8f;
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

    private void render(Canvas c) {
        Bitmap bgActive = activeBg();
        Bitmap groundActive = activeGround();
        Bitmap pipeTopActive = activePipeTop();
        Bitmap pipeBottomActive = activePipeBottom();
        c.drawColor(nightMode ? Color.rgb(18, 17, 49) : Color.rgb(82, 191, 202));
        c.save();
        c.scale(scale, scale);

        // background (tiled, slow parallax); sits so its bottom meets the world bottom
        for (float x = -bgOffset; x < worldW; x += bgActive.getWidth()) drawBitmap(c, bgActive, x, 0, 1f, 1f);

        // pipes
        for (Pipe p : pipes) {
            drawBitmap(c, pipeTopActive, p.x, p.gapY - PIPE_GAP / 2 - pipeH(), PIPE_SCALE, PIPE_SCALE);
            drawBitmap(c, pipeBottomActive, p.x, p.gapY + PIPE_GAP / 2, PIPE_SCALE, PIPE_SCALE);
        }

        // ground
        for (float x = -groundOffset; x < worldW; x += groundActive.getWidth()) drawBitmap(c, groundActive, x, GROUND_Y, 1f, 1f);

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
            drawText(c, "FLAPPY BIRD", worldW / 2, 190, 44);
            drawText(c, "Tap to start", worldW / 2, 420, 40);
            drawText(c, "Best  " + best, worldW / 2, 475, 32);

            // RANKS button (top-left)
            float rw = 108f, rh = 44f, rm = 20f;
            ranksRect.set(rm, rm, rm + rw, rm + rh);
            c.drawRoundRect(ranksRect, 12f, 12f, settingsBgPaint);
            c.drawRoundRect(ranksRect, 12f, 12f, settingsBorderPaint);
            drawText(c, "RANKS", ranksRect.centerX(), ranksRect.centerY() + 7f, 20f);

            // difficulty selector
            float bw = Math.min(100f, (worldW - 40f) / 3f - 8f), bh = 52f, gap = 8f;
            float startX = worldW / 2 - (3 * bw + 2 * gap) / 2;
            for (int i = 0; i < 3; i++) {
                diffRects[i].set(startX + i * (bw + gap), 500, startX + i * (bw + gap) + bw, 500 + bh);
                boolean sel = i == diff;
                int[] cols = {Color.rgb(115, 191, 46), Color.rgb(236, 154, 36), Color.rgb(214, 62, 38)};
                Paint fill = new Paint();
                fill.setColor(sel ? cols[i] : Color.argb(150, 84, 56, 71));
                c.drawRoundRect(diffRects[i], 10, 10, fill);
                Paint edge = new Paint();
                edge.setStyle(Paint.Style.STROKE);
                edge.setStrokeWidth(sel ? 5 : 2);
                edge.setColor(sel ? Color.WHITE : Color.rgb(84, 56, 71));
                c.drawRoundRect(diffRects[i], 10, 10, edge);
                drawText(c, DIFF_NAMES[i], diffRects[i].centerX(), diffRects[i].centerY() + 8, 20);
            }
        } else {
            drawText(c, String.valueOf(score), worldW / 2, 140, 84);
        }

        if (state == State.DEAD && deadTime > 0.4f) {
            drawText(c, "GAME OVER", worldW / 2, 250, 48);
            drawText(c, DIFF_NAMES[diff], worldW / 2, 300, 28);
            drawText(c, "Score  " + score, worldW / 2, 350, 44);
            drawText(c, "Best  " + best, worldW / 2, 402, 44);
            float rw = restart.getWidth() * 1.6f, rh = restart.getHeight() * 1.6f;
            restartRect.set(worldW / 2 - rw / 2, 450, worldW / 2 + rw / 2, 450 + rh);
            c.drawBitmap(restart, null, restartRect, spritePaint);
        }

        // Settings button (top-right)
        float ss = 44f, sm = 20f;
        settingsRect.set(worldW - sm - ss, sm, worldW - sm, sm + ss);
        c.drawRoundRect(settingsRect, 12f, 12f, settingsBgPaint);
        c.drawRoundRect(settingsRect, 12f, 12f, settingsBorderPaint);
        float left = settingsRect.left + 11f;
        float right = settingsRect.right - 11f;
        float cy = settingsRect.centerY();
        float span = right - left;
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * 8.5f;
            c.drawLine(left, y, right, y, settingsIconPaint);
            float kx = i == -1 ? left + span * 0.68f : i == 0 ? left + span * 0.34f : left + span * 0.54f;
            c.drawCircle(kx, y, 3.2f, settingsKnobPaint);
        }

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
        float panelH = 498f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(56f, (WORLD_H - panelH) / 2f - 16f);

        RectF shadow = new RectF(px, py + 6f, px + panelW, py + panelH + 6f);
        c.drawRoundRect(shadow, 24f, 24f, panelShadowPaint);
        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        c.drawRoundRect(panel, 24f, 24f, panelPaint);
        c.drawRoundRect(panel, 24f, 24f, panelStrokePaint);

        drawText(c, "SETTINGS", worldW / 2f, py + 54f, 34f);

        float rowX = px + 22f;
        float rowW = panelW - 44f;
        float rowH = 58f;
        float firstY = py + 72f;
        soundSettingRect.set(rowX, firstY, rowX + rowW, firstY + rowH);
        vibrationSettingRect.set(rowX, firstY + rowH + 10f, rowX + rowW, firstY + 2 * rowH + 10f);
        nightSettingRect.set(rowX, firstY + 2 * (rowH + 10f), rowX + rowW,
                firstY + 3 * rowH + 20f);
        drawSettingRow(c, soundSettingRect, "SOUND", soundEnabled);
        drawSettingRow(c, vibrationSettingRect, "VIBRATION", vibrationEnabled);
        drawSettingRow(c, nightSettingRect, "NIGHT MODE", nightMode);

        nicknameSettingRect.set(rowX, firstY + 3 * (rowH + 10f), rowX + rowW,
                firstY + 4 * rowH + 30f);
        drawNicknameRow(c, nicknameSettingRect);

        settingsCheckRect.set(rowX, py + 356f, rowX + rowW, py + 402f);
        c.drawRoundRect(settingsCheckRect, 14f, 14f, rowPaint);
        c.drawRoundRect(settingsCheckRect, 14f, 14f, toggleBorderPaint);
        labelPaint.setTextSize(18f);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        c.drawText("CHECK FOR UPDATES", settingsCheckRect.centerX(),
                settingsCheckRect.centerY() + 6f, labelPaint);

        settingsCloseRect.set(rowX, py + 416f, rowX + rowW, py + 470f);
        togglePaint.setColor(Color.rgb(115, 191, 46));
        c.drawRoundRect(settingsCloseRect, 16f, 16f, togglePaint);
        c.drawRoundRect(settingsCloseRect, 16f, 16f, settingsBorderPaint);
        drawText(c, "DONE", settingsCloseRect.centerX(), settingsCloseRect.centerY() + 9f, 24f);
    }

    private void drawSettingRow(Canvas c, RectF rect, String label, boolean enabled) {
        c.drawRoundRect(rect, 16f, 16f, rowPaint);
        labelPaint.setTextSize(22f);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        c.drawText(label, rect.left + 18f, rect.centerY() + 8f, labelPaint);

        float tw = 78f, th = 36f;
        float tx = rect.right - 16f - tw;
        float ty = rect.centerY() - th / 2f;
        toggleTrackRect.set(tx, ty, tx + tw, ty + th);
        togglePaint.setColor(enabled ? Color.rgb(115, 191, 46) : Color.rgb(155, 143, 150));
        c.drawRoundRect(toggleTrackRect, th / 2f, th / 2f, togglePaint);
        c.drawRoundRect(toggleTrackRect, th / 2f, th / 2f, toggleBorderPaint);

        float kx = enabled ? tx + tw - th / 2f : tx + th / 2f;
        c.drawCircle(kx, rect.centerY(), 13f, settingsKnobPaint);
        c.drawCircle(kx, rect.centerY(), 13f, toggleBorderPaint);
    }

    private void drawNicknameRow(Canvas c, RectF rect) {
        c.drawRoundRect(rect, 16f, 16f, rowPaint);
        c.drawRoundRect(rect, 16f, 16f, toggleBorderPaint);
        labelPaint.setTextSize(20f);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        c.drawText("NICKNAME", rect.left + 18f, rect.centerY() + 7f, labelPaint);
        String name = hasNickname() ? nickname : "Set name";
        labelPaint.setTextSize(13f);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(name, rect.right - 16f, rect.centerY() + 5f, labelPaint);
    }

    private void drawRanksOverlay(Canvas c) {
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);
        ranksListRect.setEmpty();

        float panelW = Math.min(worldW - 36f, 328f);
        float panelH = 560f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(48f, (WORLD_H - panelH) / 2f - 10f);

        RectF shadow = new RectF(px, py + 6f, px + panelW, py + panelH + 6f);
        c.drawRoundRect(shadow, 24f, 24f, panelShadowPaint);
        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        c.drawRoundRect(panel, 24f, 24f, panelPaint);
        c.drawRoundRect(panel, 24f, 24f, panelStrokePaint);

        drawText(c, "RANKS", worldW / 2f, py + 52f, 34f);

        // Difficulty tabs.
        float tabX = px + 22f;
        float tabW = (panelW - 44f - 16f) / 3f;
        float tabY = py + 74f;
        float tabH = 42f;
        int[] cols = {Color.rgb(115, 191, 46), Color.rgb(236, 154, 36), Color.rgb(214, 62, 38)};
        for (int i = 0; i < 3; i++) {
            ranksTabRects[i].set(tabX + i * (tabW + 8f), tabY,
                    tabX + i * (tabW + 8f) + tabW, tabY + tabH);
            boolean sel = i == ranksMode;
            togglePaint.setColor(sel ? cols[i] : Color.argb(150, 84, 56, 71));
            c.drawRoundRect(ranksTabRects[i], 12f, 12f, togglePaint);
            c.drawRoundRect(ranksTabRects[i], 12f, 12f,
                    sel ? settingsBorderPaint : toggleBorderPaint);
            drawText(c, DIFF_NAMES[i], ranksTabRects[i].centerX(),
                    ranksTabRects[i].centerY() + 7f, 18f);
        }

        // Loading / offline / empty / list states.
        if (ranksLoading) {
            drawText(c, "Loading...", worldW / 2f, py + 300f, 28f);
        } else if (ranksOffline) {
            drawText(c, "OFFLINE", worldW / 2f, py + 268f, 30f);
            drawText(c, "Couldn't load scores", worldW / 2f, py + 306f, 22f);
            ranksRetryRect.set(px + 22f, py + 336f, px + panelW - 22f, py + 382f);
            c.drawRoundRect(ranksRetryRect, 14f, 14f, rowPaint);
            c.drawRoundRect(ranksRetryRect, 14f, 14f, toggleBorderPaint);
            labelPaint.setTextSize(18f);
            labelPaint.setTextAlign(Paint.Align.CENTER);
            c.drawText("TAP TO RETRY", ranksRetryRect.centerX(),
                    ranksRetryRect.centerY() + 6f, labelPaint);
        } else if (ranksEntries.isEmpty()) {
            drawText(c, "NO SCORES YET", worldW / 2f, py + 300f, 26f);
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
                c.drawRoundRect(row, 10f, 10f, rowPaint);
                labelPaint.setColor(Color.rgb(84, 56, 71));
                labelPaint.setTextSize(16f);
                labelPaint.setTextAlign(Paint.Align.LEFT);
                c.drawText(String.valueOf(i + 1), row.left + 14f,
                        row.centerY() + 6f, labelPaint);
                c.drawText(entry.name, row.left + 42f,
                        row.centerY() + 6f, labelPaint);
                labelPaint.setTextAlign(Paint.Align.RIGHT);
                c.drawText(String.valueOf(entry.score), row.right - 14f,
                        row.centerY() + 6f, labelPaint);
            }
            c.restore();

            if (maxScroll > 0f) {
                float trackX = rowX + rowW + 7f;
                float trackTop = listTop;
                float trackH = RANKS_LIST_H;
                togglePaint.setColor(Color.argb(70, 84, 56, 71));
                c.drawRoundRect(new RectF(trackX, trackTop, trackX + 4f, trackTop + trackH),
                        2f, 2f, togglePaint);
                float contentH = RANKS_LIST_H + maxScroll;
                float thumbH = Math.max(28f, trackH * (RANKS_LIST_H / contentH));
                float thumbY = trackTop + (ranksScroll / maxScroll) * (trackH - thumbH);
                togglePaint.setColor(Color.rgb(84, 56, 71));
                c.drawRoundRect(new RectF(trackX, thumbY, trackX + 4f, thumbY + thumbH),
                        2f, 2f, togglePaint);
            }
        }

        ranksCloseRect.set(px + 22f, py + panelH - 85f, px + panelW - 22f,
                py + panelH - 35f);
        togglePaint.setColor(Color.rgb(115, 191, 46));
        c.drawRoundRect(ranksCloseRect, 16f, 16f, togglePaint);
        c.drawRoundRect(ranksCloseRect, 16f, 16f, settingsBorderPaint);
        drawText(c, "CLOSE", ranksCloseRect.centerX(), ranksCloseRect.centerY() + 8f, 24f);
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
            } else if (nightSettingRect.contains(wx, wy)) {
                setNightMode(!nightMode);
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
