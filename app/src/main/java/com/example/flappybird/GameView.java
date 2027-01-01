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
import android.graphics.Path;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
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

    // ---- Bird chooser ----
    private static class BirdChoice {
        final String id;
        final List<Bitmap> frames;

        BirdChoice(String id, List<Bitmap> frames) {
            this.id = id;
            this.frames = frames;
        }
    }

    private static final String KEY_BIRD = "bird_id";
    private static final String DEFAULT_BIRD_ID = "default";
    private static final float BIRD_CAROUSEL_SPACING = 104f;
    private static final float BIRD_CAROUSEL_LARGE = 2.0f;
    private static final float BIRD_FLING_VELOCITY = 320f; // world units / second
    private static final long BIRD_SNAP_NS = 260_000_000L;
    private final List<BirdChoice> birdChoices = new ArrayList<>();
    private volatile int selectedBirdIndex;
    private volatile boolean birdPickerOpen;
    private volatile boolean birdPickerDragging;
    private volatile boolean birdPickerAnimating;
    private volatile float birdPickerPos;
    private volatile float birdPickerAnimFrom;
    private volatile int birdPickerTarget;
    private volatile long birdPickerAnimStartNs;
    private float birdPickerDownX, birdPickerDownY, birdPickerStartPos, birdPickerLastX;
    private long birdPickerLastTimeNs;
    private boolean birdPickerMoved;
    private float birdPickerVelocity;
    private final RectF changeBirdRect = new RectF();
    private final RectF birdCarouselRect = new RectF();
    private final RectF birdSelectRect = new RectF();
    private final RectF birdBackRect = new RectF();
    private final Paint pickerBirdPaint = new Paint();

    private final Paint spritePaint = new Paint();       // no filtering = crisp pixels
    private final Paint textPaint = new Paint();
    private final Paint shadowPaint = new Paint();
    private final Paint flashPaint = new Paint();
    private final Matrix matrix = new Matrix();
    private final RectF dst = new RectF();

    private float scale = 1f, worldW = 432f;
    private State state = State.READY;
    private final Object gameLock = new Object();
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
    private final Paint overlayPaint = new Paint();
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint uiFillPaint = new Paint();
    private final Path uiPath = new Path();

    private static final int UI_OUTLINE = Color.rgb(83, 56, 70); // #533846
    private static final int UI_CREAM = Color.rgb(255, 248, 232);
    private static final int UI_CREAM_BUTTON = Color.rgb(255, 243, 214);
    private static final int UI_ROW = Color.rgb(245, 234, 213);
    private static final int UI_ORANGE = Color.rgb(236, 154, 36);
    private static final int UI_GREEN = Color.rgb(115, 191, 46);
    private static final int UI_RED = Color.rgb(214, 62, 38);
    private static final int UI_TOGGLE_OFF = Color.rgb(155, 143, 150);
    private static final int[] DIFF_COLORS = {UI_GREEN, UI_ORANGE, UI_RED};

    // Visual press feedback only; does not change tap rects or actions.
    private static final int PRESS_RANKS = 1;
    private static final int PRESS_SETTINGS = 2;
    private static final int PRESS_RESTART = 3;
    private static final int PRESS_CHECK_UPDATES = 4;
    private static final int PRESS_DONE = 5;
    private static final int PRESS_RANKS_RETRY = 6;
    private static final int PRESS_RANKS_CLOSE = 7;
    private static final int PRESS_CHANGE_BIRD = 30;
    private static final int PRESS_BIRD_SELECT = 31;
    private static final int PRESS_BIRD_BACK = 32;
    private static final int PRESS_DIFF_BASE = 10;
    private static final int PRESS_RANKS_TAB_BASE = 20;
    private static final long PRESS_MIN_NS = 100_000_000L;
    private static final long TOGGLE_SNAP_NS = 110_000_000L;
    private volatile int pressedButton;
    private volatile boolean pressedPointerDown;
    private volatile long pressedStartNs;

    // Toggle snap animation (UI only).
    private volatile float soundToggleFrom = 1f;
    private volatile float vibrationToggleFrom = 1f;
    private volatile float nightToggleFrom;
    private volatile long soundToggleStartNs;
    private volatile long vibrationToggleStartNs;
    private volatile long nightToggleStartNs;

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
        soundToggleFrom = soundEnabled ? 1f : 0f;
        vibrationToggleFrom = vibrationEnabled ? 1f : 0f;
        nightToggleFrom = nightMode ? 1f : 0f;

        spritePaint.setFilterBitmap(false);
        spritePaint.setAntiAlias(false);
        pickerBirdPaint.setFilterBitmap(false);
        pickerBirdPaint.setAntiAlias(false);

        uiFillPaint.setStyle(Paint.Style.FILL);
        uiFillPaint.setAntiAlias(false);
        overlayPaint.setColor(Color.argb(170, 18, 28, 38));

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        Typeface face;
        try {
            face = Typeface.createFromAsset(context.getAssets(), "fonts/FuturaCondensed-Bold.ttf");
        } catch (Exception e) {
            face = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);
        }
        textPaint.setTypeface(face);
        textPaint.setAntiAlias(true);
        textPaint.setFakeBoldText(false);
        textPaint.setLetterSpacing(0.04f);
        labelPaint.setColor(UI_OUTLINE);
        labelPaint.setTypeface(face);
        labelPaint.setAntiAlias(true);
        labelPaint.setFakeBoldText(false);
        labelPaint.setLetterSpacing(0.04f);
        shadowPaint.set(textPaint);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(UI_OUTLINE);

        flashPaint.setColor(Color.WHITE);

        loadAssets();
        loadBirdChoices();
        restoreSelectedBird();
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

    private void loadBirdChoices() {
        birdChoices.clear();
        List<Bitmap> defaultFrames = new ArrayList<>(3);
        defaultFrames.add(bird[0]);
        defaultFrames.add(bird[1]);
        defaultFrames.add(bird[2]);
        birdChoices.add(new BirdChoice(DEFAULT_BIRD_ID, defaultFrames));

        Map<String, Bitmap[]> groups = new TreeMap<>();
        try {
            String[] files = getContext().getAssets().list("birds");
            if (files != null) {
                Arrays.sort(files);
                for (String file : files) {
                    String lower = file.toLowerCase(Locale.US);
                    if (!(lower.endsWith(".png") || lower.endsWith(".webp")
                            || lower.endsWith(".jpg"))) {
                        continue;
                    }
                    String noExt = file.substring(0, file.lastIndexOf('.')).trim();
                    if (noExt.isEmpty()) continue;
                    String base = noExt;
                    int frameIndex = 0;
                    int us = noExt.lastIndexOf('_');
                    if (us > 0 && us == noExt.length() - 2) {
                        char fc = noExt.charAt(us + 1);
                        if (fc >= '1' && fc <= '3') {
                            base = noExt.substring(0, us).trim();
                            frameIndex = fc - '0';
                        }
                    }
                    if (base.isEmpty()) continue;
                    Bitmap[] slots = groups.get(base);
                    if (slots == null) {
                        slots = new Bitmap[4];
                        groups.put(base, slots);
                    }
                    int slot = frameIndex == 0 ? 0 : frameIndex;
                    if (slots[slot] != null) continue;
                    try {
                        slots[slot] = load("birds/" + file);
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        } catch (IOException ignored) {
        }

        for (Map.Entry<String, Bitmap[]> entry : groups.entrySet()) {
            Bitmap[] slots = entry.getValue();
            List<Bitmap> frames = new ArrayList<>(3);
            boolean hasNumbered = slots[1] != null || slots[2] != null || slots[3] != null;
            if (hasNumbered) {
                for (int i = 1; i <= 3; i++) {
                    if (slots[i] != null) frames.add(slots[i]);
                }
            } else if (slots[0] != null) {
                frames.add(slots[0]);
            }
            if (!frames.isEmpty()) {
                birdChoices.add(new BirdChoice(entry.getKey(), frames));
            }
        }
    }

    private void restoreSelectedBird() {
        String saved = readString(KEY_BIRD, DEFAULT_BIRD_ID);
        int idx = 0;
        for (int i = 0; i < birdChoices.size(); i++) {
            if (birdChoices.get(i).id.equals(saved)) {
                idx = i;
                break;
            }
        }
        selectedBirdIndex = idx;
    }

    private BirdChoice currentBirdChoice() {
        if (birdChoices.isEmpty()) return null;
        int idx = selectedBirdIndex;
        if (idx < 0 || idx >= birdChoices.size()) idx = 0;
        return birdChoices.get(idx);
    }

    private float birdFitScale(Bitmap b) {
        if (b == null || b.getWidth() <= 0 || b.getHeight() <= 0) return BIRD_SCALE;
        float boxW = bird[0].getWidth() * BIRD_SCALE;
        float boxH = bird[0].getHeight() * BIRD_SCALE;
        return Math.min(boxW / b.getWidth(), boxH / b.getHeight());
    }

    private int birdFrameIndex(BirdChoice choice, float time) {
        int n = choice.frames.size();
        if (n <= 1) return 0;
        // Frame order 1, 2, 3, 2 (0-based: 0, 1, 2, 1).
        int frame = wingSeq[(int) (time * 12f) % wingSeq.length];
        return frame % n;
    }

    private int wrapBirdIndex(int value, int mod) {
        if (mod <= 0) return 0;
        int r = value % mod;
        return r < 0 ? r + mod : r;
    }

    // ---- Game logic ----
    private void resetGame() {
        synchronized (gameLock) {
            pipes.clear();
            birdY = GROUND_Y / 2f - 20f;
            birdVY = 0;
            birdAngle = 0;
            score = 0;
            deadTime = 0;
            flash = 0;
            state = State.READY;
        }
        if (stateListener != null) stateListener.onReady();
    }

    public void setGameStateListener(GameStateListener listener) {
        stateListener = listener;
    }

    public void setSettingsListener(SettingsListener listener) {
        settingsListener = listener;
    }

    public boolean isReady() {
        return state == State.READY && !settingsOpen && !ranksOpen && !birdPickerOpen;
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
        long now = System.nanoTime();
        soundToggleFrom = togglePosition(0, soundEnabled, now);
        soundToggleStartNs = now;
        soundEnabled = enabled;
        prefs.edit().putBoolean(KEY_SOUND, enabled).apply();
    }

    public void setVibrationEnabled(boolean enabled) {
        long now = System.nanoTime();
        vibrationToggleFrom = togglePosition(1, vibrationEnabled, now);
        vibrationToggleStartNs = now;
        vibrationEnabled = enabled;
        prefs.edit().putBoolean(KEY_VIBRATION, enabled).apply();
    }

    public boolean isNightMode() {
        return nightMode;
    }

    public void setNightMode(boolean enabled) {
        long now = System.nanoTime();
        nightToggleFrom = togglePosition(2, nightMode, now);
        nightToggleStartNs = now;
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

    private void openBirdPicker() {
        if (birdPickerOpen || birdChoices.isEmpty()) return;
        synchronized (gameLock) {
            int n = birdChoices.size();
            int idx = wrapBirdIndex(selectedBirdIndex, n);
            birdPickerPos = idx;
            birdPickerTarget = idx;
            birdPickerAnimating = false;
            birdPickerDragging = false;
            birdPickerMoved = false;
            birdPickerVelocity = 0f;
            birdPickerOpen = true;
        }
    }

    public boolean closeBirdPickerIfOpen() {
        synchronized (gameLock) {
            if (!birdPickerOpen) return false;
            birdPickerOpen = false;
            birdPickerDragging = false;
            birdPickerAnimating = false;
            return true;
        }
    }

    private void selectPickerBird() {
        synchronized (gameLock) {
            int n = birdChoices.size();
            if (n > 0) {
                int idx = wrapBirdIndex(birdPickerTarget, n);
                selectedBirdIndex = idx;
                prefs.edit().putString(KEY_BIRD, birdChoices.get(idx).id).apply();
            }
            birdPickerOpen = false;
            birdPickerDragging = false;
            birdPickerAnimating = false;
        }
    }

    private float pickerPosAt(long now) {
        if (!birdPickerAnimating) return birdPickerPos;
        float t = Math.min(1f, Math.max(0f,
                (now - birdPickerAnimStartNs) / (float) BIRD_SNAP_NS));
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        return birdPickerAnimFrom + (birdPickerTarget - birdPickerAnimFrom) * eased;
    }

    private void snapPickerTo(int target, long now) {
        float from = pickerPosAt(now);
        birdPickerPos = from;
        birdPickerAnimFrom = from;
        birdPickerTarget = target;
        birdPickerAnimStartNs = now;
        birdPickerAnimating = Math.abs(target - from) > 0.0001f;
        if (!birdPickerAnimating) birdPickerPos = target;
    }

    private float maxRanksScroll() {
        int count = ranksEntries.size();
        if (count <= RANKS_VISIBLE_ROWS) return 0f;
        float contentH = count * RANKS_ROW_H + (count - 1) * RANKS_ROW_GAP;
        return Math.max(0f, contentH - RANKS_LIST_H);
    }

    private void checkForUpdatesFromSettings() {
        settingsOpen = false;
        synchronized (gameLock) {
            birdPickerOpen = false;
            birdPickerDragging = false;
            birdPickerAnimating = false;
        }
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
        synchronized (gameLock) {
            birdPickerOpen = false;
            birdPickerDragging = false;
            birdPickerAnimating = false;
        }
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
        if (settingsOpen || ranksOpen || birdPickerOpen) return;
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

    private float textShadowOffsetWorld() {
        float density = getResources().getDisplayMetrics().density;
        return 3f * density / Math.max(0.001f, scale);
    }

    private void drawText(Canvas c, String s, float x, float y, float size) {
        textPaint.setTextSize(size);
        shadowPaint.setTextSize(size);
        float off = textShadowOffsetWorld();
        c.drawText(s, x + off, y + off, shadowPaint);
        c.drawText(s, x, y, textPaint);
    }

    private void drawCenteredText(Canvas c, String s, float cx, float cy, float size) {
        textPaint.setTextSize(size);
        shadowPaint.setTextSize(size);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        float off = textShadowOffsetWorld();
        c.drawText(s, cx + off, baseline + off, shadowPaint);
        c.drawText(s, cx, baseline, textPaint);
    }

    private void drawButtonLabel(Canvas c, String s, RectF rect, float size, boolean pressed,
                                 int faceColor) {
        float cy = rect.centerY() + (pressed ? 4f : 0f);
        if (faceColor == UI_CREAM_BUTTON) {
            drawLabel(c, s, rect.centerX(), cy, size, Paint.Align.CENTER);
        } else {
            drawCenteredText(c, s, rect.centerX(), cy, size);
        }
    }

    private void drawLabel(Canvas c, String s, float x, float cy, float size, Paint.Align align) {
        labelPaint.setColor(UI_OUTLINE);
        labelPaint.setTextSize(size);
        labelPaint.setTextAlign(align);
        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        c.drawText(s, x, baseline, labelPaint);
    }

    private void drawUiRect(Canvas c, float l, float t, float r, float b, int color) {
        if (r <= l || b <= t) return;
        uiFillPaint.setColor(color);
        uiFillPaint.setStyle(Paint.Style.FILL);
        c.drawRect(l, t, r, b, uiFillPaint);
    }

    private int lightenColor(int color, float amount) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        return Color.rgb(
                r + (int) ((255 - r) * amount),
                g + (int) ((255 - g) * amount),
                b + (int) ((255 - b) * amount));
    }

    private int darkenColor(int color, float amount) {
        return Color.rgb(
                (int) (Color.red(color) * (1f - amount)),
                (int) (Color.green(color) * (1f - amount)),
                (int) (Color.blue(color) * (1f - amount)));
    }

    private int dimColor(int color) {
        return Color.rgb(
                (int) (Color.red(color) * 0.58f),
                (int) (Color.green(color) * 0.58f),
                (int) (Color.blue(color) * 0.58f));
    }

    private void drawSteppedPath(Canvas c, RectF r, float step, int color) {
        float s = step;
        uiPath.reset();
        uiPath.moveTo(r.left + 2f * s, r.top);
        uiPath.lineTo(r.right - 2f * s, r.top);
        uiPath.lineTo(r.right - 2f * s, r.top + s);
        uiPath.lineTo(r.right - s, r.top + s);
        uiPath.lineTo(r.right - s, r.top + 2f * s);
        uiPath.lineTo(r.right, r.top + 2f * s);
        uiPath.lineTo(r.right, r.bottom - 2f * s);
        uiPath.lineTo(r.right - s, r.bottom - 2f * s);
        uiPath.lineTo(r.right - s, r.bottom - s);
        uiPath.lineTo(r.right - 2f * s, r.bottom - s);
        uiPath.lineTo(r.right - 2f * s, r.bottom);
        uiPath.lineTo(r.left + 2f * s, r.bottom);
        uiPath.lineTo(r.left + 2f * s, r.bottom - s);
        uiPath.lineTo(r.left + s, r.bottom - s);
        uiPath.lineTo(r.left + s, r.bottom - 2f * s);
        uiPath.lineTo(r.left, r.bottom - 2f * s);
        uiPath.lineTo(r.left, r.top + 2f * s);
        uiPath.lineTo(r.left + s, r.top + 2f * s);
        uiPath.lineTo(r.left + s, r.top + s);
        uiPath.lineTo(r.left + 2f * s, r.top + s);
        uiPath.close();
        uiFillPaint.setColor(color);
        uiFillPaint.setStyle(Paint.Style.FILL);
        uiFillPaint.setAntiAlias(false);
        c.drawPath(uiPath, uiFillPaint);
    }

    private void drawPixelPanel(Canvas c, RectF rect, float step) {
        RectF shadow = new RectF(rect);
        shadow.offset(0f, 7f);
        drawSteppedPath(c, shadow, step, Color.argb(80, 0, 0, 0));
        drawSteppedPath(c, rect, step, UI_OUTLINE);
        RectF inner = new RectF(rect.left + 4f, rect.top + 4f,
                rect.right - 4f, rect.bottom - 4f);
        drawSteppedPath(c, inner, step, UI_CREAM);
    }

    private void drawPixelInset(Canvas c, RectF rect, int fill, float border) {
        drawUiRect(c, rect.left, rect.top, rect.right, rect.bottom, UI_OUTLINE);
        float l = rect.left + border;
        float t = rect.top + border;
        float r = rect.right - border;
        float b = rect.bottom - border;
        drawUiRect(c, l, t, r, b, fill);
        drawUiRect(c, l, t, r, Math.min(b, t + 2.5f), lightenColor(fill, 0.25f));
    }

    private void drawPixelButton(Canvas c, RectF rect, int faceColor, boolean pressed,
                                 boolean selected) {
        float dy = pressed ? 4f : 0f;
        float l = rect.left;
        float t = rect.top + dy;
        float r = rect.right;
        float b = rect.bottom + dy;
        if (selected) {
            drawUiRect(c, l, t, r, b, Color.WHITE);
            l += 2.5f;
            t += 2.5f;
            r -= 2.5f;
            b -= 2.5f;
        }
        drawUiRect(c, l, t, r, b, UI_OUTLINE);
        float border = 3f;
        float il = l + border;
        float it = t + border;
        float ir = r - border;
        float ib = b - border;
        drawUiRect(c, il, it, ir, ib, faceColor);
        float topH = Math.min(5f, Math.max(3f, (ib - it) * 0.14f));
        drawUiRect(c, il, it, ir, it + topH, lightenColor(faceColor, 0.42f));
        float lipH = Math.min(9f, Math.max(5f, (ib - it) * 0.18f));
        drawUiRect(c, il, ib - lipH, ir, ib, darkenColor(faceColor, 0.38f));
    }

    private void drawPixelToggle(Canvas c, RectF track, boolean enabled, float pos) {
        drawUiRect(c, track.left, track.top, track.right, track.bottom, UI_OUTLINE);
        float l = track.left + 3f;
        float t = track.top + 3f;
        float r = track.right - 3f;
        float b = track.bottom - 3f;
        int trackColor = enabled ? UI_GREEN : UI_TOGGLE_OFF;
        drawUiRect(c, l, t, r, b, trackColor);
        drawUiRect(c, l, t, r, t + 4f, lightenColor(trackColor, 0.32f));
        drawUiRect(c, l, b - 5f, r, b, darkenColor(trackColor, 0.25f));

        float thumbSize = 26f;
        float thumbX = track.left + 5f + pos * (track.width() - 10f - thumbSize);
        float thumbY = track.centerY() - thumbSize / 2f;
        drawUiRect(c, thumbX, thumbY, thumbX + thumbSize, thumbY + thumbSize, UI_OUTLINE);
        float f = 3f;
        drawUiRect(c, thumbX + f, thumbY + f, thumbX + thumbSize - f,
                thumbY + thumbSize - f, UI_CREAM);
        drawUiRect(c, thumbX + f, thumbY + f, thumbX + thumbSize - f,
                thumbY + f + 3f, Color.WHITE);
    }

    private void drawSettingsIcon(Canvas c, RectF rect, boolean pressed) {
        float dy = pressed ? 4f : 0f;
        float left = rect.left + 11f;
        float right = rect.right - 11f;
        float cy = rect.centerY() + dy;
        float span = right - left;
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * 8.5f;
            drawUiRect(c, left, y - 1.8f, right, y + 1.8f, UI_OUTLINE);
            float kx = i == -1 ? left + span * 0.68f
                    : i == 0 ? left + span * 0.34f : left + span * 0.54f;
            drawUiRect(c, kx - 4.5f, y - 4.5f, kx + 4.5f, y + 4.5f, UI_OUTLINE);
            drawUiRect(c, kx - 2f, y - 2f, kx + 2f, y + 2f, Color.WHITE);
        }
    }

    private float togglePosition(int idx, boolean enabled, long now) {
        float target = enabled ? 1f : 0f;
        long start;
        float from;
        if (idx == 0) {
            start = soundToggleStartNs;
            from = soundToggleFrom;
        } else if (idx == 1) {
            start = vibrationToggleStartNs;
            from = vibrationToggleFrom;
        } else {
            start = nightToggleStartNs;
            from = nightToggleFrom;
        }
        if (start == 0L) return target;
        long elapsed = now - start;
        if (elapsed >= TOGGLE_SNAP_NS) return target;
        float t = Math.max(0f, elapsed / (float) TOGGLE_SNAP_NS);
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        return from + (target - from) * eased;
    }

    private void markPressed(int id) {
        pressedButton = id;
        pressedStartNs = System.nanoTime();
        pressedPointerDown = true;
    }

    private boolean isPressed(int id, long now) {
        return pressedButton == id
                && (pressedPointerDown || now - pressedStartNs < PRESS_MIN_NS);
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
        BirdChoice chosenBird = currentBirdChoice();
        Bitmap b = chosenBird != null
                ? chosenBird.frames.get(birdFrameIndex(chosenBird, animTime))
                : bird[0];
        float birdDrawScale = birdFitScale(b);
        c.save();
        c.translate(BIRD_X, birdY);
        c.rotate(birdAngle);
        drawBitmap(c, b, -b.getWidth() * birdDrawScale / 2f, -b.getHeight() * birdDrawScale / 2f,
                birdDrawScale, birdDrawScale);
        c.restore();

        long uiNow = System.nanoTime();

        // HUD
        if (state == State.READY) {
            drawText(c, "FLAPPY BIRD", worldW / 2, 190, 44);
            drawText(c, "Tap to start", worldW / 2, 420, 40);
            drawText(c, "Best  " + best, worldW / 2, 475, 32);

            // RANKS button (top-left)
            float rw = 108f, rh = 44f, rm = 20f;
            ranksRect.set(rm, rm, rm + rw, rm + rh);
            boolean ranksPressed = isPressed(PRESS_RANKS, uiNow);
            drawPixelButton(c, ranksRect, UI_GREEN, ranksPressed, false);
            drawButtonLabel(c, "RANKS", ranksRect, 20f, ranksPressed, UI_GREEN);

            // difficulty selector
            float bw = Math.min(100f, (worldW - 40f) / 3f - 8f), bh = 52f, gap = 8f;
            float startX = worldW / 2 - (3 * bw + 2 * gap) / 2;
            for (int i = 0; i < 3; i++) {
                diffRects[i].set(startX + i * (bw + gap), 500, startX + i * (bw + gap) + bw, 500 + bh);
                boolean sel = i == diff;
                boolean pressed = isPressed(PRESS_DIFF_BASE + i, uiNow);
                int face = sel ? DIFF_COLORS[i] : dimColor(DIFF_COLORS[i]);
                drawPixelButton(c, diffRects[i], face, pressed, sel);
                drawButtonLabel(c, DIFF_NAMES[i], diffRects[i], 20f, pressed, face);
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
            boolean restartPressed = isPressed(PRESS_RESTART, uiNow);
            drawPixelButton(c, restartRect, UI_ORANGE, restartPressed, false);
            drawButtonLabel(c, "RESTART", restartRect, 28f, restartPressed, UI_ORANGE);
        }

        // Settings button (top-right)
        float ss = 44f, sm = 20f;
        settingsRect.set(worldW - sm - ss, sm, worldW - sm, sm + ss);
        boolean settingsPressed = isPressed(PRESS_SETTINGS, uiNow);
        drawPixelButton(c, settingsRect, UI_GREEN, settingsPressed, false);
        drawSettingsIcon(c, settingsRect, settingsPressed);

        if (flash > 0) {
            flashPaint.setAlpha((int) (flash * 200));
            c.drawRect(0, 0, worldW, WORLD_H, flashPaint);
        }
        if (settingsOpen) drawSettingsOverlay(c);
        if (ranksOpen) drawRanksOverlay(c);
        if (birdPickerOpen) drawBirdPickerOverlay(c);
        c.restore();
    }

    private void drawSettingsOverlay(Canvas c) {
        long now = System.nanoTime();
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);

        float panelW = Math.min(worldW - 36f, 316f);
        float panelH = 540f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(56f, (WORLD_H - panelH) / 2f - 16f);

        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        drawPixelPanel(c, panel, 7f);
        drawLabel(c, "SETTINGS", worldW / 2f, py + 40f, 34f, Paint.Align.CENTER);

        float rowX = px + 22f;
        float rowW = panelW - 44f;
        float rowH = 58f;
        float firstY = py + 72f;
        soundSettingRect.set(rowX, firstY, rowX + rowW, firstY + rowH);
        vibrationSettingRect.set(rowX, firstY + rowH + 10f, rowX + rowW, firstY + 2 * rowH + 10f);
        nightSettingRect.set(rowX, firstY + 2 * (rowH + 10f), rowX + rowW,
                firstY + 3 * rowH + 20f);
        drawSettingRow(c, soundSettingRect, "SOUND", soundEnabled,
                togglePosition(0, soundEnabled, now));
        drawSettingRow(c, vibrationSettingRect, "VIBRATION", vibrationEnabled,
                togglePosition(1, vibrationEnabled, now));
        drawSettingRow(c, nightSettingRect, "NIGHT MODE", nightMode,
                togglePosition(2, nightMode, now));

        nicknameSettingRect.set(rowX, firstY + 3 * (rowH + 10f), rowX + rowW,
                firstY + 4 * rowH + 30f);
        drawNicknameRow(c, nicknameSettingRect);

        changeBirdRect.set(rowX, py + 344f, rowX + rowW, py + 390f);
        boolean changeBirdPressed = isPressed(PRESS_CHANGE_BIRD, now);
        drawPixelButton(c, changeBirdRect, UI_CREAM_BUTTON, changeBirdPressed, false);
        drawButtonLabel(c, "CHANGE BIRD", changeBirdRect, 18f, changeBirdPressed,
                UI_CREAM_BUTTON);

        settingsCheckRect.set(rowX, py + 400f, rowX + rowW, py + 446f);
        boolean checkPressed = isPressed(PRESS_CHECK_UPDATES, now);
        drawPixelButton(c, settingsCheckRect, UI_CREAM_BUTTON, checkPressed, false);
        drawButtonLabel(c, "CHECK FOR UPDATES", settingsCheckRect, 17.5f, checkPressed,
                UI_CREAM_BUTTON);

        settingsCloseRect.set(rowX, py + 458f, rowX + rowW, py + 512f);
        boolean donePressed = isPressed(PRESS_DONE, now);
        drawPixelButton(c, settingsCloseRect, UI_GREEN, donePressed, false);
        drawButtonLabel(c, "DONE", settingsCloseRect, 24f, donePressed, UI_GREEN);
    }

    private void drawBirdPickerOverlay(Canvas c) {
        long now = System.nanoTime();
        if (birdPickerAnimating) {
            float t = (now - birdPickerAnimStartNs) / (float) BIRD_SNAP_NS;
            if (t >= 1f) {
                birdPickerPos = birdPickerTarget;
                birdPickerAnimating = false;
            } else {
                float eased = 1f - (1f - t) * (1f - t) * (1f - t);
                birdPickerPos = birdPickerAnimFrom
                        + (birdPickerTarget - birdPickerAnimFrom) * eased;
            }
        }
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);

        float panelW = Math.min(worldW - 20f, 360f);
        float panelH = 500f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(48f, (WORLD_H - panelH) / 2f - 10f);
        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        drawPixelPanel(c, panel, 7f);
        drawLabel(c, "CHANGE BIRD", worldW / 2f, py + 38f, 32f, Paint.Align.CENTER);

        birdCarouselRect.set(px + 16f, py + 66f, px + panelW - 16f, py + 300f);
        drawPixelInset(c, birdCarouselRect, UI_ROW, 2.5f);
        float centerX = birdCarouselRect.centerX();
        float centerY = birdCarouselRect.centerY();
        int n = birdChoices.size();
        float previewTime = (float) ((now / 1_000_000_000.0) % 1000.0);
        if (n > 0) {
            float mod = ((birdPickerPos % n) + n) % n;
            c.save();
            c.clipRect(birdCarouselRect.left + 4f, birdCarouselRect.top + 4f,
                    birdCarouselRect.right - 4f, birdCarouselRect.bottom - 4f);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < n; i++) {
                    float delta = i - mod;
                    if (delta > n / 2f) delta -= n;
                    if (delta < -n / 2f) delta += n;
                    float t = Math.abs(delta);
                    boolean nearest = t <= 0.5f;
                    if ((pass == 0) == nearest) continue;
                    if (t > 2.6f) continue;
                    float sizeFactor = 1f - 0.42f * Math.min(t, 1f)
                            - 0.15f * Math.max(0f, t - 1f);
                    sizeFactor = Math.max(0.38f, sizeFactor);
                    float alpha = Math.max(0f, 1f - 0.42f * t);
                    if (alpha <= 0.02f) continue;
                    BirdChoice choice = birdChoices.get(i);
                    Bitmap frame = choice.frames.get(birdFrameIndex(choice, previewTime));
                    float drawScale = birdFitScale(frame) * BIRD_CAROUSEL_LARGE * sizeFactor;
                    float halfW = frame.getWidth() * drawScale / 2f;
                    float halfH = frame.getHeight() * drawScale / 2f;
                    float x = centerX + delta * BIRD_CAROUSEL_SPACING;
                    if (x + halfW < birdCarouselRect.left
                            || x - halfW > birdCarouselRect.right) {
                        continue;
                    }
                    pickerBirdPaint.setAlpha((int) (255f * Math.min(1f, alpha)));
                    dst.set(x - halfW, centerY - halfH, x + halfW, centerY + halfH);
                    c.drawBitmap(frame, null, dst, pickerBirdPaint);
                }
            }
            c.restore();
        }

        drawLabel(c, "SWIPE OR TAP TO CHOOSE", worldW / 2f, py + 324f, 16f,
                Paint.Align.CENTER);

        birdSelectRect.set(px + 22f, py + 350f, px + panelW - 22f, py + 404f);
        boolean selectPressed = isPressed(PRESS_BIRD_SELECT, now);
        drawPixelButton(c, birdSelectRect, UI_GREEN, selectPressed, false);
        drawButtonLabel(c, "SELECT", birdSelectRect, 24f, selectPressed, UI_GREEN);

        birdBackRect.set(px + 22f, py + 416f, px + panelW - 22f, py + 468f);
        boolean backPressed = isPressed(PRESS_BIRD_BACK, now);
        drawPixelButton(c, birdBackRect, UI_CREAM_BUTTON, backPressed, false);
        drawButtonLabel(c, "BACK", birdBackRect, 22f, backPressed, UI_CREAM_BUTTON);
    }

    private void drawSettingRow(Canvas c, RectF rect, String label, boolean enabled,
                                float togglePos) {
        drawPixelInset(c, rect, UI_ROW, 2.5f);
        drawLabel(c, label, rect.left + 18f, rect.centerY(), 22f, Paint.Align.LEFT);

        float tw = 78f, th = 36f;
        float tx = rect.right - 16f - tw;
        float ty = rect.centerY() - th / 2f;
        toggleTrackRect.set(tx, ty, tx + tw, ty + th);
        drawPixelToggle(c, toggleTrackRect, enabled, togglePos);
    }

    private void drawNicknameRow(Canvas c, RectF rect) {
        drawPixelInset(c, rect, UI_ROW, 2.5f);
        drawLabel(c, "NICKNAME", rect.left + 18f, rect.centerY(), 20f, Paint.Align.LEFT);
        String name = hasNickname() ? nickname : "Set name";
        drawLabel(c, name, rect.right - 16f, rect.centerY(), 18f, Paint.Align.RIGHT);
    }

    private void drawRanksOverlay(Canvas c) {
        long now = System.nanoTime();
        c.drawRect(0, 0, worldW, WORLD_H, overlayPaint);
        ranksListRect.setEmpty();

        float panelW = Math.min(worldW - 36f, 328f);
        float panelH = 560f;
        float px = (worldW - panelW) / 2f;
        float py = Math.max(48f, (WORLD_H - panelH) / 2f - 10f);

        RectF panel = new RectF(px, py, px + panelW, py + panelH);
        drawPixelPanel(c, panel, 7f);
        drawLabel(c, "RANKS", worldW / 2f, py + 38f, 34f, Paint.Align.CENTER);

        // Difficulty tabs.
        float tabX = px + 22f;
        float tabW = (panelW - 44f - 16f) / 3f;
        float tabY = py + 74f;
        float tabH = 42f;
        for (int i = 0; i < 3; i++) {
            ranksTabRects[i].set(tabX + i * (tabW + 8f), tabY,
                    tabX + i * (tabW + 8f) + tabW, tabY + tabH);
            boolean sel = i == ranksMode;
            boolean pressed = isPressed(PRESS_RANKS_TAB_BASE + i, now);
            int face = sel ? DIFF_COLORS[i] : dimColor(DIFF_COLORS[i]);
            drawPixelButton(c, ranksTabRects[i], face, pressed, sel);
            drawButtonLabel(c, DIFF_NAMES[i], ranksTabRects[i], 18f, pressed, face);
        }

        // Loading / offline / empty / list states.
        if (ranksLoading) {
            drawLabel(c, "Loading...", worldW / 2f, py + 300f, 28f, Paint.Align.CENTER);
        } else if (ranksOffline) {
            drawLabel(c, "OFFLINE", worldW / 2f, py + 268f, 30f, Paint.Align.CENTER);
            drawLabel(c, "Couldn't load scores", worldW / 2f, py + 306f, 20f,
                    Paint.Align.CENTER);
            ranksRetryRect.set(px + 22f, py + 336f, px + panelW - 22f, py + 382f);
            boolean retryPressed = isPressed(PRESS_RANKS_RETRY, now);
            drawPixelButton(c, ranksRetryRect, UI_CREAM_BUTTON, retryPressed, false);
            drawButtonLabel(c, "TAP TO RETRY", ranksRetryRect, 18f, retryPressed,
                    UI_CREAM_BUTTON);
        } else if (ranksEntries.isEmpty()) {
            drawLabel(c, "NO SCORES YET", worldW / 2f, py + 300f, 26f, Paint.Align.CENTER);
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
                drawPixelInset(c, row, UI_ROW, 1.5f);
                drawLabel(c, String.valueOf(i + 1), row.left + 14f, row.centerY(), 16f,
                        Paint.Align.LEFT);
                drawLabel(c, entry.name, row.left + 42f, row.centerY(), 16f,
                        Paint.Align.LEFT);
                drawLabel(c, String.valueOf(entry.score), row.right - 14f, row.centerY(), 16f,
                        Paint.Align.RIGHT);
            }
            c.restore();

            if (maxScroll > 0f) {
                float trackX = rowX + rowW + 7f;
                float trackTop = listTop;
                float trackH = RANKS_LIST_H;
                drawUiRect(c, trackX, trackTop, trackX + 4f, trackTop + trackH,
                        Color.argb(70, 83, 56, 70));
                float contentH = RANKS_LIST_H + maxScroll;
                float thumbH = Math.max(28f, trackH * (RANKS_LIST_H / contentH));
                float thumbY = trackTop + (ranksScroll / maxScroll) * (trackH - thumbH);
                drawUiRect(c, trackX, thumbY, trackX + 4f, thumbY + thumbH, UI_OUTLINE);
            }
        }

        ranksCloseRect.set(px + 22f, py + panelH - 85f, px + panelW - 22f,
                py + panelH - 35f);
        boolean closePressed = isPressed(PRESS_RANKS_CLOSE, now);
        drawPixelButton(c, ranksCloseRect, UI_GREEN, closePressed, false);
        drawButtonLabel(c, "CLOSE", ranksCloseRect, 24f, closePressed, UI_GREEN);
    }

    // ---- Input ----
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        float wx = e.getX() / scale, wy = e.getY() / scale;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pressedPointerDown = false;
        }
        if (birdPickerOpen) {
            handleBirdPickerTouch(action, wx, wy);
            return true;
        }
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
            } else if (changeBirdRect.contains(wx, wy)) {
                markPressed(PRESS_CHANGE_BIRD);
                openBirdPicker();
            } else if (settingsCheckRect.contains(wx, wy)) {
                markPressed(PRESS_CHECK_UPDATES);
                checkForUpdatesFromSettings();
            } else if (settingsCloseRect.contains(wx, wy)) {
                markPressed(PRESS_DONE);
                onSettingsClosed();
            }
            return true;
        }
        if (ranksOpen) {
            for (int i = 0; i < 3; i++) {
                if (ranksTabRects[i].contains(wx, wy)) {
                    markPressed(PRESS_RANKS_TAB_BASE + i);
                    if (i != ranksMode) loadRanks(i);
                    return true;
                }
            }
            if (ranksOffline && ranksRetryRect.contains(wx, wy)) {
                markPressed(PRESS_RANKS_RETRY);
                loadRanks(ranksMode);
            } else if (ranksCloseRect.contains(wx, wy)) {
                markPressed(PRESS_RANKS_CLOSE);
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
            markPressed(PRESS_SETTINGS);
            openSettings();
            return true;
        }
        switch (state) {
            case READY:
                if (ranksRect.contains(wx, wy)) {
                    markPressed(PRESS_RANKS);
                    openRanks();
                    return true;
                }
                for (int i = 0; i < 3; i++) {
                    if (diffRects[i].contains(wx, wy)) {
                        markPressed(PRESS_DIFF_BASE + i);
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
                if (deadTime > 0.4f && restartRect.contains(wx, wy)) {
                    markPressed(PRESS_RESTART);
                    resetGame();
                }
                break;
        }
        return true;
    }

    private void handleBirdPickerTouch(int action, float wx, float wy) {
        synchronized (gameLock) {
            long now = System.nanoTime();
            if (action == MotionEvent.ACTION_DOWN) {
                if (birdSelectRect.contains(wx, wy)) {
                    markPressed(PRESS_BIRD_SELECT);
                    selectPickerBird();
                    return;
                }
                if (birdBackRect.contains(wx, wy)) {
                    markPressed(PRESS_BIRD_BACK);
                    closeBirdPickerIfOpen();
                    return;
                }
                if (birdCarouselRect.contains(wx, wy)) {
                    birdPickerPos = pickerPosAt(now);
                    birdPickerAnimating = false;
                    birdPickerTarget = Math.round(birdPickerPos);
                    birdPickerDragging = true;
                    birdPickerMoved = false;
                    birdPickerDownX = wx;
                    birdPickerDownY = wy;
                    birdPickerStartPos = birdPickerPos;
                    birdPickerLastX = wx;
                    birdPickerLastTimeNs = now;
                    birdPickerVelocity = 0f;
                }
                return;
            }
            if (!birdPickerDragging) return;
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = wx - birdPickerDownX;
                float dy = wy - birdPickerDownY;
                if (!birdPickerMoved
                        && (Math.abs(dx) > 7f || Math.abs(dy) > 7f)) {
                    birdPickerMoved = true;
                }
                if (birdPickerMoved) {
                    birdPickerPos = birdPickerStartPos - dx / BIRD_CAROUSEL_SPACING;
                    birdPickerTarget = Math.round(birdPickerPos);
                    long dt = now - birdPickerLastTimeNs;
                    if (dt > 0) {
                        birdPickerVelocity = (wx - birdPickerLastX)
                                / (dt / 1_000_000_000f);
                        birdPickerLastX = wx;
                        birdPickerLastTimeNs = now;
                    }
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                birdPickerDragging = false;
                if (action == MotionEvent.ACTION_CANCEL) {
                    snapPickerTo(Math.round(birdPickerPos), now);
                } else if (birdPickerMoved) {
                    if (now - birdPickerLastTimeNs > 120_000_000L) {
                        birdPickerVelocity = 0f;
                    }
                    int target;
                    if (Math.abs(birdPickerVelocity) > BIRD_FLING_VELOCITY) {
                        if (birdPickerVelocity < 0f) {
                            target = (int) Math.floor(birdPickerPos) + 1;
                        } else {
                            target = (int) Math.ceil(birdPickerPos) - 1;
                        }
                    } else {
                        target = Math.round(birdPickerPos);
                    }
                    snapPickerTo(target, now);
                } else {
                    float offset = (wx - birdCarouselRect.centerX()) / BIRD_CAROUSEL_SPACING;
                    int step = Math.round(offset);
                    int base = Math.round(pickerPosAt(now));
                    snapPickerTo(base + step, now);
                }
            }
        }
    }

    // ---- Loop / lifecycle ----
    @Override
    public void run() {
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float dt = Math.min(0.033f, (now - last) / 1e9f);
            last = now;
            synchronized (gameLock) { update(dt); }
            Canvas c = null;
            try {
                c = holder.lockCanvas();
                if (c != null) synchronized (gameLock) { render(c); }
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
