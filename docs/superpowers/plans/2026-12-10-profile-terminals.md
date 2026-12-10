# Profile Terminals Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every profile a `.cmd` script in `<root>\profiles` that opens a console already set to that profile. Add an **Open terminal** action on the Profiles tab and in the top-bar profile menu that runs the same script.

**Architecture:**
- A pure `profiles/ProfileScript` builds the script text and the file names.
- `profiles/ProfileScripts` writes, syncs and deletes the files on disk.
- `ui/ProfileTerminals` keeps the folder in sync whenever `ProfileActivator.changed()` fires, and opens a terminal through a `TerminalLauncher` seam, so tests never open windows.

**Tech Stack:** Java 21, JavaFX 21, JUnit 6. No new dependencies.

**Spec:** [docs/superpowers/specs/2026-12-10-profile-terminals-design.md](../specs/2026-12-10-profile-terminals-design.md)

## Global Constraints

- Only `ui` imports JavaFX. Disk work never runs on the FX thread.
- The registry and the user environment are never written by this feature.
- **Folder:** `<root>\profiles`, where `<root>` is `ToolContext.root()`. File: `<file name>.cmd`.
- **Marker:** line 2 of every script starts with `rem Written by JDK Trust Manager`. The app deletes or overwrites only `.cmd` files in that folder whose line 2 starts with the marker.
- **File names**, built from the trimmed profile name:
  - each of `\ / : * ? " < > | % ! ^ &` becomes `_`;
  - trailing dots and spaces are removed;
  - an empty result becomes `profile`;
  - `CON PRN AUX NUL COM1-9 LPT1-9` (any case) get a `_` prefix;
  - in profile-list order, a name already taken (ignoring case) gets ` (2)`, ` (3)`, and so on.
- **Escaping:**
  - Text in `rem`, `title` and `echo` lines: `^` → `^^` first, then `&` `|` `<` `>` → `^&` `^|` `^<` `^>`, then `%` → `%%`.
  - Values inside `set "NAME=value"`: `%` → `%%` only.
- **Encoding:** UTF-8 without BOM. If the script text has any non-ASCII character, line 3 is `chcp 65001 >nul` and the rest moves down one line.
- Copy, verbatim:
  - Missing line: `echo Not installed: <slot label>. Install it in JDK Trust Manager.`
  - Header: `echo Profile <name>: <labels joined by ", ">`. Labels are `Slot.label()`: JDK first, then the tools in Maven, Ant, Gradle order.
- Tests run through the project's Maven test command. On this machine that is the runner script the controller gives you. Never launch the app or a terminal yourself.
- No personal or machine details (user names, `C:\Users\...`) in tracked files. Tests use `@TempDir` and made-up paths like `C:\Java`.

## Review Focus

- A profile name with cmd metacharacters (`R&D 50%`) must give a safe file name and an escaped title and echo, never a command. → Task 1 `metacharactersAreEscaped`.
- A user's own `.cmd` (no marker) in `<root>\profiles` must survive sync and delete. → Task 2 `userFilesAreLeftAlone`.
- Two names that collide after cleaning (`a/b`, `a_b`) must get different files, stable in list order. → Task 1 `collidingNamesGetNumbers`.
- An unreadable `profiles.json` must not delete every script. → Task 3 `ProfileTerminals` sync skips when the store read throws (tested through `ProfileScripts.sync` not being called: `syncSkippedWhenStoreFails`).
- A profile without a tool must clear that tool's home variables and must not add its bin to PATH. → Task 1 `absentToolsAreCleared`.

---

