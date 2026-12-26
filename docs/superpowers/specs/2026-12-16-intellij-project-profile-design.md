# Apply a profile to an IntelliJ project: design

Size: a project (new XML-writing code against a format we don't own, a new UI flow).

## Why

The user keeps several codebases side by side, for example a legacy release on JDK 8 with Maven 3.3.9 and a new project on JDK 21 with a newer Maven or Gradle. Profiles already describe those combinations, and profile terminals give a ready shell for each. The IDE is the missing piece: today the user points each IntelliJ project at the right JDK, Maven and Gradle by hand. They want to pick a project folder and a profile and have IntelliJ ready to compile and run that project with the profile's versions.

## Goals

- From the Profiles tab: pick a profile, click **Apply to IntelliJ project…**, choose a project folder, see what will change, confirm.
- Register the profile's JDK in IntelliJ's global JDK table, complete with classpath and source roots, so the editor resolves `String` on first open without a re-index or a manual "Add SDK".
- Point the project at that JDK, and point its Maven and Gradle settings at the profile's Maven and Gradle installs and at that JDK.
- Work for every IntelliJ IDEA install found on the machine (Ultimate and Community, any version).

## Non-goals

- **Apply once.** The app doesn't remember which project uses which profile. Editing a profile later doesn't touch projects; the user applies again.
- **Ant is not configured in IntelliJ** (my call, see Decisions). Ant users keep the profile terminal.
- No Eclipse, VS Code or other IDEs.
- No changes to files that go to Git: the user's `.idea` folders are local only, but the app also never writes `pom.xml`, `build.gradle` or `gradle-wrapper.properties`.
- No project-to-profile detection (no "this project looks like Release 4.2").
- No walking up to a parent project: the chosen folder is the project, and its own `.idea` is the one changed.

## Anti-goals

- Writing while IntelliJ is running. IntelliJ keeps these files in memory and overwrites them on exit, so the change would silently vanish. The app refuses instead.
- Losing the user's existing IntelliJ settings. Everything not named below stays as it was, and each touched file gets one backup.
- Hijacking an SDK the user made. An existing SDK entry with our name but a different folder is left alone and the apply stops with a clear message.
- Any machine or personal detail in tracked files. Tests use temp folders and fixture XML only.

## Constraints

- No IntelliJ on the development machine (only RubyMine). All checks are automated tests against fixture files; the user does the final check in a real IntelliJ.
- Only the `ui` package imports JavaFX. The XML work lives in a new non-UI package.
- XML is read and written with the JDK's built-in DOM (`javax.xml`), no new dependency.

## Approaches

1. **Full registration (chosen).** The app writes complete SDK entries in `jdk.table.xml` (name, type, version, home, class roots, source roots) the same way IntelliJ does, then edits the project files. Deterministic, works on first open, testable with fixtures. Costs more code.
2. **Minimal registration.** Write only name and home and let IntelliJ fill the roots. Simpler, but it depends on undocumented IntelliJ behaviour; if IntelliJ doesn't fill them, the editor shows `String` as an error until the user re-indexes.
3. **Project files only.** Point the project at an SDK name and rely on IntelliJ's "SDK not found" prompt. Rejected: it hands the work back to the user, which defeats the purpose.

## IntelliJ files (checked against the IntelliJ Community source)

All paths in these files use forward slashes.

### Global JDK table: `%APPDATA%\JetBrains\<config>\options\jdk.table.xml`

`<config>` is every folder under `%APPDATA%\JetBrains` whose name starts with `IntelliJIdea` or `IdeaIC` (e.g. `IntelliJIdea2026.3`, `IdeaIC2024.2`). Other JetBrains IDEs (RubyMine, PyCharm…) are skipped. If the file doesn't exist it's created. Shape (from `JpsSdkTableSerializer` and its test data):

```xml
<application>
  <component name="ProjectJdkTable">
    <jdk version="2">
      <name value="temurin-17" />
      <type value="JavaSDK" />
      <version value="java version &quot;17.0.13&quot;" />
      <homePath value="C:/Java/temurin-17" />
      <roots>
        <annotationsPath><root type="composite" /></annotationsPath>
        <classPath>
          <root type="composite">
            <root url="jrt://C:/Java/temurin-17!/java.base" type="simple" />
            ...
          </root>
        </classPath>
        <javadocPath><root type="composite" /></javadocPath>
        <sourcePath>
          <root type="composite">
            <root url="jar://C:/Java/temurin-17/lib/src.zip!/java.base" type="simple" />
            ...
          </root>
        </sourcePath>
      </roots>
      <additional />
    </jdk>
  </component>
</application>
```

- **Name:** the JDK's folder name under the root (`temurin-8`, `temurin-17`). Stable across machines that use the app.
- **Version:** `java version "<JAVA_VERSION>"` from the JDK's `release` file. IntelliJ re-detects it anyway.
- **Class roots, JDK 9+:** one `jrt://<home>!/<module>` per module in the `MODULES` line of `release`, in that order. If `release` has no `MODULES` line, the module names come from `jmods\*.jmod`, sorted. If neither exists, the apply stops: "Can't read the modules of temurin-17." 
- **Class roots, JDK 8:** one `jar://<home>/jre/lib/<x>.jar!/` per jar in `jre\lib` and then `jre\lib\ext`, sorted by name within each folder.
- **Source roots:** JDK 9+ with `lib\src.zip`: one `jar://<home>/lib/src.zip!/<module>` per module. JDK 8 with `src.zip` at the home: one `jar://<home>/src.zip!/`. No src.zip: empty composite.
- **Annotations and javadoc:** empty composites; IntelliJ attaches its own annotations.
- **Existing entries:**
  - Same name, same home → replaced in place (refreshes the roots after a JDK update).
  - Same name, different home → the apply stops: "IntelliJ already has a JDK called temurin-17 that points to D:\jdks\17 in IntelliJIdea2025.2. Rename it in IntelliJ, then apply again." Nothing is written anywhere.
  - Different name, same home (the user registered it before, e.g. as "17") → left alone, and ours is added next to it. Two entries for one folder are harmless, and the project then uses the same name in every IntelliJ version.
- **Same home** means the same absolute path after normalising, compared without case and ignoring slash direction and a trailing slash.

### Project JDK: `<project>\.idea\misc.xml`

```xml
<component name="ProjectRootManager" version="2" languageLevel="JDK_17" project-jdk-name="temurin-17" project-jdk-type="JavaSDK">
```

Set `project-jdk-name`, `project-jdk-type="JavaSDK"` and `languageLevel` (`JDK_1_8` for 8, `JDK_<n>` for 9+, e.g. `JDK_21`, `JDK_25`). Create the component if it's missing. Other attributes and children (like `<output>`) are kept. Language level follows the JDK so a switch from 17 to 8 doesn't leave a level the JDK can't compile; Maven and Gradle imports still set per-module levels from the build file.

### Maven: `<project>\.idea\workspace.xml`, component `MavenImportPreferences`

```xml
<component name="MavenImportPreferences">
  <option name="generalSettings">
    <MavenGeneralSettings>
      <option name="mavenHomeTypeForPersistence" value="CUSTOM" />
      <option name="customMavenHome" value="C:/Java/build-tools/maven-3.3.9" />
      <option name="mavenHome" value="C:/Java/build-tools/maven-3.3.9" />
    </MavenGeneralSettings>
  </option>
  <option name="importingSettings">
    <MavenImportingSettings>
      <option name="jdkForImporter" value="temurin-8" />
    </MavenImportingSettings>
  </option>
</component>
```

`customMavenHome` plus `mavenHomeTypeForPersistence` is what IntelliJ 2023.3+ reads; `mavenHome` is what older versions read, and newer ones resolve it to the same custom path. Only these options are set; other options in those elements are kept. Both spellings are written every time, so one writer serves every IntelliJ version; there's no minimum version. The component lives in `workspace.xml` (`@Storage(WORKSPACE_FILE)` in `MavenWorkspaceSettingsComponent`). If the file, the component or the inner elements are missing, they're created. Written only when the profile has Maven. The Maven runner already defaults to the project JDK, so it isn't touched.

### Gradle: `<project>\.idea\gradle.xml`, component `GradleSettings`

For every `GradleProjectSettings` under `linkedExternalProjectsSettings` (all of them; the file belongs to this project): set `distributionType` to `LOCAL`, `gradleHome` to the profile's Gradle folder, and `gradleJvm` to the SDK name. Written only when the profile has Gradle and the file has at least one linked Gradle project. If the project has no `gradle.xml` (never imported as Gradle), it's skipped with a note in the summary; the app doesn't link Gradle projects itself.

## Design

### Flow

1. Profiles tab, a profile selected: **Apply to IntelliJ project…** (next to Open terminal; same enable rule).
2. Folder chooser. The chosen folder must contain `.idea`; otherwise: "This folder has no .idea folder. Open it in IntelliJ once, close IntelliJ, then apply again."
3. The app checks, before showing anything:
   - The profile's JDK is installed. If not: "Install temurin 17 first." Missing Maven or Gradle doesn't stop the apply; that part is skipped and listed.
   - At least one IntelliJ IDEA config folder exists. If not: "IntelliJ IDEA wasn't found in %APPDATA%\JetBrains."
   - No IntelliJ IDEA process is running: any process whose image is `idea64.exe` or `idea.exe`, wherever it's installed (Toolbox included). Any running IDEA blocks, whichever config it uses. If one is: "Close IntelliJ IDEA first. It overwrites these files when it exits."
   - No SDK name clash (see above).
4. A confirmation lists what will change, e.g.:
   - "Register temurin-8 in IntelliJIdea2026.3 and IdeaIC2025.2" (config folders by name)
   - "Project JDK: temurin-8 (language level 8)"
   - "Maven: C:\Java\build-tools\maven-3.3.9, importer JDK temurin-8"
   - "Gradle: skipped, the project isn't linked to Gradle in IntelliJ"
5. On confirm, the work runs off the UI thread. The status line says "Applied Release 4.2 to my-project. Open it in IntelliJ." or the error.

### Writing safely

- All checks and all new file contents are worked out first; nothing is written until everything succeeds (a name clash in the second IntelliJ version means no file is touched).
- Before a file is changed, it's copied to `<file>.jkm-backup.new`. When every file is written, that copy replaces any older `<file>.jkm-backup`; when the apply fails, the files are restored from it and the older backup stays. If a file can't be restored, the error says which one and where its earlier version is.
- Each file is written to `<file>.part` and moved into place, like the profile scripts.
- If a write fails part way, the files already written are put back from their backups, and the error is shown.
- The running-IntelliJ check is done again right before writing.

### Code shape

- New package `dev.jdktrustmanager.intellij` (no JavaFX):
  - `JdkRoots`: works out version, class roots and source roots from a JDK home.
  - `JdkTable`: reads/updates a `jdk.table.xml` document (find by name or home, add or replace an entry).
  - `ProjectFiles`: updates `misc.xml`, `workspace.xml`, `gradle.xml` documents.
  - `IdeaConfigs`: finds IntelliJ IDEA config folders under a given base folder.
  - `ProjectApply`: builds the plan (the summary lines and the new file contents) from a resolved profile, a project folder, the config folders and a "is IntelliJ running" check; then writes it.
- `ui`: the button on `ProfilesPane`, the folder chooser, the confirmation (a new `Confirmations` prompt), the background run and the status line.
- The `%APPDATA%` base folder and the process check are passed in, so tests use temp folders and a fake check.

## Decisions I made (please check)

- **Ant is left out of IntelliJ.** IntelliJ keeps its Ant installs in a non-shared settings file with a format I couldn't confirm in its source, and its Ant support is a legacy plugin. The profile terminal already covers Ant.
- **Language level follows the JDK** in `misc.xml`.
- **Every IntelliJ IDEA version found is updated**, not just the newest, so an older install opened later also has the JDK.
- **Our SDK name is always used**, even when the user already registered the same folder under another name, so the project points at one name in every IntelliJ version.
- **Maven is written in both the old and the new spelling**, so there's no minimum IntelliJ version.
- **If a write fails part way, the earlier files are restored** from their backups.
- **Any running IntelliJ IDEA blocks the apply**, not only the one using a given config folder.
- **One backup per file** (`.jkm-backup`), overwritten on the next successful apply.

## Left to the builder

- Exact UI wording beyond the messages above, and where the button sits in the row.
- How XML is pretty-printed (IntelliJ reformats on save).
- How the process check is implemented (`ProcessHandle` is fine).
