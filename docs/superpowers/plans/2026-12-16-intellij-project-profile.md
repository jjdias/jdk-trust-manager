# Apply a Profile to an IntelliJ Project: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** From the Profiles tab, apply a profile to an IntelliJ project folder. This registers the profile's JDK in every IntelliJ IDEA config, with full roots, and points the project's JDK, Maven and Gradle settings at the profile.

**Architecture:**
- A new non-UI package `dev.jdktrustmanager.intellij` does all the work.
- `JdkRoots` reads a JDK home and gives its name, version and roots.
- `Xml`, `JdkTable` and `ProjectFiles` turn the old file text into new file text. They are pure string-to-string functions over the JDK's DOM.
- `IdeaConfigs` finds the IntelliJ config folders.
- `ProjectApply` checks everything and builds an `ApplyPlan` (summary lines plus new contents per file), then writes it with backups and rollback.
- The `ui` package adds one button, a folder chooser and a confirmation.

**Tech Stack:** Java 21, JavaFX 21, JUnit 6, `javax.xml` DOM. No new dependencies.

**Spec:** [docs/superpowers/specs/2026-12-16-intellij-project-profile-design.md](../specs/2026-12-16-intellij-project-profile-design.md)

## Global Constraints

- **JavaFX and threads:**
  - Only `ui` imports JavaFX.
  - Disk work never runs on the FX thread.
- **What gets written:**
  - The app never writes `pom.xml`, `build.gradle`, `gradle-wrapper.properties` or anything outside `<project>\.idea` and `<config>\options\jdk.table.xml`.
  - Ant is not configured in IntelliJ.
  - Paths inside written XML use forward slashes: `path.toString().replace('\\', '/')`.
- **XML parsing:**
  - Parse with `DocumentBuilderFactory`, with `http://apache.org/xml/features/disallow-doctype-decl` set to true and external entities off.
  - Write UTF-8 with `<?xml version="1.0" encoding="UTF-8"?>`, indented by 2 spaces.
  - Unknown elements and attributes are kept.
- **Names:**
  - The SDK name is the JDK folder name (`home.getFileName().toString()`, e.g. `temurin-17`).
  - The SDK type is `JavaSDK`.
- **Same home:** compare two paths after `\` → `/`, removing one trailing `/`, and lower-casing.
- **IntelliJ config folders:** directories directly under `%APPDATA%\JetBrains` whose name starts with `IntelliJIdea` or `IdeaIC`, sorted by name.
- **IntelliJ running:** any process whose executable file name is `idea64.exe` or `idea.exe`, ignoring case.
- **Backup and write:**
  - Backup file: `<file>.jkm-backup`, replacing an older one.
  - Write to `<file>.part`, then move (`ATOMIC_MOVE`, falling back to `REPLACE_EXISTING`).
- **Copy, verbatim** (`<…>` are filled in):
  - No .idea: `This folder has no .idea folder. Open it in IntelliJ once, close IntelliJ, then apply again.`
  - JDK missing: `Install <jdk slot label> first.` (e.g. `Install temurin 17 first.`)
  - No configs: `IntelliJ IDEA wasn't found in %APPDATA%\JetBrains.`
  - Running: `Close IntelliJ IDEA first. It overwrites these files when it exits.`
  - Name clash: `IntelliJ already has a JDK called <name> that points to <home with backslashes> in <config folder name>. Rename it in IntelliJ, then apply again.`
  - No modules: `Can't read the modules of <sdk name>.`
  - Summary, register: `Register <sdk name> in <config names joined: "A", "A and B", "A, B and C">`
  - Summary, project: `Project JDK: <sdk name> (language level <major>)`
  - Summary, Maven: `Maven: <maven folder>, importer JDK <sdk name>`
  - Summary, Gradle: `Gradle: <gradle folder>, JVM <sdk name>`
  - Summary, Gradle skipped: `Gradle: skipped, the project isn't linked to Gradle in IntelliJ`
  - Summary, missing tool: `<tool slot label>: skipped, not installed` (e.g. `Maven 3.3.9: skipped, not installed`)
  - Status after apply: `Applied <profile name> to <project folder name>. Open it in IntelliJ.`
- **Tests:**
  - Tests use `@TempDir` and fixture strings only.
  - No IntelliJ, no real `%APPDATA%`, and no launching the app.
  - No personal or machine details in tracked files.
  - Tests run through the project's Maven test command. On this machine, that's the runner script the controller gives you.

## Review Focus

