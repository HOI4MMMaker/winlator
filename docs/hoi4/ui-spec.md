# HOI4 launcher UI spec (for resource generation)

Package: `com.winlator.cmod.hoi4`
Activity: `Hoi4LauncherActivity`
Theme: `@style/AppTheme.Dark` (already exists in the Winlator CMOD project)
Min SDK 26, target 28, compile 34.

All new resource files must be added under
`/root/hoi4-app/app/src/main/res/`.
Do not modify any existing file. Do not touch Java files.

## Colors — `values/colors_hoi4.xml`

| name | value |
|---|---|
| `hoi4_bg` | `#12161F` |
| `hoi4_card` | `#1E2430` |
| `hoi4_stroke` | `#2E3A4E` |
| `hoi4_text` | `#ECEFF4` |
| `hoi4_text_dim` | `#9AA5B5` |
| `hoi4_accent` | `#5B9BD5` |
| `hoi4_accent_dark` | `#3A6EA5` |
| `hoi4_green` | `#4CAF50` |
| `hoi4_red` | `#E57373` |

## Drawables

`drawable/bg_hoi4_card.xml` — shape rectangle, solid `@color/hoi4_card`,
corners 16dp, stroke 1dp `@color/hoi4_stroke`.

`drawable/bg_hoi4_button.xml` — selector:
- pressed: shape, solid `@color/hoi4_accent_dark`, corners 12dp
- default: shape, solid `@color/hoi4_accent`, corners 12dp

`drawable/bg_hoi4_button_secondary.xml` — selector:
- pressed: shape, solid `#33405A`, corners 12dp, stroke 1dp `@color/hoi4_accent`
- default: shape, solid `#2A3342`, corners 12dp, stroke 1dp `@color/hoi4_stroke`

`drawable/ic_hoi4.xml` — vector 108x108, simple stylized emblem:
dark blue rounded square background `#1B2A44`, a white/steel map-like star or
four-pointed compass in the center `#ECEFF4`, small accent bar `#5B9BD5`.
Keep it simple, valid vector XML.

## Strings — `values/strings_hoi4.xml` (English) and `values-ru/strings_hoi4.xml` (Russian)

Use exactly these keys. English values first, Russian second.

| key | en | ru |
|---|---|---|
| `hoi4_title` | Hearts of Iron IV | Hearts of Iron IV |
| `hoi4_subtitle` | Winlator CMOD launcher | Лаунчер Winlator CMOD |
| `hoi4_status` | Status | Состояние |
| `hoi4_engine` | Engine | Движок |
| `hoi4_container` | Container | Контейнер |
| `hoi4_game` | Game | Игра |
| `hoi4_ready` | ready | готов |
| `hoi4_missing` | not installed | не установлен |
| `hoi4_install_engine` | Install engine | Установить движок |
| `hoi4_engine_installing` | Installing engine components… | Установка компонентов движка… |
| `hoi4_container_creating` | Creating container… | Создание контейнера… |
| `hoi4_profile_installing` | Installing control profile… | Установка профиля управления… |
| `hoi4_install_version` | Install game version | Установить версию игры |
| `hoi4_choose_source` | Where to install from? | Откуда установить? |
| `hoi4_install_archive` | Archive (ZIP/TAR/7Z) | Архив (ZIP/TAR/7Z) |
| `hoi4_install_folder` | Folder with hoi4.exe | Папка с hoi4.exe |
| `hoi4_archive_hint` | ZIP, TAR, TAR.GZ, TAR.XZ, TAR.ZST, 7Z | ZIP, TAR, TAR.GZ, TAR.XZ, TAR.ZST, 7Z |
| `hoi4_play` | Play | Играть |
| `hoi4_launching` | Starting… | Запуск… |
| `hoi4_versions` | Installed versions | Установленные версии |
| `hoi4_no_version` | No game version installed | Версия игры не установлена |
| `hoi4_active` | active | активна |
| `hoi4_set_active` | Use | Выбрать |
| `hoi4_delete` | Delete | Удалить |
| `hoi4_delete_confirm` | Delete version %1$s? | Удалить версию %1$s? |
| `hoi4_cancel` | Cancel | Отмена |
| `hoi4_ok` | OK | ОК |
| `hoi4_controls` | Controls | Управление |
| `hoi4_mode_joystick` | Joystick (arrows) | Джойстик (стрелки) |
| `hoi4_mode_joystick_desc` | Floating joystick, sends arrow keys | Плавающий джойстик, шлёт стрелки |
| `hoi4_mode_two` | Two fingers | Два пальца |
| `hoi4_mode_two_desc` | First finger outside the left 25% | Первый палец вне левой зоны 25% |
| `hoi4_mode_edge` | Edge hold | Удержание края |
| `hoi4_mode_edge_desc` | Hold the left 25% with one finger | Держать левую зону 25% одним пальцем |
| `hoi4_mode_hint` | You can change this at any time. | Можно менять в любой момент. |
| `hoi4_settings` | Settings | Настройки |
| `hoi4_winlator_settings` | Winlator settings | Настройки Winlator |
| `hoi4_install` | Install | Установить |
| `hoi4_installing` | Installing… | Установка… |
| `hoi4_installed` | Installed | Установлено |
| `hoi4_error` | Error: %1$s | Ошибка: %1$s |
| `hoi4_no_space` | Not enough free space | Недостаточно места |
| `hoi4_engine_required` | Install the engine first | Сначала установите движок |
| `hoi4_container_required` | Container is not ready | Контейнер не готов |
| `hoi4_permission_needed` | Storage permission is required | Нужен доступ к хранилищу |
| `hoi4_grant` | Grant | Разрешить |
| `hoi4_chooser_title` | Choose your controls | Выберите управление |
| `hoi4_chooser_subtitle` | Tap a card to select | Нажмите на карточку, чтобы выбрать |
| `hoi4_version_meta` | %1$s · %2$s | %1$s · %2$s |
| `hoi4_unknown` | unknown | неизвестно |
| `hoi4_footer` | HOI4 launcher · Winlator CMOD | Лаунчер HOI4 · Winlator CMOD |

