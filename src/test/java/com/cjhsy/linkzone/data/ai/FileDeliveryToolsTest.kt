package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ui.chat.shortenPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 读图 / 交付文件 / 工作目录的纯规则。
 *
 * # 为什么这些值得测
 *
 * 都是「错了也能跑、但结果是错的」：
 *
 *   · MIME 判错 → 模型收到一个它认不出的格式，报错信息还莫名其妙
 *   · 路径缩写错 → 用户看到 `b.md` 但不知道是哪个目录下的
 *   · 目录越界检查漏了 → 模型能读工作区之外的文件
 */
class FileDeliveryToolsTest {

    @Test
    fun `常见图片扩展名都能识别`() {
        assertEquals("image/png", imageMimeOf("a/b/shot.png"))
        assertEquals("image/jpeg", imageMimeOf("x.jpg"))
        assertEquals("image/jpeg", imageMimeOf("x.JPEG"))  // 大写
        assertEquals("image/gif", imageMimeOf("x.gif"))
        assertEquals("image/webp", imageMimeOf("x.webp"))
    }

    @Test
    fun `非图片与无扩展名返回 null`() {
        // 返回 null 才能让工具回一句「不是支持的格式」，
        // 而不是把一个 txt 当 png 编码成 base64 发出去。
        assertNull(imageMimeOf("readme.md"))
        assertNull(imageMimeOf("a.b.bmp"))
        assertNull(imageMimeOf("noext"))
        assertNull(imageMimeOf(""))
        assertNull(imageMimeOf("dir.png/file"))
    }

    @Test
    fun `短路径原样显示`() {
        assertEquals("a.md", shortenPath("a.md"))
        assertEquals("docs/a.md", shortenPath("docs/a.md"))
    }

    @Test
    fun `长路径只留最后两段`() {
        // 完整路径常长达 src/main/java/com/...，全显示会把文件名挤成省略号，
        // 而文件名才是用户认的那个。
        assertEquals("com/report.md", shortenPath("src/main/java/com/report.md"))
    }

    @Test
    fun `前导斜杠与空段被忽略`() {
        assertEquals("a/b.md", shortenPath("/a/b.md"))
        assertEquals("b.md", shortenPath("///b.md"))
        assertEquals("a/b.md", shortenPath("a//b.md"))
    }

    @Test
    fun `尾部斜杠不会产生空文件名`() {
        // "a/b/x/y/" 过滤掉空段后是 a/b/x/y → 留最后两段
        assertEquals("x/y", shortenPath("a/b/x/y/"))
        // 只有一段时原样
        assertEquals("dir", shortenPath("dir/"))
    }

    @Test
    fun `空路径不崩`() {
        assertEquals("", shortenPath(""))
        assertEquals("/", shortenPath("/"))
    }
}
