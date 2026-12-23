package com.eshara.gestures;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Draws the mirrored camera picture, the player's hands and the game on top. Main thread only. */
final class GameView extends View {
    private static final int[] COLORS = {0xFF22D3EE, 0xFFF472B6, 0xFFA3E635, 0xFFA78BFA};
    private static final int GOLD = 0xFFFFC93C;
    private static final int BOMB = 0xFFEF4444;
    private static final int[][] BONES = {
            {0, 1, 2, 3, 4}, {0, 5, 6, 7, 8}, {9, 10, 11, 12}, {13, 14, 15, 16}, {0, 17, 18, 19, 20}, {5, 9, 13, 17}};

    private static final class Spark { float x, y, vx, vy, life; int color; }
    private static final class Note { float x, y, life; String text; int color; }

    private final Random random = new Random();
    private final GameWorld world = new GameWorld(random);
    private final GameSounds sounds;
    private final SharedPreferences prefs;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final List<Spark> sparks = new ArrayList<>();
    private final List<Note> notes = new ArrayList<>();
    private final Bitmap[] skins = new Bitmap[COLORS.length + 2];
    private List<float[]> hands = new ArrayList<>();
    private List<GameWorld.Tip> tips = new ArrayList<>();
    private Bitmap frame;
    private long last;
    private float shake;
    private int best;
    private boolean newBest;
    private GameWorld.State shown = GameWorld.State.READY;

    GameView(Context c, GameSounds sounds) {
        super(c);
        this.sounds = sounds;
        prefs = c.getSharedPreferences("game", Context.MODE_PRIVATE);
        best = prefs.getInt("best", 0);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setShadowLayer(8, 0, 2, 0xCC000000);
        for (int i = 0; i < COLORS.length; i++) skins[i] = ball(COLORS[i], false);
        skins[COLORS.length] = ball(GOLD, false);
        skins[COLORS.length + 1] = ball(BOMB, true);
    }

