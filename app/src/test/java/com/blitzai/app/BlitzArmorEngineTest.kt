package com.blitzai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlitzArmorEngineTest {
    @Test
    fun apPenetratesThinPerpendicularPlate() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 100.0, 100.0),
            ArmorPlate("front", 50.0, 0.0)
        )
        assertEquals(100, result.estimatedChancePercent)
        assertFalse(result.ricochet)
    }

    @Test
    fun apRicochetsAtSeventyDegreesAfterNormalization() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 200.0, 100.0),
            ArmorPlate("angled", 100.0, 75.0)
        )
        assertTrue(result.ricochet)
        assertEquals(0, result.estimatedChancePercent)
    }

    @Test
    fun threeCaliberRuleDisablesRicochet() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 200.0, 100.0),
            ArmorPlate("thin", 30.0, 89.0)
        )
        assertFalse(result.ricochet)
        assertTrue(result.notes.any { it.contains("трёх калибров") })
    }

    @Test
    fun heatPenetrationFallsWithScreenAirGap() {
        val shell = ShellProfile("HEAT", ShellKind.HEAT, 120.0, 100.0)
        val plateWithoutGap = ArmorPlate("plate", 100.0, 0.0, spacedArmorMm = 10.0, screenGapCm = 0.0)
        val plateWithGap = ArmorPlate("plate", 100.0, 0.0, spacedArmorMm = 10.0, screenGapCm = 20.0)
        val close = BlitzArmorEngine.calculate(shell, plateWithoutGap)
        val spaced = BlitzArmorEngine.calculate(shell, plateWithGap)
        assertTrue(spaced.estimatedChancePercent < close.estimatedChancePercent)
    }

    @Test
    fun heResultIncludesScreenInDisplayedArmor() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("HE", ShellKind.HE, 100.0, 100.0),
            ArmorPlate("plate", 100.0, 0.0, spacedArmorMm = 20.0)
        )
        assertEquals(120.0, result.effectiveArmorMm, 0.001)
        assertEquals(0, result.estimatedChancePercent)
    }

    @Test
    fun externalModuleDoesNotUseNormalizationOrRicochet() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 200.0, 100.0),
            ArmorPlate("track", 50.0, 75.0, isExternalModule = true)
        )
        assertFalse(result.ricochet)
        assertEquals(50.0 / kotlin.math.cos(Math.toRadians(75.0)), result.effectiveArmorMm, 0.001)
        assertTrue(result.estimatedChancePercent in 0..100)
    }

    @Test
    fun twoCaliberRuleIncreasesApNormalization() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 200.0, 100.0),
            ArmorPlate("plate", 40.0, 30.0)
        )
        assertTrue(result.notes.any { it.contains("двух калибров") })
        assertEquals(40.0 / kotlin.math.cos(Math.toRadians(21.25)), result.effectiveArmorMm, 0.01)
    }

    @Test
    fun penetrationChanceIsZeroAtOrAboveMaximumRoll() {
        val result = BlitzArmorEngine.calculate(
            ShellProfile("AP", ShellKind.AP, 100.0, 50.0),
            ArmorPlate("plate", 110.0, 0.0)
        )
        assertEquals(0, result.estimatedChancePercent)
    }

}
