# Скачивание игры и модов с GitHub — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Лаунчер сам скачивает игру HOI4 1.20.1 и моды (Equestria at War, Automated Research, Smart Auto Trade Manager, Better Zoom Performance, Endgame Performance Optimization, FPS Map, ACA, Auto-Queue Construction Expanded) с GitHub, проверяет SHA-256, распаковывает и устанавливает без ручных шагов.

**Architecture:** Манифест и части архива лежат в публичном GitHub-релизе. `Hoi4PartDownloader` качает части с Range-докачкой и проверкой хеша; `Hoi4Download` — синглтон-оркестратор состояний, `Hoi4DownloadService` — foreground-уведомление. Распаковка — `SequenceInputStream` → `ZstdInputStream` → `TarArchiveInputStream` в staging, затем существующий `Hoi4Versions.commit`. Моды ставятся через существующий `Hoi4Mods.importMod`.

**Tech Stack:** Java 17, Android minSdk 26 / targetSdk 28, OkHttp 4.9.3, zstd-jni 1.5.2-3, commons-compress 1.20, org.json, JUnit 4 + MockWebServer (только тесты).

**Spec:** `docs/superpowers/specs/2026-11-28-game-download-design.md`

## Global Constraints

- Сборка: `JAVA_HOME=/nix/store/sg272vpcs6fn72nm4qjbglwp72vqg4x8-openjdk-17.0.21.0.3+1 ./gradlew assembleDebug`.
- Новых runtime-зависимостей не добавлять; тестовые — можно.
- Все URL только `https`; имена файлов только `[A-Za-z0-9._-]+`; `sha256` — 64 hex.
- Манифест читается не больше 1 МиБ; части — не больше 2 ГиБ каждая.
- Строки UI — и в `values/strings_hoi4.xml`, и в `values-ru/strings_hoi4.xml`.
- Секретов и токенов в репозитории нет; публикация — через `gh auth login`.
- Репозиторий по умолчанию — `HOI4MMMaker/HOI5MMMakit`; если имя другое, меняются
  только `Hoi4Game.MANIFEST_URL`/`MODS_URL` и аргумент скриптов.
- Существующие пути импорта (SAF-архив, папка) не ломать.
- После каждой задачи — `git add` только своих файлов и коммит.

## Review Focus

- **Докачка после смерти процесса:** `.part` может быть неполным или битым; нельзя дописывать в файл, который не сходится по хешу. Тест — в Task 2.
- **Редирект GitHub на `objects.githubusercontent.com`:** Range-заголовок должен пережить 302, иначе докачка начнётся с нуля. Тест — в Task 2.
- **Нехватка места:** формула должна учитывать уже скачанные части и распакованный размер; ошибка — до начала загрузки. Тест — в Task 4 (чистая функция `Hoi4Download.requiredFree`).
- **Отмена во время распаковки:** staging удаляется, части остаются. Проверка — в Task 3/8.
- **Мод с вложенным `descriptor.mod`:** `Hoi4Mods.installExtracted` уже ищет до 3 уровней; проверить на EaW (`equestria.mod` + `equestria/` в корне) — Task 6/8.
- **Activity пересоздана во время загрузки:** прогресс берётся из синглтона, диалог не плодится. Проверка — Task 5/8.

---

### Task 1: Манифест и его валидация

**Files:**
- Create: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Manifest.java`
- Create: `app/src/test/java/com/winlator/cmod/hoi4/Hoi4ManifestTest.java`
- Modify: `app/build.gradle` (test-зависимости)

**Interfaces:**
- Produces:
  - `Hoi4Manifest.Game { String version; String format; long archiveSize; long installedSize; List<Part> parts; }`
  - `Hoi4Manifest.ModEntry { String id, name, version, supported, file, sha256, url; long size, installedSize; List<Part> parts; }`
  - `Hoi4Manifest.Part { String name, sha256, url; long size; }`
  - `static Game parseGame(String json) throws IOException`
  - `static List<ModEntry> parseMods(String json) throws IOException`
  - `static final int MAX_BYTES = 1024 * 1024`

- [ ] **Step 1: Добавить тестовые зависимости**

В `app/build.gradle` в блок `dependencies`:

```gradle
testImplementation 'junit:junit:4.13.2'
testImplementation 'org.json:json:20231013'
testImplementation 'com.squareup.okhttp3:mockwebserver:4.9.3'
```

- [ ] **Step 2: Написать падающие тесты**

`Hoi4ManifestTest`:

```java
public class Hoi4ManifestTest {
    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test public void parsesValidGame() throws Exception {
        Hoi4Manifest.Game game = Hoi4Manifest.parseGame(gameJson("v1.20.1", SHA));
        assertEquals("1.20.1", game.version);
        assertEquals(10, game.archiveSize);
        assertEquals(2, game.parts.size());
    }

