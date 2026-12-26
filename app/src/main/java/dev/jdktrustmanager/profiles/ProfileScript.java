package dev.jdktrustmanager.profiles;

import dev.jdktrustmanager.buildtools.BuildTool;
import dev.jdktrustmanager.buildtools.BuildTools;
import dev.jdktrustmanager.model.Profile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The text of a profile's terminal script ({@code <root>\profiles\<name>.cmd}) and the file names those scripts get. */
public final class ProfileScript {

    /** Line 2 of every script the app writes starts with this; only marked files are overwritten or deleted. */
    public static final String MARKER = "rem Written by JDK Trust Manager";

    private static final String NL = "\r\n";
    /** Device names, which Windows reserves with any extension too (CON.txt). */
    private static final Pattern RESERVED = Pattern.compile(
            "(?i)(CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(COM|LPT)[1-9\u00b9\u00b2\u00b3]) *(\\..*)?");

    private ProfileScript() {
    }

    /**
     * Sets JAVA_HOME and every tool's home variables (empty for tools not in the profile), puts the profile's bins in
     * front of PATH, reports missing folders, and opens a prompt in the user folder only when started on its own.
     */
    public static String text(ProfileResolver.Resolved resolved) {
        String name = escapeText(resolved.profile().name().trim());
        List<String> lines = new ArrayList<>();
        lines.add("@echo off");
        lines.add(header(resolved.profile().name()));
        lines.add("title " + name);
        lines.add("set \"JAVA_HOME=" + escapeValue(resolved.jdk().folder().toString()) + "\"");
        StringBuilder path = new StringBuilder("%JAVA_HOME%\\bin;");
        List<String> checks = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        checks.add(missingCheck(resolved.jdk().folder().resolve("bin").resolve("java.exe").toString(), resolved.jdk().label()));
        labels.add(resolved.jdk().label());
        for (BuildTool tool : BuildTools.ALL) {
            ProfileResolver.Slot slot = resolved.tools().get(tool.tool());
            for (String variable : tool.homeVariables()) {
                lines.add("set \"" + variable + "=" + (slot == null ? "" : escapeValue(slot.folder().toString())) + "\"");
            }
            if (slot != null) {
                path.append(tool.pathEntry()).append(';');
                checks.add(missingCheck(slot.folder().resolve("bin").toString(), slot.label()));
                labels.add(slot.label());
            }
        }
        // JKM_PATH holds what the last profile script put on PATH in this window. It is taken out first, so switching
        // profiles leaves nothing of the previous one behind and keeps anything else that was added since.
        lines.add("setlocal EnableDelayedExpansion");
        lines.add("set \"JKM_REST=!PATH!\"");
        lines.add("if defined JKM_PATH set \"JKM_REST=!PATH:%JKM_PATH%=!\"");
        lines.add("for /f \"delims=\" %%P in (\"\"!JKM_REST!\"\") do endlocal & set \"PATH=%%~P\"");
        if (searchable(resolved)) {
            lines.add("set \"JKM_PATH=" + path + "\"");
            lines.add("set \"PATH=%JKM_PATH%%PATH%\"");
        } else {
            lines.add("set \"JKM_PATH=\"");
            lines.add("set \"PATH=" + path + "%PATH%\"");
        }
        lines.addAll(checks);
        lines.add("echo Profile " + name + ": " + escapeText(String.join(", ", labels)));
        // Started on its own (double-click, Start menu, Windows Terminal, the app) when cmd's own command line names
        // this file; cmd compares the text itself, so non-ASCII names work. Typed into an open cmd, it stops here.
        // Its quotes are dropped first, or they would split the comparison. The helper variable ends with endlocal.
        lines.add("setlocal EnableDelayedExpansion");
        lines.add("set \"JKM_LINE=!cmdcmdline:\"=!\"");
        lines.add("if /i \"!JKM_LINE:%~nx0=!\"==\"!JKM_LINE!\" (endlocal & goto :eof)");
        lines.add("endlocal");
        // Only a double-click starts in the script's own folder; anywhere else (a project, the user folder) stays put.
        lines.add("if /i \"%CD%\\\"==\"%~dp0\" cd /d \"%USERPROFILE%\"");
        // Parsed whole before the prompt starts: nothing is read from this file afterwards, and one exit closes it.
        lines.add("cmd /k & exit");
        if (lines.stream().anyMatch(line -> line.chars().anyMatch(c -> c > 127))) {
            lines.add(2, "chcp 65001 >nul");
        }
        return String.join(NL, lines) + NL;
    }

