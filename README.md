# BootForge

Android-приложение на Kotlin + Jetpack Compose в монохромном бело-сером стиле **iOS 26 Liquid Glass**, объединяющее два инструмента в двух вкладках:

1. **Запись USB (OTG без root-прав)**:
   - Прямой блочный доступ к USB Mass Storage через Android USB Host API (`UsbManager`) и `libaums` (без root).
   - Потоковое чтение ISO-образов Windows 10/11 (UDF 1.02 + ISO9660/Joliet) через SAF (`OpenDocument`) и 64-битный `FileChannel` без распаковки во внутреннюю память телефона.
   - Обход лимита 4 ГБ для `install.wim` / `install.esd` через схему с двумя разделами:
     - **Раздел 1 (`BOOT_EFI`, FAT32, ≥ 1 ГБ):** `efi/`, `boot/`, `bootmgr*`, `sources/boot.wim` (совместимо с UEFI и Secure Boot).
     - **Раздел 2 (`WIN_DATA`, exFAT, всё оставшееся место):** папка `sources/` с большим `install.wim` и остальные файлы установщика Windows.
   - Поддержка схем **GPT · UEFI** и **MBR · Legacy BIOS / ASUS 2012**.
   - Фоновая служба (`UsbFlashForegroundService`, `dataSync`, `PARTIAL_WAKE_LOCK`) с прогрессом в уведомлении.

2. **ASUS / ПК (ASUS Boot Helper)**:
   - Пошаговая интерактивная инструкция для **Rufus** (`MBR` + `BIOS / UEFI-CSM` + `FAT32`).
   - Генерация и сохранение готового скрипта **`create_usb.bat`** с командами `diskpart` (поддержка SAF, прямого сохранения в Загрузки, `FileProvider` Share и копирования в буфер).
   - Инструкция по настройке **ASUS Aptio Setup Utility 2012** (`Launch PXE OpROM -> Disabled`, `Boot Option #1`, `Hard Drive BBS Priorities`, `F10`).
   - Официальные ссылки для загрузки ISO Windows 10, Linux Mint/Ubuntu и Rufus.

## Автоматическая сборка APK через GitHub Actions

В репозитории настроен workflow `.github/workflows/build.yml`. При каждом `push` в `main`/`master` или ручном запуске (`workflow_dispatch`):
1. Запускаются модульные тесты движка записи (`BootForgeEngineTest`) и генератора скрипта (`AsusBootHelperTest`).
2. Собирается готовый к установке APK (`BootForge-debug-apk`), доступный в разделе **Actions → Artifacts**.
