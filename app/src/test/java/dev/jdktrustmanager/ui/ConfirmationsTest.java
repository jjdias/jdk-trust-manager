package dev.jdktrustmanager.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ConfirmationsTest {

    @Test
    void removeJdkNamesTheFolderAndSaysItCannotBeUndone() {
        Confirmations.Prompt prompt = Confirmations.removeJdk("C:\\Java\\temurin-17");
        assertEquals("Remove", prompt.action());
        assertTrue(prompt.message().contains("C:\\Java\\temurin-17"));
        assertTrue(prompt.message().contains("can't be undone"));
    }

    @Test
    void setJavaHomeMentionsPathCleanupOnlyWhenChosen() {
        Confirmations.Prompt keep = Confirmations.setJavaHome("C:\\Java\\temurin-21", false);
        Confirmations.Prompt clean = Confirmations.setJavaHome("C:\\Java\\temurin-21", true);
        assertTrue(keep.message().contains("C:\\Java\\temurin-21"));
        assertFalse(keep.message().contains("Other Java entries"));
        assertTrue(clean.message().contains("Other Java entries will be removed"));
    }

    @Test
    void removeUrlSaysImportedCertificatesStay() {
        Confirmations.Prompt prompt = Confirmations.removeUrl("https://example.test");
        assertTrue(prompt.message().contains("https://example.test"));
        assertTrue(prompt.message().contains("stay in each JDK"));
    }

    @Test
    void adoptSaysWhetherItCopiesOrStaysInPlace() {
        Confirmations.Prompt copy = Confirmations.adopt("C:\\Program Files\\Zulu\\zulu-17", "C:\\Java\\zulu-17", false);
        Confirmations.Prompt inPlace = Confirmations.adopt("C:\\Java\\temurin-21", "C:\\Java\\temurin-21", true);
        assertEquals("Copy and adopt", copy.action());
        assertTrue(copy.message().contains("original stays"));
        assertEquals("Adopt", inPlace.action());
        assertTrue(inPlace.message().contains("Nothing is moved"));
    }

    @Test
    void updateNamesBothVersions() {
        Confirmations.Prompt prompt = Confirmations.update("C:\\Java\\temurin-21", "21.0.13", "21.0.14+7");
        assertTrue(prompt.message().contains("21.0.13"));
        assertTrue(prompt.message().contains("21.0.14+7"));
        assertTrue(prompt.message().contains("old version is put back"));
    }

    @Test
    void installToolNamesTheFolderAndHowItIsChecked() {
        Confirmations.Prompt signed = Confirmations.installTool("Maven", "3.3.9", "C:\\Java\\build-tools\\maven-3.3.9", true);
        Confirmations.Prompt gradle = Confirmations.installTool("Gradle", "8.10.2", "C:\\Java\\build-tools\\gradle-8.10.2", false);
        assertEquals("Install", signed.action());
        assertTrue(signed.message().contains("C:\\Java\\build-tools\\maven-3.3.9"));
        assertTrue(signed.message().contains("signing keys"));
        assertTrue(gradle.message().contains("SHA-256"));
    }

    @Test
    void setToolPathIncludesTheJavaWarningWhenGiven() {
        Confirmations.Prompt plain = Confirmations.setToolPath("Maven", "4.0.0", null);
        Confirmations.Prompt warned = Confirmations.setToolPath("Maven", "4.0.0", "Maven 4.0.0 needs Java 17 or newer; JAVA_HOME is Java 8.");
        assertTrue(plain.message().contains("MAVEN") || plain.message().contains("Maven 4.0.0"));
        assertTrue(warned.message().contains("needs Java 17 or newer"));
    }

    @Test
    void removeToolAndRemoveFromPathNameWhatChanges() {
        assertTrue(Confirmations.removeTool("Ant", "1.9.16", "C:\\Java\\build-tools\\ant-1.9.16").message().contains("C:\\Java\\build-tools\\ant-1.9.16"));
        assertTrue(Confirmations.removeToolFromPath("Maven", java.util.List.of("MAVEN_HOME", "M2_HOME")).message().contains("M2_HOME"));
    }

    @Test
    void removeJavaFromPathNamesJavaHomeAndKeepsTools() {
        Confirmations.Prompt prompt = Confirmations.removeJavaFromPath();
        assertEquals("Remove from PATH", prompt.action());
        assertTrue(prompt.message().contains("JAVA_HOME"));
        assertTrue(prompt.message().contains("Maven, Ant, and Gradle"));
    }

    @Test
    void activateProfileListsChangesWarningsAndThePath() {
        Confirmations.Prompt prompt = Confirmations.activateProfile("Release 4.2",
                java.util.List.of("temurin 8 → JAVA_HOME", "Gradle → off PATH"),
                java.util.List.of("Maven 4.0.0 needs Java 17 or newer; this profile's JDK is Java 8."),
                "%JAVA_HOME%\\bin;C:\\Windows");
        assertEquals("Activate Release 4.2", prompt.title());
        assertEquals("Activate", prompt.action());
        assertTrue(prompt.message().contains("temurin 8 → JAVA_HOME"));
        assertTrue(prompt.message().contains("Gradle → off PATH"));
        assertTrue(prompt.message().contains("needs Java 17"));
        assertTrue(prompt.message().contains("C:\\Windows"));
    }

    @Test
    void activateProfileWarnsAboutEntriesThatStayOnPath() {
        Confirmations.Prompt prompt = Confirmations.activateProfile("Bare", java.util.List.of("Maven → off PATH"), java.util.List.of(),
                java.util.List.of("C:\\tools\\apache-maven-3.6.3\\bin stays on PATH and still provides Maven."), "%JAVA_HOME%\\bin");
        assertTrue(prompt.message().contains("C:\\tools\\apache-maven-3.6.3\\bin stays on PATH"));
        assertTrue(prompt.message().contains("Environment screen"));
    }

    @Test
    void installMissingSaysWhatCannotBeInstalled() {
        Confirmations.Prompt prompt = Confirmations.installMissing("Release 4.2", java.util.List.of("Maven 3.3.9"), java.util.List.of("acme-builds 8"));
        assertEquals("Install the others", prompt.action());
        assertTrue(prompt.message().contains("Maven 3.3.9"));
        assertTrue(prompt.message().contains("acme-builds 8") && prompt.message().contains("can't be installed automatically"));
        assertEquals("Install and activate",
                Confirmations.installMissing("Release 4.2", java.util.List.of("Maven 3.3.9"), java.util.List.of()).action());
        assertTrue(Confirmations.deleteProfile("Main").message().contains("isn't changed"));
    }

    @Test
    void applyToIntellijListsChanges() {
        Confirmations.Prompt prompt = Confirmations.applyToIntellij("Release 4.2", "legacy-app",
                java.util.List.of("Register temurin-8 in IntelliJIdea2026.3", "Project JDK: temurin-8 (language level 8)"));
        assertEquals("Apply to IntelliJ project", prompt.title());
        assertEquals("Apply", prompt.action());
        assertEquals("Apply Release 4.2 to legacy-app?\n\n"
                + "• Register temurin-8 in IntelliJIdea2026.3\n• Project JDK: temurin-8 (language level 8)"
                + "\n\nKeep IntelliJ IDEA closed until this finishes. Each changed file is backed up as <file>.jkm-backup first.",
                prompt.message());
    }

    @Test
    void syncAllMentionsBackups() {
        assertTrue(Confirmations.syncAll().message().contains("backup"));
    }

    @Test
    void installIvyNamesTheAntFolderAndHowItIsChecked() {
        Confirmations.Prompt prompt = Confirmations.installIvy("1.10.15", "2.5.3", "C:\\Java\\build-tools\\ant-1.10.15", null, java.util.List.of());
        assertEquals("Install", prompt.action());
        assertTrue(prompt.message().contains("Ivy 2.5.3"));
        assertTrue(prompt.message().contains("C:\\Java\\build-tools\\ant-1.10.15"));
        assertTrue(prompt.message().contains("signing keys"));
    }

    @Test
    void installIvyReplaceNamesTheOldJars() {
        Confirmations.Prompt prompt = Confirmations.installIvy("1.10.15", "2.5.3", "C:\\ant", null,
                java.util.List.of("ivy-2.4.0.jar", "ivy.jar"));
        assertEquals("Replace", prompt.action());
        assertTrue(prompt.message().contains("ivy-2.4.0.jar") && prompt.message().contains("ivy.jar"));
    }

    @Test
    void installIvyPutsTheJavaWarningFirst() {
        Confirmations.Prompt prompt = Confirmations.installIvy("1.9.16", "2.5.3", "C:\\ant", "Ivy 2.5.3 needs Java 8.", java.util.List.of());
        assertTrue(prompt.message().startsWith("Ivy 2.5.3 needs Java 8."));
    }

    @Test
    void removeIvyNamesTheJars() {
        Confirmations.Prompt prompt = Confirmations.removeIvy("1.10.15", java.util.List.of("ivy-2.5.3.jar"));
        assertEquals("Remove", prompt.action());
        assertTrue(prompt.message().contains("ivy-2.5.3.jar"));
        assertTrue(prompt.message().contains("1.10.15"));
    }

    @Test
    void finishIvyReplaceNamesTheOtherJarsAndSaysNothingIsDownloaded() {
        Confirmations.Prompt prompt = Confirmations.finishIvyReplace("1.10.15", "2.5.3", java.util.List.of("ivy-2.4.0.jar"));
        assertEquals("Replace", prompt.action());
        assertTrue(prompt.message().contains("ivy-2.4.0.jar"));
        assertTrue(prompt.message().contains("Ivy 2.5.3"));
        assertTrue(prompt.message().contains("deleted"));
        assertTrue(prompt.message().contains("nothing will be downloaded"));
    }

    @Test
    void applyToIntellijWithoutLinesSkipsTheList() {
        assertEquals("Apply Main to app?"
                + "\n\nKeep IntelliJ IDEA closed until this finishes. Each changed file is backed up as <file>.jkm-backup first.",
                Confirmations.applyToIntellij("Main", "app", java.util.List.of()).message());
    }
}
