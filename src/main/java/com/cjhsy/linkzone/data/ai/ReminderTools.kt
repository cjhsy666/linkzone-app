package com.cjhsy.linkzone.data.ai

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart

/**
 * 定时工具集：alarm_create（闹钟）+ timer_create（倒计时定时器）+ alarm_show（打开时钟 App）。
 *
 * 不自己维护调度，而是调用系统时钟 App（AlarmClock.ACTION_SET_ALARM / ACTION_SET_TIMER）创建
 * 真正的系统闹钟/定时器——由系统负责到点响铃/通知，本应用不持有任何定时状态，
 * 也无法列举或取消它们（归属系统时钟 App）。
 *
 * 系统闹钟没有公开的删除 API：用户要求删除/修改时由 alarm_show 打开时钟 App 列表手动操作。
 *
 * 注意：targetSdk 30+ 必须在 Manifest <queries> 声明 SET_ALARM / SET_TIMER，
 * 否则包可见性过滤会解析不到系统时钟 App（曾导致闹钟工具不可用）。
 */
fun buildReminderTools(context: Context): List<Tool> = listOf(
    buildAlarmCreateTool(context),
    buildTimerCreateTool(context),
    buildAlarmShowTool(context)
)

private fun buildAlarmCreateTool(context: Context): Tool = Tool(
    name = "alarm_create",
    description = """
        Create a system alarm on the user's device via the stock clock app.
        - `hour` and `minute` are required (24-hour local time, e.g. hour=8 minute=30 = 08:30).
        - `message` is the alarm label shown by the clock app.
        - `days` optional weekday list: 1=Monday ... 7=Sunday (ISO). Omit for one-time.
        - `skip_ui` defaults to true (create silently); false opens the clock app's create screen.
        Returns success plus the resolved time. Alarms belong to the system clock app and
        cannot be listed or cancelled by this tool afterwards — use alarm_show to open the
        clock app when the user wants to view/edit/delete them.

        Use the literal time the user said; never round it to a "nicer" number.
        If the time is ambiguous ("晚上"), ask which hour instead of choosing one.
        If that time already passed today, schedule the next occurrence and say so.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("hour", buildJsonObject {
                    put("type", "integer")
                    put("description", "Hour of day, 0-23 (24-hour local time)")
                })
                put("minute", buildJsonObject {
                    put("type", "integer")
                    put("description", "Minute, 0-59")
                })
                put("message", buildJsonObject {
                    put("type", "string")
                    put("description", "Alarm label shown by the clock app")
                })
                put("days", buildJsonObject {
                    put("type", "array")
                    put("description", "Optional weekdays to repeat: 1=Mon ... 7=Sun. Omit for one-time.")
                    put("items", buildJsonObject { put("type", "integer") })
                })
                put("skip_ui", buildJsonObject {
                    put("type", "boolean")
                    put("description", "True = create silently (default); false = open clock app create screen")
                })
            },
            required = listOf("hour", "minute")
        )
    },
    execute = {
        val params = it.jsonObject
        val hour = params["hour"]?.jsonPrimitive?.intOrNull ?: error("hour is required (0-23)")
        val minute = params["minute"]?.jsonPrimitive?.intOrNull ?: error("minute is required (0-59)")
        require(hour in 0..23) { "hour must be 0-23" }
        require(minute in 0..59) { "minute must be 0-59" }
        val message = params["message"]?.jsonPrimitive?.contentOrNull ?: "提醒"
        val days = parseDays(params["days"])
        val skipUi = params["skip_ui"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            if (days != null) {
                val calendarDays = days.map { isoToCalendarDay(it) }.toIntArray()
                putExtra(AlarmClock.EXTRA_DAYS, ArrayList<Int>(calendarDays.toList()))
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        // 部分设备的时钟 App 可见性受 ROM 影响（resolveActivity 可能为 null 但实际能启动），
        // 因此不做前置硬校验，直接尝试启动并按结果返回
        val (ok, err) = startClockIntent(context, intent, "alarm")
        if (!ok) return@Tool listOf(UIMessagePart.Text(buildJsonObject {
            put("success", false)
            put("error", "NO_CLOCK_APP")
            put("message", err)
        }.toString()))

        listOf(UIMessagePart.Text(buildJsonObject {
            put("success", true)
            put("hour", hour)
            put("minute", minute)
            put("message", message)
            put("days", buildJsonArray { days?.forEach { add(it) } })
            put("skip_ui", skipUi)
        }.toString()))
    }
)

private fun buildTimerCreateTool(context: Context): Tool = Tool(
    name = "timer_create",
    description = """
        Create a countdown timer on the user's device via the stock clock app
        (e.g. 'remind me in 10 minutes', 'set a 3-minute egg timer').
        - `duration_seconds` (or `minutes` for convenience) defines the countdown length.
        - `message` is the timer label shown by the clock app.
        - `skip_ui` defaults to true; set false to open the clock app's timer screen.
        Returns success plus the resolved duration. Timers belong to the system clock app and
        cannot be listed or cancelled by this tool afterwards — use alarm_show to open the
        clock app when the user wants to manage them.
        For a specific time of day (e.g. 'wake me at 7:30'), use alarm_create instead.

        Use the literal duration asked for. Do not round "90 秒" up to "2 分钟",
        and do not silently cap a long request — if it exceeds 24h, say so.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("duration_seconds", buildJsonObject {
                    put("type", "integer")
                    put("description", "Countdown length in seconds. Required unless 'minutes' is given. Max 86400 (24h).")
                })
                put("minutes", buildJsonObject {
                    put("type", "number")
                    put("description", "Convenience alternative to duration_seconds: countdown length in minutes (can be fractional, e.g. 1.5).")
                })
                put("message", buildJsonObject {
                    put("type", "string")
                    put("description", "Timer label shown by the clock app")
                })
                put("skip_ui", buildJsonObject {
                    put("type", "boolean")
                    put("description", "True = create silently (default); false = open clock app timer screen")
                })
            }
        )
    },
    execute = {
        val params = it.jsonObject
        val seconds = params["duration_seconds"]?.jsonPrimitive?.intOrNull
            ?: params["minutes"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.let { (it * 60).toInt() }
            ?: error("duration_seconds or minutes is required")
        require(seconds in 1..86_400) { "duration must be 1-86400 seconds" }
        val message = params["message"]?.jsonPrimitive?.contentOrNull ?: "倒计时"
        val skipUi = params["skip_ui"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true

        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val (ok, err) = startClockIntent(context, intent, "timer")
        if (!ok) return@Tool listOf(UIMessagePart.Text(buildJsonObject {
            put("success", false)
            put("error", "NO_CLOCK_APP")
            put("message", err)
        }.toString()))

        listOf(UIMessagePart.Text(buildJsonObject {
            put("success", true)
            put("duration_seconds", seconds)
            put("message", message)
            put("skip_ui", skipUi)
        }.toString()))
    }
)

private fun buildAlarmShowTool(context: Context): Tool = Tool(
    name = "alarm_show",
    description = """
        Open the system clock app's alarm list so the user can view, edit, or delete alarms and timers.
        The system provides no API to list or delete alarms from another app — whenever the user asks to
        check, change, or cancel an existing alarm/timer, call this tool and tell the user to finish the
        operation in the clock app. Do NOT call this for creating new alarms (use alarm_create / timer_create).
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject { }
        )
    },
    execute = {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val (ok, err) = startClockIntent(context, intent, "show")
        if (!ok) return@Tool listOf(UIMessagePart.Text(buildJsonObject {
            put("success", false)
            put("error", "NO_CLOCK_APP")
            put("message", err)
        }.toString()))

        listOf(UIMessagePart.Text(buildJsonObject {
            put("success", true)
            put("action", "show_alarms")
            put("message", "已打开系统时钟 App 的闹钟列表，用户可在其中查看、修改或删除闹钟/定时器。")
        }.toString()))
    }
)

/** 统一启动时钟 Intent：失败返回 (false, 用户可读错误)，成功返回 (true, null) */
private fun startClockIntent(context: Context, intent: Intent, kind: String): Pair<Boolean, String?> =
    runCatching {
        context.startActivity(intent)
    }.fold(
        onSuccess = { true to null },
        onFailure = {
            val what = when (kind) {
                "alarm" -> "创建闹钟"
                "timer" -> "创建定时器"
                else -> "打开闹钟列表"
            }
            false to "无法启动系统时钟 App（$what）：${it.message ?: "unknown"}，请检查设备是否安装时钟应用"
        }
    )

/** ISO 星期（1=周一 ... 7=周日）→ Calendar.xxx_DAY */
private fun isoToCalendarDay(iso: Int): Int =
    when (iso) {
        1 -> java.util.Calendar.MONDAY
        2 -> java.util.Calendar.TUESDAY
        3 -> java.util.Calendar.WEDNESDAY
        4 -> java.util.Calendar.THURSDAY
        5 -> java.util.Calendar.FRIDAY
        6 -> java.util.Calendar.SATURDAY
        7 -> java.util.Calendar.SUNDAY
        else -> error("invalid weekday: $iso, expect 1-7")
    }

private fun parseDays(element: JsonElement?): List<Int>? {
    if (element == null) return null
    return runCatching {
        element.jsonArray.map { it.jsonPrimitive.intOrNull ?: error("days item must be integer") }
    }.getOrNull()
}
