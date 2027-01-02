package app.nextunnel.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DragReorderTest {
    // Three 100px cards, 12px gap: each slot is 112px.
    private val heights = listOf(100, 100, 100)
    private val gap = 12f

    @Test
    fun targetStaysUntilHalfNeighbourSlotCrossed() {
        assertEquals(0, dragTargetIndexFor(0, 0f, heights, gap))
        assertEquals(0, dragTargetIndexFor(0, 56f, heights, gap))
        assertEquals(1, dragTargetIndexFor(0, 57f, heights, gap))
        assertEquals(1, dragTargetIndexFor(0, 168f, heights, gap))
        assertEquals(2, dragTargetIndexFor(0, 169f, heights, gap))
    }

    @Test
    fun targetClampsAtListEnds() {
        assertEquals(2, dragTargetIndexFor(0, 10_000f, heights, gap))
        assertEquals(0, dragTargetIndexFor(2, -10_000f, heights, gap))
        assertEquals(0, dragTargetIndexFor(0, -500f, heights, gap))
    }

    @Test
    fun targetMovesUpSymmetrically() {
        assertEquals(2, dragTargetIndexFor(2, -56f, heights, gap))
        assertEquals(1, dragTargetIndexFor(2, -57f, heights, gap))
        assertEquals(0, dragTargetIndexFor(2, -169f, heights, gap))
    }

    @Test
    fun targetHandlesUnequalHeights() {
        val mixed = listOf(100, 50, 200)
        // Neighbour slot below is 50+12=62, half is 31.
        assertEquals(0, dragTargetIndexFor(0, 31f, mixed, gap))
        assertEquals(1, dragTargetIndexFor(0, 32f, mixed, gap))
        // Next slot is 200+12=212; 62+106=168 is the second threshold.
        assertEquals(1, dragTargetIndexFor(0, 168f, mixed, gap))
        assertEquals(2, dragTargetIndexFor(0, 169f, mixed, gap))
    }

    @Test
    fun unmeasuredCardsNeverBecomeTargets() {
        val unmeasured = listOf(100, 0, 100)
        assertEquals(0, dragTargetIndexFor(0, 500f, unmeasured, gap))
    }

    @Test
    fun landingDisplacementMatchesFinalSlotTop() {
        assertEquals(0f, slotDisplacement(1, 1, heights, gap), 0.001f)
        assertEquals(112f, slotDisplacement(0, 1, heights, gap), 0.001f)
        assertEquals(224f, slotDisplacement(0, 2, heights, gap), 0.001f)
        assertEquals(-224f, slotDisplacement(2, 0, heights, gap), 0.001f)
        // Unequal: dragging the 100px card below a 50px card lands
        // 62px down (the neighbour's slot), not 112px.
        val mixed = listOf(100, 50, 200)
        assertEquals(62f, slotDisplacement(0, 1, mixed, gap), 0.001f)
        assertEquals(274f, slotDisplacement(0, 2, mixed, gap), 0.001f)
        assertEquals(-174f, slotDisplacement(2, 0, mixed, gap), 0.001f)
    }

    @Test
    fun neighboursBetweenStartAndTargetShiftOneSlot() {
        val slot = 112f
        // Dragging 0 -> 2: cards 1 and 2 move up one slot.
        assertEquals(-slot, neighbourShift(1, 0, 2, slot), 0.001f)
        assertEquals(-slot, neighbourShift(2, 0, 2, slot), 0.001f)
        // Dragging 2 -> 0: cards 0 and 1 move down one slot.
        assertEquals(slot, neighbourShift(0, 2, 0, slot), 0.001f)
        assertEquals(slot, neighbourShift(1, 2, 0, slot), 0.001f)
        // No drag / target == start: nobody shifts.
        assertEquals(0f, neighbourShift(1, 1, 1, slot), 0.001f)
        assertEquals(0f, neighbourShift(1, -1, -1, slot), 0.001f)
    }

    @Test
    fun cardTapSelectsEverywhereExceptHeaderAndButtons() {
        // Card at root (0,0)-(400,300); header band y 16..80,
        // one button at (16,100)-(64,148).
        val header = Rect(16f, 16f, 384f, 80f)
        val buttons = listOf(Rect(16f, 100f, 64f, 148f))
        // Header tap: selectable row handles it, not card tap.
        assertFalse(cardTapSelects(Offset(200f, 48f), header, buttons))
        // Button tap: the button handles it.
        assertFalse(cardTapSelects(Offset(40f, 124f), header, buttons))
        // Padding, gap between rows, empty action area, below buttons.
        assertTrue(cardTapSelects(Offset(8f, 48f), header, buttons))
        assertTrue(cardTapSelects(Offset(200f, 90f), header, buttons))
        assertTrue(cardTapSelects(Offset(200f, 124f), header, buttons))
        assertTrue(cardTapSelects(Offset(200f, 200f), header, buttons))
        // Unmeasured header (first frame): tap still selects.
        assertTrue(cardTapSelects(Offset(200f, 48f), null, buttons))
    }
}
