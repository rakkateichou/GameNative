package com.winlator.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.RandomAccessFile
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class WineRegistryEditorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // about 1.2 MB, many 64 KiB copy chunks, like a real system.reg
    private fun registry(keys: Int): String = buildString {
        append("WINE REGISTRY Version 2\n;; All keys relative to REGISTRY\\\\Machine\n\n#arch=win64\n")
        for (i in 0 until keys) append("\n[Software\\\\Vendor$i] 1700000000\n#time=1d000000000000\n\"Value\"=\"$i\"\n")
    }

    @Test
    fun `an edit made while the launch thread is interrupted keeps every key`() {
        val reg = tmp.newFile("system.reg").also { it.writeText(registry(20_000)) }
        String.format(Locale.ENGLISH, "%s %d", "warm", 1) // the app has formatted text long before a launch
        Thread.currentThread().interrupt()
        try {
            WineRegistryEditor(reg).use { it.setStringValue("Software\\Vendor7", "Value", "edited") }
        } finally {
            Thread.interrupted()
        }
        WineRegistryEditor(reg).use { editor ->
            assertEquals("edited", editor.getStringValue("Software\\Vendor7", "Value"))
            assertEquals("0", editor.getStringValue("Software\\Vendor0", "Value"))
            assertEquals("19999", editor.getStringValue("Software\\Vendor19999", "Value"))
        }
    }

    @Test
    fun `an edit changes only that value and keeps the rest byte for byte`() {
        val original = registry(5_000)
        val reg = tmp.newFile("system.reg").also { it.writeText(original) }
        WineRegistryEditor(reg).use { it.setStringValue("Software\\Vendor42", "Value", "changed") }
        assertEquals(original.replace("\"Value\"=\"42\"\n", "\"Value\"=\"changed\"\n"), reg.readText())
    }

    @Test
    fun `removing a tree removes the key and all below it`() {
        val reg = tmp.newFile("system.reg").also { it.writeText(registry(20)) }
        WineRegistryEditor(reg).use { assertEquals(true, it.removeKey("Software\\Vendor1", true)) }
        // the prefix also covers Vendor10 to Vendor19
        assertFalse(reg.readText().contains("Vendor1"))
        assertEquals(9, Regex("Vendor").findAll(reg.readText()).count())
    }

    @Test(timeout = 30_000)
    fun `a key that can't be removed is given up on`() {
        val reg = tmp.newFile("system.reg").also { it.writeText(registry(20)) }
        val editor = WineRegistryEditor(reg)
        val clone = tmp.root.listFiles()!!.single { it != reg }
        // Windows doesn't replace an open file, the others write nothing into a locked folder
        RandomAccessFile(clone, "r").use {
            tmp.root.setWritable(false)
            try {
                val probe = java.io.File(tmp.root, "probe")
                assumeTrue("root writes anywhere", System.getProperty("os.name")!!.startsWith("Windows") || !runCatching { probe.createNewFile() }.getOrDefault(false))
                assertFalse(editor.removeKey("Software\\Vendor1", true))
            } finally {
                tmp.root.setWritable(true)
            }
        }
        editor.close()
    }
}
