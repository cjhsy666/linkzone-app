package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.core.error.toUserMessage

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cjhsy.linkzone.MainActivity
import com.cjhsy.linkzone.R
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * 按智能体开关组装本地工具（对齐 RikkaHub LocalTools.getTools 的裁剪版）。
 *
 * - [LocalToolOption.TimeInfo] → get_time_info
 * - [LocalToolOption.Clipboard] → clipboard_tool
 * - [LocalToolOption.AskUser] → ask_user（经 [askUser] 桥接挂起等用户作答）
 * - [LocalToolOption.Calendar] → calendar_query + calendar_create（需系统日历权限）
 */
fun createLocalTools(
    context: Context,
    options: List<LocalToolOption>,
    askUser: AskUserBridge,
    askPhoto: AskPhotoBridge,
    /** 当前模型是否支持图像输入（决定 ask_user_for_photo 是否可用） */
    supportsImageInput: Boolean = true,
): List<Tool> = buildList {
    if (options.contains(LocalToolOption.TimeInfo)) add(buildTimeInfoTool())
    if (options.contains(LocalToolOption.Clipboard)) add(buildClipboardTool(context))
    if (options.contains(LocalToolOption.NotifyUser)) add(buildNotifyUserTool(context))
    if (options.contains(LocalToolOption.Accessibility)) addAll(buildAccessibilityTools())
    if (options.contains(LocalToolOption.AndroidShell)) add(buildAndroidShellTool(context))
    if (options.contains(LocalToolOption.AskUser)) {
        add(buildAskUserTool(askUser))
        // 交还用户：用同一个追问桥暂停，等用户完成手机上的敏感步骤
        add(buildHandoffTool(askUser))
    }
    if (options.contains(LocalToolOption.AskUserPhoto)) {
        add(buildAskUserPhotoTool(askPhoto, supportsImageInput))
    }
    if (options.contains(LocalToolOption.PhotoSearch)) add(buildPhotoQueryTool(context))
    if (options.contains(LocalToolOption.Javascript)) add(buildJavascriptTool())
    if (options.contains(LocalToolOption.Calendar)) {
        add(buildCalendarQueryTool(context))
        add(buildCalendarCreateTool(context))
        add(buildCalendarDeleteTool(context))
    }
    if (options.contains(LocalToolOption.SystemControl)) add(buildPhoneControlTool(context))
    if (options.contains(LocalToolOption.DeviceInfo)) add(buildDeviceInfoTool(context))
    if (options.contains(LocalToolOption.Location)) add(buildLocationTool(context))
    if (options.contains(LocalToolOption.UsageStats)) add(buildUsageStatsTool(context))
    if (options.contains(LocalToolOption.Contacts)) add(buildContactsQueryTool(context))
    if (options.contains(LocalToolOption.SmsCallLog)) {
        add(buildSmsQueryTool(context))
        add(buildCallLogQueryTool(context))
    }
    if (options.contains(LocalToolOption.Reminder)) addAll(buildReminderTools(context))
    if (options.contains(LocalToolOption.HttpRequest)) add(buildHttpRequestTool())
}

/** ask_user 的挂起桥：execute 内等待用户作答，返回 JSON（问题 id → 用户答案） */
fun interface AskUserBridge {
    suspend fun ask(questions: JsonElement): JsonElement
}

