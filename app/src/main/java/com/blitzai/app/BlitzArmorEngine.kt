package com.blitzai.app

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI

/**
 * Armor calculation core for Blitz AI.
 *
 * Data must come from a verified Tanks Blitz 26.12 dataset.
 * Missing armor geometry is intentionally not guessed.
 */
enum class ShellKind { AP, APCR, HEAT, HE }

data class ArmorPlate(
    val name: String,
    val thicknessMm: Double,
    /** Impact angle from the plate normal, in degrees (0 = perpendicular). */
    val impactAngleDeg: Double,
    val spacedArmorMm: Double = 0.0
) {
    init {
        require(thicknessMm > 0.0)
        require(impactAngleDeg in 0.0..90.0)
        require(spacedArmorMm >= 0.0)
    }
}

data class ShellProfile(
    val name: String,
    val kind: ShellKind,
    val nominalPenetrationMm: Double,
    val caliberMm: Double,
    val penetrationSpread: Double = 0.05
) {
    init {
        require(nominalPenetrationMm > 0.0)
        require(caliberMm > 0.0)
        require(penetrationSpread in 0.0..0.5)
    }
}

data class ArmorResult(
    val result: String,
    val effectiveArmorMm: Double,
    val minimumPenetrationMm: Double,
    val nominalPenetrationMm: Double,
    val maximumPenetrationMm: Double,
    val estimatedChancePercent: Int,
    val ricochet: Boolean,
    val notes: List<String>
)

object BlitzArmorEngine {
    private const val VERSION = "26.12"
    private const val RICOCHET_LIMIT_DEG = 70.0

    fun calculate(shell: ShellProfile, plate: ArmorPlate): ArmorResult {
        val notes = mutableListOf<String>()
        val isKinetic = shell.kind == ShellKind.AP || shell.kind == ShellKind.APCR
        val baseNormalization = when (shell.kind) {
            ShellKind.AP -> 5.0
            ShellKind.APCR -> 2.0
            ShellKind.HEAT, ShellKind.HE -> 0.0
        }

        // Two-caliber rule: increased normalization against a sufficiently thin plate.
        val caliberRatio = shell.caliberMm / plate.thicknessMm
        val normalization = if (isKinetic && caliberRatio >= 2.0) {
            notes += "Сработало правило двух калибров: нормализация увеличена."
            baseNormalization * 1.4
        } else baseNormalization

        val adjustedAngle = max(0.0, plate.impactAngleDeg - normalization)
        val guaranteedNoRicochet = isKinetic && caliberRatio >= 3.0
        val ricochet = isKinetic && adjustedAngle >= RICOCHET_LIMIT_DEG && !guaranteedNoRicochet

        val effectiveMain = if (adjustedAngle >= 89.9) {
            Double.POSITIVE_INFINITY
        } else plate.thicknessMm / cos(adjustedAngle * PI / 180.0)

        // HEAT loses penetration in spaced armor; AP/APCR can interact with screens
        // differently. This core reports the screen as a separate layer instead of
        // pretending every screen is an ordinary solid plate.
        val effective = when (shell.kind) {
            ShellKind.HEAT -> effectiveMain + plate.spacedArmorMm
            ShellKind.HE -> effectiveMain + plate.spacedArmorMm
            else -> effectiveMain
        }

        val minPen = shell.nominalPenetrationMm * (1.0 - shell.penetrationSpread)
        val maxPen = shell.nominalPenetrationMm * (1.0 + shell.penetrationSpread)
        val chance = when {
            ricochet -> 0
            effective.isInfinite() || effective > maxPen -> 0
            effective <= minPen -> 100
            else -> (((maxPen - effective) / (maxPen - minPen)) * 100.0).toInt().coerceIn(0, 100)
        }

        if (ricochet) notes += "Вероятен рикошет: угол после нормализации не меньше 70°."
        if (guaranteedNoRicochet) notes += "Правило трёх калибров: рикошет от этой плиты исключён."
        if (shell.kind == ShellKind.HEAT && plate.spacedArmorMm > 0.0) {
            notes += "Для точного расчёта кумулятивного снаряда нужны геометрия экрана и расстояние до основной брони."
        }
        if (shell.kind == ShellKind.HE) {
            notes += "Фугасный урон при непробитии рассчитывается отдельной моделью и здесь не симулируется."
        }

        val label = when {
            ricochet -> "РИКОШЕТ"
            chance >= 90 -> "ВЫСОКАЯ ВЕРОЯТНОСТЬ ПРОБИТИЯ"
            chance >= 40 -> "ПОГРАНИЧНОЕ ПРОБИТИЕ"
            else -> "НИЗКАЯ ВЕРОЯТНОСТЬ ПРОБИТИЯ"
        }
        return ArmorResult(label, effective, minPen, shell.nominalPenetrationMm,
            maxPen, chance, ricochet, notes)
    }

    fun mechanicsVersion(): String = VERSION
}

/** Catalog entry; null armor values mean that verified plate geometry is not yet available. */
data class BlitzTank(
    val id: String,
    val name: String,
    val nation: String,
    val tier: Int,
    val tankClass: String,
    val status: String,
    val dataVersion: String,
    val hullFrontMm: Double? = null,
    val turretFrontMm: Double? = null
)

/**
 * Seed records are navigation examples, NOT a complete or authoritative tank database.
 * The full 26.12 catalog must be imported from a verified dataset before release.
 */
object BlitzTankCatalog {
    const val TARGET_VERSION = "26.12"
    val seed = listOf(
        BlitzTank("ussr_is7", "ИС-7", "СССР", 10, "Тяжёлый", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("ussr_obj268", "Объект 268", "СССР", 10, "ПТ-САУ", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("germany_e100", "E 100", "Германия", 10, "Тяжёлый", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("germany_maus", "Maus", "Германия", 10, "Тяжёлый", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("usa_t110e5", "T110E5", "США", 10, "Тяжёлый", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("uk_fv4005", "FV4005", "Великобритания", 10, "ПТ-САУ", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("japan_stb1", "STB-1", "Япония", 10, "Средний", "Прокачиваемый", TARGET_VERSION),
        BlitzTank("china_wz111_5a", "WZ-111 5A", "Китай", 10, "Тяжёлый", "Прокачиваемый", TARGET_VERSION)
    )
}
