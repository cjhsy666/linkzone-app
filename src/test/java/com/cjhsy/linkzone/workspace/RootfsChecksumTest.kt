package com.cjhsy.linkzone.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * rootfs 校验表的契约测试。
 *
 * # 为什么这些断言值得写
 *
 * 这张表的作用是「把信任锚从镜像站挪到硬编码常量」。它的价值完全取决于
 * 两件事，而这两件事都不靠代码逻辑保证，只能靠测试守住：
 *
 *   1. **声明过的架构一定有校验值** —— 否则 [LinuxEnvInstaller.verifySha256]
 *      会在运行时 `error(...)`，用户装不上环境。这类失败要在这里暴露，
 *      而不是等用户点「安装」时才炸。
 *
 *   2. **值是合法的 SHA-256 十六进制串** —— 手抄官方 `.sha256` 时少一位、
 *      多一个空格的失误，肉眼看不出来，但会让所有下载都校验失败。
 *
 * 注意：本测试**不**校验哈希值是否等于官方值（那需要联网，且官方发新版
 * 会改变），只校验形状与覆盖。语义正确性由「安装时真实比对」保证。
 */
class RootfsChecksumTest {

    private val sha256Pattern = Regex("^[0-9a-f]{64}$")

    @Test
    fun `every declared architecture has a well-formed sha256`() {
        val map = LinuxEnvInstaller.ROOTFS_SHA256
        assertTrue("校验表不应为空", map.isNotEmpty())
        for ((arch, hash) in map) {
            assertTrue(
                "架构 $arch 的校验值不是合法的 SHA-256 十六进制串：$hash",
                sha256Pattern.matches(hash)
            )
        }
    }

    @Test
    fun `all four supported architectures are covered`() {
        // defaultRootfsUrls 的 arch 推导只可能产出这四个值，
        // 少任何一个都会让对应设备装不上环境。
        val expected = setOf("x86_64", "aarch64", "armhf", "x86")
        assertEquals(
            "支持的架构集合与校验表不一致",
            expected,
            LinuxEnvInstaller.ROOTFS_SHA256.keys
        )
    }

    @Test
    fun `checksums are distinct per architecture`() {
        // 复制粘贴时最容易犯的错：把同一个哈希填进两行。
        // 那样非对应架构的下载会校验失败，而失败信息只说「被篡改」，
        // 极难归因。
        val values = LinuxEnvInstaller.ROOTFS_SHA256.values.toList()
        assertEquals(
            "不同架构不应共用同一个校验值",
            values.size,
            values.distinct().size
        )
    }

    // 注：这里刻意**不**测 `defaultRootfsUrls()` 的架构段与表键一致。
    //
    // 那个函数依赖 `Build.SUPPORTED_ABIS`，在纯 JVM 单测里是 null
    // （android.jar 的 stub 方法不返回值），调用即 NPE。要测它就得引入
    // Robolectric 或把 ABI 判断抽成可注入参数——为一个 URL 拼装逻辑
    // 引入这些成本不值得。
    //
    // 这段一致性由运行时的 `verifySha256` 保证：URL 里下载到的文件
    // 与 `expectedRootfsSha256()` 不对应时，安装会立即失败。那是比
    // 单测更可靠的检查点。
}
