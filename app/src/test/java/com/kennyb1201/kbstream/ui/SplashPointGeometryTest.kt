package com.kennyb1201.kbstream.ui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure geometry pins for the deterministic Constellation point table. */
class SplashPointGeometryTest {

    private val eps = 0.0001f

    private fun hypot(x: Float, y: Float): Float =
        sqrt(x.toDouble() * x + y.toDouble() * y).toFloat()

    @Test
    fun `cold and warm tables have the specified deterministic counts`() {
        val cold = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        val warm = splashPointTable(LaunchSplashMode.ANIMATED_WARM)
        assertEquals(24, cold.size)
        assertEquals(14, warm.size)
        assertEquals(SPLASH_COLD_POINT_COUNT, cold.size)
        assertEquals(SPLASH_WARM_POINT_COUNT, warm.size)
        assertEquals(
            "warm is every point whose index mod 12 < 7",
            listOf(0, 1, 2, 3, 4, 5, 6, 12, 13, 14, 15, 16, 17, 18),
            warm.map { it.index }
        )
        assertTrue(warm.all { it.index % 12 < 7 })
        assertEquals(
            "static profile and reduced motion never use the constellation",
            0,
            splashPointTable(LaunchSplashMode.STATIC_PROFILE).size
        )
        assertSame("the same table object is returned on every call", cold, splashPointTable(false))
        assertSame(cold, splashPointTable(LaunchSplashMode.ANIMATED_COLD))
        assertSame(warm, splashPointTable(true))
        assertSame(warm, splashPointTable(LaunchSplashMode.ANIMATED_WARM))
    }

    @Test
    fun `ring endpoints sit exactly on the ring radius at 15 degree steps`() {
        val table = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        table.forEachIndexed { index, spec ->
            assertEquals("point $index ring step", index * 15f - 90f, spec.ringAngleDegrees, eps)
            val position = splashPointRingPosition(spec)
            val radius = hypot(position.x, position.y)
            assertEquals("point $index sits on the ring", 1f, radius, 0.0005f)
            val degrees = Math.toDegrees(atan2(position.y.toDouble(), position.x.toDouble())).toFloat()
            val normalized = ((degrees - spec.ringAngleDegrees + 540f) % 360f) - 180f
            assertEquals("point $index keeps its table angle", 0f, normalized, 0.01f)
        }
        val first = splashPointRingPosition(table.first())
        assertEquals("first point is at the top", 0f, first.x, 0.0005f)
        assertEquals(-1f, first.y, 0.0005f)
        val second = splashPointRingPosition(table[1])
        assertTrue("second point turns clockwise", second.x > 0f)
        assertTrue(second.y < 0f)
    }

    @Test
    fun `start positions are deterministic scatter outside the ring inside fixed bounds`() {
        val table = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        table.forEach { spec ->
            assertTrue(
                "point ${spec.index} start radius in 1.9..2.6",
                spec.startRadiusFactor in 1.9f..2.6f
            )
            assertTrue(
                "point ${spec.index} alpha cap in 0.55..0.95",
                spec.alphaCap in 0.55f..0.95f
            )
            assertTrue(
                "point ${spec.index} delay fraction in 0..1",
                spec.delayFraction in 0f..1f
            )
            val start = splashPointStartPosition(spec)
            val radius = hypot(start.x, start.y)
            assertEquals(
                "point ${spec.index} start lands on its fixed radius factor",
                spec.startRadiusFactor,
                radius,
                0.0005f
            )
            val expectedOffset = (spec.index * 137.5f) % 360f
            val offset = ((spec.startAngleOffsetDegrees - expectedOffset + 540f) % 360f) - 180f
            assertEquals("point ${spec.index} keeps the baked golden-angle scatter", 0f, offset, eps)
        }
        assertEquals(
            "start radius table uses both ends of the range",
            1.9f,
            table.minOf { it.startRadiusFactor },
            eps
        )
        assertEquals(2.6f, table.maxOf { it.startRadiusFactor }, eps)
        assertEquals(0.55f, table.minOf { it.alphaCap }, eps)
        assertEquals(0.95f, table.maxOf { it.alphaCap }, eps)
    }

    @Test
    fun `same table and same path every call with no variation`() {
        val first = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        val second = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        assertEquals(first, second)
        first.forEachIndexed { index, spec ->
            assertEquals(spec, second[index])
            assertEquals(spec.ringAngleDegrees, second[index].ringAngleDegrees, 0f)
            assertEquals(spec.startAngleOffsetDegrees, second[index].startAngleOffsetDegrees, 0f)
            assertEquals(spec.startRadiusFactor, second[index].startRadiusFactor, 0f)
            assertEquals(spec.alphaCap, second[index].alphaCap, 0f)
            assertEquals(spec.delayFraction, second[index].delayFraction, 0f)
        }
        val warm = splashPointTable(LaunchSplashMode.ANIMATED_WARM)
        warm.forEach { warmSpec ->
            assertEquals(
                "warm reuses the cold point's geometry",
                first[warmSpec.index],
                warmSpec
            )
        }
        val coldDelays = first.map { it.delayFraction }
        assertEquals(0f, coldDelays.min(), 0f)
        assertEquals(1f, coldDelays.max(), 0f)
        assertEquals(
            "cold delay span covers 0..250ms",
            250L,
            kotlin.math.round(
                (coldDelays.max() - coldDelays.min()) *
                    SplashTimeline.COLD_CONVERGE_DELAY_SPAN_MS.toFloat()
            ).toLong()
        )
    }

