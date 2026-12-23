package com.eshara.gestures;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Bubble game rules, free of Android classes so they can be tested. Units are view pixels and seconds. */
final class GameWorld {
    enum State { READY, PLAYING, OVER }
    enum Kind { BUBBLE, GOLD, BOMB }

    static final float ROUND = 60f;
    static final float COMBO_GAP = 1.5f;
    static final int BOMB_COST = 10;

    static final class Ball {
        Kind kind;
        float x, y, r, speed, phase;
        int color;
    }

    /** Something the screen should celebrate. kind is null for the start bubble. */
    static final class Pop {
        final Kind kind;
        final float x, y;
        final int points, combo, color;
        Pop(Kind kind, float x, float y, int points, int combo, int color) {
            this.kind = kind; this.x = x; this.y = y; this.points = points; this.combo = combo; this.color = color;
        }
    }

    static final class Tip {
        final float x, y;
        final boolean pinch;
        Tip(float x, float y, boolean pinch) { this.x = x; this.y = y; this.pinch = pinch; }
    }

    final List<Ball> balls = new ArrayList<>();
    private final List<Pop> pops = new ArrayList<>();
    private final Random random;
    private List<Tip> tips = new ArrayList<>();
    State state = State.READY;
    float w, h, timeLeft = ROUND;
    int score, combo;
    private float sincePop, untilSpawn, sinceOver;

    GameWorld(Random random) { this.random = random; }

    void resize(float w, float h) { this.w = w; this.h = h; }

    float startX() { return w / 2; }
    float startY() { return h * 0.62f; }
    float startR() { return Math.min(w, h) * 0.14f; }
    boolean startVisible() { return state == State.READY || (state == State.OVER && sinceOver > 1.5f); }

    void start() {
        balls.clear();
        state = State.PLAYING;
        timeLeft = ROUND;
        score = combo = 0;
        sincePop = untilSpawn = 0;
    }

    /** New fingertip positions. Fast swipes are tested along their whole path, not only at the end points. */
    void setTips(List<Tip> next) {
        for (Tip t : next) {
            Tip from = t;
            float best = 0.35f * Math.max(w, h);
            for (Tip old : tips) {
                float d = (float) Math.hypot(old.x - t.x, old.y - t.y);
                if (d < best) { best = d; from = old; }
            }
            touch(from.x, from.y, t);
        }
        tips = new ArrayList<>(next);
    }

    void step(float dt) {
        if (state == State.OVER) sinceOver += dt;
        if (state != State.PLAYING) return;
        timeLeft -= dt;
        if (timeLeft <= 0) {
            timeLeft = 0;
            state = State.OVER;
            sinceOver = 0;
            balls.clear();
            return;
        }
        sincePop += dt;
        if (sincePop > COMBO_GAP) combo = 0;
        for (Iterator<Ball> it = balls.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            b.y -= b.speed * dt;
            b.phase += dt * 2;
            b.x += (float) Math.sin(b.phase) * b.r * 0.5f * dt;
            if (b.y < -b.r) it.remove();
        }
        untilSpawn -= dt;
        if (untilSpawn <= 0) {
            spawn();
            untilSpawn = 0.4f + 0.45f * timeLeft / ROUND;
        }
        for (Tip t : tips) touch(t.x, t.y, t);
    }

    private void spawn() {
        Ball b = new Ball();
        float roll = random.nextFloat();
        b.kind = roll < 0.70f ? Kind.BUBBLE : roll < 0.84f ? Kind.GOLD : Kind.BOMB;
        b.r = Math.min(w, h) * (0.06f + 0.03f * random.nextFloat());
        b.x = b.r * 1.5f + random.nextFloat() * (w - 3 * b.r);
        b.y = h + b.r;
        b.speed = h * (0.20f + 0.10f * random.nextFloat() + 0.15f * (1 - timeLeft / ROUND));
        b.phase = random.nextFloat() * 6;
        b.color = random.nextInt(4);
        balls.add(b);
    }

    private void touch(float x0, float y0, Tip t) {
        if (startVisible()) {
            if (distance(startX(), startY(), x0, y0, t.x, t.y) < startR()) {
                pops.add(new Pop(null, startX(), startY(), 0, 0, 0));
                start();
            }
            return;
        }
        if (state != State.PLAYING) return;
        for (Iterator<Ball> it = balls.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            if (b.kind == Kind.GOLD && !t.pinch) continue;
            if (distance(b.x, b.y, x0, y0, t.x, t.y) > b.r * 1.15f) continue;
            it.remove();
            int points;
            if (b.kind == Kind.BOMB) {
                points = -Math.min(score, BOMB_COST);
                combo = 0;
            } else {
                combo++;
                sincePop = 0;
                points = (b.kind == Kind.GOLD ? 5 : 1) * Math.min(4, 1 + combo / 5);
            }
            score += points;
            pops.add(new Pop(b.kind, b.x, b.y, points, combo, b.color));
        }
    }

    List<Pop> takePops() {
        List<Pop> out = new ArrayList<>(pops);
        pops.clear();
        return out;
    }

    /** Distance from point c to segment a-b. */
    static float distance(float cx, float cy, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        float k = len == 0 ? 0 : Math.max(0, Math.min(1, ((cx - ax) * dx + (cy - ay) * dy) / len));
        return (float) Math.hypot(cx - ax - k * dx, cy - ay - k * dy);
    }
}