- **A `jdk.table.xml` that already holds the user's other SDKs** (other JDKs, Python, Android). They must all survive untouched, and only our entry is added or replaced. → Task 2 `keepsOtherEntries`.
- **A `workspace.xml` full of other components** (RunManager, ChangeListManager…) and an existing `MavenImportPreferences` with other options. Everything else must stay, and only our three options plus `jdkForImporter` change. → Task 3 `workspaceKeepsOtherComponentsAndOptions`.
- **A file IntelliJ wrote with a BOM, CRLF line ends or a `<!DOCTYPE>`.** The BOM and CRLF must parse fine. A DOCTYPE must be refused with an `IOException`, never resolved. → Task 2 `parsesBomAndCrlf`, `refusesDoctype`.
- **Re-applying the same profile twice** must give the same files: no duplicate `jdk` entries and no duplicate options. → Task 2 `replacingIsIdempotent`, Task 3 `applyingTwiceGivesSameText`.
- **A write failure on the third of four files** must leave all files as they were before. → Task 4 `rollsBackWhenAWriteFails`.

---

### Task 1: JDK roots

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/package-info.java` (one-line Javadoc: "Writes IntelliJ IDEA settings for a profile. No JavaFX here.")
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/JdkRoots.java`
- Test: `app/src/test/java/dev/jdktrustmanager/intellij/JdkRootsTest.java`

**Interfaces:**
- Produces:
  - `public record JdkInfo(String name, Path home, int major, String version, List<String> classRoots, List<String> sourceRoots)` (nested in `JdkRoots`, so `JdkRoots.JdkInfo`).
  - `public static JdkInfo read(Path home, int major) throws IOException`.
  - `version` is the full text for `<version value>`, e.g. `java version "17.0.13"`.
  - Roots are full URLs.

The rules come from the spec section "Global JDK table":
- Class roots for 9+ come from `MODULES` in `release`, in that order, falling back to `jmods\*.jmod`, sorted.
- Class roots for 8 are `jre\lib\*.jar` sorted, then `jre\lib\ext\*.jar` sorted.
- Source roots per module come from `lib\src.zip` for 9+, and `jar://<home>/src.zip!/` for 8. If there is no src.zip, the list is empty.
- `release` values are `KEY="value"` lines. Strip the quotes. Write a small private reader here; `ZipInstaller.readRelease` is package-private.

- [ ] **Step 1: Write the failing tests.** Fixture JDKs are built in `@TempDir`. `u(home)` = `home.toString().replace('\\','/')`.

```java
@Test void modularJdkUsesModulesLine()  // release: JAVA_VERSION="17.0.13", MODULES="java.base java.logging"; lib/src.zip exists
  assertEquals("temurin-17", info.name());
  assertEquals("java version \"17.0.13\"", info.version());
  assertEquals(List.of("jrt://" + u + "!/java.base", "jrt://" + u + "!/java.logging"), info.classRoots());
  assertEquals(List.of("jar://" + u + "/lib/src.zip!/java.base", "jar://" + u + "/lib/src.zip!/java.logging"), info.sourceRoots());
@Test void modularJdkFallsBackToJmods()  // no MODULES line; jmods/java.sql.jmod, jmods/java.base.jmod; no src.zip
  assertEquals(List.of("jrt://" + u + "!/java.base", "jrt://" + u + "!/java.sql"), info.classRoots());
  assertEquals(List.of(), info.sourceRoots());
@Test void modularJdkWithoutModulesIsRefused()  // folder temurin-17, no MODULES, no jmods
  IOException ex = assertThrows(IOException.class, () -> JdkRoots.read(home, 17));
  assertEquals("Can't read the modules of temurin-17.", ex.getMessage());
@Test void jdk8UsesJreJars()  // folder temurin-8; release JAVA_VERSION="1.8.0_432"; jre/lib/rt.jar, jre/lib/charsets.jar, jre/lib/ext/dnsns.jar, jre/lib/readme.txt, src.zip
  assertEquals("java version \"1.8.0_432\"", info.version());
  assertEquals(List.of("jar://" + u + "/jre/lib/charsets.jar!/", "jar://" + u + "/jre/lib/rt.jar!/", "jar://" + u + "/jre/lib/ext/dnsns.jar!/"), info.classRoots());
  assertEquals(List.of("jar://" + u + "/src.zip!/"), info.sourceRoots());
```