    @Test(expected = IOException.class) public void rejectsPartSumMismatch() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("\"archiveSize\":10", "\"archiveSize\":11"));
    }

    @Test(expected = IOException.class) public void rejectsBadSha() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", "xyz"));
    }

    @Test(expected = IOException.class) public void rejectsHttpUrl() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("https://", "http://"));
    }

    @Test(expected = IOException.class) public void rejectsTraversalName() throws Exception {
        Hoi4Manifest.parseGame(gameJson("v1", SHA).replace("game.tar.zst.part00", "../evil"));
    }

    @Test public void parsesModsWithFile() throws Exception {
        List<Hoi4Manifest.ModEntry> mods = Hoi4Manifest.parseMods(modsJson());
        assertEquals(1, mods.size());
        assertEquals("equestria.zip", mods.get(0).file);
        assertEquals(5, mods.get(0).size);
    }

    @Test(expected = IOException.class) public void rejectsModWithoutFile() throws Exception {
        Hoi4Manifest.parseMods(modsJson().replace("\"file\":\"equestria.zip\",", ""));
    }
}
```

Вспомогательные `gameJson`/`modsJson` строят JSON строками; части по 5 байт, `archiveSize = 10`, у мода `size = 5`, `installedSize = 20`.

- [ ] **Step 3: Запустить тесты — должны упасть**

Run: `JAVA_HOME=/nix/store/sg272vpcs6fn72nm4qjbglwp72vqg4x8-openjdk-17.0.21.0.3+1 ./gradlew testDebugUnitTest --tests "com.winlator.cmod.hoi4.Hoi4ManifestTest"`
Expected: FAIL — `Hoi4Manifest` не существует.

- [ ] **Step 4: Реализовать `Hoi4Manifest`**

Парсинг через `org.json.JSONObject`. Проверки:
`schema == 1`, `game == "hoi4"`, `format == "tar.zst"`, `parts` не пуст,
`size > 0`, `sha256` regex `[0-9a-f]{64}`, `url` начинается с `https://`,
`name`/`file` regex `[A-Za-z0-9._-]+`, `sum(parts.size) == archiveSize`
(для мода — `sum(parts.size) == size`, если `parts` есть).
`parseMods` дополнительно требует `id` regex `[a-z0-9_-]+` и `file` с
разрешённым расширением (`.zip`, `.7z`, `.tar`, `.tar.gz`, `.tar.zst`).
Исключения — `IOException` с понятным текстом.

- [ ] **Step 5: Запустить тесты — должны пройти**

Run: та же команда.
Expected: `BUILD SUCCESSFUL`, 7 tests passed.

- [ ] **Step 6: Коммит**

```bash
git add app/build.gradle app/src/main/java/com/winlator/cmod/hoi4/Hoi4Manifest.java app/src/test/java/com/winlator/cmod/hoi4/Hoi4ManifestTest.java
git commit -m "Add validated GitHub manifest model for game and mods"
```

---

### Task 2: Докачиваемый загрузчик частей

