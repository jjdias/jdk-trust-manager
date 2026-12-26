# Profile terminals: short design

Roadmap stage 3. Size: a small change.

## Why

Open a terminal that is already set up for a profile (JAVA_HOME, the Maven, Ant or Gradle variables, PATH) without touching the user environment. Then two contexts can run side by side: for example, a build of the old release in one window and work on a new feature in another.

## Goals

- An **Open terminal** button for a profile on the Profiles tab and in the profile switcher at the top.
- One `.cmd` script per profile that also works outside the app: double-click, the Start menu, a Windows Terminal profile, or an IDE terminal.
- The button runs that same script, so the app and the shortcut always behave the same way.

## Non-goals

- No change to the user or system environment. The registry is never written.
- No PowerShell `.ps1` scripts for now. A `.cmd` works from every place listed above.
- No per-profile start folder for now. The terminal opens in the user folder (`%USERPROFILE%`).
- No Windows Terminal integration (writing its settings file) and no Start menu entries made by the app.

## Anti-goals

- A script that quietly gives a different Java than the profile shows.
- Any personal or machine detail in tracked files (the scripts live in the user's root folder, never in the repo).

## Approaches

1. **One script per profile, and the button runs it (chosen).** The app writes the scripts and keeps them current. The button opens a new console with `cmd /k` on that file. This gives one source of truth, and the scripts are readable and easy to test.
2. App sets the environment in Java for the button, and writes the scripts separately. Rejected: two ways to reach the same result, and they can drift apart.
3. Shortcuts call `JdkTrustManager.exe --terminal <name>`. Rejected: it starts the JVM on every open, it needs a command-line mode in a JavaFX app, and it can't be used as a Windows Terminal profile.

## Design

- **Where:** `<root>\profiles\<name>.cmd`, where `<root>` is the install root from Settings (default `C:\Java`).
- **What a script does:**
  - `setlocal` is not used, because the window should keep the variables.
  - Sets `JAVA_HOME` and each tool's home variables (`BuildTool.homeVariables()`) for the tools in the profile. It clears the home variables of tools not in the profile.
  - Puts `%JAVA_HOME%\bin` and the profile's tool bins in front of the current `%PATH%`.
  - Sets the window title to the profile name and prints one line that describes the profile (`ProfileResolver.describe`).
  - Changes to `%USERPROFILE%`.
  - If a folder is missing when the script runs, it prints which one and how to install it, then still opens.
- **Kept current:** the app rewrites all scripts, and deletes scripts whose profile is gone, at startup and after any profile save, delete, JDK or tool install or remove, or root change. It only touches `.cmd` files it wrote. It recognises them by a marker comment on the second line, so a user's own files in that folder are left alone.
- **Button:**
  - On the Profiles tab, a button next to Activate.
  - In the switcher, an "Open terminal" item next to the profile list.
  - Both rewrite that profile's script first, then start `cmd.exe /k "<script>"` in a new console window.
  - If the profile has missing parts, the button still works but first shows the same "missing" note the Activate flow uses.
- **Code shape:**
  - A pure `profiles/ProfileScript` that builds the script text from a `Resolved` profile and is unit-tested on exact text.
  - A `profiles/ProfileScripts` that syncs the folder and is tested against a temp folder.
  - A small UI launcher behind an interface, so tests don't open windows.

## Calls I made (check these)

- PATH is changed by **prepending** at run time, not by baking in a full PATH. Other Java and tool entries stay further back, but the profile's always win. The script stays correct when the user PATH changes later. What a script added is kept in `JKM_PATH`, and the next profile's script in the same window takes it out first.
- File names:
  - The profile name with characters Windows or cmd can't take (`\ / : * ? " < > | % ! ^ &`) replaced by `_`.
  - If two profiles end up with the same file name, the later one gets ` (2)`. A profile keeps the file name its script already has, so deleting another profile never makes a shortcut open the wrong one.
  - The script prints the real profile name in its title and header.
- Values in the script are written as `set "NAME=value"`, with `%` doubled so paths with odd characters work.

## Left to the builder

- Exact placement and wording of the buttons, following the existing Profiles tab and switcher style.
- How the sync hooks into the existing change notifications (`ToolContext`, `ProfileState`).
- README and roadmap updates.
