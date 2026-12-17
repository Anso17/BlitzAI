package com.blitzai.app

import android.content.Context
import org.json.JSONObject

data class ClientArmorZone(val id: String, val thicknessMm: Double)

data class ClientTurret(
    val name: String,
    val armor: List<ClientArmorZone>,
    val collisionModel: String?,
    val model: String?
)

data class ClientTank(
    val id: String,
    val internalName: String,
    val nation: String,
    val tier: Int,
    val tankClass: String,
    val tags: List<String>,
    val userString: String?,
    val hullArmor: List<ClientArmorZone>,
    val turrets: List<ClientTurret>,
    val hullCollisionModel: String?,
    val hullModel: String?
) {
    /** Secret/deprecated client entries remain available for lookup but are hidden from the normal catalog. */
    val isHiddenOrDeprecated: Boolean get() = tags.any { it.equals("secret", true) || it.equals("deprecated", true) }
    val displayName: String get() = internalName.replace('_', ' ').replace('-', ' ')
    val nationName: String get() = when (nation) {
        "ussr" -> "СССР"
        "germany" -> "Германия"
        "usa" -> "США"
        "uk" -> "Великобритания"
        "france" -> "Франция"
        "china" -> "Китай"
        "japan" -> "Япония"
        "european" -> "Европа"
        "other" -> "Особая"
        else -> nation
    }
    val className: String get() = when (tankClass) {
        "heavy" -> "Тяжёлый"
        "medium" -> "Средний"
        "light" -> "Лёгкий"
        "td" -> "ПТ-САУ"
        else -> "Не определён"
    }
}

object ClientTankCatalog {
    const val CLIENT_VERSION = "26.12.1.189"

    fun load(context: Context): List<ClientTank> {
        val json = context.assets.open("tanks-client-catalog.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        val rows = root.getJSONArray("records")
        return buildList(rows.length()) {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val hull = row.optJSONObject("hull") ?: JSONObject()
                val turretsJson = row.optJSONArray("turrets")
                val turrets = buildList {
                    if (turretsJson != null) for (j in 0 until turretsJson.length()) {
                        val t = turretsJson.getJSONObject(j)
                        add(ClientTurret(
                            name = t.optString("name"),
                            armor = parseArmor(t.optJSONObject("armor")),
                            collisionModel = t.optString("collisionModel").takeIf { it.isNotBlank() },
                            model = t.optString("model").takeIf { it.isNotBlank() }
                        ))
                    }
                }
                val tagsJson = row.optJSONArray("tags")
                val tags = buildList {
                    if (tagsJson != null) for (j in 0 until tagsJson.length()) add(tagsJson.optString(j))
                }
                add(ClientTank(
                    id = "${row.optString("nation")}_${row.optString("name")}",
                    internalName = row.optString("name"),
                    nation = row.optString("nation"),
                    tier = row.optInt("tier"),
                    tankClass = row.optString("class"),
                    tags = tags,
                    userString = row.optString("userString").takeIf { it.isNotBlank() },
                    hullArmor = parseArmor(hull.optJSONObject("armor")),
                    turrets = turrets,
                    hullCollisionModel = hull.optString("collisionModel").takeIf { it.isNotBlank() },
                    hullModel = hull.optString("model").takeIf { it.isNotBlank() }
                ))
            }
        }.sortedWith(compareBy<ClientTank> { it.nation }.thenBy { it.tier }.thenBy { it.displayName })
    }

    private fun parseArmor(json: JSONObject?): List<ClientArmorZone> {
        if (json == null) return emptyList()
        val zones = mutableListOf<ClientArmorZone>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.optDouble(key, Double.NaN)
            if (value.isFinite() && value > 0.0) zones += ClientArmorZone(key, value)
        }
        return zones.sortedBy { it.id.removePrefix("armor_").toIntOrNull() ?: Int.MAX_VALUE }
    }
}
