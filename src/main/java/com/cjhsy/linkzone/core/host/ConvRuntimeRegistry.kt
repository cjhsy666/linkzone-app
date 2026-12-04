package com.cjhsy.linkzone.core.host

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 会话运行态注册表（运行中 / 待确认）。
 *
 * # 为什么不再用两个裸 Set
 *
 * 改成多会话并行之前，运行态是 `_runningConvIds: MutableStateFlow<Set<String>>`，
 * 谁写入谁负责清理。这带来两个真实事故：
 *
 *  1. `stopBackgroundStreams()` 无差别 `emptySet()`，把仍在跑的本机会话也标成
 *     空闲——抽屉「运行中」整个消失，而任务其实还在跑。
 *  2. 同一会话若同时被本地生成与 harness 后台流持有运行态，任一方结束就写
 *     `- convId`，另一方被误判成已结束。
 *
 * 这里把「谁持有」显式建模成 `convId → 持有者集合`，只有全部持有者释放
 * 才真正变空闲。
 *
 * # 为什么按 source 去重，而不是引用计数
 *
 * 引用计数要求每次 acquire 精确配对 release，漏一个就永久卡住（进度条不消失）。
 * 按 source 是幂等语义：同一个 source 重复置 true/false 结果相同，
 * 异常路径重复调用也不会把状态搞坏。
 */
class ConvRuntimeRegistry {

    private val lock = Any()

    /** convId → 持有 Running 的来源集合 */
    private val running = mutableMapOf<String, MutableSet<String>>()

    /** convId → 持有 Pending 的来源集合 */
    private val pending = mutableMapOf<String, MutableSet<String>>()

    private val _runningIds = MutableStateFlow<Set<String>>(emptySet())
    val runningIds: StateFlow<Set<String>> = _runningIds.asStateFlow()

    private val _pendingIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingIds: StateFlow<Set<String>> = _pendingIds.asStateFlow()

    /** 某个来源开始/结束持有该会话的运行态 */
    fun markRunning(convId: String, source: String, active: Boolean) {
        if (convId.isBlank()) return
        synchronized(lock) { apply(running, _runningIds, convId, source, active) }
    }

    /** 某个来源开始/结束持有该会话的待确认态 */
    fun markPending(convId: String, source: String, active: Boolean) {
        if (convId.isBlank()) return
        synchronized(lock) { apply(pending, _pendingIds, convId, source, active) }
    }

    /**
     * 释放某个来源持有的全部会话。
     *
     * 换宿主 / 断开后台流时用：只清这个来源，别的来源（例如本机生成）不受影响。
     * 这正是旧 `stopBackgroundStreams` 误清本机 running 的修复点。
     */
    fun releaseSource(source: String) {
        synchronized(lock) {
            dropSource(running, _runningIds, source)
            dropSource(pending, _pendingIds, source)
        }
    }

    /** 释放某个会话的全部持有者（删除会话时用） */
    fun releaseConv(convId: String) {
        synchronized(lock) {
            running.remove(convId)
            pending.remove(convId)
            _runningIds.value = running.keys.toSet()
            _pendingIds.value = pending.keys.toSet()
        }
    }

    /** 当前持有者快照（排障/单测用） */
    fun holdersOf(convId: String): Set<String> = synchronized(lock) {
        running[convId].orEmpty() + pending[convId].orEmpty()
    }

    private fun apply(
        map: MutableMap<String, MutableSet<String>>,
        flow: MutableStateFlow<Set<String>>,
        convId: String,
        source: String,
        active: Boolean,
    ) {
        if (active) {
            map.getOrPut(convId) { mutableSetOf() }.add(source)
        } else {
            val holders = map[convId] ?: return
            holders.remove(source)
            if (holders.isEmpty()) map.remove(convId)
        }
        // 会话数在手机上通常 < 100，全量快照比增量维护更不容易出错
        flow.value = map.keys.toSet()
    }

    private fun dropSource(
        map: MutableMap<String, MutableSet<String>>,
        flow: MutableStateFlow<Set<String>>,
        source: String,
    ) {
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            e.value.remove(source)
            if (e.value.isEmpty()) it.remove()
        }
        flow.value = map.keys.toSet()
    }
}
