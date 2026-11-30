# Launcher redesign: DLC, driver auto-pick, one-tap setup

Date: 2026-11-30
Status: implemented and verified on device (CPH2747)

## Goals

- S24 Ultra (Adreno 750) must work without the user touching Vulkan settings.
- All game DLC must be available and individually switchable.
- A single button installs everything on a fresh device.
- The main screen must stay minimal; technical controls move behind "Настройки".

## Driver selection

`Hoi4Device` fingerprints `Build.SOC_MODEL`/`HARDWARE`/`DEVICE`/`MODEL` and treats
Adreno 7xx/8xx (SM8550/8650/8750, pineapple, kalama, s928/s938, ...) as devices
where the stock Vulkan driver is not usable under Winlator. `Hoi4Components.selectedDriver`
resolves the preference:

- empty or `auto` → `Hoi4Device.recommendedDriver`: Turnip 26.3 T30 on 7xx/8xx,
  System elsewhere;
- an explicit driver id always wins.

The driver dialog lists "Авто · <resolved driver>" first, then System and the
bundled Turnip builds. `Hoi4Installer.applyContainerSettings` writes the resolved
driver into the container on every launch.

## DLC

The game ships all DLC content but asks Steam which DLC are owned. The launcher
bundles the open-source Goldberg Steam emulator
(`app/src/main/assets/hoi4/goldberg/steam_api64.dll`, 11,431,336 bytes).

Before every launch `Hoi4Dlcs.applySaved`:

1. copies the emulator over `<game>/steam_api64.dll`, keeping Valve's original as
   `steam_api64_o.dll`;
2. writes `<game>/steam_settings/steam_appid.txt` and `configs.app.ini`, where
   `[app::dlcs]` contains only enabled paid DLC (`<steam_id>=<name>`);
3. mirrors disabled DLC into `disabled_dlcs` in `dlc_load.json` (also covers the
   one free DLC that has no Steam id).

`Hoi4Dlcs.list` discovers DLC from `DLC/*/*.dlc` (`id`, `name`, `steam_id`,
`path`). The launcher stores disabled ids in `Hoi4Prefs` (`disabled_dlcs`,
newline-separated). Toggling happens in a multi-choice dialog; "Включить все" /
"Выключить все" are available.

Verified: with one DLC disabled the game log contains exactly one
`Could not find DLC '<name>' in store backend` line instead of 43, and the game
reaches the main menu. With all enabled, zero such lines.

## One-tap setup

`btnPlay` is the only primary action. When engine, Proton, container and a game
version are ready it says "Играть"; otherwise "Установить игру" and runs
`setupAll`: engine image → Proton 10 (download with progress) → container →
game parts (existing `Hoi4Download` service). `smartInstall` skips extra
confirmation dialogs except the metered-network warning.

## Screen

`activity_hoi4_launcher.xml` is a single column:

- header with game icon;
- hero card: version, big status, progress, main button;
- DLC card: count + "Выбрать ДЛС";
- mods card: count + "Выбрать моды";
- "Настройки" toggles the advanced section: engine/container/Wine/driver
  statuses, version list, manual install, game settings, controls, Winlator.

## Verification

- `compileDebugJavaWithJavac`, `testDebugUnitTest`, `assembleDebug` pass.
- Installed APK on CPH2747; UI renders, DLC dialog toggles prefs.
- Forced original `steam_api64.dll`, deleted `steam_settings`, launched: the
  embedded Goldberg DLL and settings were restored automatically.
- Game log after a launch with one disabled DLC: one expected store-backend line.

## Caveats

- The S24 Ultra path was not exercised on hardware (no Adreno device attached);
  Turnip T30 is selected by fingerprint and remains manually overridable.
- Goldberg must match the Steamworks ABI used by the game; upgrade it if a future
  game build changes `steam_api64.dll`.