**Files:**
- Create: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4PartDownloader.java`
- Create: `app/src/test/java/com/winlator/cmod/hoi4/Hoi4PartDownloaderTest.java`

**Interfaces:**
- Consumes: `Hoi4Manifest.Part`.
- Produces:
  - `Hoi4PartDownloader(OkHttpClient client)`
  - `List<File> download(List<Hoi4Manifest.Part> parts, File dir, AtomicBoolean cancelled, Progress progress) throws IOException`
  - `interface Progress { void onProgress(long done, long total, long bytesPerSecond, String message); }`
  - Файлы результата — `new File(dir, part.name)`; временные — `<name>.part`.

- [ ] **Step 1: Написать падающие тесты**

`Hoi4PartDownloaderTest` на MockWebServer:

```java
@Test public void downloadsPartsAndVerifiesSha() throws Exception
@Test public void resumesPartialWithRange() throws Exception
@Test public void restartsWhenServerIgnoresRange() throws Exception
@Test public void retriesOnceOnBadHashThenFails() throws Exception
@Test public void followsRedirectAndKeepsRange() throws Exception
@Test public void cancelStopsDownload() throws Exception
```

Ключевые проверки:
- после успеха в каталоге лежат только финальные имена, содержимое совпадает;
- при `.part` на 3 байта сервер получает `Range: bytes=3-`;
- ответ `200` вместо `206` — файл перезаписывается целиком;
- битый хеш: ровно два запроса, затем `IOException`, файл удалён;
- 302 на `/real` — второй запрос тоже с `Range`;
- отмена во время медленного ответа — `IOException`/`InterruptedIOException`, `.part` остаётся.

- [ ] **Step 2: Запустить — упадут**

Run: `... ./gradlew testDebugUnitTest --tests "com.winlator.cmod.hoi4.Hoi4PartDownloaderTest"`
Expected: FAIL — класса нет.

- [ ] **Step 3: Реализовать загрузчик**

Правила:
- финальный файл есть и размер+sha совпали — пропустить;
- `.part` есть: `size < part.size` → `Range: bytes=<size>-`; `206` — дописать;
  `200` — обнулить; `416` — удалить и один раз повторить;
- `.part` больше ожидаемого — удалить;
- писать буфером 256 КБ, `fd.sync()` в конце;
- после завершения — SHA-256 всего файла; не совпал — удалить и один раз
  повторить, потом `IOException`;
- `cancelled` проверять в цикле чтения и вызывать `call.cancel()`;
- прогресс: `done` — сумма завершённых частей + байты текущего файла;
  скорость — EMA за 2 с.

- [ ] **Step 4: Запустить — должны пройти**

Run: та же команда. Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/com/winlator/cmod/hoi4/Hoi4PartDownloader.java app/src/test/java/com/winlator/cmod/hoi4/Hoi4PartDownloaderTest.java
git commit -m "Add resumable SHA-256 verified part downloader"
```

---

### Task 3: Распаковка tar.zst из частей

**Files:**
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Archive.java`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Installer.java`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Versions.java`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4LauncherActivity.java`
- Create: `app/src/test/java/com/winlator/cmod/hoi4/Hoi4ArchiveTarTest.java`

**Interfaces:**
- Produces:
  - `Hoi4Archive.extractTarZst(InputStream raw, long sourceSize, File destination, Hoi4Progress progress, String label) throws IOException`
  - `Hoi4Version Hoi4Installer.installVersionFromParts(Context context, Container container, List<File> parts, long archiveSize, String versionName, Progress progress) throws IOException` — синхронный.
  - `Hoi4Installer.openParts(List<File> parts) -> InputStream` (package-private).
  - `void Hoi4Versions.cleanupStaging(long olderThanMs)` — удаляет подкаталоги
    `.staging/*`, изменённые раньше порога.

- [ ] **Step 1: Написать падающий тест на tar**

Тест создаёт `TarArchiveOutputStream` в `ByteArrayOutputStream` с двумя
файлами (`hoi4.exe`, `data/a.txt`), оборачивает в `TarArchiveInputStream`
и зовёт package-private `Hoi4Archive.extractTar(...)` (сделать его
package-private). Проверки: файлы на месте, содержимое совпадает, запись
`../evil` отклоняется `IOException`, счётчик байт больше нуля.

- [ ] **Step 2: Запустить — упадёт**

Run: `... ./gradlew testDebugUnitTest --tests "com.winlator.cmod.hoi4.Hoi4ArchiveTarTest"`
Expected: FAIL — `extractTar` private.

- [ ] **Step 3: Реализовать**

`extractTarZst` повторяет ветку `TAR_ZST` из `extract`, но принимает готовый
`InputStream`; `CountingInputStream` уже есть в классе. `openParts` —
`SequenceInputStream` по `FileInputStream` (enumeration), закрывается
вызывающим. `installVersionFromParts`:
1. проверка `freeBytes(container.getRootDir()) >= MIN_FREE_BYTES` (полный
   расчёт места делает `Hoi4Download` до старта загрузки);
2. `versions.createStaging(versions.uniqueId(versionName))`, `staging/game`;
3. `extractTarZst(openParts(parts), archiveSize, game, throttle, versionName)`;
4. `versions.commit(...)`; при ошибке — `FileUtils.delete(staging)`.

Дополнительно: `Hoi4Versions.cleanupStaging(3_600_000)` удаляет старые
`.staging/*` (кроме активной установки) и вызывается в
`Hoi4LauncherActivity.refresh()` в фоновом потоке, если контейнер уже есть.

- [ ] **Step 4: Запустить — пройдёт**

Run: та же команда. Expected: PASS.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/com/winlator/cmod/hoi4/Hoi4Archive.java app/src/main/java/com/winlator/cmod/hoi4/Hoi4Installer.java app/src/test/java/com/winlator/cmod/hoi4/Hoi4ArchiveTarTest.java
git commit -m "Extract tar.zst game archives from downloaded parts"
```

---

### Task 4: Синглтон загрузки и foreground-сервис

**Files:**
- Create: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Download.java`
- Create: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4DownloadService.java`
- Create: `app/src/test/java/com/winlator/cmod/hoi4/Hoi4DownloadTest.java`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Game.java`

