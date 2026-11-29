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
                .put("fixedKopecks",t.fixedKopecks).put("payday",t.payday)
                .put("salaryKopecks",t.salaryKopecks).put("advanceDay",t.advanceDay)
                .put("paydayNextMonth",t.paydayNextMonth))
        }
    }
    fun decode(array: JSONArray): List<TariffVersion> {
        require(array.length() <= 365)
        val items = List(array.length()) { i ->
            val t = array.getJSONObject(i)
            TariffVersion(LocalDate.parse(t.getString("effectiveDate")),t.getBoolean("hourlyEnabled"),
                t.getLong("hourlyKopecks"),t.getLong("fixedKopecks"),t.getInt("payday"),
                t.optLong("salaryKopecks",0L),t.optInt("advanceDay",0),t.optBoolean("paydayNextMonth",false))
        }
        require(items.distinctBy { it.effectiveDate }.size == items.size)
        return items.sortedBy { it.effectiveDate }
    }
}
