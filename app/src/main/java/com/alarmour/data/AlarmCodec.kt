package com.alarmour.data

import com.alarmour.challenge.MathChallenge
import com.alarmour.model.Alarm
import com.alarmour.model.AlarmGroup
import com.alarmour.model.AlarmState
import com.alarmour.model.Difficulty
import com.alarmour.model.DismissMode
import org.json.JSONArray
import org.json.JSONObject

/** JSON (de)serialisation of [AlarmState]. Unknown or missing fields fall back to defaults. */
object AlarmCodec {
    private const val VERSION = 1

    fun encode(state: AlarmState): String = JSONObject().apply {
        put("v", VERSION)
        put("groups", JSONArray().apply {
            state.groups.forEach { g ->
                put(JSONObject().put("id", g.id).put("name", g.name).put("enabled", g.enabled))
            }
        })
        put("alarms", JSONArray().apply {
            state.alarms.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("hour", a.hour)
                    put("minute", a.minute)
                    put("label", a.label)
                    put("days", a.days)
                    put("enabled", a.enabled)
                    a.groupId?.let { put("group", it) }
                    put("mode", a.mode.name)
                    put("difficulty", a.difficulty.name)
                    put("problems", a.mathProblems)
                    put("volume", a.volume)
                    a.quickAt?.let { put("quickAt", it) }
                })
            }
        })
    }.toString()

    fun decode(json: String?): AlarmState {
        if (json.isNullOrBlank()) return AlarmState()
        return try {
            val root = JSONObject(json)
            val groups = root.optJSONArray("groups").objects().map { o ->
                AlarmGroup(o.getInt("id"), o.optString("name"), o.optBoolean("enabled", true))
            }
            val groupIds = groups.map { it.id }.toSet()
            val alarms = root.optJSONArray("alarms").objects().map { o ->
                val group = if (o.has("group")) o.getInt("group").takeIf { it in groupIds } else null
                val difficulty = enumOr(o.optString("difficulty"), Difficulty.MEDIUM)
                Alarm(
                    id = o.getInt("id"),
                    hour = o.getInt("hour").coerceIn(0, 23),
                    minute = o.getInt("minute").coerceIn(0, 59),
                    label = o.optString("label"),
                    days = o.optInt("days") and 0x7F,
                    enabled = o.optBoolean("enabled", true),
                    groupId = group,
                    mode = enumOr(o.optString("mode"), DismissMode.BASIC),
                    difficulty = difficulty,
                    mathProblems = o.optInt("problems", MathChallenge.legacyProblemCount(difficulty))
                        .coerceIn(Alarm.MIN_MATH_PROBLEMS, Alarm.MAX_MATH_PROBLEMS),
                    volume = o.optInt("volume", Alarm.DEFAULT_VOLUME).coerceIn(Alarm.MIN_VOLUME, Alarm.MAX_VOLUME),
                    quickAt = if (o.has("quickAt")) o.getLong("quickAt") else null,
                )
            }
            AlarmState(alarms, groups)
        } catch (e: org.json.JSONException) {
            AlarmState()
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