### Task 1: Script text and file names

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/profiles/ProfileScript.java`
- Test: `app/src/test/java/dev/jdktrustmanager/profiles/ProfileScriptTest.java`

**Interfaces:**
- Consumes: `ProfileResolver.Resolved` / `Slot`, `BuildTools.ALL`, `BuildTool.homeVariables()`, `BuildTool.pathEntry()`, `BuildTool.tool()`.
- Produces:
  - `public static final String MARKER = "rem Written by JDK Trust Manager";`
  - `public static String text(ProfileResolver.Resolved resolved)`: the whole script, lines joined with `\r\n`, ending with `\r\n`.
  - `public static Map<String, String> fileNames(List<Profile> profiles)`: profile name → file name without `.cmd`, in list order (a `LinkedHashMap`).
  - `static String escapeText(String)` and `static String escapeValue(String)` (package-private).

The script for profile `Release 4.2` (JDK `temurin 8` at `C:\Java\temurin-8`, Maven 3.3.9 at `C:\Java\build-tools\maven-3.3.9`, Ant 1.9.16 at `C:\Java\build-tools\ant-1.9.16`, no Gradle) must be exactly:

```
@echo off
rem Written by JDK Trust Manager for the profile Release 4.2. It is rewritten when the profile changes; edits here are lost.
title Release 4.2
set "JAVA_HOME=C:\Java\temurin-8"
set "MAVEN_HOME=C:\Java\build-tools\maven-3.3.9"
set "M2_HOME=C:\Java\build-tools\maven-3.3.9"
set "ANT_HOME=C:\Java\build-tools\ant-1.9.16"
set "GRADLE_HOME="
set "PATH=%JAVA_HOME%\bin;%MAVEN_HOME%\bin;%ANT_HOME%\bin;%PATH%"
if not exist "C:\Java\temurin-8\bin\java.exe" echo Not installed: temurin 8. Install it in JDK Trust Manager.
if not exist "C:\Java\build-tools\maven-3.3.9\bin" echo Not installed: Maven 3.3.9. Install it in JDK Trust Manager.
if not exist "C:\Java\build-tools\ant-1.9.16\bin" echo Not installed: Ant 1.9.16. Install it in JDK Trust Manager.
echo Profile Release 4.2: temurin 8, Maven 3.3.9, Ant 1.9.16
echo %cmdcmdline% | findstr /i /c:"%~nx0" >nul || goto :eof
cd /d "%USERPROFILE%"
cmd /k
```

The last three lines open an interactive prompt in the user folder only when the script was started on its own (a double-click, the Start menu, a Windows Terminal profile, or the app's button). Then `%cmdcmdline%` contains the script's own file name. When the script is typed into a terminal that is already open (an IDE terminal), it only sets the variables and leaves the folder alone.

Ruling, recorded here: this replaces the design's unconditional "changes to `%USERPROFILE%`". Running a script from inside a project shouldn't move the user out of that project.

- [ ] **Step 1: Write the failing tests** in `ProfileScriptTest`. Build `Resolved` directly with `new ProfileResolver.Resolved(profile, slot, tools, missing)`, using paths under `Path.of("C:\\Java")`. No disk access.
  - `matchesTheExactScript`: the `Release 4.2` profile above → `assertEquals(expected, ProfileScript.text(resolved))`, with the block above joined by `\r\n` plus a trailing `\r\n`.
  - `absentToolsAreCleared`: a profile with only a JDK → contains `set "MAVEN_HOME="`, `set "M2_HOME="`, `set "ANT_HOME="`, `set "GRADLE_HOME="`, and the PATH line is exactly `set "PATH=%JAVA_HOME%\bin;%PATH%"`.
  - `metacharactersAreEscaped`: name `R&D 50% <x>|^` → the title line is `title R^&D 50%% ^<x^>^|^^`. The rem and header lines use the same escaped form, and `fileNames` gives `R_D 50_ _x___` (trailing `_` stay; only dots and spaces are trimmed).
  - `percentInFolderIsDoubled`: JDK folder `C:\Java%x\temurin-8` → `set "JAVA_HOME=C:\Java%%x\temurin-8"`.
  - `nonAsciiAddsCodePage`: name `Versão 1` → line 3 is `chcp 65001 >nul` and line 2 still starts with `MARKER`. ASCII names have no `chcp` line.
  - `collidingNamesGetNumbers`: names `a/b`, `A_B`, `a:b` → `a_b`, `A_B (2)`, `a_b (3)`.
  - `reservedAndEmptyNames`: `con` → `_con`, `...` → `profile`, `Lpt3` → `_Lpt3`, `name. ` → `name`.

- [ ] **Step 2: Run** `ProfileScriptTest`. Expected: compile failure, because `ProfileScript` doesn't exist.

- [ ] **Step 3: Implement `ProfileScript`** (a final class with a private constructor). Tools come from `resolved.tools()`, keyed by `Tool`. Iterate `BuildTools.ALL` so the order is Maven, Ant, Gradle. A tool that is in `BuildTools.ALL` but not in `resolved.tools()` gets its home variables set empty. The PATH line uses `pathEntry()` for each tool in the profile.

- [ ] **Step 4: Run** `ProfileScriptTest`, then the full suite. Expected: all pass.

- [ ] **Step 5: Commit** `Build profile terminal scripts`.

### Task 2: Scripts on disk

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/profiles/ProfileScripts.java`
- Test: `app/src/test/java/dev/jdktrustmanager/profiles/ProfileScriptsTest.java`

