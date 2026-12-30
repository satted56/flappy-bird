package com.example.flappybird;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/** Classic Flappy Bird on a SurfaceView. World is a fixed 768 units tall; width follows the screen. */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    // ---- World / tuning ----
    private static final float WORLD_H = 768f;
    private static final float GROUND_Y = 600f;          // top of ground strip
    private static final float SPEED = 190f;             // scroll speed (units/sec)
    private static final float GRAVITY = 1900f;
    private static final float FLAP_VELOCITY = -590f;
    private static final float MAX_FALL = 900f;
    private static final float PIPE_GAP = 215f;
    private static final float PIPE_SPACING = 310f;
    private static final float PIPE_SCALE = 1.2f;
    private static final float BIRD_SCALE = 1.25f;
    private static final float BIRD_X = 120f;

    private enum State { READY, PLAYING, DEAD }

    private static class Pipe {
        float x, gapY;      // gapY = centre of the gap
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

    public interface GameStateListener {
        void onReady();
    }

    private GameStateListener stateListener;

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
        prefs = context.getSharedPreferences("flappy", Context.MODE_PRIVATE);
        best = prefs.getInt("best", 0);

        spritePaint.setFilterBitmap(false);
        spritePaint.setAntiAlias(false);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setAntiAlias(true);
        strokePaint.set(textPaint);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(Color.rgb(84, 56, 71));
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        flashPaint.setColor(Color.WHITE);

        loadAssets();
        resetGame();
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

    public boolean isReady() {
        return state == State.READY;
    }

    private void spawnPipe(float x) {
        Pipe p = new Pipe();
        p.x = x;
        float margin = 120f;
        p.gapY = margin + PIPE_GAP / 2f + rng.nextFloat() * (GROUND_Y - 2 * margin - PIPE_GAP);
        pipes.add(p);
    }

    private void flap() {
        birdVY = FLAP_VELOCITY;
    }

    private float pipeW() { return pipeBottom.getWidth() * PIPE_SCALE; }
    private float pipeH() { return pipeBottom.getHeight() * PIPE_SCALE; }

    private void update(float dt) {
        animTime += dt;
        if (flash > 0) flash = Math.max(0, flash - dt * 3f);

        if (state != State.DEAD) {
            groundOffset = (groundOffset + SPEED * dt) % ground.getWidth();
            bgOffset = (bgOffset + SPEED * 0.25f * dt) % bg.getWidth();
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
                for (Pipe p : pipes) p.x -= SPEED * dt;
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

    private void die() {
        state = State.DEAD;
        flash = 1f;
        deadTime = 0;
        birdVY = Math.max(birdVY, 0);
        if (score > best) {
            best = score;
            prefs.edit().putInt("best", best).apply();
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
        c.drawColor(Color.rgb(82, 191, 202));
        c.save();
        c.scale(scale, scale);

        // background (tiled, slow parallax); sits so its bottom meets the world bottom
        for (float x = -bgOffset; x < worldW; x += bg.getWidth()) drawBitmap(c, bg, x, 0, 1f, 1f);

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
            drawText(c, "FLAPPY BIRD", worldW / 2, 190, 64);
            drawText(c, "Tap to start", worldW / 2, 470, 40);
        } else {
            drawText(c, String.valueOf(score), worldW / 2, 140, 84);
        }

        if (state == State.DEAD && deadTime > 0.4f) {
            drawText(c, "GAME OVER", worldW / 2, 250, 64);
            drawText(c, "Score  " + score, worldW / 2, 340, 44);
            drawText(c, "Best  " + best, worldW / 2, 395, 44);
            float rw = restart.getWidth() * 1.6f, rh = restart.getHeight() * 1.6f;
            restartRect.set(worldW / 2 - rw / 2, 450, worldW / 2 + rw / 2, 450 + rh);
            c.drawBitmap(restart, null, restartRect, spritePaint);
        }

        if (flash > 0) {
            flashPaint.setAlpha((int) (flash * 200));
            c.drawRect(0, 0, worldW, WORLD_H, flashPaint);
        }
        c.restore();
    }

    // ---- Input ----
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
        float wx = e.getX() / scale, wy = e.getY() / scale;
        switch (state) {
            case READY:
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
}
