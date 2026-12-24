# FocusSync — Ford SYNC 1.1 (AppLink) Companion for Android

[English](#overview) | [Русский](#описание-проекта)

[![Build & Test](https://github.com/Ivaninch/FocusSync/actions/workflows/main.yml/badge.svg)](https://github.com/Ivaninch/FocusSync/actions/workflows/main.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![SmartDeviceLink](https://img.shields.io/badge/SmartDeviceLink-SDL%205.3.0-007ACC)
![License](https://img.shields.io/badge/License-Apache%202.0-blue)

---

## Overview

**FocusSync** is an Android companion application built with **Kotlin** and the **SmartDeviceLink (SDL / Ford AppLink)** protocol that brings turn-by-turn navigation, multi-mode workspaces, morning briefings, and enhanced steering-wheel media controls to the factory **Ford SYNC 1.1** head unit with a **4.2" Sony non-navigation display** (tested on Ford Focus Mk3).

> **Why this project exists:** Replacing the factory Sony head unit with an aftermarket Android tablet ruins the OEM interior look and often degrades audio quality, while retrofitting SYNC 3 is costly. FocusSync extends the original OEM hardware purely through software over the factory Ford AppLink protocol — with zero hardware modifications.

### Live Demo (OEM 4.2" Sony Display)

| Mix Mode (Track + Navigation) | Navigation Mode |
| :---: | :---: |
| <img src="docs/images/mix_mode.jpg" alt="Mix Mode on 4.2 inch Sony display" width="380"> | <img src="docs/images/navi_mode.jpg" alt="Navigation Mode on 4.2 inch Sony display" width="380"> |

Detailed build log (in Russian): [Drive2 Article](https://www.drive2.ru/l/743734130235147519/)

---

### Hardware & Protocol Constraints

Working with legacy **Ford SYNC 1.1** imposes strict HMI constraints that shaped the architecture:
- **Transport:** Bluetooth SPP only (no video projection or high-bandwidth streaming).
- **Display template:** Text-only 4.2" OEM screen limited to **2 main text lines (~20–22 characters each)** and **4 hardware-mapped soft buttons** at the bottom.
- **Graphics limitation:** SYNC 1.1 on the 4.2" screen rejects dynamic `Show` graphic payloads, so navigation maneuvers are formatted as compact automotive-style ASCII/chevron strings for instant glanceability.

---

### Key Features

1. **Turn-by-Turn Navigation on the 4.2" OEM Display**
   Captures live navigation notifications in the background from **Yandex Maps**, **Yandex Navigator**, **2GIS**, and **Google Maps**, parses distance, maneuver type, and street name, and renders clean directional cues:
   ```text
   <<< НАЛЕВО [ 40 м ]
   Загородное шоссе
   ```
   ```text
   [ 50 м ] НАПРАВО >>>
   ул. Чкалова
   ```

2. **Multi-Mode Workspaces via Physical Sony Soft Buttons**
   Maps the physical soft keys under the 4.2" display to instant workspace switching:
   - **Music** — Track title (with `[II]` pause indicator) and artist.
   - **Navi** — Maneuver + distance on line 1, street name on line 2.
   - **Mix** — Daily-driver split view: active track title on line 1, live navigation maneuver on line 2.

3. **Steering Wheel & Voice Media Controls (4-Tier Fallback)**
   Subscribes to OEM steering-wheel controls (`SEEKLEFT`, `SEEKRIGHT`, `OK`) and SDL voice commands (`Next`, `Previous`, `Play`, `Pause`) regardless of the active screen mode. Media commands pass through a resilient 4-tier fallback chain for broad player compatibility (Yandex Music, Spotify, etc.):
   1. Active `MediaController.TransportControls`
   2. Notification `Action` PendingIntent execution
   3. `MediaSessionManager` session lookup
   4. `AudioManager` media `KeyEvent` dispatch

4. **Morning Briefing Mode**
   When connecting to the car in the morning (**06:00–12:00**) after **4+ hours** since the last trip, the display automatically shows a 15-second briefing (dismissible with any steering-wheel button):
   - Live local weather (temperature & short condition) via **Open-Meteo API** with 30-minute local caching;
   - Nearest upcoming event from **Google Calendar** (time, title, location) via `CalendarContract`;
   - Smartphone battery level & status summary.

5. **Incoming Messenger Preview & TTS Readout (Telegram / WhatsApp / VK)**
   Temporarily displays incoming messenger sender & snippet on the 4.2" display for 12 seconds (filtering out group summaries and system noise), then automatically returns to the previous workspace:
   - Press **`OK`** on the steering wheel (or **`Голос`** soft key) to have the message read aloud via Android `TextToSpeech` with automatic music ducking (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`);
   - Press **`SEEKLEFT` / `SEEKRIGHT`** or **`Назад`** to dismiss immediately.

6. **Live Debug Console (Jetpack Compose)**
   Built-in real-time diagnostic UI (`MainActivity`) for in-car testing:
   - `NotificationListenerService` status (with automatic `requestRebind()` recovery);
   - Current SYNC `HMILevel`;
   - Last captured notification & source package;
   - Active media player metadata;
   - Last pressed OEM hardware button & last sent SDL RPC payload.

---

### Architecture

```mermaid
flowchart LR
    subgraph Android["Android Smartphone"]
        NavApps["Nav & Music Apps\n(Yandex, 2GIS, Google Maps, Spotify)"]
        NLS["MediaListenerService\n(NotificationListenerService)"]
        Repos["StateFlow Repositories\n(Navigation / Media / DebugState)"]
        Cal["CalendarContract &\nBatteryManager"]
        SDL["SdlService\n(Foreground Service + SDL 5.3.0)"]
        UI["MainActivity\n(Jetpack Compose Live Debug)"]

        NavApps --> NLS
        NLS --> Repos
        Repos --> SDL
        Cal --> SDL
        Repos --> UI
        SDL --> UI
    end

    subgraph Car["Ford Focus Mk3 (OEM)"]
        SYNC["Ford SYNC 1.1 Module\n(AppLink / Bluetooth SPP)"]
        Disp["4.2&quot; Sony Display"]
        Btns["Sony Soft Buttons &\nSteering Wheel Controls"]

        SYNC --> Disp
        Btns --> SYNC
    end

    SDL <-->|"Bluetooth SPP\n(SDL RPC: Show, SubscribeButton,\nOnButtonEvent, AddCommand)"| SYNC
```

---

### Tech Stack

- **Language:** Kotlin (JVM 17)
- **Automotive Protocol:** [SmartDeviceLink (SDL Android 5.3.0)](https://smartdevicelink.org/) — Ford AppLink
- **UI:** Jetpack Compose (Material 3)
- **Concurrency & Reactivity:** Kotlin Coroutines, `StateFlow`
- **Android System APIs:** `NotificationListenerService`, `MediaSessionManager`, `ForegroundService (connectedDevice)`, `CalendarContract`, `BroadcastReceiver`
- **Build & CI:** Gradle Kotlin DSL (`compileSdk 35`, `minSdk 26`), JUnit 4 unit tests, GitHub Actions CI (tests + Debug APK artifact)

---

### Getting Started

#### Prerequisites
- Android Studio (JDK 17)
- Android smartphone (Android 8.0 / API 26 or higher)
- Ford vehicle equipped with **SYNC 1.1** (AppLink enabled)

#### Build & Setup
1. Clone the repository and open it in Android Studio:
   ```bash
   git clone https://github.com/Ivaninch/FocusSync.git
   ```
2. Build and install the APK onto your Android device.
3. Launch **FocusSync** and grant the required permissions:
   - **Bluetooth** (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`)
   - **Notification Access** (for capturing navigation & media metadata)
   - **Notifications** (for the persistent Foreground Service)
   - **Calendar** (optional, for the Morning Briefing)
   - **Coarse Location** (optional, for live weather via Open-Meteo API)
4. Pair your phone with Ford SYNC via Bluetooth and open **Mobile Apps → Focus Sync** on the Sony head unit.

---

### Roadmap

- [x] Replace weather stub with live Open-Meteo API integration (30-min cache & non-blocking refresh)
- [ ] Quick-dial presets mapped to Sony numeric keypad (`1–6`)
- [ ] Speed camera alerts & average-speed readout on line 2
- [x] Incoming Telegram / WhatsApp / VK sender preview with TTS readout via `OK` button (with music ducking)
- [ ] Live OBD-II / CAN-bus telemetry readout (coolant temp, battery voltage)

---

## Описание проекта

**FocusSync** — это Android-приложение на **Kotlin** с использованием протокола **SmartDeviceLink (SDL / Ford AppLink)**, которое расширяет возможности штатной магнитолы **Sony (экран 4.2" без навигации)** и блока **Ford SYNC 1.1** на Ford Focus Mk3 — без замены штатного ГУ на китайский планшет и без вмешательства в проводку.

### Что умеет приложение

- **Навигация на штатном экране 4.2":** перехватывает уведомления от **Яндекс Карт**, **Яндекс Навигатора**, **2ГИС** и **Google Maps**, парсит манёвр, дистанцию и улицу и выводит их в компактном автомобильном формате с шевронами (`<<< НАЛЕВО [ 40 м ]`, `[ 50 м ] НАПРАВО >>>`, `^^^ ПРЯМО`).
- **Переключение режимов физическими кнопками панели Sony:**
  - **Музыка** — название трека (с индикатором паузы `[II]`) и исполнитель;
  - **Нави** — манёвр и расстояние в верхней строке, улица — в нижней;
  - **Микс** — самый удобный режим на каждый день: сверху играет трек, снизу в реальном времени обновляются подсказки навигатора.
- **Управление с мультируля и голосовые команды:** кнопки `SEEKLEFT`, `SEEKRIGHT`, `OK` переключают треки и ставят паузу в Яндекс Музыке / Spotify из любого режима (с 4-уровневым fallback-механизмом управления плеером).
- **Утренний брифинг:** при первом запуске авто утром (**06:00–12:00**) после паузы от 4 часов на 15 секунд выводит живую погоду по геолокации (**Open-Meteo API** с локальным кэшем на 30 мин), ближайшую встречу из **Google Календаря** и заряд батареи телефона.
- **Входящие Telegram / WhatsApp / VK с озвучкой:** при получении сообщения экран на 12 секунд показывает отправителя и начало текста (`[TG] Иван` / превью), отфильтровывая системный шум и групповые сводки. Нажатие **`OK` на руле** (или кнопки **`Голос`** на панели Sony) зачитывает сообщение вслух через Android TTS с плавным приглушением музыки, а затем автоматически возвращает предыдущий режим.
- **Экран Live Debug (Jetpack Compose):** диагностика в реальном времени прямо на телефоне — статус `NotificationListener`, `HMI Level`, последнее уведомление, активный плеер, нажатая кнопка и отправленный RPC.

### Технические ограничения SYNC 1.1
- Канал связи — только **Bluetooth SPP** (без видеопотока).
- Шаблон дисплея 4.2" — **2 текстовые строки по ~20–22 символа** и **4 софт-кнопки** внизу; динамическую графику на 4.2" блок SYNC 1.1 не принимает.

### Подробная история разработки
Статья в бортжурнале на Drive2: [Выжимаем максимум из штатного экрана 4.2" на Sony через SYNC 1.1](https://www.drive2.ru/l/743734130235147519/)

---

## License

Licensed under the [Apache License 2.0](LICENSE).
