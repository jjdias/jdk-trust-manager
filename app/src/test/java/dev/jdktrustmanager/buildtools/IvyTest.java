package dev.jdktrustmanager.buildtools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.buildtools.Ivy.Target;
import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.model.Verification;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class IvyTest {

    private static Profile profile(String ant, int jdk) {
        return new Profile("p" + jdk, new JdkRef("temurin", jdk), null, ant, null);
    }

    @Test
    void versionsListsFoldersOnceInPageOrder() throws Exception {
        assertEquals(List.of("2.0.0-beta1", "2.0.0", "2.4.0", "2.5.0-rc1", "2.5.3", "2.6.0"),
                Ivy.versions(ParsersTest.fixture("ivy-listing.html")));
    }

    @Test
    void minimumJavaFollowsTheReleaseLine() {
        assertEquals(4, Ivy.minimumJava("2.3.0"));
        assertEquals(5, Ivy.minimumJava("2.4.0"));
        assertEquals(7, Ivy.minimumJava("2.5.0"));
        assertEquals(7, Ivy.minimumJava("2.5.0-rc1"));
        assertEquals(8, Ivy.minimumJava("2.5.1"));
        assertEquals(8, Ivy.minimumJava("2.6.0"));
    }

    @Test
    void targetUsesLowestProfileJdkIgnoringCase() {
        // The 1.10.15 profile is a distractor: profiles for other Ant versions are ignored.
        Target target = Ivy.target(List.of(profile("1.9.16-rc1", 8), profile("1.9.16-RC1", 6), profile("1.10.15", 4)), "1.9.16-rc1");
        assertEquals(new Target(6, "profiles use 6"), target);
    }

    @Test
    void targetFallsBackToWhatAntRunsOn() {
        assertEquals(new Target(5, "Ant 1.9.16 runs on Java 5"), Ivy.target(List.of(), "1.9.16"));
        assertEquals(4, Ivy.target(List.of(), "1.7.1").java());
        assertEquals(8, Ivy.target(List.of(), "1.10.15").java());
    }

    @Test
    void suggestPicksNewestFinalThatRuns() {
        List<String> versions = List.of("2.6.0", "2.5.3", "2.5.0-rc1", "2.4.0", "2.0.0");
        assertEquals(Optional.of("2.4.0"), Ivy.suggest(versions, 6));
        assertEquals(Optional.of("2.4.0"), Ivy.suggest(versions, 7));
        assertEquals(Optional.of("2.6.0"), Ivy.suggest(versions, 8));
        assertEquals(Optional.of("2.0.0"), Ivy.suggest(versions, 4));
        assertEquals(Optional.empty(), Ivy.suggest(List.of("2.5.0-rc1"), 7));
    }

    @Test
    void rowLabels() {
        assertEquals("2.5.3   (Java 8+)", Ivy.rowLabel("2.5.3", new Target(8, "x")));
        assertEquals("2.6.0   (needs Java 8, profiles use 6)", Ivy.rowLabel("2.6.0", new Target(6, "profiles use 6")));
        assertEquals("2.3.0   (Java 1.4+)", Ivy.rowLabel("2.3.0", new Target(8, "x")));
    }

    @Test
    void urls() {
        String zip = "https://archive.apache.org/dist/ant/ivy/2.4.0/apache-ivy-2.4.0-bin.zip";
        assertEquals(zip, Ivy.INSTANCE.zipUrl("2.4.0"));
        assertEquals(List.of(new Checksum(Verification.SHA512, zip + ".sha512"), new Checksum(Verification.SHA1, zip + ".sha1"),
                new Checksum(Verification.SHA1, zip + ".sha"), new Checksum(Verification.MD5, zip + ".md5")),
                Ivy.INSTANCE.checksumUrls("2.4.0"));
        assertEquals(Optional.of(zip + ".asc"), Ivy.INSTANCE.signatureUrl("2.4.0"));
        assertEquals(Optional.of("https://downloads.apache.org/ant/KEYS"), Ivy.INSTANCE.keysUrl());
        assertEquals("ANT", Ivy.INSTANCE.keysCacheName());
        assertTrue(Ivy.LIST_URL.endsWith("/ant/ivy/"));
    }
}