private fun buildTimeInfoTool(): Tool = Tool(
    name = "get_time_info",
    description = "Get the current local date and time info from the device. Returns year/month/day, weekday, ISO date/time strings, timezone, and timestamp.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject { }
        )
    },
    execute = {
        val now = ZonedDateTime.now()
        val date = now.toLocalDate()
        val time = now.toLocalTime().withNano(0)
        val weekday = now.dayOfWeek
        val payload = buildJsonObject {
            put("year", date.year)
            put("month", date.monthValue)
            put("day", date.dayOfMonth)
            put("weekday", weekday.getDisplayName(TextStyle.FULL, Locale.getDefault()))
            put("weekday_en", weekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
            put("weekday_index", weekday.value)
            put("date", date.toString())
            put("time", time.toString())
            put("datetime", now.withNano(0).toString())
            put("timezone", now.zone.id)
            put("utc_offset", now.offset.id)
            put("timestamp_ms", now.toInstant().toEpochMilli())
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

private fun buildClipboardTool(context: Context): Tool = Tool(
    name = "clipboard_tool",
    description = "Read or write plain text from the device clipboard. Use action: read or write. For write, provide text. Do NOT write to the clipboard unless the user has explicitly requested it.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("read")
                        add("write")
                    })
                    put("description", "Operation to perform: read or write")
                })
                put("text", buildJsonObject {
                    put("type", "string")
                    put("description", "Text to write to the clipboard (required for write)")
                })
            },
            required = listOf("action")
        )
    },
    execute = {
        val params = it.jsonObject
        val action = params["action"]?.jsonPrimitive?.contentOrNull ?: error("action is required")
        when (action) {
            "read" -> {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                listOf(UIMessagePart.Text(buildJsonObject {
                    put("text", text)
                }.toString()))
            }

            "write" -> {
                val text = params["text"]?.jsonPrimitive?.contentOrNull ?: error("text is required")
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", text))
                listOf(UIMessagePart.Text(buildJsonObject {
                    put("success", true)
                    put("text", text)
                }.toString()))
            }

            else -> error("unknown action: $action, must be one of [read, write]")
        }
    }
)

private const val NOTIFY_CHANNEL_ID = "assistant_alert"

/** 通知 id 自增，连续调用不会互相覆盖 */
private val notifyIds = java.util.concurrent.atomic.AtomicInteger(9200)

/**
 * notify_user —— 让智能体主动发一条系统通知。
 *
 * 只用于「用户不在当前界面时需要知道」的场合：长任务完成、到了提醒时间、
 * 或用户明确要求提醒。它的价值在于把结果从 App 内推到通知栏，而不是
 * 替代对话里的回复，所以描述里明确要求不要滥用。
 */
@SuppressLint("MissingPermission")
private fun buildNotifyUserTool(context: Context): Tool = Tool(
    name = "notify_user",
    description = """
        Post a system notification to alert the user. Use it when a long task finishes,
        when the user asked to be reminded, or when something needs attention while they
        are outside the app. Do not spam: send one concise notification per meaningful event.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Short notification title.")
                })
                put("body", buildJsonObject {
                    put("type", "string")
                    put("description", "Notification body text, one or two sentences.")
                })
            },
            required = listOf("title", "body")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val title = params["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val body = params["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty() || body.isEmpty()) error("title and body are required")

        val denied = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (denied) {
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", false)
                put("error", "NO_PERMISSION")
                put("message", "通知权限未开启，请在系统设置中允许 LinkZone 发送通知。")
            }.toString()))
        } else {
            val manager = context.getSystemService(NotificationManager::class.java)
            ensureNotifyChannel(manager)
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, NOTIFY_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching {
                NotificationManagerCompat.from(context)
                    .notify(notifyIds.getAndIncrement(), notification)
            }.fold(
                onSuccess = {
                    listOf(UIMessagePart.Text(buildJsonObject {
                        put("success", true)
                        put("action", "notify_user")
                        put("title", title)
                    }.toString()))
                },
                onFailure = { e ->
                    listOf(UIMessagePart.Text(buildJsonObject {
                        put("success", false)
                        put("error", "NOTIFY_FAILED")
                        put("message", e.toUserMessage("发送通知失败"))
                    }.toString()))
                }
            )
        }
    }
)

private fun ensureNotifyChannel(manager: NotificationManager) {
    if (manager.getNotificationChannel(NOTIFY_CHANNEL_ID) != null) return
    manager.createNotificationChannel(
        NotificationChannel(NOTIFY_CHANNEL_ID, "智能体通知", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "智能体主动发出的提醒通知" }
    )
}

private fun buildAskUserTool(askUser: AskUserBridge): Tool = Tool(
    name = "ask_user",
    description = """
        Ask the user one or more questions when you need clarification, additional information, or confirmation.
        Each question can optionally provide a list of suggested options for the user to choose from.
        The user may provide a free-text answer for every question, including single and multi selection questions.
        For multi selection questions, custom text can be combined with selected options.
        The answers will be returned as a JSON object mapping question IDs to the user's responses.

        Use this instead of guessing whenever a required value is missing or ambiguous —
        file paths, dates, times, phone numbers, contact names, amounts, or which of several
        items the user meant. Asking once is cheap; acting on an invented value is not.
        Ask at most a few questions at a time and phrase them concretely.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("questions", buildJsonObject {
                    put("type", "array")
                    put("description", "List of questions to ask the user")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("id", buildJsonObject {
                                put("type", "string")
                                put("description", "Unique identifier for this question")
                            })
                            put("question", buildJsonObject {
                                put("type", "string")
                                put("description", "The question text to display to the user")
                            })
                            put("options", buildJsonObject {
                                put("type", "array")
                                put("description", "Optional list of suggested options for the user to choose from")
                                put("items", buildJsonObject { put("type", "string") })
                            })
                            put("selection_type", buildJsonObject {
                                put("type", "string")
                                put("enum", buildJsonArray {
                                    add("text")
                                    add("single")
                                    add("multi")
                                })
                                put(
                                    "description",
                                    "Answer type: text (free text input, default), single (select one option or enter custom text), multi (select options and/or enter custom text)"
                                )
                            })
                        })
                        put("required", buildJsonArray {
                            add("id")
                            add("question")
                        })
                    })
                })
            },
            required = listOf("questions")
        )
    },
    execute = { args ->
        // 挂起等待用户作答；用户停止生成时随协程取消
        listOf(UIMessagePart.Text(askUser.ask(args).toString()))
    }
)