**Interfaces:**
- Produces:
  - `Hoi4Game.MANIFEST_URL = "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/latest/download/manifest.json"`
  - `Hoi4Game.MODS_URL = "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/latest/download/mods.json"`
  - `Hoi4Download.get()`
  - `void startGame(Context context, Container container, Hoi4Manifest.Game game)`
  - `void startMod(Context context, Container container, Hoi4Manifest.ModEntry mod)`
  - `void cancel(boolean deleteParts)`
  - `Status getStatus()`, `void addListener(Listener)`, `void removeListener(Listener)`
  - `enum State { IDLE, MANIFEST, DOWNLOADING, VERIFYING, EXTRACTING, DONE, ALREADY_INSTALLED, ERROR, CANCELLED }`
  - `Status { State state; int percent; long doneBytes, totalBytes, bytesPerSecond; String message; String error; String versionId; boolean mod; }`
  - `static long requiredFree(long archiveSize, long alreadyOnDisk, long installedSize)`
  - `Hoi4DownloadService.start(Context)`, `stop(Context)`

- [ ] **Step 1: Тест на формулу места (чистая функция)**

В `Hoi4ManifestTest` или отдельном `Hoi4DownloadTest`:

```java
@Test public void requiredFreeCountsRemainingAndInstalled() {
    assertEquals(500 + 500 + Hoi4Download.MARGIN_BYTES,
            Hoi4Download.requiredFree(600, 100, 500));
}
@Test public void requiredFreeNeverNegative() {
    assertEquals(500 + Hoi4Download.MARGIN_BYTES,
            Hoi4Download.requiredFree(600, 900, 500));
}
```

`MARGIN_BYTES = 512L * 1024 * 1024`.

- [ ] **Step 2: Запустить — упадёт**

Run: `... ./gradlew testDebugUnitTest --tests "com.winlator.cmod.hoi4.Hoi4DownloadTest"`

- [ ] **Step 3: Реализовать синглтон**

- `startGame`: сразу `DOWNLOADING` (манифест уже передан activity), проверка
  уже установленной версии через
  `new Hoi4Versions(context, container).list()` по `getName().equals(game.version)`
  → `ALREADY_INSTALLED`; подсчёт `alreadyOnDisk` по финальным частям и
  `.part`; проверка `Hoi4Installer.freeBytes(root) >= requiredFree(...)`;
  каталог `filesDir/downloads/<version>/`; `Hoi4PartDownloader`;
  `EXTRACTING` → `Hoi4Installer.installVersionFromParts`; удаление частей;
  `DONE` с `versionId`. Перед стартом удалить каталоги других версий в
  `filesDir/downloads/` (части старой версии).
- `startMod`: каталог `filesDir/downloads/mods/<id>/`; скачивание одного файла
  (обёрнуть в один `Part`), проверка sha, `EXTRACTING` →
  `Hoi4Mods.importMod(context, container, Uri.fromFile(file), mod.file, progress)`,
  затем `Hoi4Mods.writeEnabled` с текущими + новый entry и
  `prefs.setEnabledMods`; `DONE`.
- Слушатели — на main handler; ошибки — `ERROR` с текстом.
- `cancel(deleteParts)`: `AtomicBoolean` + `Call.cancel()`; при
  `deleteParts` — удалить каталог загрузки.

- [ ] **Step 4: Реализовать сервис**

`Hoi4DownloadService`:
- `onCreate`: канал `hoi4_download`, `startForeground` с «Подготовка…»;
- `onStartCommand`: подписаться на `Hoi4Download`, обновлять уведомление
  (проценты, МБ/с, ETA), action `CANCEL` → `Hoi4Download.get().cancel(false)`;
  на `DONE`/`ERROR`/`CANCELLED`/`IDLE` — `stopForeground(true)` + `stopSelf`;
- `onDestroy`: снять listener и wake lock;
- partial wake lock на время работы.
- В манифест: `<uses-permission android:name="android.permission.WAKE_LOCK"/>` и
  `<service android:name=".hoi4.Hoi4DownloadService" android:exported="false" android:foregroundServiceType="dataSync"/>`.

- [ ] **Step 5: Запустить тесты и сборку**