- [ ] **Step 2: Run** `JdkRootsTest`. Expected: compile failure.
- [ ] **Step 3: Implement** `JdkRoots.read`.
- [ ] **Step 4: Run** `JdkRootsTest`, then the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `Read JDK roots for IntelliJ`.

### Task 2: XML helper and the JDK table

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/Xml.java`
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/JdkTable.java`
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/SdkNameTakenException.java` (`extends IOException`)
- Test: `app/src/test/java/dev/jdktrustmanager/intellij/JdkTableTest.java`

**Interfaces:**
- Consumes: `JdkRoots.JdkInfo` (Task 1).
- Produces:
  - `static Document Xml.parse(String text) throws IOException`. It wraps parser errors. A leading BOM `\uFEFF` is stripped.
  - `static String Xml.write(Document doc)`.
  - `static Element Xml.child(Element parent, String tag, String attr, String value)`: the first child element with that tag whose attribute matches, created and appended if none. When `attr` is null, it matches the tag only.
  - `static Element Xml.option(Element parent, String name)`: the shortcut for `child(parent, "option", "name", name)`.
  - `public static String JdkTable.update(String textOrNull, JdkRoots.JdkInfo jdk) throws IOException`. It throws `SdkNameTakenException` on a name clash.
  - `public static String JdkTable.sameHomeKey(String path)`, the "same home" key from Global Constraints, reused by Task 4.

Entry shape and element order are exactly the spec's sample:
- children in this order: `name`, `type`, `version`, `homePath`, `roots`, `additional`;
- inside `roots`, in this order: `annotationsPath`, `classPath`, `javadocPath`, `sourcePath`, each holding `<root type="composite">`;
- each URL is a `<root url="…" type="simple"/>` inside the composite.

A missing `application` root or `ProjectJdkTable` component is created.

- [ ] **Step 1: Write the failing tests.** Build `JdkInfo` directly: name `temurin-17`, home `C:\Java\temurin-17`, roots `jrt://C:/Java/temurin-17!/java.base`.

```java
@Test void createsTableWhenFileIsMissing()
  Document d = Xml.parse(JdkTable.update(null, jdk));
  // application > component[name=ProjectJdkTable] > jdk[version=2]
  // name=temurin-17, type=JavaSDK, version=java version "17.0.13", homePath=C:/Java/temurin-17
  // roots/classPath/root[type=composite]/root[url=jrt://C:/Java/temurin-17!/java.base][type=simple]
  // roots/annotationsPath and javadocPath hold an empty composite; additional exists
@Test void keepsOtherEntries()  // input: table with jdk "corretto-11" (home D:/jdk/11) and jdk "Python 3.12" (type Python SDK)
  // output: both still present with identical attributes and children; one new temurin-17 entry
@Test void replacesSameNameSameHome()  // input: temurin-17 at "c:\\java\\temurin-17\\" with stale classPath root jrt://…!/java.old
  // output: exactly one temurin-17 entry; classPath holds java.base only
@Test void replacingIsIdempotent()
  String once = JdkTable.update(null, jdk);
  assertEquals(once, JdkTable.update(once, jdk));
@Test void sameNameOtherHomeIsRefused()  // input: temurin-17 at D:/jdks/17
  SdkNameTakenException ex = assertThrows(...);
  assertEquals("IntelliJ already has a JDK called temurin-17 that points to D:\\jdks\\17. Rename it in IntelliJ, then apply again.", ex.getMessage());
@Test void otherNameSameHomeIsKeptAndOursAdded()  // input: jdk "17" at C:/Java/temurin-17
  // output: "17" untouched, plus a temurin-17 entry
@Test void parsesBomAndCrlf()  // "\uFEFF<?xml …?>\r\n<application>\r\n…" parses and updates
@Test void refusesDoctype()  // "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///c:/x\">]><application/>"
  assertThrows(IOException.class, () -> JdkTable.update(text, jdk));
@Test void sameHomeKeyIgnoresCaseSlashesAndTrailingSlash()
  assertEquals(JdkTable.sameHomeKey("C:\\Java\\temurin-17\\"), JdkTable.sameHomeKey("c:/java/temurin-17"));
```

- [ ] **Step 2: Run** `JdkTableTest`. Expected: compile failure.
- [ ] **Step 3: Implement** `Xml`, `SdkNameTakenException` and `JdkTable`.
- [ ] **Step 4: Run** `JdkTableTest`, then the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `Register JDKs in IntelliJ's JDK table`.

