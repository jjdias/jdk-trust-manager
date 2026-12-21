package dev.jdktrustmanager.profiles;

import dev.jdktrustmanager.buildtools.BuildTool;
import dev.jdktrustmanager.buildtools.BuildTools;
import dev.jdktrustmanager.model.Profile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The text of a profile's terminal script ({@code <root>\profiles\<name>.cmd}) and the file names those scripts get. */
public final class ProfileScript {

    /** Line 2 of every script the app writes starts with this; only marked files are overwritten or deleted. */
    public static final String MARKER = "rem Written by JDK Trust Manager";

    private static final String NL = "\r\n";
    private static final Pattern RESERVED = Pattern.compile("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]");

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
        lines.add(MARKER + " for the profile " + name + ". It is rewritten when the profile changes; edits here are lost.");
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
        lines.add("set \"PATH=" + path + "%PATH%\"");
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

    private static String missingCheck(String path, String label) {
        return "if not exist \"" + escapeValue(path) + "\" echo Not installed: " + escapeText(label) + ". Install it in JDK Trust Manager.";
    }

    /** Profile name to file name (without {@code .cmd}), in list order; later names that clash get " (2)", " (3)"… */
    public static Map<String, String> fileNames(List<Profile> profiles) {
        Map<String, String> names = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        for (Profile profile : profiles) {
            String base = clean(profile.name());
            String candidate = base;
            for (int n = 2; !taken.add(candidate.toLowerCase(Locale.ROOT)); n++) {
                candidate = base + " (" + n + ")";
            }
            names.put(profile.name(), candidate);
        }
        return names;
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