Run: `... ./gradlew testDebugUnitTest assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Коммит**

```bash
git add app/src/main/java/com/winlator/cmod/hoi4/Hoi4Download.java app/src/main/java/com/winlator/cmod/hoi4/Hoi4DownloadService.java app/src/main/java/com/winlator/cmod/hoi4/Hoi4Game.java app/src/main/AndroidManifest.xml app/src/test/java/com/winlator/cmod/hoi4/Hoi4DownloadTest.java
git commit -m "Add background game and mod download orchestration"
```

---

### Task 5: UI скачивания игры

**Files:**
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4LauncherActivity.java`
- Modify: `app/src/main/res/values/strings_hoi4.xml`
- Modify: `app/src/main/res/values-ru/strings_hoi4.xml`

**Interfaces:**
- Consumes: `Hoi4Manifest.parseGame`, `Hoi4Download`.
- Produces: `chooseSource()` с тремя пунктами; `startGameDownload()`.

- [ ] **Step 1: Строки**

Добавить в оба файла:

```xml
<string name="hoi4_install_download">Скачать с сервера</string>
<string name="hoi4_download_manifest">Получение списка файлов…</string>
<string name="hoi4_download_confirm">Скачать игру %1$s?\nАрхив: %2$s\nСвободно: %3$s</string>
<string name="hoi4_download_metered">Мобильная сеть. Скачать ~%1$s?</string>
<string name="hoi4_download_progress">Скачано %1$d%% · %2$s/с</string>
<string name="hoi4_download_extracting">Распаковка…</string>
<string name="hoi4_download_already">Версия %1$s уже установлена</string>
<string name="hoi4_download_cancel_title">Отменить загрузку?</string>
<string name="hoi4_download_cancel_keep">Оставить части для докачки</string>
<string name="hoi4_download_cancel_delete">Отменить и удалить</string>
<string name="hoi4_download_failed">Не удалось скачать игру: %1$s</string>
```

(в `values-ru` — русские тексты; в `values` — английские).

- [ ] **Step 2: Переделать `chooseSource()`**

Три пункта: «Скачать с сервера», «Архив (ZIP/TAR/7Z)», «Папка с hoi4.exe».
Первый вызывает `startGameDownload()`.

- [ ] **Step 3: Реализовать `startGameDownload()`**

1. Проверить engine/wine/container как в `startInstall`; при отсутствии
   контейнера — `Hoi4Installer.ensureContainer`.
2. `setBusy(true, getString(R.string.hoi4_download_manifest), -1)`; в фоновом
   потоке скачать `Hoi4Game.MANIFEST_URL` через OkHttp (лимит 1 МиБ),
   `Hoi4Manifest.parseGame`.
3. На UI: если `Hoi4Versions.list()` содержит `game.version` — диалог
   «Версия уже установлена» с кнопкой «Играть» (вызвать `play()`), выход.
4. Проверить место (`Hoi4Installer.freeBytes`), при нехватке — `showError`.
5. Если `ConnectivityManager.isActiveNetworkMetered()` — диалог
   «Мобильная сеть…» с «Продолжить/Отмена».
6. Подтверждение с размером архива и свободным местом; по «Скачать»:
   `Hoi4DownloadService.start(this)` → `Hoi4Download.get().startGame(this, container, game)`
   → показать `AlertDialog` прогресса (message обновляется listener-ом,
   negative «Отмена» → диалог с «Оставить части» / «Отменить и удалить»).
7. На `DONE` — `prefs.setLastVersion(status.versionId)`, `refresh()`, toast;
   на `ERROR` — `showError`.
8. В `onDestroy`/`onStop` — `removeListener`; при пересоздании activity
   подписаться заново и показать прогресс, если состояние не терминальное.

- [ ] **Step 4: Собрать и проверить вручную на телефоне**

