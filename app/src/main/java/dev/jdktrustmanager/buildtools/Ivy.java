package dev.jdktrustmanager.buildtools;

import dev.jdktrustmanager.buildtools.JavaRange.Step;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.model.ToolVersions;
import dev.jdktrustmanager.model.Verification;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Apache Ivy releases: where to get them, which Java they need, and which one suits an Ant. Minimum Java per the Ivy
 * release notes: up to 2.3.x Java 1.4 (stored as 4), 2.4.x Java 5, 2.5.0 Java 7, 2.5.1 and later Java 8.
 */
public final class Ivy implements Verifiable {

    public static final Ivy INSTANCE = new Ivy();
    public static final String LIST_URL = "https://archive.apache.org/dist/ant/ivy/";

    private static final Pattern FOLDER = Pattern.compile("href=\"([^\"/?#]+)/\"");
    private static final List<Step> MIN = List.of(new Step("2.0", 4), new Step("2.4", 5), new Step("2.5.0", 7), new Step("2.5.1", 8));

    /** The Java an install should suit and, for row labels, why. */
    public record Target(int java, String reason) {
    }

    private Ivy() {
    }

    public String zipUrl(String version) {
        return LIST_URL + version + "/apache-ivy-" + version + "-bin.zip";
    }

    @Override
    public List<Checksum> checksumUrls(String version) {
        String zip = zipUrl(version);
        return List.of(new Checksum(Verification.SHA512, zip + ".sha512"), new Checksum(Verification.SHA1, zip + ".sha1"),
                new Checksum(Verification.SHA1, zip + ".sha"), new Checksum(Verification.MD5, zip + ".md5"));
    }

    @Override
    public Optional<String> signatureUrl(String version) {
        return Optional.of(zipUrl(version) + ".asc");
    }

    @Override
    public Optional<String> keysUrl() {
        return Optional.of("https://downloads.apache.org/ant/KEYS");
    }

    /** Ivy is signed with Ant's keys, so it shares the cached Ant KEYS. */
    @Override
    public String keysCacheName() {
        return "ANT";
    }

    /** Version folders from an archive directory listing, in page order, without duplicates. */
    public static List<String> versions(String html) {
        List<String> versions = new ArrayList<>();
        Matcher matcher = FOLDER.matcher(html);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (Character.isDigit(name.charAt(0)) && !versions.contains(name)) {
                versions.add(name);
            }
        }
        return versions;
    }

    public static int minimumJava(String version) {
        return JavaRange.lookup(MIN, version, 4);
    }

    /** The lowest JDK among profiles using this Ant, else the lowest Java the Ant runs on (2 meaning "any" counts as 4). */
    public static Target target(List<Profile> profiles, String antVersion) {
        Integer lowest = null;
        for (Profile profile : profiles) {
            if (profile.ant() != null && profile.ant().equalsIgnoreCase(antVersion)) {
                int major = profile.jdk().major();
                lowest = lowest == null ? major : Math.min(lowest, major);
            }
        }
        if (lowest != null) {
            return new Target(lowest, "profiles use " + lowest);
        }
        int min = BuildTools.ANT.javaRange(antVersion).min();
        int java = min == 2 ? 4 : min;
        return new Target(java, "Ant " + antVersion + " runs on Java " + javaName(java));
    }

    /** The newest final Ivy that runs on {@code targetJava}. */
    public static Optional<String> suggest(List<String> versions, int targetJava) {
        return versions.stream()
                .filter(version -> !ToolVersions.isPreRelease(version) && minimumJava(version) <= targetJava)
                .min(ToolVersions.NEWEST_FIRST);
    }

    public static String rowLabel(String version, Target target) {
        int min = minimumJava(version);
        if (min <= target.java()) {
            return version + "   (Java " + javaName(min) + "+)";
        }
        return version + "   (needs Java " + javaName(min) + ", " + target.reason() + ")";
    }

    public static String javaName(int major) {
        return major == 4 ? "1.4" : Integer.toString(major);
    }
}
