package app.htmlcleaner

import app.htmlcleaner.core.LogPolicy
import app.htmlcleaner.core.PipelineState
import app.htmlcleaner.core.Stage
import app.htmlcleaner.ui.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Progress times (elapsed / remaining) and the timing rules of the debug protocol. */
class StandardFeaturesTest {

    private val h = 3_600_000L
    private val min = 60_000L

    @Test fun durationFormatting() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("1:15", formatDuration(75_000))
        assertEquals("1:02:05", formatDuration(3_725_000))
        assertEquals("0:00", formatDuration(-5))
    }

    @Test fun remainingTimeIsEstimatedFromProgress() {
        val p = PipelineState(Stage.RESOURCES, progress = 50, busy = true, startedAt = 1_000, startProgress = 0, targetProgress = 100)
        assertEquals(10_000L, p.elapsed(11_000))
        assertEquals(10_000L, p.remaining(11_000))
    }

    @Test fun remainingTimeForExportRunStartsAt80() {
        val p = PipelineState(Stage.EXPORTING, progress = 90, busy = true, startedAt = 0 + 1, startProgress = 80, targetProgress = 100)
        assertEquals(20_000L, p.remaining(20_001))
    }

    @Test fun noEstimateTooEarlyOrWhenIdle() {
        assertNull(PipelineState(progress = 1, busy = true, startedAt = 1, targetProgress = 100).remaining(60_000))
        assertNull(PipelineState(progress = 50, busy = true, startedAt = 1, targetProgress = 100).remaining(1_000))
        assertNull(PipelineState(progress = 50, busy = false, startedAt = 1, targetProgress = 100).remaining(60_000))
    }

    @Test fun elapsedStopsAtEnd() {
        val p = PipelineState(progress = 100, busy = false, startedAt = 1_000, endedAt = 61_000)
        assertEquals(60_000L, p.elapsed(999_999))
    }

    @Test fun logActiveDuringFirst24HoursAfterInstall() {
        val s = LogPolicy.Snapshot(manual = false, permanent = false, restartMinutes = 1, firstInstall = 0, processStart = 10 * h)
        assertEquals(LogPolicy.Reason.FIRST_INSTALL, s.reason(23 * h))
        assertTrue(s.isActive(23 * h))
    }

    @Test fun logOnlyFirstMinuteAfterRestartLater() {
        val start = 48 * h
        val s = LogPolicy.Snapshot(false, false, 1, firstInstall = 0, processStart = start)
        assertEquals(LogPolicy.Reason.AFTER_START, s.reason(start + 30_000))
        assertFalse(s.isActive(start + min + 1))
        assertEquals(start + min, s.activeUntil(start + 1))
    }

    @Test fun configurableMinutesPermanentAndManual() {
        val start = 48 * h
        assertTrue(LogPolicy.Snapshot(false, false, 30, 0, start).isActive(start + 29 * min))
        assertFalse(LogPolicy.Snapshot(false, false, 30, 0, start).isActive(start + 31 * min))
        assertEquals(LogPolicy.Reason.PERMANENT, LogPolicy.Snapshot(false, true, 1, 0, start).reason(start + 100 * h))
        assertEquals(LogPolicy.Reason.MANUAL, LogPolicy.Snapshot(true, false, 1, 0, start).reason(start + 100 * h))
        assertNull(LogPolicy.Snapshot(false, true, 1, 0, start).activeUntil(start + 100 * h))
    }
}
