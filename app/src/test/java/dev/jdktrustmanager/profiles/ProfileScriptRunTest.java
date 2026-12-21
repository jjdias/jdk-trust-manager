package dev.jdktrustmanager.profiles;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs generated scripts through cmd.exe (hidden, piped) to check what they do, for plain and non-ASCII names. */
@EnabledOnOs(OS.WINDOWS)
class ProfileScriptRunTest {

    @TempDir
    Path temp;

    private Path script(String name) throws IOException {
        Path root = temp.resolve("root");
        Profile profile = new Profile(name, new JdkRef("temurin", 8), null, null, null);
        return ProfileScripts.write(root, List.of(profile), profile);
    }

    private String run(Path directory, Path script, String stdin, String... command) throws IOException, InterruptedException {
        Path home = Files.createDirectories(temp.resolve("home"));
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true);
        builder.environment().put("USERPROFILE", home.toString());
        builder.environment().put("JKM_TEST_SCRIPT", script.toString());
        Process process = builder.start();
        process.getOutputStream().write(stdin.getBytes(StandardCharsets.US_ASCII));
        process.getOutputStream().close();
        byte[] output = process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        return new String(output, StandardCharsets.UTF_8);
    }

    private static final String PROBE = "echo JKM_CWD=%CD%\r\necho JKM_JAVA=%JAVA_HOME%\r\nexit\r\n";

    @ParameterizedTest
    @ValueSource(strings = {"Release 4.2", "Versão 1", "Release (2)"})
    void startedOnItsOwnOpensAPromptInTheUserFolder(String name) throws Exception {
        Path script = script(name);

        String output = run(script.getParent(), script, PROBE, "cmd.exe", "/d", "/c", script.toString());

        assertTrue(output.contains("JKM_CWD=" + temp.resolve("home")), output);
        assertTrue(output.contains("JKM_JAVA=" + temp.resolve("root").resolve("temurin-8")), output);
    }

    /** What PowerShell and the app's button do: cmd /c on the script, from some other folder. */
    @ParameterizedTest
    @ValueSource(strings = {"Release 4.2", "Versão 1"})
    void startedOnItsOwnElsewhereOpensAPromptThere(String name) throws Exception {
        Path script = script(name);
        Path project = Files.createDirectories(temp.resolve("project"));

        String output = run(project, script, PROBE, "cmd.exe", "/d", "/c", script.toString());

        assertTrue(output.contains("JKM_CWD=" + project), output);
        assertTrue(output.contains("JKM_JAVA=" + temp.resolve("root").resolve("temurin-8")), output);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Release 4.2", "Versão 1"})
    void calledFromAnOpenCmdKeepsTheFolder(String name) throws Exception {
        Path script = script(name);
        Path project = Files.createDirectories(temp.resolve("project"));

        String output = run(project, script, "call \"%JKM_TEST_SCRIPT%\"\r\n" + PROBE, "cmd.exe", "/d", "/k");

        assertTrue(output.contains("JKM_CWD=" + project), output);
        assertTrue(output.contains("JKM_JAVA=" + temp.resolve("root").resolve("temurin-8")), output);
    }
}
