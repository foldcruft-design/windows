package com.example.data

/**
 * Генератор пакетного файла create_usb.bat для подготовки MBR + FAT32 флешки
 * на ПК (совместимо со старыми ноутбуками ASUS с Aptio Setup Utility 2012 / Legacy BIOS).
 */
object ScriptGenerator {

    const val BAT_FILE_NAME = "create_usb.bat"
    const val WINDOWS_ISO_URL = "https://www.microsoft.com/ru-ru/software-download/windows10ISO"
    const val LINUX_ISO_URL = "https://linuxmint.com/download.php"
    const val RUFUS_URL = "https://rufus.ie/ru/"

    /**
     * Список ключевых команд diskpart для отображения в интерфейсе и проверки в тестах.
     */
    val diskpartSummaryCommands: List<Pair<String, String>> = listOf(
        "diskpart" to "Запуск утилиты управления дисками Windows",
        "list disk" to "Показать список всех подключённых накопителей",
        "select disk X" to "Выбрать USB-флешку (замените X на её номер из списка)",
        "clean" to "Полностью очистить старую таблицу разделов (включая GPT)",
        "convert mbr" to "Принудительно задать схему разделов MBR для Legacy BIOS",
        "create partition primary" to "Создать основной раздел на флешке",
        "format fs=fat32 quick" to "Быстрое форматирование в FAT32 (требуется ASUS Aptio 2012)",
        "active" to "Сделать раздел активным (загрузочным для BIOS)",
        "assign" to "Назначить букву диска в Проводнике Windows",
    )

    /**
     * Возвращает готовый текст файла create_usb.bat с переводами строк CRLF (\r\n) для Windows CMD.
     *
     * Скрипт безопасен при запуске двойным кликом от имени администратора:
     * сначала выводит список дисков (list disk), запрашивает у пользователя номер флешки X
     * и только после подтверждения выполняет очистку, разметку MBR и форматирование в FAT32.
     */
    fun generateCreateUsbBat(): String {
        val lines = listOf(
            "@echo off",
            "chcp 65001 >nul",
            "title ASUS Boot Helper - MBR + FAT32 USB Creator",
            "echo ============================================================",
            "echo   ASUS Boot Helper (Aptio Setup Utility 2012 / Legacy BIOS)",
            "echo   Podgotovka zagruzochnoy fleshki strogo v MBR + FAT32",
            "echo ============================================================",
            "echo.",
            "REM Проверка прав администратора",
            "net session >nul 2>&1",
            "if %errorLevel% neq 0 (",
            "    echo [OSHIBKA] Zapustite etot fayl ot imeni ADMINISTRATORA!",
            "    echo Nazhmite pravoy knopkoy myshi po create_usb.bat -^> Zapusk ot imeni administratora.",
            "    pause",
            "    exit /b 1",
            ")",
            "",
            "REM ============================================================",
            "REM Spisok komand diskpart (X - nomer vashey USB-fleshki):",
            "REM   diskpart",
            "REM   list disk",
            "REM   select disk X   ^<-- X eto nomer fleshki iz spiska diskov",
            "REM   clean",
            "REM   convert mbr",
            "REM   create partition primary",
            "REM   format fs=fat32 quick",
            "REM   active",
            "REM   assign",
            "REM ============================================================",
            "",
            "echo Spisok podklyuchennykh diskov:",
            "echo list disk > \"%TEMP%\\asus_list_disk.txt\"",
            "diskpart /s \"%TEMP%\\asus_list_disk.txt\"",
            "del \"%TEMP%\\asus_list_disk.txt\" >nul 2>&1",
            "echo.",
            "echo VNIMANIE: Opredelite nomer vashey USB-fleshki po razmeru (naprimer, 1 ili 2).",
            "echo NE vybirayte disk 0 (obychno eto zhestkiy disk PK)!",
            "set /p DISK_NUM=Vvedite nomer fleshki (X): ",
            "if \"%DISK_NUM%\"==\"\" (",
            "    echo Nomer diska ne vveden. Otmena.",
            "    pause",
            "    exit /b 1",
            ")",
            "echo.",
            "echo Vy vybrali: Disk %DISK_NUM%. VSE DANNYE NA NEM BUDUT UDALENY!",
            "set /p CONFIRM=Vvedite YES dlya prodolzheniya: ",
            "if /I not \"%CONFIRM%\"==\"YES\" (",
            "    echo Operatsiya otmenena polzovatelem.",
            "    pause",
            "    exit /b 0",
            ")",
            "",
            "set SCRIPT_FILE=%TEMP%\\asus_diskpart_mbr_fat32.txt",
            "(",
            "    echo list disk",
            "    echo select disk %DISK_NUM%",
            "    echo clean",
            "    echo convert mbr",
            "    echo create partition primary",
            "    echo format fs=fat32 quick",
            "    echo active",
            "    echo assign",
            "    echo exit",
            ") > \"%SCRIPT_FILE%\"",
            "",
            "echo.",
            "echo Vypolnyaetsya diskpart (MBR + FAT32 + active)...",
            "diskpart /s \"%SCRIPT_FILE%\"",
            "set DP_ERR=%errorLevel%",
            "del \"%SCRIPT_FILE%\" >nul 2>&1",
            "",
            "echo.",
            "if %DP_ERR% equ 0 (",
            "    echo [GOTOVO] Fleshka razmechena v MBR, otformatirovana v FAT32 i sdelana aktivnoy!",
            "    echo Teper skopiruyte fayly iz ISO-obraza na fleshku ili ispolzuyte Rufus (MBR / BIOS-CSM / FAT32).",
            ") else (",
            "    echo [OSHIBKA] diskpart zavershilsya s kodom %DP_ERR%. Proverte nomer diska i prava administratora.",
            ")",
            "pause",
        )
        return lines.joinToString(separator = "\r\n", postfix = "\r\n")
    }
}