Run: `... ./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk`
Проверить: меню из трёх пунктов, подтверждение с размерами, прогресс,
отмена, повторный вход в лаунчер во время загрузки.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/com/winlator/cmod/hoi4/Hoi4LauncherActivity.java app/src/main/res/values/strings_hoi4.xml app/src/main/res/values-ru/strings_hoi4.xml
git commit -m "Add download-from-server flow to the launcher"
```

---

### Task 6: Моды с сервера

**Files:**
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4LauncherActivity.java`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Download.java`
- Modify: `app/src/main/java/com/winlator/cmod/hoi4/Hoi4Manifest.java`
- Modify: `app/src/main/res/values/strings_hoi4.xml`
- Modify: `app/src/main/res/values-ru/strings_hoi4.xml`

**Interfaces:**
- Consumes: `Hoi4Manifest.parseMods`, `Hoi4Download.startMod`.
- Produces: `showServerMods()`, `downloadMod(Hoi4Manifest.ModEntry)`, `ModEntry.description`.

- [ ] **Step 1: Строки**

```xml
<string name="hoi4_mods_download">Скачать моды…</string>
<string name="hoi4_mods_server_title">Моды на сервере</string>
<string name="hoi4_mods_server_loading">Загрузка списка…</string>
<string name="hoi4_mods_server_failed">Не удалось получить список модов</string>
<string name="hoi4_mod_available">Доступен</string>
<string name="hoi4_mod_installed">Установлен</string>
<string name="hoi4_mod_download_confirm">Скачать «%1$s» %2$s?</string>
<string name="hoi4_mod_downloading">Скачивание мода…</string>
<string name="hoi4_mod_installed_toast">Мод «%1$s» установлен и включён</string>
```

- [ ] **Step 2: Расширить `addMod()`**

Три пункта: «Скачать моды…», «Из архива», «Из папки». `chooseMods()` при
пустом списке зовёт `addMod()` (уже так), нейтральная кнопка — `addMod()`.

- [ ] **Step 3: `showServerMods()`**

1. В фоне скачать `Hoi4Game.MODS_URL`, `Hoi4Manifest.parseMods`.
2. Список: `name (version)`; второй строкой — `description` (если есть),
   третьей — `размер · Установлен/Доступен`. Установленные — по совпадению
   `Hoi4Mods.Mod.name` с `entry.name`.
3. Тап по доступному — подтверждение размера, проверка места
   (`requiredFree(mod.size, 0, mod.installedSize)`), `Hoi4Download.startMod`.
4. Прогресс — тот же диалог, что у игры (вынести общий `showDownloadProgress`).
5. На `DONE` — `refresh()`, toast.

- [ ] **Step 4: Собрать, проверить список и установку модов**

Проверить в списке описания и установку: EaW (1.43 ГиБ, можно прервать после
5% и проверить докачку), Automated Research, Smart Auto Trade, Better Zoom,
ACA и AQC Expanded. ACA и AQC — альтернативы; включать оба сразу не нужно.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/com/winlator/cmod/hoi4/Hoi4LauncherActivity.java app/src/main/java/com/winlator/cmod/hoi4/Hoi4Download.java app/src/main/res/values/strings_hoi4.xml app/src/main/res/values-ru/strings_hoi4.xml
git commit -m "Add server mod list and one-tap mod installation"
```

---

### Task 6b: Русская локализация модов

**Files:**
- Create: `/home/js1b/hoi4-data/mods/automated-research/` (копия Workshop 3824039649) + `localisation/russian/*.yml`
- Create: `/home/js1b/hoi4-data/mods/automatic-construction-assistant/` (копия Workshop 3789876653) + `localisation/russian/zsgs_industrial_planner_l_russian.yml`
- Create: `/home/js1b/hoi4-data/mods/auto-queue-construction-expanded/` (копия Workshop 3806203037) + `localisation/russian/AQC_l_russian.yml`
- Create: `/home/js1b/hoi4-data/mods/better-zoom-performance/` (копия Workshop 3692989401, defines под 1.20)
- Create: `/home/js1b/hoi4-data/mods/endgame-performance-optimization/` (копия Workshop 3756605175, defines под 1.20) + `localisation/russian/zz_optimization_l_russian.yml`
- Modify: `/home/js1b/hoi4-data/mods/smart-auto-trade-manager/localisation/russian/stm_trade_l_russian.yml`
- Modify: `docs/hoi4/architecture.md`

**Interfaces:**
- Потребляет: исходные моды (Workshop / GitHub).
- Производит: локализованные каталоги модов для `hoi4-mods.sh` (Task 7).

**Проверка существующего:**
- EaW (`localisation/russian`, 202 956 ключей) уже полный — не трогать, архив с GitHub его содержит.
- SATM: переведён полностью, 92 ключа, английских значений не осталось.
- Automated Research: русский каталог взят из Workshop-перевода 3824548507 (52 215 ключей), английские UI-остатки исправлены.
- ACA: 250 ключей, перевод готов; AQC Expanded: 91 ключ, перевод готов.
- Better Zoom Performance: UI-текста нет, только defines; русский файл не нужен.
- Endgame Performance Optimization: 31 define для процессора и панель
  «Оптимизация производительности»; русский файл готов.
- FPS Map: только `gfx/` и `map/`, UI-текста нет; версия для 1.20 уже
  в Workshop 3828926440, перевод не нужен.

- [ ] **Step 1: Скопировать Automated Research**

```bash
cp -a /home/js1b/.steam/steam/steamapps/workshop/content/394360/3824039649 \
      /home/js1b/hoi4-data/mods/automated-research
```