## Layout — `layout/activity_hoi4_launcher.xml`

Root: `ScrollView` id `@+id/scroll`, `match_parent`, background `@color/hoi4_bg`,
`fillViewport=true`, `clipToPadding=false`.

Child: `LinearLayout` id `@+id/llRoot`, vertical, `match_parent`, padding 16dp.

Order and IDs (all `match_parent` width unless noted):

1. Horizontal `LinearLayout` id `@+id/llHeader`, gravity center_vertical, paddingBottom 16dp:
   - `ImageView` id `@+id/ivGameIcon`, 56dp x 56dp, `src="@drawable/ic_hoi4"`,
     `contentDescription="@string/hoi4_title"`.
   - Vertical `LinearLayout`, marginStart 12dp, width 0dp weight 1:
     - `TextView` id `@+id/tvTitle`, text `@string/hoi4_title`, 24sp, bold,
       `@color/hoi4_text`.
     - `TextView` id `@+id/tvSubtitle`, text `@string/hoi4_subtitle`, 13sp,
       `@color/hoi4_text_dim`.

2. Vertical `LinearLayout` id `@+id/cardStatus`, background `@drawable/bg_hoi4_card`,
   padding 16dp, marginBottom 12dp:
   - `TextView` text `@string/hoi4_status`, 16sp bold, `@color/hoi4_text`,
     paddingBottom 8dp.
   - `TextView` id `@+id/tvEngineStatus`, 14sp, `@color/hoi4_text_dim`.
   - `TextView` id `@+id/tvContainerStatus`, 14sp, `@color/hoi4_text_dim`,
     paddingTop 4dp.
   - `TextView` id `@+id/tvGameStatus`, 14sp, `@color/hoi4_text_dim`,
     paddingTop 4dp.
   - `Button` id `@+id/btnEngine`, text `@string/hoi4_install_engine`,
     background `@drawable/bg_hoi4_button`, textColor white, marginTop 12dp,
     visibility gone.
   - `ProgressBar` id `@+id/pbStatus`, style `?android:attr/progressBarStyleHorizontal`,
     max 100, progress 0, marginTop 12dp, visibility gone.
   - `TextView` id `@+id/tvStatus`, 13sp, `@color/hoi4_text_dim`,
     marginTop 8dp, visibility gone.