private fun buildHandoffTool(askUser: AskUserBridge): Tool = Tool(
    name = "handoff",
    description = """
        Pause and hand the phone back to the user for a step the assistant must not do:
        login, password, verification code, payment, system settings, or anything uncertain.
        The conversation waits until the user finishes or stops. Use it instead of trying
        to fill sensitive fields yourself.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("reason", buildJsonObject {
                    put("type", "string")
                    put("description", "One sentence telling the user what to do on the phone.")
                })
            },
            required = listOf("reason")
        )
    },
    execute = { args ->
        val reason = args.jsonObject["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (reason.isEmpty()) error("reason is required")
        val questions = buildJsonArray {
            add(buildJsonObject {
                put("id", "handoff")
                put(
                    "question",
                    "请在手机上完成：$reason\n完成后选择「已完成」继续；选择「停止」结束本次任务。"
                )
                put("options", buildJsonArray {
                    add("已完成")
                    add("停止")
                })
                put("selection_type", "single")
            })
        }
        val answers = askUser.ask(buildJsonObject { put("questions", questions) })
        val raw = answers.toString()
        val cancelled = raw.contains("停止")
        listOf(UIMessagePart.Text(buildJsonObject {
            put("ok", !cancelled)
            if (cancelled) put("cancelled", true) else put("completed", true)
            put("answer", raw)
        }.toString()))
    }
)

private fun buildCalendarQueryTool(context: Context): Tool = Tool(
    name = "calendar_query",
    description = """
        Query calendar events on the user's device within a time range.
        Specify a custom interval with 'begin'/'end', or use the 'range' preset (today/week/month).
        Returns a list of events with title, description, location, start/end times, and calendar info.
        The device timezone is '${ZoneId.systemDefault()}' (UTC offset ${OffsetDateTime.now().offset});
        times without an explicit offset are interpreted in this timezone.
        Requires the 'Calendar' permission; if it is not granted, an error is returned.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("begin", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "Start time (inclusive). Accepts an ISO-8601 date 'yyyy-MM-dd', a local " +
                            "date-time 'yyyy-MM-ddTHH:mm:ss', an offset date-time, or epoch milliseconds. " +
                            "When provided, 'range' is ignored."
                    )
                })
                put("end", buildJsonObject {
                    put("type", "string")
                    put("description", "End time (exclusive), same formats as 'begin'. Defaults to now.")
                })
                put("range", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("today")
                        add("week")
                        add("month")
                    })
                    put(
                        "description",
                        "Convenience preset, used only when 'begin' is omitted: today, week, or month. Default today."
                    )
                })
                put("query", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional keyword to filter events by title (case-insensitive substring match).")
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum number of events to return. Default 20.")
                })
            }
        )
    },
    execute = { args ->
        if (!hasCalendarReadPermission(context)) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "NO_PERMISSION")
                put(
                    "message",
                    "Calendar read permission is not granted. Please ask the user to enable " +
                        "the calendar permission in the assistant's local tools settings."
                )
            }.toString()))
        }

        val params = args.jsonObject
        val limit = params["limit"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 100) ?: 20
        val query = params["query"]?.jsonPrimitive?.contentOrNull

        val now = ZonedDateTime.now()
        val zone = now.zone
        val beginRaw = params["begin"]?.jsonPrimitive?.contentOrNull
        val endRaw = params["end"]?.jsonPrimitive?.contentOrNull
        val rangePreset = params["range"]?.jsonPrimitive?.contentOrNull ?: "today"

        val startTime: ZonedDateTime
        val endTime: ZonedDateTime
        try {
            startTime = if (beginRaw != null) {
                parseCalendarTime(beginRaw, zone)
            } else when (rangePreset) {
                "week" -> now.toLocalDate().atStartOfDay(zone).minusDays(now.dayOfWeek.value.toLong() - 1)
                "month" -> now.toLocalDate().withDayOfMonth(1).atStartOfDay(zone)
                else -> now.toLocalDate().atStartOfDay(zone)
            }
            endTime = if (endRaw != null) {
                parseCalendarTime(endRaw, zone)
            } else when (rangePreset) {
                "week" -> startTime.plusDays(7)
                "month" -> startTime.plusMonths(1)
                else -> now.toLocalDate().plusDays(1).atStartOfDay(zone)
            }
        } catch (e: Exception) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "INVALID_TIME")
                put("message", e.toUserMessage("开始/结束时间格式无效"))
            }.toString()))
        }

        if (!startTime.isBefore(endTime)) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "INVALID_RANGE")
                put("message", "begin must be earlier than end.")
            }.toString()))
        }

        val startMs = startTime.toInstant().toEpochMilli()
        val endMs = endTime.toInstant().toEpochMilli()

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
        )

        val selection = if (query != null) {
            "${CalendarContract.Instances.TITLE} LIKE ?"
        } else null
        val selectionArgs = if (query != null) {
            arrayOf("%$query%")
        } else null

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMs.toString())
            .appendPath(endMs.toString())
            .build()

        val events = buildJsonArray {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    add(buildJsonObject {
                        put("id", cursor.getLong(0))
                        put("title", cursor.getString(1) ?: "")
                        put("description", cursor.getString(2) ?: "")
                        put("location", cursor.getString(3) ?: "")
                        val dtStart = cursor.getLong(4)
                        val dtEnd = cursor.getLong(5)
                        val allDay = cursor.getInt(6) == 1
                        if (allDay) {
                            put("start", Instant.ofEpochMilli(dtStart).atZone(ZoneOffset.UTC).toLocalDate().toString())
                            put(
                                "end",
                                if (dtEnd > 0) {
                                    Instant.ofEpochMilli(dtEnd).atZone(ZoneOffset.UTC).toLocalDate().toString()
                                } else {
                                    ""
                                }
                            )
                        } else {
                            put("start", Instant.ofEpochMilli(dtStart).atZone(zone).withNano(0).toString())
                            put(
                                "end",
                                if (dtEnd > 0) {
                                    Instant.ofEpochMilli(dtEnd).atZone(zone).withNano(0).toString()
                                } else {
                                    ""
                                }
                            )
                        }
                        put("all_day", allDay)
                        put("calendar", cursor.getString(7) ?: "")
                    })
                    count++
                }
            }
        }

        listOf(UIMessagePart.Text(buildJsonObject {
            put("range_start", startTime.withNano(0).toString())
            put("range_end", endTime.withNano(0).toString())
            put("count", events.size)
            put("events", events)
        }.toString()))
    }
)