- [ ] **Step 2: Перевести Automated Research**

Создать `localisation/russian/` с файлами `rq_data_l_russian.yml`,
`rq_queue_l_russian.yml`, `rq_mio_pp_l_russian.yml`, `rq_replace_l_russian.yml`.
Правила:
- заголовок `l_russian:`, UTF-8 BOM, как в оригинале;
- переводить только человекочитаемые значения; ключи со ссылками
  (`GFX_...`, `[...]`, `$...$`) копировать без изменений;
- сохранять `§Y`, `§!`, `\n`, `[?var]`, `$VAR$`;
- `rq_b<N>_NAME` → «Сохранённые очереди N», `rq_b<N>_DESC` → «Здесь хранятся
  сохранённые очереди.»;
- имена собственные и названия техов, приходящие через `$...$`, не переводить;
- в UI-строках не должно остаться английских слов (кроме имён собственных).

- [ ] **Step 3: Перевести Smart Auto Trade Manager**

Заменить английские значения в `stm_trade_l_russian.yml` на русские, ключи и
форматирование сохранить. Термины: «фабрика», «ресурс», «поставщик»,
«торговое соглашение», «коллаборационистское правительство», «марионетка».

- [ ] **Step 3a: Перевести ACA и AQC Expanded**

ACA: `localisation/russian/zsgs_industrial_planner_l_russian.yml` — 250 ключей,
сохранить `§G`, `[?var]`, `[Get...]`, `$...$`, `\n`. Термины: «линия
строительства», «гражданская фабрика», «военная фабрика», «инфраструктура»,
«слот строительства», «планировщик», «штат», «окупаемость».
AQC Expanded: `localisation/russian/AQC_l_russian.yml` — 91 ключ, те же
правила; числа в `build_queue_*` выводить через «× [N]», чтобы не ломать
склонение.

- [ ] **Step 4: Проверить полноту**

```bash
for m in automated-research smart-auto-trade-manager automatic-construction-assistant auto-queue-construction-expanded; do
  diff <(grep -rhoE '^\s*[A-Za-z0-9_.]+:' /home/js1b/hoi4-data/mods/$m/localisation/english | sed 's/[: ]//g' | sort -u) \
       <(grep -rhoE '^\s*[A-Za-z0-9_.]+:' /home/js1b/hoi4-data/mods/$m/localisation/russian | sed 's/[: ]//g' | sort -u)
done
```

Ожидается пустой вывод (для EaW — только `l_english`).

- [ ] **Step 5: Проверить в игре**

Выставить `language=l_russian` в `settings.txt`, запустить игру, открыть
торговлю и очередь исследований; в `logs/error.log` не должно быть
`Missing localisation` для `stm_*` и `RQ_*`. Скриншоты — в отчёт.

- [ ] **Step 6: Язык по умолчанию**

При первой установке контейнера лаунчер выставляет
`prefs.setGameLanguage(LANGUAGE_RU)`, если пользователь ещё не выбирал язык.
Переключатель English/Русский в «Настройках игры» остаётся.

- [ ] **Step 7: Коммит**

```bash
git add docs/hoi4/architecture.md
git commit -m "Localize distributed mods into Russian"
```

---

### Task 7: Публикация архива и модов

**Files:**
- Create: `tools/hoi4-pack.sh`
- Create: `tools/hoi4-mods.sh`
- Modify: `docs/hoi4/architecture.md`

**Interfaces:**
- `hoi4-pack.sh <game-dir-on-device> <version> <repo> <installed-size>` → `dist/<version>/game.tar.zst.partNN`, `manifest.json`.
- `hoi4-mods.sh <release-tag> <repo>` → `dist/mods/mods.json`, `automated-research.tar.zst`, загрузка в релиз.

- [ ] **Step 1: Написать `hoi4-pack.sh`**

```bash
#!/usr/bin/env bash
set -euo pipefail
GAME=${1:?game dir}; VERSION=${2:?version}; REPO=${3:?owner/repo}; INSTALLED=${4:?installed bytes}
OUT=dist/$VERSION; mkdir -p "$OUT"
adb exec-out su -c "tar -C '$GAME' -cf - \
  --exclude=./wiki --exclude=./launcher-installer-linux_2024.14 \
  --exclude=./previewer_assets --exclude=./crash_reporter ." \
  | zstd -15 -T0 > "$OUT/game.tar.zst"
zstd -t "$OUT/game.tar.zst"
split -b 1900M -d -a 2 "$OUT/game.tar.zst" "$OUT/game.tar.zst.part"
rm "$OUT/game.tar.zst"
# sha256 + manifest.json через jq (archiveSize = сумма частей, installedSize=$INSTALLED)
gh release create "v$VERSION" --repo "$REPO" --title "HOI4 $VERSION" --notes "Game data"
gh release upload "v$VERSION" "$OUT"/* --repo "$REPO"
```

