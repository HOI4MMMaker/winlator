# Сборка HOI4 launcher

Наш слой — `com.winlator.cmod.hoi4` поверх форка Winlator CMOD
(`coffincolors/winlator`, ветка `cmod_bionic`, MIT). Код эталонного APK не
используется.

## Что нужно

| Компонент | Версия |
|---|---|
| JDK | 17 |
| Android SDK | platform 34, build-tools 34.0.0 |
| NDK | 27.0.12077973 |
| Gradle | 8.10.2 (wrapper) |
| AGP | 8.8.0 |

Сборка:

```bash
cd hoi4-app
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Ассеты, которых нет в git

`app/.gitignore` исключает тяжёлые образы. Без них APK соберётся, но
установка движка не сработает:

| Файл в `app/src/main/assets/` | Размер |
|---|---|
| `imagefs.txz` | ~184 МБ |
| `proton-9.0-arm64ec.txz` | ~76 МБ |
| `proton-9.0-x86_64.txz` | ~56 МБ |

Берутся **только** из официального релиза Winlator CMOD
(`coffincolors/winlator`, тег `cmod_v13.1`, `Winlator-Cmod-v13.1.1.apk`).
Из APK эталонного лаунчера их брать нельзя.

```bash
curl -L -o /tmp/winlator-cmod.apk \
  https://github.com/coffincolors/winlator/releases/download/cmod_v13.1/Winlator-Cmod-v13.1.1.apk
cd hoi4-app/app/src/main/assets
unzip -o -j /tmp/winlator-cmod.apk \
  'assets/imagefs.txz' 'assets/proton-9.0-arm64ec.txz' 'assets/proton-9.0-x86_64.txz' -d .
```

Остальные ассеты движка (`container_pattern_common.tzst`,
`proton-9.0-*_container_pattern.tzst`, `graphics_driver/*.tzst`,
`dxwrapper/*.tzst`) в репозитории есть.

## DXVK 3.2 (ARM64EC)

`app/src/main/assets/dxwrapper/dxvk-3.2.tzst` (~14 МБ) — единственный
DXVK в APK. Официальный DXVK не содержит ARM64EC, поэтому берём сборку
из `Arihany/WinlatorWCPHub`:

```bash
curl -L -o /tmp/dxvk-arm64ec-3.2.wcp \
  https://github.com/Arihany/WinlatorWCPHub/releases/download/DXVK-ARM64EC/dxvk-arm64ec-3.2.wcp
unzip -o /tmp/dxvk-arm64ec-3.2.wcp -d /tmp/dxvk32   # внутри .tzst
cp /tmp/dxvk32/*.tzst app/src/main/assets/dxwrapper/dxvk-3.2.tzst
```

`Hoi4Installer.applyContainerSettings()` прописывает `version=3.2` в
`dxwrapperConfig` при каждом запуске, поэтому обновлять контейнер вручную
не нужно. Остальные `dxwrapper/*.tzst` — штатные ассеты движка, они остаются
в APK, но для HOI4 не используются: под Proton 10 arm64ec нужны ARM64EC DLL.

## Proton 10

`proton-10-arm64ec` в APK не входит: это контент-пакет `.wcp` на 233 МБ,
который лаунчер скачивает при первом запуске (или ставит из файла):

```
https://github.com/K11MCH1/Winlator101/releases/download/wine_col/proton-10-arm64ec.wcp
sha/size: 233435748 B
```

Пакет распаковывается `ContentsManager` в
`files/contents/Proton/10-arm64ec-0`, контейнер получает
`wineVersion=proton-10-arm64ec-0`, а префикс берётся из `prefixPack.txz`
внутри пакета.

## Драйверы Vulkan

Лежат в `app/src/main/assets/hoi4/drivers/` и попадают в APK:

| Файл | id | Источник |
|---|---|---|
| `turnip26.3.0_T30.tzst` | `turnip26.3.0_T30` | MrPurple666/purple-turnip, T30-toasted (26.3.0-devel, Vulkan 1.4.359) |
| `turnip26.0.0_a8xx.tzst` | `turnip26.0.0_a8xx` | K11MCH1/AdrenoToolsDrivers v26.0.0-rc08, `turnip_a8xx.zip` |
| `turnip26.0.0_R8.tzst` | `turnip26.0.0_R8` | K11MCH1/AdrenoToolsDrivers v26.0.0-rc08, `Turnip_v26.0.0_R8.zip` |

Распаковываются лениво в `files/imagefs/contents/adrenotools/<id>`.

## Проверка после сборки

1. Установить APK, открыть «HOI4».
2. «Установить движок» → распаковка `imagefs.txz` (несколько минут).
3. «Компоненты» → «Скачать Proton 10» (233 МБ) → статус `установлен`.
4. «Установить версию игры» → папка с `hoi4.exe` из своей копии 1.20.1.
5. «Играть» → первый запуск создаёт префикс, затем окно игры.
6. Через 10 с после появления окна — выбор режима управления.
7. «Моды и настройки» → «Выбрать моды» → «Добавить мод» → архив или папка;
   включить мод, выбрать язык/масштаб. Перезапустить игру — выбор применится
   заново (ярлык стартует с `-nolauncher`).

Если игра не стартует: «Компоненты» → драйвер `System` → перезапуск;
затем попробовать `turnip26.3.0_T30`.
