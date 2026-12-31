package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensaverDiagnosticsTest {

    @Test
    fun `the arm line names every count and no title`() {
        val line = formatScreensaverArmLine(
            ScreensaverArmSnapshot(
                surface = "home",
                profile = "profile-123",
                candidates = 120,
                warmed = 35,
                shownSet = 30,
                drawn = 30,
                toppedUp = 25
            )
        )
        assertEquals(
            "screensaver: surface=home profile=profile-123 candidates=120 warmed=35 " +
                "shownSet=30 drawn=30 toppedUp=25",
            line
        )
        assertTrue(
            "the line starts with the paste-visible prefix",
            line.startsWith("screensaver: ")
        )
    }

    @Test
    fun `one line is kept per arm and reset clears them`() {
        ScreensaverDiagnostics.reset()
        ScreensaverDiagnostics.record(
            ScreensaverArmSnapshot("detail", "p", 10, 8, 4, 8, 4)
        )
        ScreensaverDiagnostics.record(
            ScreensaverArmSnapshot("library", "p", 20, 10, 10, 10, 0)
        )
        assertEquals(2, ScreensaverDiagnostics.lines().size)
        assertTrue(ScreensaverDiagnostics.line()!!.contains("surface=library"))
        ScreensaverDiagnostics.reset()
        assertEquals(0, ScreensaverDiagnostics.lines().size)
    }
}
