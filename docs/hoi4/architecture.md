# HOI4 launcher — архитектура нашего приложения

Основа — форк Winlator CMOD (MIT, `coffincolors/winlator`, ветка `cmod_bionic`).
Код Микки (dex, установщик, UI) не используем. Настройки управления из его APK
(профили `.icp`, container.json, desktop) — можно, это данные.

## Пакеты

Всё наше — в `com.winlator.cmod.hoi4`:

| Класс | Ответственность |
|---|---|
| `Hoi4Game` | Константы: имя контейнера, каталог игры, имена ассетов |
| `Hoi4Prefs` | Настройки лаунчера (SharedPreferences `hoi4_launcher`) |
| `Hoi4Version` | Модель версии: id, name, каталог, exe, размер, дата, `meta.properties` |
| `Hoi4Versions` | Реестр версий в контейнере: список, активная, staging, commit, удаление, ярлык |
| `Hoi4Progress` | Колбэк прогресса копирования/распаковки |
| `Hoi4Archive` | Распаковка ZIP / 7Z / TAR / TAR.GZ / TAR.XZ / TAR.ZST |
| `Hoi4Tree` | Копирование дерева папки, выбранной через SAF |
| `Hoi4Installer` | Установка образа движка, контейнера, профиля, версии; запуск |
| `Hoi4Controls` | Три режима управления + оверлей джойстика + выбор режима |
| `Hoi4Components` | Сборки Wine (Proton 10 / 9) и драйверы Vulkan (Turnip) |
| `Hoi4LauncherActivity` | Наш экран: статус, версии, установка, запуск, настройки |

Движок (Winlator CMOD) остаётся в своих пакетах и вызывается как библиотека.

## Где лежат версии

Внутри контейнера, в его Wine-префиксе:

```
<imagefs>/home/xuser-<id>/.wine/drive_c/Games/HOI4/
  .staging/<id>-<ts>/          # временный каталог установки
  <id>/
    meta.properties            # id, name, exe, installedAt, size, source
    hoi4.exe                   # или подкаталог, путь хранится в meta
    common/ history/ ...
```

- `meta.properties` пишется только после успешной установки — это маркер
  завершённости; `Hoi4Version.isValid()` дополнительно проверяет наличие exe.
- Установка: распаковать/скопировать в `.staging/<id>-<ts>/game`, записать
  `meta.properties`, затем `rename` в `Games/HOI4/<id>` (атомарно в пределах ФС).
- На каждую версию — свой ярлык
  `.../drive_c/users/xuser/Desktop/hoi4-<id>.desktop`; переключение версии —
  это выбор другого ярлыка, без переустановки и без симлинков.
- Активная версия хранится в `Hoi4Prefs.last_version` (id каталога).

## Ярлык версии

`Hoi4Versions.writeShortcut()` пишет `.desktop`:

```
[Desktop Entry]
Name=HOI4 <name>
Exec=env WINEPREFIX=/home/xuser-<id>/.wine wine <абсолютный linux-путь>/hoi4.exe
Type=Application
Icon=hoi4
StartupWMClass=hoi4.exe
container_id=<id>

[Extra Data]
controlsProfile=<profileId>
execArgs=-nolauncher
simTouchScreen=1
screenSize=960x544
...
```

`Exec` намеренно без кавычек: `Shortcut` движка берёт всё после последнего
`wine ` как путь; каталоги версий не содержат пробелов (id санитизируется).
`controlsProfile=0` — для HOI4 кнопочный оверлей отключён; управление
реализовано жестами и джойстиком (`Hoi4Controls`/`TouchpadView`).
`execArgs` движок дописывает к команде запуска; `-nolauncher` пропускает
Paradox Launcher (CEF-приложение, под Wine почти не работает). Игра при этом
сама читает `dlc_load.json` и включённые моды.

## Моды и настройки игры

Всё лежит в префиксе контейнера, а не в каталоге версии, поэтому общее для
всех версий и переживает переустановку версии:

```
.wine/drive_c/users/xuser/Documents/Paradox Interactive/Hearts of Iron IV/
  mod/<name>.mod + <папка мода>/
  dlc_load.json        # {"enabled_mods":["mod/<name>.mod"],"disabled_dlcs":[]}
  settings.txt         # language="l_russian", graphics={ gui_scale=1.000000 ... }
```

- `Hoi4Mods` читает `mod/*.mod` (`name`, `version`, `supported_version`),
  включает/выключает записи в `dlc_load.json`, импортирует `.zip`/`.mod`
  или папку из памяти телефона (`Hoi4Archive`/`Hoi4Tree`; `path=`
  переписывается на `mod/<папка>`).
- `Hoi4GameSettings` правит `language` (верхний уровень) и `gui_scale`
  внутри блока `graphics`, не трогая остальную графику, звук и клавиши.
  Пока игра ни разу не запускалась и `settings.txt` нет, выбор только
  запоминается в `Hoi4Prefs` — файл допишется при следующем запуске.