**Interfaces:**
- Consumes: `ProfileScript.text`, `ProfileScript.fileNames`, `ProfileScript.MARKER`, `ProfileResolver.resolve(profile, root)`.
- Produces:
  - `public static Path folder(Path root)` → `root.resolve("profiles")`.
  - `public static Path write(Path root, List<Profile> all, Profile profile) throws IOException`: writes (or overwrites) that profile's script and returns its path. It refuses with `IOException("<file> wasn't written by JDK Trust Manager, so it was left alone. Rename or remove it.")` when the target exists without the marker.
  - `public static void sync(Path root, List<Profile> all) throws IOException`: writes every profile's script, then deletes every marked `.cmd` in the folder that isn't one of them. Unmarked files in the way are skipped (the rest still sync), and the first such refusal is thrown after the loop.
- Writes go to `<file>.cmd.part`, then move with `REPLACE_EXISTING`/`ATOMIC_MOVE` (falling back to a plain replace if atomic isn't supported). The folder is created when missing.

- [ ] **Step 1: Write the failing tests** (`@TempDir root`):
  - `writeCreatesFolderAndScript`: `write` → the file `root/profiles/Release 4.2.cmd` exists and its content equals `ProfileScript.text(ProfileResolver.resolve(profile, root))` as UTF-8.
  - `syncDeletesScriptsOfRemovedProfiles`: sync with [A, B], then sync with [A] → `B.cmd` is gone and `A.cmd` is still there.
  - `userFilesAreLeftAlone`: a pre-existing `profiles/mine.cmd` containing `@echo off\r\necho hi\r\n` survives `sync(root, List.of())`. A pre-existing unmarked `A.cmd` makes `write(... A)` throw with the message above, and its content is unchanged.
  - `syncWritesOthersWhenOneIsBlocked`: an unmarked `A.cmd` and profiles [A, B] → `sync` throws, but `B.cmd` was written.
  - `noPartFilesLeft`: after `sync`, no `*.part` exists in the folder.

- [ ] **Step 2: Run** `ProfileScriptsTest`. Expected: compile failure.
- [ ] **Step 3: Implement `ProfileScripts`.** A file counts as marked when it can be read as UTF-8 and its second line starts with `MARKER`. Unreadable means unmarked.
- [ ] **Step 4: Run** `ProfileScriptsTest`, then the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `Keep profile terminal scripts in sync`.

### Task 3: Open terminal in the app, wiring, and docs

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/ui/TerminalLauncher.java`
- Create: `app/src/main/java/dev/jdktrustmanager/ui/ProfileTerminals.java`
- Modify: `ui/AppTabs.java` (create one `ProfileTerminals` and pass it to the pane and the switcher), `ui/ProfilesPane.java`, `ui/ProfileSwitcher.java`
- Modify: `README.md` (Profiles section, plus the line "Profile terminals are planned next"), `roadmap.md` (mark stage 3 done), `.agent/project.md` (if it lists features)
- Test: `app/src/test/java/dev/jdktrustmanager/ui/ProfileTerminalsTest.java`

**Interfaces:**
- `interface TerminalLauncher { void open(Path script) throws IOException; static List<String> command(Path script) {...}; TerminalLauncher SYSTEM = script -> new ProcessBuilder(command(script)).start(); }`
  - `command(script)` = `List.of("cmd.exe", "/c", "start", "", script.toString())`.
  - `start` gives the script a console of its own, and the script's last lines keep it open.
- `final class ProfileTerminals` (package-private, no JavaFX):
  - `ProfileTerminals(Path root, ProfileStore store, TerminalLauncher launcher, Executor worker)`
  - `void sync()`: on `worker`, reads `store.read()`. If that throws (`IOException` or `RuntimeException`), it does nothing. Otherwise it calls `ProfileScripts.sync(root, profiles)` and swallows the `IOException`; the next sync retries.
  - `void open(Profile profile, Consumer<String> status)`: on `worker`, reads the store, then `ProfileScripts.write(root, all, profile)`, then `launcher.open(path)`. Then `status` gets one of:
    - `Opened a terminal for <name>.`
    - `Opened a terminal for <name>. Not installed: <labels joined by ", ">.` when `ProfileResolver.resolve(profile, root).missing()` is not empty;
    - the exception message on failure.
  - `status` is called from the worker thread, so UI callers wrap it in `Platform.runLater`.
- Wiring:
  - `AppTabs.create` builds `new ProfileTerminals(context.root(), profileStore, TerminalLauncher.SYSTEM, <single daemon thread "jkm-profile-terminals">)`, registers `activator.onChange(terminals::sync)`, and calls `terminals.sync()` once.
  - `ProfilesPane`: an `Open terminal` button after `Activate`. It is enabled under the same rule as Activate, and its status goes to the pane's `status` label.
  - `ProfileSwitcher`: after the profile items, a `SeparatorMenuItem` and a `Menu("Open terminal")` with one item per profile (the profile name). Status goes to the switcher's `status` label. They are left out when the list is empty or unavailable.

- [ ] **Step 1: Write the failing tests** in `ProfileTerminalsTest`. Use a direct executor (`Runnable::run`), a recording fake `TerminalLauncher`, a real `ProfileStore` over a temp `profiles.json`, and `@TempDir root`.
  - `commandStartsANewConsole`: `TerminalLauncher.command(Path.of("C:\\Java\\profiles\\Release 4.2.cmd"))` equals `List.of("cmd.exe", "/c", "start", "", "C:\\Java\\profiles\\Release 4.2.cmd")`.
  - `openWritesThenLaunches`: with `Release 4.2` saved in the store first, the launcher received `root/profiles/Release 4.2.cmd`, and that file existed when it was called. Status is `Opened a terminal for Release 4.2. Not installed: temurin 8, Maven 3.3.9, Ant 1.9.16.` (nothing is installed under the temp root).
  - `openReportsFailure`: the launcher throws `IOException("no cmd")` → status is `no cmd`.
  - `syncSkippedWhenStoreFails`: a marked `old.cmd` in `root/profiles` and an unreadable `profiles.json` (write `{not json`) → after `sync()`, `old.cmd` still exists.
  - `syncWritesEveryProfile`: two saved profiles → both `.cmd` files exist after `sync()`.
- [ ] **Step 2: Run** `ProfileTerminalsTest`. Expected: compile failure.
- [ ] **Step 3: Implement** `TerminalLauncher` and `ProfileTerminals`, then the wiring in `AppTabs`, `ProfilesPane` and `ProfileSwitcher`.
- [ ] **Step 4: Docs.**
  - README Profiles section: one bullet on **Open terminal** and the scripts in `<root>\profiles`. It says the scripts can be double-clicked, pinned, used as the command line of a Windows Terminal profile, or run inside an open terminal to switch just that window. The app rewrites them, so edits are lost.
  - Replace "Profile terminals are planned next" in the not-planned paragraph.
  - roadmap: stage 3 done.
- [ ] **Step 5: Run** the full suite. Expected: all pass (the 242 before this plan, plus the new tests).
- [ ] **Step 6: Commit** `Open terminals for profiles`.