### Task 3: Project files

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/ProjectFiles.java`
- Test: `app/src/test/java/dev/jdktrustmanager/intellij/ProjectFilesTest.java`

**Interfaces:**
- Consumes: `Xml` (Task 2).
- Produces:
  - `static String languageLevel(int major)`: `JDK_1_<n>` for n ≤ 8, `JDK_<n>` above.
  - `static String misc(String textOrNull, String sdkName, int major) throws IOException`.
  - `static String workspace(String textOrNull, Path mavenHome, String sdkName) throws IOException`.
  - `static Optional<String> gradle(String textOrNull, Path gradleHome, String sdkName) throws IOException`. It returns empty when the text is null or has no `GradleProjectSettings`.

The element paths are exactly the spec's samples.
- **misc.xml:** under root `project version="4"`, `component[name=ProjectRootManager]` gets `version="2"` if it's new. The attributes `languageLevel`, `project-jdk-name` and `project-jdk-type="JavaSDK"` are set.
- **workspace.xml:**
  - `component[name=MavenImportPreferences] > option[generalSettings] > MavenGeneralSettings` gets `option mavenHomeTypeForPersistence=CUSTOM`, `customMavenHome`, and `mavenHome`.
  - `option[importingSettings] > MavenImportingSettings` gets `option jdkForImporter`.
  - Each option's value is its `value` attribute.
- **gradle.xml:** every `GradleProjectSettings` gets `option distributionType=LOCAL`, `gradleHome` and `gradleJvm`.

- [ ] **Step 1: Write the failing tests.**

```java
@Test void languageLevels()
  assertEquals("JDK_1_8", ProjectFiles.languageLevel(8)); assertEquals("JDK_17", ProjectFiles.languageLevel(17)); assertEquals("JDK_25", ProjectFiles.languageLevel(25));
@Test void miscSetsJdkAndKeepsOutput()  // input: ProjectRootManager languageLevel=JDK_17 project-jdk-name=corretto-17 with <output url="file://$PROJECT_DIR$/out"/>, plus component "Other"
  // output: project-jdk-name=temurin-8, project-jdk-type=JavaSDK, languageLevel=JDK_1_8; output child and component "Other" kept
@Test void miscCreatedWhenMissing()
  // misc(null, "temurin-8", 8): project[version=4] > component[name=ProjectRootManager][version=2] with the three attributes
@Test void workspaceSetsMavenHomeAndImporterJdk()  // misc input null → creates project/component
  // customMavenHome=C:/Java/build-tools/maven-3.3.9, mavenHome=same, mavenHomeTypeForPersistence=CUSTOM, jdkForImporter=temurin-8
@Test void workspaceKeepsOtherComponentsAndOptions()  // input: component RunManager; MavenGeneralSettings with option "offlineMode"=true and an old mavenHomeTypeForPersistence=BUNDLED3
  // RunManager and offlineMode kept; exactly one mavenHomeTypeForPersistence, now CUSTOM
@Test void gradleUpdatesEveryLinkedProject()  // two GradleProjectSettings, one with distributionType=DEFAULT_WRAPPED and externalProjectPath kept
  // both: distributionType=LOCAL, gradleHome=C:/Java/build-tools/gradle-8.10, gradleJvm=temurin-21; externalProjectPath unchanged
@Test void gradleSkippedWhenNotLinked()
  assertEquals(Optional.empty(), ProjectFiles.gradle(null, home, "temurin-21"));
  assertEquals(Optional.empty(), ProjectFiles.gradle("<project version=\"4\"><component name=\"GradleSettings\"/></project>", home, "temurin-21"));
@Test void applyingTwiceGivesSameText()  // misc, workspace and gradle each: f(f(x)) equals f(x)
```

- [ ] **Step 2: Run** `ProjectFilesTest`. Expected: compile failure.
- [ ] **Step 3: Implement** `ProjectFiles`.
- [ ] **Step 4: Run** `ProjectFilesTest`, then the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `Point IntelliJ project files at a profile`.

### Task 4: Plan and write the apply

**Files:**
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/IdeaConfigs.java`
- Create: `app/src/main/java/dev/jdktrustmanager/intellij/ProjectApply.java`
- Test: `app/src/test/java/dev/jdktrustmanager/intellij/IdeaConfigsTest.java`, `app/src/test/java/dev/jdktrustmanager/intellij/ProjectApplyTest.java`

