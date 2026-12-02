# Ivy inside Ant (short design)

Branch: `ivy-in-ant`. Builds on the Ant tab (stage 1, "Build tools").

## Why

The newer versions of the user's projects resolve dependencies with Apache Ivy, run as Ant tasks. Ivy has to be in the Ant that runs the build. Today the app installs Ant but not Ivy, so the user copies the jar by hand into each Ant folder. A button on the Ant tab should do that, offering a version that works with the Java the project runs on.

## What

- **Where:** **Ant → Installed**. A new **Install Ivy…** button acts on the selected Ant version, and a **Remove Ivy** button removes it.
- **Choosing the version:** a dialog lists the Ivy releases, newest first.
  - The suggested version is already selected (see "Suggestion").
  - Each row shows the Java it needs, for example `2.5.3   (Java 8+)`.
  - Rows that need a newer Java than the suggestion's target are marked `(needs Java 8, profiles use 6)`. They can still be chosen, but the confirmation repeats the warning.
  - Pre-releases are hidden unless "show pre-releases" is on, the same setting the tool Versions screens use.
- **Where Ivy goes:** only the Ivy jar is copied, as `<Ant home>\lib\ivy-<version>.jar`. Ivy's optional dependencies (the `with-deps` zip) are not installed.
- **Seeing it:** the Installed list shows `[Ivy 2.5.3]` on an Ant row that has Ivy. Ivy is detected from the files in `lib`, so an adopted Ant that already had Ivy shows it too.
- **Profiles:** nothing changes. Ivy lives in that Ant's folder, so every profile using that Ant version gets it.

## Suggestion

The minimum Java for each Ivy line comes from Ivy's compatibility page (2.6.0 docs, checked 2026-12-01):

| Ivy | Minimum Java |
|-----|--------------|
| up to 2.3.x | 1.4 |
| 2.4.0 | 5 |
| 2.5.0 | 7 |
| 2.5.1 and later | 8 |

- The target Java is the lowest JDK major among the profiles that use this Ant version.
- When no profile uses it, the target is the Ant version's own minimum Java (`BuildTools.ANT.javaRange`). The "any" value for Ant before 1.8 counts as 1.4.
- The suggestion is the newest final release whose minimum Java is at or below the target. When the version list can't be fetched, the dialog says so and installs nothing.

## Download and verification

- **Versions** come from the folder listing at `https://archive.apache.org/dist/ant/ivy/`, cached like the other tool lists.
- **The zip** is `https://archive.apache.org/dist/ant/ivy/<v>/apache-ivy-<v>-bin.zip`.
- **Verification** follows the rule agreed for Ant:
  - The `.asc` signature is checked against the Ant KEYS file (`https://downloads.apache.org/ant/KEYS`, which signs Ivy too).
  - When the keys or the signature can't be fetched, the strongest published checksum is used instead, with the existing warning. Old releases publish `.sha` (SHA-1) and `.md5`, newer ones `.sha1` and `.sha512`, so the checksum order is `.sha512`, `.sha1`, `.sha`, `.md5`.
- **The jar:** the zip holds exactly one `ivy*.jar` directly in its top folder (not in `lib`). It must contain `org/apache/ivy/ant/antlib.xml`, otherwise the install fails and nothing in the Ant folder changes.

## Safety rules

- **Only managed Ant folders.** Ivy is installed only into Ant versions under `build-tools`. A pinned Ant refuses Ivy changes until it's unpinned (my call: pin means "don't change this folder").
- **No repeat downloads.** When the same Ivy version is already in that Ant, Install says so and downloads nothing.
- **Replacing an Ivy.** When a different Ivy is already there (one or more `ivy*.jar` files), the confirmation names them. They are deleted only after the new jar has downloaded, verified, and been copied in.
- **Confirmations.** Install, Replace, and Remove all confirm first, with Cancel as the default (`Confirmations` and `ConfirmDialog`).
- **Threads.** The job runs on the `WorkQueue`. Fetching the list stays off the FX thread.

## Approaches

1. **Ivy as an add-on to one Ant version (chosen by the user).** The jar goes into that Ant's `lib`, matching how Ivy's own docs say to install it.
2. **Ivy as a fourth tool with its own tab and folder.** Rejected: Ant only sees it through `-lib` or `ANT_ARGS`, which adds more Windows variables, and it isn't "Ivy inside Ant".
3. **Copy to `%USERPROFILE%\.ant\lib`.** Rejected: one Ivy would apply to every Ant at once, which breaks per-project switching.

## Non-goals

- Ivy's optional dependencies, Ivy settings files, and `IVY_HOME`.
- Ivy in Ant installs outside `build-tools`.
- Making the Ivy version part of a profile.

## Tests (automated)

- **Version list:** parsing the archive listing, including pre-release folders.
- **Minimum Java:** for 2.3.0, 2.4.0, 2.5.0, 2.5.1, and 2.6.0.
- **Suggestion:**
  - with profiles on Java 6, 8, and 21;
  - with no profile, for Ant 1.7, 1.9, and 1.10.
- **Checksum order**, including the old `.sha` name.
- **Installer**, on temp folders:
  - the jar is copied to `lib`, named `ivy-<v>.jar`;
  - a zip without `antlib.xml` changes nothing;
  - the old Ivy is removed only after the new one is in;
  - the same version is refused before any download;
  - a pinned Ant is refused, and so is a folder outside `build-tools`.
- **Detection:** reading the version from the jar's file name, and when the name has no version, from the manifest.
- **Confirmations:** the Install, Replace, and Remove texts, plus the Java warning.

The UI check is the user's.

## Left to the builder

- How `ToolVerifier` is generalized to verify Ivy, which isn't a `BuildTool` with launchers or PATH entries.
- The dialog's exact layout.