    /** cmd can't search for text with ! or = in it; a wrong search would wipe PATH, so such folders aren't remembered. */
    private static boolean searchable(ProfileResolver.Resolved resolved) {
        return Stream.concat(Stream.of(resolved.jdk()), resolved.tools().values().stream())
                .map(slot -> slot.folder().toString())
                .noneMatch(folder -> folder.contains("!") || folder.contains("="));
    }

    /** Line 2 of the script of the profile called {@code name}: says whose script it is. */
    static String header(String name) {
        return MARKER + " for the profile " + escapeText(name.trim()) + ". It is rewritten when the profile changes; edits here are lost.";
    }

    private static String missingCheck(String path, String label) {
        return "if not exist \"" + escapeValue(path) + "\" echo Not installed: " + escapeText(label) + ". Install it in JDK Trust Manager.";
    }

    /** The file names when no script exists yet. */
    static Map<String, String> fileNames(List<Profile> profiles) {
        return fileNames(profiles, Map.of());
    }

    /**
     * Profile name to file name (without {@code .cmd}), in list order; later names that clash get " (2)", " (3)"…
     * A profile keeps the name its script already has, so a shortcut never ends up opening another profile.
     *
     * @param headers line 2 of each existing script, by file name without {@code .cmd}
     */
    static Map<String, String> fileNames(List<Profile> profiles, Map<String, String> headers) {
        Map<String, String> names = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        for (Profile profile : profiles) {
            String kept = existing(profile, headers);
            names.put(profile.name(), kept);
            if (kept != null) {
                taken.add(kept.toLowerCase(Locale.ROOT));
            }
        }
        for (Profile profile : profiles) {
            if (names.get(profile.name()) != null) {
                continue;
            }
            String base = clean(profile.name());
            String candidate = base;
            for (int n = 2; !taken.add(candidate.toLowerCase(Locale.ROOT)); n++) {
                candidate = base + " (" + n + ")";
            }
            names.put(profile.name(), candidate);
        }
        return names;
    }

    /** The file name {@code profile}'s script has now (the lowest number if it has several), or null when it has none. */
    private static String existing(Profile profile, Map<String, String> headers) {
        String header = header(profile.name());
        Pattern own = Pattern.compile(Pattern.quote(clean(profile.name())) + "( \\(\\d+\\))?",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return headers.entrySet().stream()
                .filter(entry -> header.equals(entry.getValue()) && own.matcher(entry.getKey()).matches())
                .map(Map.Entry::getKey)
                .min(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
                .orElse(null);
    }

    private static String clean(String name) {
        String text = (name == null ? "" : name.trim()).replaceAll("[\\\\/:*?\"<>|%!^&=\\p{Cntrl}]", "_");
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '.' || text.charAt(end - 1) == ' ')) {
            end--;
        }
        text = text.substring(0, end);
        if (text.isEmpty()) {
            return "profile";
        }
        return RESERVED.matcher(text).matches() ? "_" + text : text;
    }

    /** For rem, title, and echo lines: carets first, then the other metacharacters, then percent signs. */
    static String escapeText(String text) {
        return text.replaceAll("\\p{Cntrl}", " ").replace("^", "^^").replace("&", "^&").replace("|", "^|").replace("<", "^<").replace(">", "^>")
                .replace("%", "%%");
    }

    /** For values inside {@code set "NAME=value"} and quoted paths: only percent signs. */
    static String escapeValue(String text) {
        return text.replace("%", "%%");
    }
}
