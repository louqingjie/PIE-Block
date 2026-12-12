package asia.pieblock.ui.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodeRevealTest {
    @Test
    fun lineAlphaBoundaries() {
        assertEquals(0f, CodeReveal.lineAlpha(0, 10, 0f))
        assertEquals(1f, CodeReveal.lineAlpha(0, 10, 1f))
        assertEquals(1f, CodeReveal.lineAlpha(9, 10, 1f))
        assertTrue(CodeReveal.lineAlpha(6, 10, 0.6f) < 1e-4f)
        assertEquals(1f, CodeReveal.lineAlpha(5, 10, 0.6f))
        assertTrue(kotlin.math.abs(CodeReveal.lineAlpha(5, 10, 0.55f) - 0.5f) < 1e-4f)
    }

    @Test
    fun lineAlphaClampsProgressAndIndexes() {
        assertEquals(0f, CodeReveal.lineAlpha(0, 10, -1f))
        assertEquals(1f, CodeReveal.lineAlpha(0, 10, 2f))
        assertEquals(0f, CodeReveal.lineAlpha(-1, 10, 0.5f))
        assertEquals(0f, CodeReveal.lineAlpha(10, 10, 0.5f))
        assertEquals(0f, CodeReveal.lineAlpha(0, 0, 0.5f))
    }

    @Test
    fun visibleLineCountUsesCeiling() {
        assertEquals(0, CodeReveal.visibleLineCount(10, 0f))
        assertEquals(5, CodeReveal.visibleLineCount(10, 0.5f))
        assertEquals(6, CodeReveal.visibleLineCount(10, 0.51f))
        assertEquals(10, CodeReveal.visibleLineCount(10, 1f))
        assertEquals(10, CodeReveal.visibleLineCount(10, 2f))
        assertEquals(0, CodeReveal.visibleLineCount(0, 1f))
    }

    @Test
    fun gutterDigitsFollowLineCount() {
        assertEquals(1, CodeReveal.gutterDigits(0))
        assertEquals(1, CodeReveal.gutterDigits(9))
        assertEquals(2, CodeReveal.gutterDigits(10))
        assertEquals(3, CodeReveal.gutterDigits(999))
        assertEquals(4, CodeReveal.gutterDigits(1000))
    }
}

class StepRailStateTest {
    @Test
    fun currentCompletedAvailableLocked() {
        assertEquals(StepRailState.Current, stepRailState(2, current = 2, maxVisited = 4))
        assertEquals(StepRailState.Completed, stepRailState(1, current = 2, maxVisited = 4))
        assertEquals(StepRailState.Completed, stepRailState(0, current = 2, maxVisited = 4))
        assertEquals(StepRailState.Available, stepRailState(3, current = 2, maxVisited = 4))
        assertEquals(StepRailState.Available, stepRailState(4, current = 2, maxVisited = 4))
        assertEquals(StepRailState.Locked, stepRailState(5, current = 2, maxVisited = 4))
    }

    @Test
    fun defaultMaxVisitedEqualsCurrent() {
        assertEquals(StepRailState.Current, stepRailState(1, current = 1))
        assertEquals(StepRailState.Completed, stepRailState(0, current = 1))
        assertEquals(StepRailState.Locked, stepRailState(2, current = 1))
    }

    @Test
    fun noCurrentStepMarksFirstAvailable() {
        assertEquals(StepRailState.Available, stepRailState(0, current = -1, maxVisited = 0))
        assertEquals(StepRailState.Locked, stepRailState(1, current = -1, maxVisited = 0))
    }

    @Test
    fun stepsBeforeCurrentAreCompletedEvenIfVisitedIsStale() {
        assertEquals(StepRailState.Completed, stepRailState(0, current = 3, maxVisited = 1))
        assertEquals(StepRailState.Completed, stepRailState(1, current = 3, maxVisited = 1))
        // 当前步骤之前的步骤一律视为已完成（哪怕 maxVisited 落后于 current）。
        assertEquals(StepRailState.Completed, stepRailState(2, current = 3, maxVisited = 1))
    }
}