    private static Bitmap ball(int color, boolean spikes) {
        int s = 256;
        float c = s / 2f, r = s * 0.40f;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        if (spikes) {
            p.setColor(color);
            p.setStrokeWidth(18);
            for (int i = 0; i < 10; i++) {
                double a = Math.PI * 2 * i / 10;
                g.drawLine(c, c, c + (float) Math.cos(a) * s * 0.45f, c + (float) Math.sin(a) * s * 0.45f, p);
            }
            p.setColor(0xFF2A1015);
            g.drawCircle(c, c, r * 0.85f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(16);
            p.setColor(color);
            g.drawLine(c - 26, c - 26, c + 26, c + 26, p);
            g.drawLine(c + 26, c - 26, c - 26, c + 26, p);
            return b;
        }
        p.setShader(new RadialGradient(c, c, r, new int[]{alpha(color, 0x40), alpha(color, 0x80), alpha(color, 0xF0)},
                new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        g.drawCircle(c, c, r, p);
        p.setShader(null);
        p.setColor(0xD9FFFFFF);
        g.drawOval(new RectF(c - r * 0.62f, c - r * 0.68f, c - r * 0.18f, c - r * 0.36f), p);
        return b;
    }

    private static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    void setFrame(Bitmap b) { frame = b; }

    /** Each hand is 21 x,y pairs, normalised to the camera picture. */
    void setHands(List<float[]> normalised, int imageW, int imageH) {
        if (getWidth() == 0) return;
        float scale = Math.max((float) getWidth() / imageW, (float) getHeight() / imageH);
        float left = (getWidth() - imageW * scale) / 2, top = (getHeight() - imageH * scale) / 2;
        List<GameWorld.Tip> next = new ArrayList<>();
        for (float[] p : normalised) {
            for (int i = 0; i < p.length; i += 2) {
                p[i] = left + p[i] * imageW * scale;
                p[i + 1] = top + p[i + 1] * imageH * scale;
            }
            double palm = Math.hypot(p[0] - p[18], p[1] - p[19]);
            boolean pinch = Math.hypot(p[8] - p[16], p[9] - p[17]) < palm * 0.35;
            next.add(pinch ? new GameWorld.Tip((p[8] + p[16]) / 2, (p[9] + p[17]) / 2, true)
                    : new GameWorld.Tip(p[16], p[17], false));
        }
        hands = normalised;
        tips = next;
        world.setTips(next);
    }

    void pauseClock() { last = 0; }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { world.resize(w, h); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN && world.startVisible()) world.start();
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
        last = now;
        world.step(dt);
        react();
        float unit = Math.min(getWidth(), getHeight());

        c.drawColor(Color.BLACK);
        c.save();
        if (shake > 0) {
            shake -= dt;
            c.translate((random.nextFloat() - 0.5f) * unit * 0.04f, (random.nextFloat() - 0.5f) * unit * 0.04f);
        }
        drawCamera(c);
        drawHands(c, unit);
        for (GameWorld.Ball b : world.balls) {
            int skin = b.kind == GameWorld.Kind.BOMB ? COLORS.length + 1
                    : b.kind == GameWorld.Kind.GOLD ? COLORS.length : b.color;
            float r = b.r * 1.25f;
            rect.set(b.x - r, b.y - r, b.x + r, b.y + r);
            c.drawBitmap(skins[skin], null, rect, picture);
            if (b.kind == GameWorld.Kind.GOLD) write(c, "🤏", b.x, b.y + b.r * 0.3f, b.r * 0.8f, Color.WHITE);
        }
        drawEffects(c, dt, unit);
        c.restore();
        drawHud(c, unit);
        postInvalidateOnAnimation();
    }

    private void react() {
        for (GameWorld.Pop p : world.takePops()) {
            int color = p.kind == GameWorld.Kind.BOMB ? BOMB : p.kind == GameWorld.Kind.GOLD ? GOLD : COLORS[p.color];
            for (int i = 0; i < 16; i++) {
                Spark s = new Spark();
                double a = random.nextDouble() * Math.PI * 2;
                float v = getHeight() * (0.1f + 0.35f * random.nextFloat());
                s.x = p.x; s.y = p.y; s.vx = (float) Math.cos(a) * v; s.vy = (float) Math.sin(a) * v;
                s.life = 0.6f; s.color = color;
                sparks.add(s);
            }
            if (p.kind == GameWorld.Kind.BOMB) {
                sounds.bomb();
                shake = 0.35f;
                note(p.x, p.y, "يا خسارة! " + p.points, BOMB);
            } else {
                sounds.pop(p.combo);
                if (p.kind != null) note(p.x, p.y, "+" + p.points, Color.WHITE);
                String cheer = p.combo == 5 ? "جامد!" : p.combo == 10 ? "يا معلم!"
                        : p.combo == 15 ? "إنت مين؟!" : p.combo == 20 ? "أسطورة!" : null;
                if (cheer != null) note(getWidth() / 2f, getHeight() * 0.4f, cheer, GOLD);
            }
        }
        if (world.state != shown) {
            shown = world.state;
            if (shown == GameWorld.State.OVER) {
                newBest = world.score > best;
                if (newBest) {
                    best = world.score;
                    prefs.edit().putInt("best", best).apply();
                }
            }
        }
    }

    private void note(float x, float y, String s, int color) {
        Note n = new Note();
        n.x = x; n.y = y; n.text = s; n.color = color; n.life = 0.9f;
        notes.add(n);
    }

    private void drawCamera(Canvas c) {
        if (frame == null || frame.isRecycled()) return;
        float scale = Math.max((float) getWidth() / frame.getWidth(), (float) getHeight() / frame.getHeight());
        float w = frame.getWidth() * scale / 2, h = frame.getHeight() * scale / 2;
        rect.set(getWidth() / 2f - w, getHeight() / 2f - h, getWidth() / 2f + w, getHeight() / 2f + h);
        c.drawBitmap(frame, null, rect, picture);
        c.drawColor(0x40000000);
    }

    private void drawHands(Canvas c, float unit) {
        line.setColor(0x99FFFFFF);
        line.setStrokeWidth(unit * 0.006f);
        for (float[] p : hands)
            for (int[] bone : BONES)
                for (int i = 1; i < bone.length; i++) {
                    int a = bone[i - 1] * 2, b = bone[i] * 2;
                    c.drawLine(p[a], p[a + 1], p[b], p[b + 1], line);
                }
        for (GameWorld.Tip t : tips) {
            int color = t.pinch ? GOLD : COLORS[0];
            fill.setColor(alpha(color, 0x55));
            c.drawCircle(t.x, t.y, unit * 0.035f, fill);
            fill.setColor(color);
            c.drawCircle(t.x, t.y, unit * 0.016f, fill);
        }
    }

    private void drawEffects(Canvas c, float dt, float unit) {
        for (Iterator<Spark> it = sparks.iterator(); it.hasNext(); ) {
            Spark s = it.next();
            s.life -= dt;
            if (s.life <= 0) { it.remove(); continue; }
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            fill.setColor(alpha(s.color, (int) (255 * s.life / 0.6f)));
            c.drawCircle(s.x, s.y, unit * 0.012f * s.life / 0.6f, fill);
        }
        for (Iterator<Note> it = notes.iterator(); it.hasNext(); ) {
            Note n = it.next();
            n.life -= dt;
            if (n.life <= 0) { it.remove(); continue; }
            n.y -= unit * 0.15f * dt;
            write(c, n.text, n.x, n.y, unit * 0.06f, n.color);
        }
    }

    private void drawHud(Canvas c, float unit) {
        float mid = getWidth() / 2f;
        if (world.state == GameWorld.State.PLAYING) {
            write(c, String.valueOf(world.score), mid, unit * 0.13f, unit * 0.11f, Color.WHITE);
            write(c, "⏱ " + (int) Math.ceil(world.timeLeft), getWidth() - unit * 0.14f, unit * 0.11f, unit * 0.06f,
                    world.timeLeft < 10 ? BOMB : Color.WHITE);
            if (world.combo >= 2) write(c, "×" + world.combo, unit * 0.14f, unit * 0.11f, unit * 0.06f, GOLD);
            return;
        }
        if (world.state == GameWorld.State.READY) {
            write(c, "فرقع الفقاقيع", mid, getHeight() * 0.20f, unit * 0.10f, Color.WHITE);
            write(c, "فرقع بطرف السبابة، وابعد عن الحمرا", mid, getHeight() * 0.30f, unit * 0.045f, Color.WHITE);
            write(c, "الدهبية اقرصها بصباعين 🤏", mid, getHeight() * 0.37f, unit * 0.045f, GOLD);
        } else {
            write(c, newBest ? "رقم قياسي جديد!" : "الوقت خلص", mid, getHeight() * 0.18f, unit * 0.08f, GOLD);
            write(c, String.valueOf(world.score), mid, getHeight() * 0.33f, unit * 0.16f, Color.WHITE);
            write(c, "أحسن نتيجة: " + best, mid, getHeight() * 0.41f, unit * 0.045f, Color.WHITE);
        }
        if (world.startVisible()) {
            float r = world.startR() * 1.25f, x = world.startX(), y = world.startY();
            rect.set(x - r, y - r, x + r, y + r);
            c.drawBitmap(skins[0], null, rect, picture);
            write(c, world.state == GameWorld.State.READY ? "ابدأ" : "تاني", x, y + unit * 0.02f, unit * 0.07f, Color.WHITE);
        }
    }

    private void write(Canvas c, String s, float x, float y, float size, int color) {
        text.setTextSize(size);
        text.setColor(color);
        c.drawText(s, x, y, text);
    }
}