- Выбор хранится в `Hoi4Prefs`; `Hoi4Installer.launch()` вызывает
  `Hoi4Mods.applySaved()` и `Hoi4GameSettings.applySaved()` **перед каждым
  запуском** — игра перезаписывает эти файлы при выходе, поэтому выбор
  лаунчера применяется заново.

### Локализация

- Новый контейнер получает `game_language=l_russian`, если пользователь ещё
  не выбирал язык; переключатель English/Русский — в «Настройках игры».
  Первый запуск до создания `settings.txt` может пройти на английском:
  выбор дописывается перед следующим запуском.
- Equestria at War содержит полный русский каталог (202 956 ключей) — не
  переводится.
- Automated Research: русский каталог из Workshop-перевода 3824548507
  (52 215 ключей), оставшиеся английские UI-строки исправлены.
- Smart Auto Trade Manager: 92 ключа переведены вручную.
- ACA: Automatic Construction Assistant: 250 ключей
  (`localisation/russian/zsgs_industrial_planner_l_russian.yml`).
- Auto-Queue Construction Expanded: 91 ключ
  (`localisation/russian/AQC_l_russian.yml`). ACA и AQC — альтернативы,
  включать одновременно не нужно.
- Endgame Performance Optimization: панель «Оптимизация производительности»
  и 31 define; русский файл
  (`localisation/russian/zz_optimization_l_russian.yml`), английских строк
  не осталось.
- FPS Map: только `gfx/` и `map/`, UI-текста нет; перевод не требуется.

## Режимы управления

Жесты живут в `TouchpadView.handleHoi4Touch()` (порт поведения мобильной
сборки Микки): одиночный тап — ЛКМ, долгий тап — ПКМ, драг — рамка
выделения, пинч — зум колесом, два пальца — пан, удержание левого края —
пан. `Hoi4Controls.filterTouch()` решает, какие события отдать движку, а
какие заблокировать.

| Режим | Поведение |
|---|---|
| Joystick (0) | Плавающий джойстик справа снизу (124dp, отступ 19% ширины); отклонение > 0.38 по оси шлёт KEY_UP/DOWN/LEFT/RIGHT через XServer; тапы/зум работают |
| Two fingers (1) | Первый палец вне левой зоны 25%; второй палец — нативный пан/зум; не подходящие жесты блокируются |
| Edge hold (2) | Первый палец в левой зоне 25% держится; второй двигает карту; пинч и тапы работают |

Выбор режима — в лаунчере (радиокнопки) или через 10 с после появления
первого окна игры, если режим ещё не выбран; хранится в `Hoi4Prefs`
(`control_mode`). Оверлей цепляется к `FLXServerDisplay` в
`XServerDisplayActivity.setupUI()`; события фильтруются в `dispatchTouchEvent`,
клавиши уходят в `XServer.injectKeyPress/Release`. `Hoi4Controls.apply()`
меняет видимость джойстика только на UI-потоке (вызов приходит из потока
X-сервера).

## Wine

| Сборка | Откуда | Когда |
|---|---|---|
| `proton-10-arm64ec-0` | Контент-пакет `.wcp` (233 МБ), качается лаунчером с GitHub-релиза Winlator101 или ставится из файла | **По умолчанию**: под неё настраивался эталон |
| `proton-9.0-arm64ec` | Уже в образе движка (`imagefs/opt`) | Запасной вариант, если Proton 10 не завёлся |

Идентификатор версии в контейнере — entry name контента, то есть
`proton-10-arm64ec-0` (тип-версия-код). `WineInfo.fromIdentifier` срезает
`-0` и находит каталог `files/contents/Proton/10-arm64ec-0`.

Контейнер для Proton 10 создаётся без отдельного `*_container_pattern.tzst`:
`ContainerManager.extractContainerPatternFile` падает обратно на
`prefixPack.txz` внутри самого `.wcp` — он там есть.

При обновлении движка `ImageFsInstaller.clearRootDir` удаляет всё, кроме
`home`, вместе с `contents/`; Proton 10 после этого нужно поставить заново
(кнопка в «Компонентах»), драйверы распакуются сами из ассетов.

## DXVK

`assets/dxwrapper/dxvk-3.2.tzst` — ARM64EC-сборка DXVK 3.2 из
`Arihany/WinlatorWCPHub` (официальный DXVK arm64ec не содержит). Обычный
DXVK 2.4.1 под Proton 10 arm64ec не грузится: нужны ARM64EC DLL.

- `DefaultVersion.DXVK = "3.2"`, `container.json` и
  `Hoi4Installer.applyContainerSettings()` пишут `dxwrapperConfig version=3.2`.
- `Hoi4Installer.ensureContainer(existing)` и `launch()` применяют настройки
  при каждом запуске — старый контейнер сам переезжает на 3.2.