private fun buildCalendarCreateTool(context: Context): Tool = Tool(
    name = "calendar_create",
    description = """
        Create a new calendar event on the user's device.
        Requires title and start time at minimum. End time defaults to 1 hour after start.
        The device timezone is '${ZoneId.systemDefault()}' (UTC offset ${OffsetDateTime.now().offset});
        times without an explicit offset are interpreted in this timezone.
        Requires the 'Calendar' permission; if it is not granted, an error is returned.

        Resolve relative dates ("tomorrow", "next Friday") against the current local time
        reported by get_time_info — never against an assumption about today's date.
        If the requested time is vague ("sometime next week", "晚上"), ask for an exact
        time instead of choosing one. Creating an event at a guessed time is worse than
        asking once.
    """.trimIndent().replace("\n", " "),
    needsApproval = { true },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Event title.")
                })
                put("description", buildJsonObject {
                    put("type", "string")
                    put("description", "Event description or notes.")
                })
                put("location", buildJsonObject {
                    put("type", "string")
                    put("description", "Event location.")
                })
                put("start", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "Start time. Accepts an ISO-8601 date 'yyyy-MM-dd', a local " +
                            "date-time 'yyyy-MM-ddTHH:mm:ss', an offset date-time, or epoch milliseconds."
                    )
                })
                put("end", buildJsonObject {
                    put("type", "string")
                    put("description", "End time, same formats as 'start'. Defaults to 1 hour after start.")
                })
                put("all_day", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Whether this is an all-day event. Default false.")
                })
            },
            required = listOf("title", "start")
        )
    },
    execute = { args ->
        if (!hasCalendarWritePermission(context)) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "NO_PERMISSION")
                put(
                    "message",
                    "Calendar write permission is not granted. Please ask the user to enable " +
                        "the calendar permission in the assistant's local tools settings."
                )
            }.toString()))
        }

        val params = args.jsonObject
        val title = params["title"]?.jsonPrimitive?.contentOrNull
        val startRaw = params["start"]?.jsonPrimitive?.contentOrNull
        val endRaw = params["end"]?.jsonPrimitive?.contentOrNull
        val allDay = params["all_day"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false

        if (title.isNullOrBlank() || startRaw.isNullOrBlank()) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "MISSING_REQUIRED")
                put("message", "Both 'title' and 'start' are required.")
            }.toString()))
        }

        val zone = ZoneId.systemDefault()
        val startTime: ZonedDateTime
        val endTime: ZonedDateTime
        try {
            startTime = parseCalendarTime(startRaw, zone)
            endTime = if (endRaw != null) {
                parseCalendarTime(endRaw, zone)
            } else if (allDay) {
                startTime.toLocalDate().plusDays(1).atStartOfDay(zone)
            } else {
                startTime.plusHours(1)
            }
        } catch (e: Exception) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "INVALID_TIME")
                put("message", e.toUserMessage("时间格式无效"))
            }.toString()))
        }

        if (!startTime.isBefore(endTime)) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "INVALID_RANGE")
                put("message", "end must be later than start.")
            }.toString()))
        }

        val description = params["description"]?.jsonPrimitive?.contentOrNull ?: ""
        val location = params["location"]?.jsonPrimitive?.contentOrNull ?: ""

        val eventStartMillis: Long
        val eventEndMillis: Long
        val eventTimeZone: String
        if (allDay) {
            val startDate = startTime.toLocalDate()
            val endDate = endTime.toLocalDate()
            if (!startDate.isBefore(endDate)) {
                return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                    put("error", "INVALID_RANGE")
                    put("message", "all-day event end date must be later than start date.")
                }.toString()))
            }
            eventStartMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            eventEndMillis = endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            eventTimeZone = "UTC"
        } else {
            eventStartMillis = startTime.toInstant().toEpochMilli()
            eventEndMillis = endTime.toInstant().toEpochMilli()
            eventTimeZone = zone.id
        }

        val calendarId = getDefaultCalendarId(context)
        if (calendarId == null) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "NO_CALENDAR")
                put("message", "No calendar account found on this device. Please add a calendar account first.")
            }.toString()))
        }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DESCRIPTION, description)
            put(CalendarContract.Events.EVENT_LOCATION, location)
            put(CalendarContract.Events.DTSTART, eventStartMillis)
            put(CalendarContract.Events.DTEND, eventEndMillis)
            put(CalendarContract.Events.EVENT_TIMEZONE, eventTimeZone)
            if (allDay) {
                put(CalendarContract.Events.ALL_DAY, 1)
            }
        }

        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        if (uri == null) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "INSERT_FAILED")
                put("message", "Failed to insert calendar event.")
            }.toString()))
        }

        listOf(UIMessagePart.Text(buildJsonObject {
            put("success", true)
            put("event_id", ContentUris.parseId(uri))
            put("title", title)
            put("start", startTime.withNano(0).toString())
            put("end", endTime.withNano(0).toString())
            put("all_day", allDay)
            put("location", location)
        }.toString()))
    }
)