**Interfaces:**
- Consumes:
  - `ProfileResolver.Resolved` and `Slot` (existing). `resolved.jdk().folder()`, `.installed()` and `.label()`; `resolved.tools()` keyed by `Tool.MAVEN`, `Tool.GRADLE` (Ant is ignored).
  - `JdkRoots.read`, `JdkTable.update`, and `ProjectFiles.*` from Tasks 1–3.
- Produces:
  - `static List<Path> IdeaConfigs.find(Path jetbrainsBaseOrNull) throws IOException`. It returns empty when the base is null or missing.
  - `static boolean IdeaConfigs.running()`. It checks `ProcessHandle.allProcesses()` for `info().command()` with the file name `idea64.exe` or `idea.exe`, ignoring case.
  - `public record ApplyPlan(List<String> summary, Map<Path, String> files, Map<Path, Optional<String>> originals)` (nested in `ProjectApply`; `originals` is each planned file's text at plan time, empty if absent, and `write` refuses with `<path> changed after the check. Apply again.` if any differs). `files` is a `LinkedHashMap` in write order: the jdk tables in config order, then `misc.xml`, `workspace.xml`, `gradle.xml`.
  - `static ApplyPlan ProjectApply.plan(ProfileResolver.Resolved resolved, Path project, List<Path> configs, BooleanSupplier ideaRunning) throws IOException`.
  - `static void ProjectApply.write(ApplyPlan plan, BooleanSupplier ideaRunning) throws IOException`.

**Check order in `plan`**, first failure wins, each an `IOException` with the Global Constraints copy:
1. `.idea` missing;
2. JDK not installed;
3. no configs;
4. IntelliJ running;
5. then `JdkRoots.read` and `JdkTable.update` for every config, which can throw the modules or name-clash errors.

Nothing is written by `plan`.

**Summary lines**, in this order:
1. register;
2. project;
3. Maven (or its skipped line), only when the profile has Maven;
4. Gradle (or a skipped line), only when the profile has Gradle.

Folders in the summary use backslashes, as `Path.toString()` gives them.

**`write`:**
1. Re-check running.
2. For each file in order: back up if it exists, write `.part`, then move into place.
3. On any `IOException`, restore every file already handled: copy back from the backup, or delete the file if it didn't exist before. Then rethrow the original exception.

- [ ] **Step 1: Write the failing tests.**
  - **Fixtures:**
    - A JDK 17 fixture as in Task 1, placed at `<root>\temurin-17` with `bin\java.exe` so `JdkScanner.isHome` is true.
    - A Maven fixture at `<root>\build-tools\maven-3.9.9\bin\mvn.cmd` and a Gradle fixture at `<root>\build-tools\gradle-8.10\bin\gradle.bat`.
    - Build `Resolved` with `ProfileResolver.resolve(profile, root)`.
    - A project `<tmp>\proj\.idea` and configs `<tmp>\JetBrains\IntelliJIdea2026.3` and `IdeaIC2025.2`.

```java
// IdeaConfigsTest
@Test void findsIdeaConfigsOnly()  // dirs IntelliJIdea2026.3, IdeaIC2025.2, RubyMine2026.2, file IntelliJIdea.txt
  assertEquals(List.of(base.resolve("IdeaIC2025.2"), base.resolve("IntelliJIdea2026.3")), IdeaConfigs.find(base));
@Test void missingBaseGivesNothing()
  assertEquals(List.of(), IdeaConfigs.find(null)); assertEquals(List.of(), IdeaConfigs.find(tmp.resolve("nope")));

// ProjectApplyTest
@Test void planListsEveryChange()
  assertEquals(List.of(
      "Register temurin-17 in IdeaIC2025.2 and IntelliJIdea2026.3",
      "Project JDK: temurin-17 (language level 17)",
      "Maven: " + mavenHome + ", importer JDK temurin-17",
      "Gradle: skipped, the project isn't linked to Gradle in IntelliJ"), plan.summary());  // profile: temurin 17, Maven 3.9.9, Gradle 8.10, both installed; project has no gradle.xml
  assertEquals(List.of(cfgIC.resolve("options/jdk.table.xml"), cfgU.resolve("options/jdk.table.xml"), idea.resolve("misc.xml"), idea.resolve("workspace.xml")), List.copyOf(plan.files().keySet()));
@Test void linkedGradleIsWritten()  // project has gradle.xml with one GradleProjectSettings
  assertTrue(plan.summary().contains("Gradle: " + gradleHome + ", JVM temurin-17"));
  assertEquals(idea.resolve("gradle.xml"), List.copyOf(plan.files().keySet()).get(4));
@Test void missingToolIsSkipped()  // profile has Maven 3.3.9, not installed
  assertTrue(plan.summary().contains("Maven 3.3.9: skipped, not installed"));
  assertFalse(plan.files().containsKey(idea.resolve("workspace.xml")));
@Test void refusesFolderWithoutIdea()        // message: the no-.idea copy
@Test void refusesMissingJdk()               // "Install temurin 17 first."
@Test void refusesWhenNoIntellijFound()      // configs = List.of() → no-configs copy
@Test void refusesWhileIntellijRuns()        // ideaRunning = () -> true → running copy, from plan and from write
@Test void nameClashInSecondConfigWritesNothing()  // IntelliJIdea2026.3 table has temurin-17 at D:/other
  assertThrows(SdkNameTakenException.class, ...); // and no file under tmp changed (compare a snapshot of all file contents)
@Test void writeBacksUpAndReplaces()
  // existing misc.xml "old" → after write: misc.xml.jkm-backup == "old", misc.xml == plan content, no *.part left
@Test void rollsBackWhenAWriteFails()
  // hand-built ApplyPlan: a (exists, "A0"), b (new), c (parent folder does not exist), d
  // write throws IOException; a == "A0", b does not exist, d does not exist
```

- [ ] **Step 2: Run** `IdeaConfigsTest,ProjectApplyTest`. Expected: compile failure.
- [ ] **Step 3: Implement** `IdeaConfigs` and `ProjectApply`.
- [ ] **Step 4: Run** both tests, then the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `Plan and apply a profile to an IntelliJ project`.

### Task 5: Button, confirmation and docs

**Files:**
- Modify: `app/src/main/java/dev/jdktrustmanager/ui/Confirmations.java`
- Modify: `app/src/main/java/dev/jdktrustmanager/ui/ProfilesPane.java`
- Modify: `README.md` (Profiles section), `roadmap.md` (add a line saying IntelliJ project apply is built)
- Test: `app/src/test/java/dev/jdktrustmanager/ui/ConfirmationsTest.java`

**Interfaces:**
- Consumes: `IdeaConfigs.find`, `IdeaConfigs.running`, `ProjectApply.plan` and `write` (Task 4); `ProfileResolver.resolve(profile, context.root())`.
- Produces:
  - `public static Prompt Confirmations.applyToIntellij(String profileName, String projectName, List<String> summary)`.
  - Title `Apply to IntelliJ project`, action `Apply`.
  - The message is exactly `"Apply " + profileName + " to " + projectName + "?\n\n" + summary lines each prefixed "• " joined by "\n" + "\n\nKeep IntelliJ IDEA closed until this finishes. Each changed file is backed up as <file>.jkm-backup first."`

**`ProfilesPane` changes:**
- Add a button `Apply to IntelliJ project…` after `Activate`, with the same disable rule as `activate`.
- On click:
  1. Open a `DirectoryChooser` (title `Choose the IntelliJ project folder`, initial folder `user.home`). If the user cancels, do nothing.
  2. On `worker`: build the configs from `System.getenv("APPDATA")` (null → `IdeaConfigs.find(null)`) plus `JetBrains`, then call `ProjectApply.plan(..., IdeaConfigs::running)`.
  3. On the FX thread: show `ConfirmDialog.confirm(this, Confirmations.applyToIntellij(...))`.
  4. If confirmed, on `worker`: `ProjectApply.write`, then set the status text to the "applied" copy.
  5. Any `IOException` message goes to `status`.

- [ ] **Step 1: Write the failing test** `applyToIntellijListsChanges` in `ConfirmationsTest`. It asserts the title, the action and the full message for summary `List.of("Register temurin-8 in IntelliJIdea2026.3", "Project JDK: temurin-8 (language level 8)")`, profile `Release 4.2`, project `legacy-app`.
- [ ] **Step 2: Run** `ConfirmationsTest`. Expected: compile failure.
- [ ] **Step 3: Implement** the prompt, the button and the flow.
- [ ] **Step 4: Update the docs.**
  - **README:** one Profiles bullet saying that **Apply to IntelliJ project…** registers the JDK in IntelliJ IDEA and points the project's JDK, Maven and Gradle at the profile. IntelliJ must be closed, Ant isn't configured, and each file is backed up as `.jkm-backup`.
  - **Roadmap:** mark this as built.
- [ ] **Step 5: Run** the full suite. Expected: all pass.
- [ ] **Step 6: Commit** `Apply profiles to IntelliJ projects from the Profiles tab`.
