package com.blitzai.app

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI

/**
 * Tanks Blitz penetration rules documented by Lesta Support.
 * This is a deterministic probability estimate, not the server's full ray/geometry simulation.
 */
enum class ShellKind { AP, APCR, HEAT, HE }

data class ArmorPlate(
    val name: String,
    val thicknessMm: Double,
    /** Impact angle from the plate normal: 0° = perpendicular. */
    val impactAngleDeg: Double,
    /** Thickness of an external screen/track layer in mm, if present. */
    val spacedArmorMm: Double = 0.0,
    /** Air gap from the screen to the main plate, in centimetres. */
    val screenGapCm: Double = 0.0,
    /** External modules do not use normalization or ricochet checks. */
    val isExternalModule: Boolean = false
) {
    init {
        require(thicknessMm > 0.0)
        require(impactAngleDeg in 0.0..90.0)
        require(spacedArmorMm >= 0.0)
        require(screenGapCm >= 0.0)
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
    private const val VERSION = "26.12-Lesta-rules"
    private const val RICOCHET_LIMIT_DEG = 70.0

    fun calculate(shell: ShellProfile, plate: ArmorPlate): ArmorResult {
        val notes = mutableListOf<String>()
        val kinetic = shell.kind == ShellKind.AP || shell.kind == ShellKind.APCR
        val baseNormalization = when (shell.kind) {
            ShellKind.AP -> 5.0
            ShellKind.APCR -> 2.0
            ShellKind.HEAT, ShellKind.HE -> 0.0
        }

        // Lesta defines the two/three-caliber checks against raw plate thickness,
        // before applying the impact angle.
        val caliberRatio = shell.caliberMm / plate.thicknessMm
        val twoCaliberRule = kinetic && !plate.isExternalModule && caliberRatio > 2.0
        val threeCaliberRule = kinetic && !plate.isExternalModule && caliberRatio > 3.0
        val normalization = when {
            plate.isExternalModule -> 0.0
            twoCaliberRule -> baseNormalization * 1.4 * shell.caliberMm / (2.0 * plate.thicknessMm)
            else -> baseNormalization
        }
        if (twoCaliberRule) notes += "Правило двух калибров: нормализация увеличена до %.1f°.".format(normalization)

        val adjustedAngle = max(0.0, plate.impactAngleDeg - normalization)
        val ricochet = kinetic && !plate.isExternalModule &&
            adjustedAngle >= RICOCHET_LIMIT_DEG && !threeCaliberRule
        if (threeCaliberRule) notes += "Правило трёх калибров: рикошет от основной плиты исключён."
        if (ricochet) notes += "Угол после нормализации достиг 70°: рикошет. После рикошета пробитие уменьшается на 25%."

        val mainEffective = effectiveThickness(plate.thicknessMm, adjustedAngle)
        val screenEffective = if (plate.spacedArmorMm > 0.0) {
            // The input screen shares the entered impact angle; exact geometry can differ in game.
            effectiveThickness(plate.spacedArmorMm, plate.impactAngleDeg)
        } else 0.0

        val minPen = shell.nominalPenetrationMm * (1.0 - shell.penetrationSpread)
        val maxPen = shell.nominalPenetrationMm * (1.0 + shell.penetrationSpread)

        if (shell.kind == ShellKind.HE) {
            notes += "Для ОФ-снаряда этот экран показывает только геометрию брони: урон при непробитии и разлёт осколков не моделируются."
            return ArmorResult("ОФ: требуется отдельная модель урона", mainEffective + screenEffective, minPen,
                shell.nominalPenetrationMm, maxPen, 0, false, notes)
        }

        val chance = when {
            ricochet -> 0
            else -> probability(shell, plate, mainEffective, screenEffective)
        }

        val label = when {
            ricochet -> "РИКОШЕТ"
            chance >= 90 -> "ВЫСОКАЯ ВЕРОЯТНОСТЬ ПРОБИТИЯ"
            chance >= 40 -> "ПОГРАНИЧНОЕ ПРОБИТИЕ"
            else -> "НИЗКАЯ ВЕРОЯТНОСТЬ ПРОБИТИЯ"
        }
        return ArmorResult(label, mainEffective + screenEffective, minPen, shell.nominalPenetrationMm,
            maxPen, chance, ricochet, notes)
    }

    private fun probability(
        shell: ShellProfile,
        plate: ArmorPlate,
        mainEffective: Double,
        screenEffective: Double
    ): Int {
        fun chanceFor(required: Double): Int {
            val low = shell.nominalPenetrationMm * (1.0 - shell.penetrationSpread)
            val high = shell.nominalPenetrationMm * (1.0 + shell.penetrationSpread)
            return when {
                required.isInfinite() || required >= high -> 0
                required <= low -> 100
                else -> (((high - required) / (high - low)) * 100.0).toInt().coerceIn(0, 100)
            }
        }

        if (plate.spacedArmorMm <= 0.0) return chanceFor(mainEffective)

        return when (shell.kind) {
            ShellKind.HEAT -> {
                // HEAT loses the effective thickness of each penetrated layer, then
                // 5% of remaining penetration per 10 cm of free flight after the first layer.
                val lowStart = shell.nominalPenetrationMm * (1.0 - shell.penetrationSpread)
                val highStart = shell.nominalPenetrationMm * (1.0 + shell.penetrationSpread)
                fun heatPen(start: Double): Double {
                    val afterScreen = start - screenEffective
                    if (afterScreen <= 0.0) return afterScreen
                    val gapRetention = (1.0 - 0.05 * (plate.screenGapCm / 10.0)).coerceIn(0.0, 1.0)
                    val afterGap = afterScreen * gapRetention
                    return afterGap - mainEffective
                }
                val low = heatPen(lowStart)
                val high = heatPen(highStart)
                when {
                    high <= 0.0 -> 0
                    low > 0.0 -> 100
                    high == low -> 0
                    else -> ((high / (high - low)) * 100.0).toInt().coerceIn(0, 100)
                }
            }
            ShellKind.AP, ShellKind.APCR -> {
                // A screen/module consumes penetration before the main armor check.
                chanceFor(screenEffective + mainEffective)
            }
            ShellKind.HE -> 0
        }
    }

    private fun effectiveThickness(thickness: Double, angleDeg: Double): Double {
        val cosine = cos(angleDeg * PI / 180.0)
        return if (cosine <= 0.0) Double.POSITIVE_INFINITY else thickness / cosine
    }

    fun mechanicsVersion(): String = VERSION
}

/** Catalog entry; null armor values mean verified plate geometry is not yet available. */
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

/** Seed records are navigation examples, NOT a complete or authoritative tank database. */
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