private fun buildCalendarDeleteTool(context: Context): Tool = Tool(
    name = "calendar_delete",
    description = """
        Delete an existing calendar event on the user's device by its event id.
        Obtain event ids with calendar_query first. Requires the 'Calendar' permission.
        This is destructive and cannot be undone — only call it when the user explicitly asks to delete or cancel an event.
    """.trimIndent().replace("\n", " "),
    needsApproval = { true },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("event_id", buildJsonObject {
                    put("type", "integer")
                    put("description", "Event id as returned by calendar_query.")
                })
            },
            required = listOf("event_id")
        )
    },
    execute = { args ->
        if (!hasCalendarWritePermission(context)) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "NO_PERMISSION")
                put(
                    "message",
                    "Calendar write permission is not granted. Please ask the user to enable " +
                        "the calendar permission in the assistant's local tools settings."
                )
            }.toString()))
        }

        val params = args.jsonObject
        val eventId = params["event_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        if (eventId == null || eventId <= 0) {
            return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "MISSING_REQUIRED")
                put("message", "'event_id' is required (a positive id from calendar_query).")
            }.toString()))
        }

        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val deleted = runCatching {
            context.contentResolver.delete(uri, null, null)
        }.getOrNull()

        when {
            deleted == null -> listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "DELETE_FAILED")
                put("message", "Failed to delete the calendar event (id=$eventId). It may no longer exist or belong to a read-only calendar.")
            }.toString()))
            deleted > 0 -> listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("event_id", eventId)
            }.toString()))
            else -> listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "EVENT_NOT_FOUND")
                put("message", "No calendar event with id=$eventId was found. Use calendar_query to get the current ids.")
            }.toString()))
        }
    }
)