3. Vertical `LinearLayout` id `@+id/cardGame`, background `@drawable/bg_hoi4_card`,
   padding 16dp, marginBottom 12dp:
   - `TextView` text `@string/hoi4_game`, 16sp bold, `@color/hoi4_text`.
   - `TextView` id `@+id/tvActiveVersion`, text `@string/hoi4_no_version`, 14sp,
     `@color/hoi4_text_dim`, paddingTop 4dp, paddingBottom 12dp.
   - Horizontal `LinearLayout` id `@+id/llGameButtons`:
     - `Button` id `@+id/btnPlay`, text `@string/hoi4_play`, width 0dp weight 1,
       background `@drawable/bg_hoi4_button`, textColor white, enabled false.
     - `Button` id `@+id/btnInstall`, text `@string/hoi4_install_version`,
       width 0dp weight 1, marginStart 8dp,
       background `@drawable/bg_hoi4_button_secondary`, textColor
       `@color/hoi4_text`.
   - `TextView` text `@string/hoi4_versions`, 14sp bold, `@color/hoi4_text`,
     marginTop 16dp, marginBottom 4dp.
   - `LinearLayout` id `@+id/llVersions`, vertical.

4. Vertical `LinearLayout` id `@+id/cardControls`, background
   `@drawable/bg_hoi4_card`, padding 16dp, marginBottom 12dp:
   - `TextView` text `@string/hoi4_controls`, 16sp bold, `@color/hoi4_text`.
   - `RadioGroup` id `@+id/rgControls`, vertical, marginTop 8dp:
     - `RadioButton` id `@+id/rbJoystick`, text `@string/hoi4_mode_joystick`,
       textColor `@color/hoi4_text`, 15sp.
     - `RadioButton` id `@+id/rbTwoFingers`, text `@string/hoi4_mode_two`,
       textColor `@color/hoi4_text`, 15sp.
     - `RadioButton` id `@+id/rbEdge`, text `@string/hoi4_mode_edge`,
       textColor `@color/hoi4_text`, 15sp.
   - `TextView` id `@+id/tvModeHint`, text `@string/hoi4_mode_hint`, 12sp,
     `@color/hoi4_text_dim`, paddingTop 4dp.

5. Vertical `LinearLayout` id `@+id/cardSettings`, background
   `@drawable/bg_hoi4_card`, padding 16dp, marginBottom 12dp:
   - `TextView` text `@string/hoi4_settings`, 16sp bold, `@color/hoi4_text`.
   - `Button` id `@+id/btnWinlator`, text `@string/hoi4_winlator_settings`,
     marginTop 8dp, background `@drawable/bg_hoi4_button_secondary`,
     textColor `@color/hoi4_text`.

6. `TextView` id `@+id/tvFooter`, text `@string/hoi4_footer`, 11sp,
   `@color/hoi4_text_dim`, gravity center, paddingTop 8dp, paddingBottom 16dp.

Use `android:paddingStart`/`paddingEnd` and `layout_marginStart`/`layout_marginEnd`
where relevant (API 17+). No hardcoded strings except the section headers that
already have string resources. Buttons must have `android:minHeight="48dp"`.

## Mods card — `@+id/cardMods` (between the game and controls cards)

Vertical `LinearLayout`, background `@drawable/bg_hoi4_card`, padding 16dp,
marginBottom 12dp:

- `TextView` text `@string/hoi4_mods`, 16sp bold, `@color/hoi4_text`.
- `TextView` id `@+id/tvModsStatus`, 14sp, `@color/hoi4_text_dim`, paddingTop 8dp
  — «Моды: N · включено: M» или «Моды не установлены».
- `Button` id `@+id/btnMods`, text `@string/hoi4_choose_mods`, secondary style,
  minHeight 44dp, marginTop 8dp — открывает список с чекбоксами; нейтральная
  кнопка «Добавить мод» предлагает архив (`OpenDocument`, `*/*`) или папку
  (`OpenDocumentTree`).
- `TextView` id `@+id/tvSettingsStatus`, 14sp dim, paddingTop 12dp —
  «English · UI 100%».
- `Button` id `@+id/btnGameSettings`, text `@string/hoi4_game_settings`,
  secondary style — язык (English/Русский), масштаб UI (100–200%),
  сброс `settings.txt`.
- `TextView` id `@+id/tvModsHint`, text `@string/hoi4_mods_hint`, 12sp dim.

Card is disabled until the container exists. Mods and settings are re-applied
by `Hoi4Installer.launch()` before every start.