- Проверка: `system32/d3d11.dll` и `dxgi.dll` в префиксе содержат строку
  `v3.2-arm64ec`; с `DXVK_HUD=1` в углу видно `DXVK v3.2-arm64ec`.
- `arm64ec_input_dlls.tzst` (input DLL от Proton 9) извлекается **только**
  для `proton-9.0-arm64ec`: у Proton 10 свои, более новые копии, и их
  перезапись вешает игру на «Initializing application...».

## Переменные окружения запуска

`Hoi4Game.ENV_VARS` (пустой список отладочных переменных) применяется в
`Hoi4Installer.applyContainerSettings()` через `container.setEnvVars(...)`.
Раньше в контейнере оставались `DXVK_HUD`, `DXVK_LOG_LEVEL=debug`,
`DXVK_LOG_PATH=C:/`, `TU_DEBUG`, `MANGOHUD` — HUD и логи мешали играть.
Настройка сбрасывается при каждом запуске из лаунчера.

## Курсор и оверлей управления

- HOI4 рисует собственную «руку»/стрелку в точке указателя. Для контейнера
  с `extraData.hoi4=1` `XServerDisplayActivity.onUpdateWindowContent()` вызывает
  `setCursorVisible(false)` вместо `true`, поэтому X-курсор не появляется.
- Кнопочный оверлей движка (`InputControlsView`) для HOI4 скрыт:
  `startTouchscreenTimeout()` выставляет `View.GONE` и не запускает
  автоскрытие. Жесты принимает `TouchpadView`, поэтому кнопки не
  перехватывают касания.

## Жесты (`TouchpadView`)

Кнопочный профиль `controls-1.icp` остаётся в ассетах как исторический
артефакт, но для HOI4 не применяется: `Hoi4Installer.launch()` пишет
`controlsProfile=0`, а `InputControlsView` скрыт.

| Жест | Действие |
|---|---|
| Одиночный тап | ЛКМ: выбор провинции/юнита, нажатие кнопок |
| Долгий тап | ПКМ: контекстное меню, отмена приказа |
| Драг одним пальцем | Рамка выделения (ЛКМ с удержанием) |
| Пинч двумя пальцами | Зум карты (колесо мыши) |
| Два пальца в режиме Two fingers | Нативный пан/зум движка |
| Удержание левого края + второй палец | Панорама карты (MMB) в режиме Edge hold |

Порог долгого тапа, slop и шаг зума — константы `HOI4_*` в `TouchpadView`.

## Драйверы Vulkan

Драйвер — это каталог `files/imagefs/contents/adrenotools/<id>` с `meta.json`
и `.so`; движок грузит его через `ADRENOTOOLS_*` (wrapper ICD). В
`container.graphicsDriverConfig` пишется `version=<id>`.

| id | Что это | Файл |
|---|---|---|
| `System` | Штатный драйвер Adreno (по умолчанию) | — |
| `turnip26.3.0_T30` | Turnip 26.3-devel, Vulkan 1.4.359, унифицированный A6xx/A7xx/A8xx (MrPurple T30) | `vulkan.purple.so` |
| `turnip26.0.0_a8xx` | Turnip 26.0, черновик под A8xx | `vulkan.ad08xx.so` |
| `turnip26.0.0_R8` | Turnip 26.0 R8 (KIMCHI) | `vulkan.ad07xx.so` |

Пакеты лежат в `assets/hoi4/drivers/<id>.tzst` и распаковываются лениво, при
выборе. `System` — безопасный дефолт; Turnip нужен, если штатный драйвер даёт
артефакты или низкий FPS.

## Ассеты

`app/src/main/assets/hoi4/`:

| Файл | Что это |
|---|---|
| `container.json` | Шаблон контейнера под наш движок (proton-10-arm64ec, wrapper, DXVK 3.2 arm64ec, FEXCore 2507) |
| `controls-1.icp` | Исторический кнопочный профиль «HOI4 RTS»; для HOI4 не применяется (см. «Жесты») |
| `icon.png` | Иконка ярлыка игры |
| `drivers/*.tzst` | Turnip-драйверы (см. выше) |

Образ движка (`imagefs.txz`) и Wine (`proton-9.0-*.txz`) в репозиторий не
входят (`.gitignore`): их нужно положить в `assets/` из официального релиза
Winlator CMOD перед сборкой. Без них APK соберётся, но установка движка не
сработает. Proton 10 в APK не входит — это отдельная загрузка.

## Правила

- Не тащить код и dex Микки; поведение реализуем сами.
- Управление HOI4 — только жесты и джойстик (`Hoi4Controls`); кнопочный
  профиль `controls-1.icp` не применяется.
- Любую установку — сначала в staging, потом rename.
- Настройки запуска: `simTouchScreen=1`, `inputType=4`, `screenSize=960x544`,
  env из `hoi4-container.json`.
- Точка входа — `Hoi4LauncherActivity` (MAIN/LAUNCHER); `MainActivity` движка
  открывается из нашего экрана кнопкой «Winlator settings».
