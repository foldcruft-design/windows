# ASUS Boot Helper

Android-приложение (Kotlin + Jetpack Compose + Material 3 + iOS 26 Liquid Glass) для подготовки загрузочной флешки **MBR + FAT32** и настройки **Aptio Setup Utility 2012 (Legacy BIOS)** на старых ноутбуках ASUS.

## Возможности

- **Главный экран** с предупреждением о подготовке скрипта для ПК и быстрым доступом ко всем инструментам.
- **Инструкция для Rufus** — интерактивный чеклист со строгими параметрами `MBR` · `BIOS (или UEFI-CSM)` · `FAT32`.
- **Скачать `create_usb.bat`** — генерация и сохранение готового `diskpart`-скрипта с проверкой прав на запись (`Android 7–9`), выбором папки через проводник и автоматическим сохранением в `Downloads` / папку приложения + отправкой файла, если файловый менеджер отсутствует.
- **Помощь с BIOS (ASUS Aptio 2012)** — наглядная схема вкладки `Boot`: отключение `Launch PXE OpROM` и настройка `Boot Option #1`.
- **Официальные ссылки ISO** — быстрое открытие страниц загрузки Windows 10, Linux Mint и Rufus.

## Сборка APK через GitHub Actions

1. Сделайте push в ветку `main` или `master`.
2. Откройте вкладку **Actions** → **Build ASUS Boot Helper Android APK**.
3. Скачайте готовый APK из раздела **Artifacts** → **`ASUS-Boot-Helper-debug-apk`**.
