package com.winlator.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileUtilsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // ── readFirstLine ─────────────────────────────────────────────────────────

    @Test
    fun `readFirstLine returns null when file does not exist`() {
        val missing = tmp.root.resolve("missing.txt")
        assertNull(FileUtils.readFirstLine(missing))
    }

    @Test
    fun `readFirstLine returns null when file is empty`() {
        val file = tmp.newFile("empty.txt")
        assertNull(FileUtils.readFirstLine(file))
    }

    @Test
    fun `readFirstLine returns the single line`() {
        val file = tmp.newFile("single.txt").also { it.writeText("hello") }
        assertEquals("hello", FileUtils.readFirstLine(file))
    }

    @Test
    fun `readFirstLine returns only the first line of a multi-line file`() {
        val file = tmp.newFile("multi.txt").also { it.writeText("first\nsecond\nthird") }
        assertEquals("first", FileUtils.readFirstLine(file))
    }

    @Test
    fun `readFirstLine preserves leading and trailing whitespace`() {
        val file = tmp.newFile("padded.txt").also { it.writeText("  42  \nsecond") }
        assertEquals("  42  ", FileUtils.readFirstLine(file))
    }

    // ── copy ──────────────────────────────────────────────────────────────────

    @Test
    fun `copy copies the whole file`() {
        val bytes = ByteArray(3 shl 20) { (it % 251).toByte() }
        val src = tmp.newFile("src.bin").also { it.writeBytes(bytes) }
        val dst = tmp.root.resolve("dst.bin")
        assertTrue(FileUtils.copy(src, dst))
        assertArrayEquals(bytes, dst.readBytes())
    }

    @Test
    fun `copy interrupted by a cancelled thread leaves no partial file`() {
        val src = tmp.newFile("src.bin").also { it.writeBytes(ByteArray(3 shl 20) { (it % 251).toByte() }) }
        val dst = tmp.root.resolve("dst.bin")
        Thread.currentThread().interrupt()
        val copied = try { FileUtils.copy(src, dst) } finally { Thread.interrupted() }
        assertFalse(copied)
        assertFalse(dst.exists())
    }
}
