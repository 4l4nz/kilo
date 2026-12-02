package app.kilo.domain.training

import kotlin.test.Test
import kotlin.test.assertEquals

class RoutineShortTest {
    @Test
    fun chineseNamesKeepTheirFirstCharacter() {
        assertEquals("推", RoutineShort.of("推 · 胸肩 三头"))
        assertEquals("腿", RoutineShort.of(" 腿日"))
    }

    @Test
    fun englishDayNamesTurnIntoChinese() {
        assertEquals("推", RoutineShort.of("Push Day"))
        assertEquals("拉", RoutineShort.of("Pull Day"))
        assertEquals("腿", RoutineShort.of("Leg Day"))
        assertEquals("腿", RoutineShort.of("Legs"))
        assertEquals("上", RoutineShort.of("Upper A"))
        assertEquals("胸", RoutineShort.of("Day 1 - Chest"))
    }

    @Test
    fun unknownNamesFallBackToTheirInitial() {
        assertEquals("A", RoutineShort.of("a"))
        assertEquals("练", RoutineShort.of("  "))
    }
}
