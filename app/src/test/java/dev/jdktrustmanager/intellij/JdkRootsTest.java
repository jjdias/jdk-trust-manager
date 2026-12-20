package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdkRootsTest {

    @TempDir
    Path temp;

    private static String u(Path home) {
        return home.toString().replace('\\', '/');
    }

    private static void file(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    @Test
    void modularJdkUsesModulesLine() throws IOException {
        Path home = temp.resolve("temurin-17");
        file(home.resolve("release"), "JAVA_VERSION=\"17.0.13\"\nMODULES=\"java.base java.logging\"\n");
        file(home.resolve("lib/src.zip"), "x");
        JdkRoots.JdkInfo info = JdkRoots.read(home, 17);
        String u = u(home);
        assertEquals("temurin-17", info.name());
        assertEquals("java version \"17.0.13\"", info.version());
        assertEquals(List.of("jrt://" + u + "!/java.base", "jrt://" + u + "!/java.logging"), info.classRoots());
        assertEquals(List.of("jar://" + u + "/lib/src.zip!/java.base", "jar://" + u + "/lib/src.zip!/java.logging"),
                info.sourceRoots());
    }

    @Test
    void modularJdkFallsBackToJmods() throws IOException {
        Path home = temp.resolve("temurin-17");
        file(home.resolve("release"), "JAVA_VERSION=\"17.0.13\"\n");
        file(home.resolve("jmods/java.sql.jmod"), "x");
        file(home.resolve("jmods/java.base.jmod"), "x");
        JdkRoots.JdkInfo info = JdkRoots.read(home, 17);
        String u = u(home);
        assertEquals(List.of("jrt://" + u + "!/java.base", "jrt://" + u + "!/java.sql"), info.classRoots());
        assertEquals(List.of(), info.sourceRoots());
    }

    @Test
    void modularJdkWithoutModulesIsRefused() throws IOException {
        Path home = temp.resolve("temurin-17");
        file(home.resolve("release"), "JAVA_VERSION=\"17.0.13\"\n");
        IOException ex = assertThrows(IOException.class, () -> JdkRoots.read(home, 17));
        assertEquals("Can't read the modules of temurin-17.", ex.getMessage());
    }

    @Test
    void jdk8UsesJreJars() throws IOException {
        Path home = temp.resolve("temurin-8");
        file(home.resolve("release"), "JAVA_VERSION=\"1.8.0_432\"\n");
        file(home.resolve("jre/lib/rt.jar"), "x");
        file(home.resolve("jre/lib/charsets.jar"), "x");
        file(home.resolve("jre/lib/ext/dnsns.jar"), "x");
        file(home.resolve("jre/lib/readme.txt"), "x");
        file(home.resolve("src.zip"), "x");
        JdkRoots.JdkInfo info = JdkRoots.read(home, 8);
        String u = u(home);
        assertEquals("java version \"1.8.0_432\"", info.version());
        assertEquals(List.of("jar://" + u + "/jre/lib/charsets.jar!/", "jar://" + u + "/jre/lib/rt.jar!/",
                "jar://" + u + "/jre/lib/ext/dnsns.jar!/"), info.classRoots());
        assertEquals(List.of("jar://" + u + "/src.zip!/"), info.sourceRoots());
    }


    @Test
    void missingJavaVersionFallsBackToMajor() throws IOException {
        Path home = temp.resolve("temurin-17");
        file(home.resolve("release"), "MODULES=\"java.base\"\n");
        assertEquals("java version \"17\"", JdkRoots.read(home, 17).version());
    }

    @Test
    void extraWhitespaceInModulesIsIgnored() throws IOException {
        Path home = temp.resolve("temurin-17");
        file(home.resolve("release"), "JAVA_VERSION=\"17\"\nMODULES=\"  java.base \t  java.logging  \"\n");
        assertEquals(List.of("jrt://" + u(home) + "!/java.base", "jrt://" + u(home) + "!/java.logging"),
                JdkRoots.read(home, 17).classRoots());
    }
}
