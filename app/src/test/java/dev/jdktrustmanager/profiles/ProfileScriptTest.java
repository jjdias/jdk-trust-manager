package dev.jdktrustmanager.profiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.model.Tool;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProfileScriptTest {

    private static final Path ROOT = Path.of("C:\\Java");

    private static ProfileResolver.Resolved resolved(String name, Path jdkFolder, String maven, String ant) {
        Profile profile = new Profile(name, new JdkRef("temurin", 8), maven, ant, null);
        ProfileResolver.Slot jdk = new ProfileResolver.Slot("temurin 8", jdkFolder, false);
        Map<Tool, ProfileResolver.Slot> tools = new LinkedHashMap<>();
        if (maven != null) {
            tools.put(Tool.MAVEN, new ProfileResolver.Slot("Maven " + maven, ROOT.resolve("build-tools").resolve("maven-" + maven), false));
        }
        if (ant != null) {
            tools.put(Tool.ANT, new ProfileResolver.Slot("Ant " + ant, ROOT.resolve("build-tools").resolve("ant-" + ant), false));
        }
        return new ProfileResolver.Resolved(profile, jdk, tools, List.of());
    }

    private static List<String> lines(String text) {
        return List.of(text.split("\r\n"));
    }

    @Test
    void matchesTheExactScript() {
        String expected = String.join("\r\n",
                "@echo off",
                "rem Written by JDK Trust Manager for the profile Release 4.2. It is rewritten when the profile changes; edits here are lost.",
                "title Release 4.2",
                "set \"JAVA_HOME=C:\\Java\\temurin-8\"",
                "set \"MAVEN_HOME=C:\\Java\\build-tools\\maven-3.3.9\"",
                "set \"M2_HOME=C:\\Java\\build-tools\\maven-3.3.9\"",
                "set \"ANT_HOME=C:\\Java\\build-tools\\ant-1.9.16\"",
                "set \"GRADLE_HOME=\"",
                "setlocal EnableDelayedExpansion",
                "set \"JKM_REST=!PATH!\"",
                "if defined JKM_PATH set \"JKM_REST=!PATH:%JKM_PATH%=!\"",
                "for /f \"delims=\" %%P in (\"\"!JKM_REST!\"\") do endlocal & set \"PATH=%%~P\"",
                "set \"JKM_PATH=%JAVA_HOME%\\bin;%MAVEN_HOME%\\bin;%ANT_HOME%\\bin;\"",
                "set \"PATH=%JKM_PATH%%PATH%\"",
                "if not exist \"C:\\Java\\temurin-8\\bin\\java.exe\" echo Not installed: temurin 8. Install it in JDK Trust Manager.",
                "if not exist \"C:\\Java\\build-tools\\maven-3.3.9\\bin\" echo Not installed: Maven 3.3.9. Install it in JDK Trust Manager.",
                "if not exist \"C:\\Java\\build-tools\\ant-1.9.16\\bin\" echo Not installed: Ant 1.9.16. Install it in JDK Trust Manager.",
                "echo Profile Release 4.2: temurin 8, Maven 3.3.9, Ant 1.9.16",
                "setlocal EnableDelayedExpansion",
                "set \"JKM_LINE=!cmdcmdline:\"=!\"",
                "if /i \"!JKM_LINE:%~nx0=!\"==\"!JKM_LINE!\" (endlocal & goto :eof)",
                "endlocal",
                "if /i \"%CD%\\\"==\"%~dp0\" cd /d \"%USERPROFILE%\"",
                "cmd /k & exit") + "\r\n";

        assertEquals(expected, ProfileScript.text(resolved("Release 4.2", ROOT.resolve("temurin-8"), "3.3.9", "1.9.16")));
    }

    @Test
    void absentToolsAreCleared() {
        List<String> lines = lines(ProfileScript.text(resolved("Only JDK", ROOT.resolve("temurin-8"), null, null)));

        assertTrue(lines.contains("set \"MAVEN_HOME=\""));
        assertTrue(lines.contains("set \"M2_HOME=\""));
        assertTrue(lines.contains("set \"ANT_HOME=\""));
        assertTrue(lines.contains("set \"GRADLE_HOME=\""));
        assertTrue(lines.contains("set \"JKM_PATH=%JAVA_HOME%\\bin;\""));
    }

    @Test
    void metacharactersAreEscaped() {
        String name = "R&D 50% <x>|^";
        List<String> lines = lines(ProfileScript.text(resolved(name, ROOT.resolve("temurin-8"), null, null)));
        String escaped = "R^&D 50%% ^<x^>^|^^";

        assertEquals("title " + escaped, lines.get(2));
        assertEquals("rem Written by JDK Trust Manager for the profile " + escaped
                + ". It is rewritten when the profile changes; edits here are lost.", lines.get(1));
        assertTrue(lines.contains("echo Profile " + escaped + ": temurin 8"));
        assertEquals("R_D 50_ _x___", ProfileScript.fileNames(List.of(new Profile(name, new JdkRef("temurin", 8), null, null, null))).get(name));
    }

    @Test
    void percentInFolderIsDoubled() {
        List<String> lines = lines(ProfileScript.text(resolved("P", Path.of("C:\\Java%x\\temurin-8"), null, null)));

        assertTrue(lines.contains("set \"JAVA_HOME=C:\\Java%%x\\temurin-8\""));
    }

    /** cmd can't search for text with ! or = in it, so such folders aren't remembered (a wrong search would wipe PATH). */
    @Test
    void unsearchableFolderIsNotRemembered() {
        List<String> lines = lines(ProfileScript.text(resolved("P", Path.of("C:\\Ja!va\\temurin-8"), null, null)));

        assertTrue(lines.contains("set \"JKM_PATH=\""));
        assertTrue(lines.contains("set \"PATH=%JAVA_HOME%\\bin;%PATH%\""));
    }

    @Test
    void nonAsciiAddsCodePage() {
        List<String> accented = lines(ProfileScript.text(resolved("Versão 1", ROOT.resolve("temurin-8"), null, null)));
        List<String> plain = lines(ProfileScript.text(resolved("Version 1", ROOT.resolve("temurin-8"), null, null)));

        assertTrue(accented.get(1).startsWith(ProfileScript.MARKER));
        assertEquals("chcp 65001 >nul", accented.get(2));
        assertEquals("title Versão 1", accented.get(3));
        assertTrue(plain.get(1).startsWith(ProfileScript.MARKER));
        assertFalse(plain.contains("chcp 65001 >nul"));
    }

    private static List<Profile> named(String... names) {
        return java.util.Arrays.stream(names).map(name -> new Profile(name, new JdkRef("temurin", 8), null, null, null)).toList();
    }

    @Test
    void collidingNamesGetNumbers() {
        Map<String, String> files = ProfileScript.fileNames(named("a/b", "A_B", "a:b"));

        assertEquals(List.of("a/b", "A_B", "a:b"), List.copyOf(files.keySet()));
        assertEquals(List.of("a_b", "A_B (2)", "a_b (3)"), List.copyOf(files.values()));
    }

    @Test
    void equalsAndControlCharacters() {
        Map<String, String> files = ProfileScript.fileNames(named("a=b", "x\ty"));
        List<String> lines = lines(ProfileScript.text(resolved("x\ty", ROOT.resolve("temurin-8"), null, null)));

        assertEquals("a_b", files.get("a=b"));
        assertEquals("x_y", files.get("x\ty"));
        assertEquals("title x y", lines.get(2));
    }

    @Test
    void reservedAndEmptyNames() {
        Map<String, String> files = ProfileScript.fileNames(named("con", "...", "Lpt3", "name. "));

        assertEquals("_con", files.get("con"));
        assertEquals("profile", files.get("..."));
        assertEquals("_Lpt3", files.get("Lpt3"));
        assertEquals("name", files.get("name. "));
    }

    @Test
    void reservedNamesWithAnExtension() {
        Map<String, String> files = ProfileScript.fileNames(named("CON.txt", "nul.1.2", "com1 .x", "LPT²", "conin$", "Console.txt", "COM10"));

        assertEquals(List.of("_CON.txt", "_nul.1.2", "_com1 .x", "_LPT²", "_conin$", "Console.txt", "COM10"),
                List.copyOf(files.values()));
    }
}
