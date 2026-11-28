package com.example

import com.example.data.ScriptGenerator
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Модульные тесты генерации скрипта create_usb.bat для ASUS Boot Helper.
 */
class AsusBootHelperTest {

    @Test
    fun `generated bat script uses CRLF and contains all required diskpart commands`() {
        val bat = ScriptGenerator.generateCreateUsbBat()

        // Windows CMD требует переводы строк CRLF
        assertTrue("Скрипт должен использовать CRLF", bat.contains("\r\n"))

        val requiredCommands = listOf(
            "diskpart",
            "list disk",
            "select disk X",
            "clean",
            "convert mbr",
            "create partition primary",
            "format fs=fat32 quick",
            "active",
            "assign",
        )

        for (cmd in requiredCommands) {
            assertTrue("Отсутствует обязательная команда: $cmd", bat.contains(cmd))
        }
    }

    @Test
    fun `official download links use HTTPS`() {
        assertTrue(ScriptGenerator.WINDOWS_ISO_URL.startsWith("https://"))
        assertTrue(ScriptGenerator.LINUX_ISO_URL.startsWith("https://"))
        assertTrue(ScriptGenerator.RUFUS_URL.startsWith("https://"))
    }
}
