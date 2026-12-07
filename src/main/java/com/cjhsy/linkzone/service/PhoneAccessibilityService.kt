package com.cjhsy.linkzone.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 手机操控的无障碍服务。
 *
 * 它只做三件事：
 * 1. 把当前窗口的可交互元素导出成带编号的快照，供模型读屏；
 * 2. 按编号点击 / 输入 / 滚动；
 * 3. 坐标手势与系统键（返回 / 主页 / 最近任务 / 通知栏）。
 *
 * 编号只在**最近一次读屏**内有效。界面变化后旧编号可能指向已消失的节点，
 * 所以每个动作都会先核对快照，失败时明确要求模型重新读屏，而不是猜测。
 *
 * 服务本身不主动做任何事：没有工具调用时不读取屏幕、不缓存事件。
 */
class PhoneAccessibilityService : AccessibilityService() {

    /** 一次读屏得到的元素快照 */
    private data class Element(
        val id: Int,
        val text: String,
        val description: String,
        val className: String,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val password: Boolean,
        val bounds: Rect,
        val node: AccessibilityNodeInfo,
    )

    @Volatile
    private var elements: List<Element> = emptyList()

    @Volatile
    private var screenPackage: String = ""

    @Volatile
    private var screenWidth: Int = 0

    @Volatile
    private var screenHeight: Int = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 只在工具调用时按需读取，不跟随事件缓存，避免持有过期节点。
    }

    override fun onInterrupt() {
        // 无长时任务，无需中断处理。
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        releaseElements()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        releaseElements()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun releaseElements() {
        val old = elements
        elements = emptyList()
        old.forEach { runCatching { it.node.recycle() } }
    }

    /**
     * 读取当前屏幕，返回 JSON 文本。
     *
     * @param detail 是否附带每个元素的屏幕坐标
     */
    @Suppress("DEPRECATION")
    fun captureScreen(detail: Boolean): String {
        val root = rootInActiveWindow
            ?: return errorJson("无法读取当前窗口，请确认屏幕已解锁、无障碍服务仍处于开启状态。")

        val dm = resources.displayMetrics
        screenWidth = dm.widthPixels
        screenHeight = dm.heightPixels
        screenPackage = root.packageName?.toString().orEmpty()

        val collected = ArrayList<Element>(64)
        var nextId = 0

        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (collected.size >= MAX_ELEMENTS || depth > MAX_DEPTH) return
            val rect = Rect().also { node.getBoundsInScreen(it) }
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val cls = node.className?.toString()?.substringAfterLast('.').orEmpty()
            val interesting = node.isVisibleToUser && (
                text.isNotEmpty() || desc.isNotEmpty() ||
                    node.isClickable || node.isEditable || node.isScrollable
                )
            if (interesting && rect.width() > 0 && rect.height() > 0) {
                collected.add(
                    Element(
                        id = nextId++,
                        text = text,
                        description = desc,
                        className = cls,
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable,
                        password = node.isPassword,
                        bounds = rect,
                        node = node,
                    )
                )
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
            }
        }

        runCatching { walk(root, 0) }
            .onFailure { return errorJson("读取屏幕失败：${it.message ?: it.javaClass.simpleName}") }

        val previous = elements
        elements = collected
        previous.forEach { runCatching { it.node.recycle() } }

        return buildJsonObject {
            put("ok", true)
            put("package", screenPackage)
            put("width", screenWidth)
            put("height", screenHeight)
            put("count", collected.size)
            put("elements", buildJsonArray {
                collected.forEach { e ->
                    add(buildJsonObject {
                        put("id", e.id)
                        // 密码框不回传内容，避免把用户输入带进模型上下文
                        if (e.text.isNotEmpty() && !e.password) put("text", e.text.take(500))
                        if (e.description.isNotEmpty()) put("desc", e.description.take(200))
                        put("class", e.className)
                        if (e.clickable) put("clickable", true)
                        if (e.editable) put("editable", true)
                        if (e.scrollable) put("scrollable", true)
                        if (e.password) put("password", true)
                        if (detail) {
                            put(
                                "bounds",
                                "[${e.bounds.left},${e.bounds.top}][${e.bounds.right},${e.bounds.bottom}]"
                            )
                        }
                    })
                }
            })
        }.toString()
    }

    /** 按最近一次读屏的编号点击（含长按）。 */
    fun tap(id: Int, longPress: Boolean): String {
        val element = elements.firstOrNull { it.id == id }
            ?: return errorJson("元素编号 $id 不在最近一次读屏结果里，请先重新读屏。")
        val target = clickableAncestor(element.node, 4) ?: element.node
        val action = if (longPress) {
            AccessibilityNodeInfo.ACTION_LONG_CLICK
        } else {
            AccessibilityNodeInfo.ACTION_CLICK
        }
        val performed = runCatching { target.performAction(action) }.getOrDefault(false)
        if (performed) return okJson("clicked", id)

        // 节点没有暴露点击动作：退回按元素中心点做一次坐标点击
        val cx = element.bounds.centerX()
        val cy = element.bounds.centerY()
        if (cx < 0 || cy < 0) return errorJson("元素编号 $id 不在屏幕可见区域，请重新读屏。")
        return if (sendGesture(cx, cy, "tap", 0, 0, 0L)) {
            okJson("tapped_by_coordinate", id)
        } else {
            errorJson("元素编号 $id 点击失败：系统或目标应用拦截了点击。请重新读屏后再试。")
        }
    }

    /** 在输入框中替换文字；可选提交。 */
    fun typeText(id: Int, text: String, submit: Boolean): String {
        val element = elements.firstOrNull { it.id == id }
            ?: return errorJson("元素编号 $id 不在最近一次读屏结果里，请先重新读屏。")
        if (element.password) {
            return errorJson("目标输入框是密码/验证码框，已拒绝输入。请让用户自己完成这一步。")
        }
        val node = element.node
        if (!node.isEditable && element.className != "EditText") {
            return errorJson("元素编号 $id 不是可编辑输入框（${element.className}），请重新读屏选择输入框。")
        }
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val set = runCatching {
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
        if (!set) {
            return errorJson("输入失败：目标输入框不接受直接设置文字，请让用户手动输入。")
        }
        if (!submit) return okJson("typed", id)

        // ACTION_IME_ENTER 是 API 30 才有的动作，低版本直接退回「请点发送按钮」
        val entered = if (android.os.Build.VERSION.SDK_INT >= 30) {
            runCatching {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }.getOrDefault(false)
        } else {
            false
        }
        return if (entered) {
            okJson("typed_and_submitted", id)
        } else {
            buildJsonObject {
                put("ok", true)
                put("action", "typed")
                put("id", id)
                put("note", "文字已输入，但系统不支持模拟回车；请读屏后点击发送按钮。")
            }.toString()
        }
    }

    /** 滚动：优先动作滚动列表，列表不可滚动时退回坐标滑动。 */
    fun scroll(id: Int?, direction: String): String {
        val scrollNode = if (id != null) {
            elements.firstOrNull { it.id == id }?.node
                ?: return errorJson("元素编号 $id 不在最近一次读屏结果里，请先重新读屏。")
        } else {
            elements.firstOrNull { it.scrollable }?.node
        }

        if (scrollNode != null) {
            val action = when (direction) {
                "down", "right" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                "up", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                else -> return errorJson("direction 必须是 up / down / left / right。")
            }
            if (runCatching { scrollNode.performAction(action) }.getOrDefault(false)) {
                return okJson("scrolled", id ?: -1)
            }
        }

        // 找不到可滚动节点：按屏幕比例做一次滑动
        val w = screenWidth.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val h = screenHeight.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val (x1, y1, x2, y2) = when (direction) {
            "down" -> intArrayOf(w / 2, (h * 0.7f).toInt(), w / 2, (h * 0.3f).toInt())
            "up" -> intArrayOf(w / 2, (h * 0.3f).toInt(), w / 2, (h * 0.7f).toInt())
            "right" -> intArrayOf((w * 0.8f).toInt(), h / 2, (w * 0.2f).toInt(), h / 2)
            "left" -> intArrayOf((w * 0.2f).toInt(), h / 2, (w * 0.8f).toInt(), h / 2)
            else -> return errorJson("direction 必须是 up / down / left / right。")
        }
        return if (sendGesture(x1, y1, "swipe", x2, y2, 400L)) {
            okJson("swiped", -1)
        } else {
            errorJson("滚动失败：没有可滚动的列表，坐标滑动也被拦截。")
        }
    }

    /** 系统键：back / home / recents / notifications。 */
    fun pressKey(key: String): String {
        val action = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return errorJson("key 必须是 back / home / recents / notifications。")
        }
        return if (runCatching { performGlobalAction(action) }.getOrDefault(false)) {
            okJson("key", -1)
        } else {
            errorJson("系统键 $key 执行失败。")
        }
    }

    /** 坐标手势：tap / long / swipe。 */
    fun gesture(
        x: Int,
        y: Int,
        action: String,
        x2: Int,
        y2: Int,
        durationMs: Long,
    ): String {
        if (x < 0 || y < 0) return errorJson("坐标必须是非负整数。")
        if (action == "swipe" && (x2 < 0 || y2 < 0)) {
            return errorJson("swipe 需要非负的 x2 / y2。")
        }
        return if (sendGesture(x, y, action, x2, y2, durationMs)) {
            okJson("gesture_$action", -1)
        } else {
            errorJson("手势未完成：可能被系统或悬浮窗拦截，或无障碍服务不支持手势。")
        }
    }

    /** 向上找最近的可点击祖先，节点自身的点击动作常被丢在子元素上。 */
    private fun clickableAncestor(node: AccessibilityNodeInfo, maxUp: Int): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var up = 0
        while (current != null && up <= maxUp) {
            if (current.isClickable) return current
            current = current.parent
            up++
        }
        return null
    }

    private fun sendGesture(
        x1: Int,
        y1: Int,
        action: String,
        x2: Int,
        y2: Int,
        durationMs: Long,
    ): Boolean {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            if (action == "swipe") lineTo(x2.toFloat(), y2.toFloat())
        }
        val duration = when (action) {
            "long" -> 600L
            "swipe" -> durationMs.coerceIn(100L, 2_000L)
            else -> 60L
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()
        val latch = CountDownLatch(1)
        var completed = false
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                completed = true
                latch.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                latch.countDown()
            }
        }
        val dispatched = runCatching { dispatchGesture(gesture, callback, null) }.getOrDefault(false)
        if (!dispatched) return false
        latch.await(3, TimeUnit.SECONDS)
        return completed
    }

    private fun okJson(action: String, id: Int): String = buildJsonObject {
        put("ok", true)
        put("action", action)
        if (id >= 0) put("id", id)
    }.toString()

    private fun errorJson(message: String): String = buildJsonObject {
        put("ok", false)
        put("error", message)
    }.toString()

    companion object {
        private const val MAX_ELEMENTS = 300
        private const val MAX_DEPTH = 40

        @Volatile
        private var instance: PhoneAccessibilityService? = null

        /** 无障碍服务是否已连接。工具侧用它决定是否给出「去开启」的提示。 */
        fun isConnected(): Boolean = instance != null

        fun get(): PhoneAccessibilityService? = instance
    }
}