private fun hasCalendarReadPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

private fun hasCalendarWritePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

private fun getDefaultCalendarId(context: Context): Long? {
    val projection = arrayOf(CalendarContract.Calendars._ID)
    val writableSelection =
        "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.SYNC_EVENTS} = 1"
    val writableArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
    context.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        projection,
        "$writableSelection AND ${CalendarContract.Calendars.IS_PRIMARY} = 1",
        writableArgs,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getLong(0)
    }
    context.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        projection,
        writableSelection,
        writableArgs,
        "${CalendarContract.Calendars.VISIBLE} DESC"
    )?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getLong(0)
    }
    return null
}

/** 兼容 ISO 日期 / 本地时间 / 带偏移时间 / epoch 毫秒的宽松解析 */
private fun parseCalendarTime(raw: String, zone: ZoneId): ZonedDateTime {
    val text = raw.trim()
    text.toLongOrNull()?.let { return Instant.ofEpochMilli(it).atZone(zone) }
    runCatching { return OffsetDateTime.parse(text).atZoneSameInstant(zone) }
    runCatching { return Instant.parse(text).atZone(zone) }
    runCatching { return LocalDateTime.parse(text).atZone(zone) }
    runCatching { return LocalDate.parse(text).atStartOfDay(zone) }
    error("Invalid time format: '$raw'. Use ISO-8601 date/date-time or epoch milliseconds.")
}

