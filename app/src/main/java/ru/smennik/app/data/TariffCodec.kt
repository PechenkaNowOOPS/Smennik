package ru.smennik.app.data

import org.json.JSONArray
import org.json.JSONObject
import ru.smennik.app.domain.TariffVersion
import java.time.LocalDate

internal object TariffCodec {
    fun encode(items: List<TariffVersion>): JSONArray = JSONArray().apply {
        items.sortedBy { it.effectiveDate }.forEach { t ->
            put(JSONObject().put("effectiveDate",t.effectiveDate.toString())
                .put("hourlyEnabled",t.hourlyEnabled).put("hourlyKopecks",t.hourlyKopecks)
                .put("fixedKopecks",t.fixedKopecks).put("payday",t.payday))
        }
    }
    fun decode(array: JSONArray): List<TariffVersion> {
        require(array.length() <= 365)
        val items = List(array.length()) { i ->
            val t = array.getJSONObject(i)
            TariffVersion(LocalDate.parse(t.getString("effectiveDate")),t.getBoolean("hourlyEnabled"),
                t.getLong("hourlyKopecks"),t.getLong("fixedKopecks"),t.getInt("payday"))
        }
        require(items.distinctBy { it.effectiveDate }.size == items.size)
        return items.sortedBy { it.effectiveDate }
    }
}