`manifest.json` собирается из списка частей: `name`, `size`, `sha256`, `url`
(`https://github.com/$REPO/releases/download/v$VERSION/<name>`), плюс
`archiveSize`, `installedSize` (аргумент `$INSTALLED`), `format`.
APK кладётся в тот же релиз: `gh release upload "v$VERSION"
app/build/outputs/apk/debug/app-debug.apk --repo "$REPO"`.

- [ ] **Step 2: Написать `hoi4-mods.sh`**

- EaW: без скачивания, запись с официальным URL, sha256 и размерами из спеки.
- Automated Research: `tar -C <workshop>/3824039649 -cf - . | zstd -15 -T0 >
  dist/mods/automated-research.tar.zst`, sha256, URL нашего релиза.
- Smart Auto Trade Manager: копия из Workshop 3813971340 с
  `supported_version="1.20.*"` в `descriptor.mod` (адаптация с 1.19),
  `tar -C <copy> -cf - . | zstd -15 -T0 > dist/mods/smart-auto-trade.tar.zst`,
  sha256, URL нашего релиза.
- Better Zoom Performance: копия из Workshop 3692989401 с defines
  `NDefines_Graphics.NGraphics` и `supported_version="1.20.*"`.
- Endgame Performance Optimization: копия из Workshop 3756605175 с defines
  под 1.20 (31 define), `supported_version="1.20.*"` и русской панелью.
- FPS Map: копия из Workshop 3828926440 (обновление под 1.20, Ironman/MP
  safe), `supported_version="1.20.*"`, только `gfx/` и `map/`.
- ACA: копия из Workshop 3789876653 с `supported_version="1.20.*"` и русским
  переводом; AQC Expanded: копия из Workshop 3806203037 с
  `supported_version="1.20.*"` и русским переводом. Оба — альтернативы,
  в `mods.json` отдельные записи; включать одновременно не рекомендуется.
- Собрать `mods.json` через `jq -n`, загрузить `gh release upload <tag>
  dist/mods/* --clobber`.

- [ ] **Step 3: Проверить скрипты на тестовом релизе**

`gh release create v0-test --prerelease`, фейковая игра (два файла),
`hoi4-pack.sh` → скачать в приложении, установить. Убедиться, что
`releases/latest` не переключился на prerelease.

- [ ] **Step 4: Обновить документацию**

В `docs/hoi4/architecture.md` — раздел «Доставка игры и модов»: URL
манифеста, формат частей, `mods.json`, что EaW не зеркалится.

- [ ] **Step 5: Коммит**

```bash
git add tools/hoi4-pack.sh tools/hoi4-mods.sh docs/hoi4/architecture.md
git commit -m "Add release packaging scripts for game and mods"
```

---

### Task 8: Боевая проверка с нуля

**Files:** нет (только проверка).

- [ ] **Step 1: Сброс приложения**

`adb shell pm clear com.winlator.cmod` (или удалить и поставить APK заново).

- [ ] **Step 2: Полный путь**

APK → движок → Proton → «Скачать с сервера» → дождаться 7 ГБ →
игра появилась в списке → «Играть» → загрузить сейв.

- [ ] **Step 3: Моды**

«Моды и настройки» → «Скачать моды…» → EaW и Automated Research →
оба «Установлен» и включены → `dlc_load.json` содержит оба entry →
игра запускается с EaW.

- [ ] **Step 4: Негативные сценарии**

- убить приложение на 30% и продолжить — докачка;
- подменить байт в части — повтор и ошибка;
- отмена во время распаковки — staging пуст, части на месте;
- нет сети — понятная ошибка, кнопки «Архив»/«Папка» работают.

- [ ] **Step 5: Финальный коммит**

```bash
git add -A
git commit -m "Verify end-to-end download of game and mods"
```

---

## Self-Review

- Покрытие спеки: манифест (Task 1), докачка (2), распаковка (3), сервис (4),
  UI игры (5), моды (6), публикация (7), приёмка (8).
- Типы: `Hoi4Manifest.Game/ModEntry/Part`, `Hoi4PartDownloader.Progress`,
  `Hoi4Download.Status` согласованы между задачами.
- Тесты: формула места, парсер, Range/redirect/битый хеш, tar-траверсал.
- Не покрыто автоматикой: foreground-сервис и UI — проверка на устройстве
  (Task 5/8), как и было в спеке.
