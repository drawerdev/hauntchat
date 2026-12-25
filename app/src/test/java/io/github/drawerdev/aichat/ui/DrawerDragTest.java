package io.github.drawerdev.aichat.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DrawerDragTest {
    private static final int SLOP = 8;
    private static final int WIDTH = 300;
    private static final float FLING = 400f;

    @Test
    public void startsInBothDirections() {
        assertTrue(DrawerDrag.shouldStart(40f, 0f, SLOP));
        assertTrue(DrawerDrag.shouldStart(-40f, 0f, SLOP));
        assertFalse(DrawerDrag.shouldStart(0f, 0f, SLOP));
    }

    @Test
    public void startBoundaries() {
        assertFalse(DrawerDrag.shouldStart(16f, 0f, SLOP));
        assertTrue(DrawerDrag.shouldStart(16.5f, 0f, SLOP));
        assertFalse(DrawerDrag.shouldStart(30f, 20f, SLOP));
        assertTrue(DrawerDrag.shouldStart(31f, 20f, SLOP));
    }

    @Test
    public void startVerticalAndDiagonal() {
        assertFalse(DrawerDrag.shouldStart(20f, 60f, SLOP));
        assertFalse(DrawerDrag.shouldStart(40f, -40f, SLOP));
        assertFalse(DrawerDrag.shouldStart(-40f, 40f, SLOP));
        assertTrue(DrawerDrag.shouldStart(-40f, -20f, SLOP));
        assertTrue(DrawerDrag.isVertical(3f, -20f, SLOP));
        assertFalse(DrawerDrag.isVertical(20f, 10f, SLOP));
        assertFalse(DrawerDrag.isVertical(0f, 8f, SLOP));
    }

    @Test
    public void visibleStaysInRange() {
        assertEquals(0, DrawerDrag.clampVisible(-10, WIDTH));
        assertEquals(120, DrawerDrag.clampVisible(120, WIDTH));
        assertEquals(WIDTH, DrawerDrag.clampVisible(WIDTH + 10, WIDTH));
    }

    @Test
    public void flingDecidesDirection() {
        assertTrue(DrawerDrag.settlesOpen(10, WIDTH, 2000f, FLING));
        assertFalse(DrawerDrag.settlesOpen(290, WIDTH, -2000f, FLING));
    }

    @Test
    public void slowReleaseUsesHalfway() {
        assertTrue(DrawerDrag.settlesOpen(151, WIDTH, 0f, FLING));
        assertFalse(DrawerDrag.settlesOpen(150, WIDTH, 0f, FLING));
        assertFalse(DrawerDrag.settlesOpen(149, WIDTH, 0f, FLING));
    }

    @Test
    public void flingSpeedBoundary() {
        assertTrue(DrawerDrag.settlesOpen(10, WIDTH, FLING, FLING));
        assertFalse(DrawerDrag.settlesOpen(10, WIDTH, FLING - 1f, FLING));
        assertFalse(DrawerDrag.settlesOpen(290, WIDTH, -FLING, FLING));
        assertTrue(DrawerDrag.settlesOpen(290, WIDTH, -FLING + 1f, FLING));
    }

    @Test
    public void remainingDurationFollowsDistance() {
        assertEquals(220L, DrawerDrag.remainingDuration(WIDTH, WIDTH));
        assertEquals(110L, DrawerDrag.remainingDuration(WIDTH / 2, WIDTH));
        assertEquals(80L, DrawerDrag.remainingDuration(1, WIDTH));
    }

    @Test
    public void scrimFollowsOpenFraction() {
        assertEquals(0x00000000, DrawerDrag.scrimColor(ThemeTokens.DARK.scrim, 0f));
        assertEquals(0x4D000000, DrawerDrag.scrimColor(0x99000000, 0.5f));
        assertEquals(0x99000000, DrawerDrag.scrimColor(0x99000000, 1f));
        assertEquals(0x00000000, DrawerDrag.scrimColor(0x77000000, 0f));
        assertEquals(0x3C000000, DrawerDrag.scrimColor(0x77000000, 0.5f));
        assertEquals(0x77000000, DrawerDrag.scrimColor(0x77000000, 1f));
    }
}
