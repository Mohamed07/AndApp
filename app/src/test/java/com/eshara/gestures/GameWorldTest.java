package com.eshara.gestures;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Random;

public class GameWorldTest {
    private final GameWorld g = new GameWorld(new Random(1));

    private void playing() { g.resize(1000, 600); g.start(); }

    private void ball(GameWorld.Kind k, float x, float y) {
        GameWorld.Ball b = new GameWorld.Ball();
        b.kind = k; b.x = x; b.y = y; b.r = 40;
        g.balls.add(b);
    }

    private void tip(float x, float y, boolean pinch) {
        g.setTips(Collections.singletonList(new GameWorld.Tip(x, y, pinch)));
    }

    @Test public void startBubbleStartsTheRound() {
        g.resize(1000, 600);
        tip(10, 10, false);
        assertEquals(GameWorld.State.READY, g.state);
        tip(g.startX(), g.startY(), false);
        assertEquals(GameWorld.State.PLAYING, g.state);
    }

    @Test public void fastSwipeHitsBubbleInBetween() {
        playing();
        ball(GameWorld.Kind.BUBBLE, 500, 300);
        tip(350, 300, false);
        assertEquals((Object) 0, g.score);
        tip(650, 300, false);
        assertEquals((Object) 1, g.score);
        assertEquals((Object) 1, g.takePops().size());
    }

    @Test public void goldNeedsPinch() {
        playing();
        ball(GameWorld.Kind.GOLD, 500, 300);
        tip(500, 300, false);
        assertEquals((Object) 0, g.score);
        tip(500, 300, true);
        assertEquals((Object) 5, g.score);
    }

    @Test public void bombNeverGoesBelowZeroAndBreaksCombo() {
        playing();
        g.score = 4;
        g.combo = 3;
        ball(GameWorld.Kind.BOMB, 500, 300);
        tip(500, 300, false);
        assertEquals((Object) 0, g.score);
        assertEquals((Object) 0, g.combo);
    }

    @Test public void roundEndsAndRestartsAfterAPause() {
        playing();
        int most = 0;
        for (int i = 0; i < 60 * 61; i++) { g.step(1 / 60f); most = Math.max(most, g.balls.size()); }
        assertFalse(most < 3 || most > 25);
        assertEquals(GameWorld.State.OVER, g.state);
        g.start();
        for (int i = 0; i < 60 * 60 + 5; i++) g.step(1 / 60f);
        assertFalse(g.startVisible());
        for (int i = 0; i < 100; i++) g.step(1 / 60f);
        assertEquals(true, g.startVisible());
    }
}