    @Test
    fun `path interpolates start to ring with an alternating perpendicular bow`() {
        val table = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        val bowUnits = 0.05f
        table.forEach { spec ->
            val start = splashPointStartPosition(spec)
            val ring = splashPointRingPosition(spec)
            val atStart = splashPointPathPoint(
                start.x, start.y, ring.x, ring.y,
                eased = 0f, bowRingUnits = bowUnits,
                bowSign = splashPointBowSign(spec.index)
            )
            assertEquals("point ${spec.index} starts at its scatter", start.x, atStart.x, eps)
            assertEquals(start.y, atStart.y, eps)
            val atRing = splashPointPathPoint(
                start.x, start.y, ring.x, ring.y,
                eased = 1f, bowRingUnits = bowUnits,
                bowSign = splashPointBowSign(spec.index)
            )
            assertEquals("point ${spec.index} arrives exactly on the ring", ring.x, atRing.x, eps)
            assertEquals(ring.y, atRing.y, eps)

            val straight = splashPointPathPoint(
                start.x, start.y, ring.x, ring.y,
                eased = 0.5f, bowRingUnits = 0f,
                bowSign = splashPointBowSign(spec.index)
            )
            val bowed = splashPointPathPoint(
                start.x, start.y, ring.x, ring.y,
                eased = 0.5f, bowRingUnits = bowUnits,
                bowSign = splashPointBowSign(spec.index)
            )
            assertNotEquals(
                "point ${spec.index} bows off the straight chord",
                straight.x to straight.y,
                bowed.x to bowed.y
            )
            val chord = hypot(ring.x - start.x, ring.y - start.y)
            val chordX = (ring.x - start.x) / chord
            val chordY = (ring.y - start.y) / chord
            val perpX = -chordY
            val perpY = chordX
            val signed = (bowed.x - straight.x) * perpX + (bowed.y - straight.y) * perpY
            val expectedSign = if (spec.index % 2 == 0) 1f else -1f
            assertTrue(
                "point ${spec.index} bow sign alternates",
                signed * expectedSign > 0f
            )
            assertEquals(
                "point ${spec.index} bow amplitude is bounded",
                bowUnits,
                abs(signed),
                0.0005f
            )
            assertEquals(
                "point ${spec.index} bow parity is deterministic",
                if (spec.index % 2 == 0) 1f else -1f,
                splashPointBowSign(spec.index),
                0f
            )
        }
    }

    @Test
    fun `every third point dissolves and geometry constants are the specified values`() {
        val cold = splashPointTable(LaunchSplashMode.ANIMATED_COLD)
        val warm = splashPointTable(LaunchSplashMode.ANIMATED_WARM)
        assertEquals(
            listOf(0, 3, 6, 9, 12, 15, 18, 21),
            cold.filter { isSplashDissolvePoint(it.index) }.map { it.index }
        )
        assertEquals(
            listOf(0, 3, 6, 12, 15, 18),
            warm.filter { isSplashDissolvePoint(it.index) }.map { it.index }
        )
        assertEquals(0.78f, SPLASH_RING_RADIUS_FACTOR, eps)
        assertEquals(15f, SPLASH_POINT_RING_STEP_DEGREES, eps)
        assertEquals(2.5f, SPLASH_POINT_CORE_RADIUS_DP, eps)
        assertEquals(5f, SPLASH_POINT_HALO_RADIUS_DP, eps)
        assertEquals(0.35f, SPLASH_POINT_CORE_WHITE_MIX, eps)
        assertEquals(0.25f, SPLASH_POINT_HALO_ALPHA, eps)
        assertEquals(90L, SPLASH_POINT_TRAIL_MS)
        assertEquals(1.5f, SPLASH_POINT_TRAIL_WIDTH_DP, eps)
        assertEquals(0.35f, SPLASH_POINT_TRAIL_ALPHA_FACTOR, eps)
        assertEquals(2f, SPLASH_RING_STROKE_DP, eps)
        assertEquals(0.85f, SPLASH_RING_PEAK_ALPHA, eps)
        assertEquals(2f, SPLASH_RULE_WIDTH_DP, eps)
        assertEquals(0.8f, SPLASH_RULE_ALPHA, eps)
        assertEquals(10f, SPLASH_RULE_GAP_DP, eps)
        assertTrue(SPLASH_POINT_BOW_DP <= 6f)
    }
}
