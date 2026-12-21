package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class ProjectFilesTest {

    private static final Path MAVEN = Path.of("C:\\Java\\build-tools\\maven-3.3.9");
    private static final Path GRADLE = Path.of("C:\\Java\\build-tools\\gradle-8.10");

    private static List<Element> all(Document d, String tag) {
        NodeList l = d.getElementsByTagName(tag);
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < l.getLength(); i++) {
            out.add((Element) l.item(i));
        }
        return out;
    }

    private static Element component(Document d, String name) {
        for (Element e : all(d, "component")) {
            if (name.equals(e.getAttribute("name"))) {
                return e;
            }
        }
        return null;
    }

    /** Value of the option with this name directly under parent; asserts there is exactly one. */
    private static String opt(Element parent, String name) {
        String found = null;
        int count = 0;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals("option") && name.equals(e.getAttribute("name"))) {
                found = e.getAttribute("value");
                count++;
            }
        }
        assertEquals(1, count, "option " + name);
        return found;
    }

    @Test
    void languageLevels() {
        assertEquals("JDK_1_8", ProjectFiles.languageLevel(8));
        assertEquals("JDK_17", ProjectFiles.languageLevel(17));
        assertEquals("JDK_25", ProjectFiles.languageLevel(25));
    }

    @Test
    void miscSetsJdkAndKeepsOutput() throws IOException {
        String in = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="ProjectRootManager" version="2" languageLevel="JDK_17" project-jdk-name="corretto-17" project-jdk-type="JavaSDK">
                    <output url="file://$PROJECT_DIR$/out" />
                  </component>
                  <component name="Other" foo="bar" />
                </project>
                """;
        Document d = Xml.parse(ProjectFiles.misc(in, "temurin-8", 8));
        Element c = component(d, "ProjectRootManager");
        assertEquals("temurin-8", c.getAttribute("project-jdk-name"));
        assertEquals("JavaSDK", c.getAttribute("project-jdk-type"));
        assertEquals("JDK_1_8", c.getAttribute("languageLevel"));
        assertEquals(1, c.getElementsByTagName("output").getLength());
        assertEquals("bar", component(d, "Other").getAttribute("foo"));
    }

    @Test
    void miscCreatedWhenMissing() throws IOException {
        Document d = Xml.parse(ProjectFiles.misc(null, "temurin-8", 8));
        assertEquals("project", d.getDocumentElement().getTagName());
        assertEquals("4", d.getDocumentElement().getAttribute("version"));
        Element c = component(d, "ProjectRootManager");
        assertNotNull(c);
        assertEquals("2", c.getAttribute("version"));
        assertEquals("temurin-8", c.getAttribute("project-jdk-name"));
        assertEquals("JavaSDK", c.getAttribute("project-jdk-type"));
        assertEquals("JDK_1_8", c.getAttribute("languageLevel"));
    }

    @Test
    void workspaceSetsMavenHomeAndImporterJdk() throws IOException {
        Document d = Xml.parse(ProjectFiles.workspace(null, MAVEN, "temurin-8"));
        Element gen = all(d, "MavenGeneralSettings").get(0);
        assertEquals("C:/Java/build-tools/maven-3.3.9", opt(gen, "customMavenHome"));
        assertEquals("C:/Java/build-tools/maven-3.3.9", opt(gen, "mavenHome"));
        assertEquals("CUSTOM", opt(gen, "mavenHomeTypeForPersistence"));
        assertEquals("temurin-8", opt(all(d, "MavenImportingSettings").get(0), "jdkForImporter"));
    }

    @Test
    void workspaceKeepsOtherComponentsAndOptions() throws IOException {
        String in = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="RunManager" selected="x" />
                  <component name="MavenImportPreferences">
                    <option name="generalSettings">
                      <MavenGeneralSettings>
                        <option name="offlineMode" value="true" />
                        <option name="mavenHomeTypeForPersistence" value="BUNDLED3" />
                      </MavenGeneralSettings>
                    </option>
                  </component>
                </project>
                """;
        Document d = Xml.parse(ProjectFiles.workspace(in, MAVEN, "temurin-8"));
        assertEquals("x", component(d, "RunManager").getAttribute("selected"));
        Element gen = all(d, "MavenGeneralSettings").get(0);
        assertEquals("true", opt(gen, "offlineMode"));
        assertEquals("CUSTOM", opt(gen, "mavenHomeTypeForPersistence"));
        assertEquals(1, all(d, "MavenGeneralSettings").size());
    }

    @Test
    void gradleUpdatesEveryLinkedProject() throws IOException {
        String in = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="GradleSettings">
                    <option name="linkedExternalProjectsSettings">
                      <GradleProjectSettings>
                        <option name="distributionType" value="DEFAULT_WRAPPED" />
                        <option name="externalProjectPath" value="$PROJECT_DIR$" />
                      </GradleProjectSettings>
                      <GradleProjectSettings>
                        <option name="externalProjectPath" value="$PROJECT_DIR$/sub" />
                      </GradleProjectSettings>
                    </option>
                  </component>
                </project>
                """;
        Document d = Xml.parse(ProjectFiles.gradle(in, GRADLE, "temurin-21").orElseThrow());
        List<Element> ps = all(d, "GradleProjectSettings");
        assertEquals(2, ps.size());
        for (Element p : ps) {
            assertEquals("LOCAL", opt(p, "distributionType"));
            assertEquals("C:/Java/build-tools/gradle-8.10", opt(p, "gradleHome"));
            assertEquals("temurin-21", opt(p, "gradleJvm"));
        }
        assertEquals("$PROJECT_DIR$", opt(ps.get(0), "externalProjectPath"));
        assertEquals("$PROJECT_DIR$/sub", opt(ps.get(1), "externalProjectPath"));
    }

    @Test
    void gradleSkippedWhenNotLinked() throws IOException {
        assertEquals(Optional.empty(), ProjectFiles.gradle(null, GRADLE, "temurin-21"));
        assertEquals(Optional.empty(), ProjectFiles.gradle(
                "<project version=\"4\"><component name=\"GradleSettings\"/></project>", GRADLE, "temurin-21"));
    }

    @Test
    void applyingTwiceGivesSameText() throws IOException {
        String m = ProjectFiles.misc(null, "temurin-8", 8);
        assertEquals(m, ProjectFiles.misc(m, "temurin-8", 8));
        String w = ProjectFiles.workspace(null, MAVEN, "temurin-8");
        assertEquals(w, ProjectFiles.workspace(w, MAVEN, "temurin-8"));
        String in = "<project version=\"4\"><component name=\"GradleSettings\"><option name=\"linkedExternalProjectsSettings\">"
                + "<GradleProjectSettings><option name=\"externalProjectPath\" value=\"$PROJECT_DIR$\"/></GradleProjectSettings>"
                + "</option></component></project>";
        String g = ProjectFiles.gradle(in, GRADLE, "temurin-21").orElseThrow();
        assertEquals(g, ProjectFiles.gradle(g, GRADLE, "temurin-21").orElseThrow());
    }


    @Test
    void gradleSettingsOutsideLinkedProjectsAreIgnored() throws IOException {
        String text = "<project version=\"4\"><component name=\"Other\"><GradleProjectSettings>"
                + "<option name=\"gradleJvm\" value=\"keep\"/></GradleProjectSettings></component></project>";
        assertEquals(Optional.empty(), ProjectFiles.gradle(text, GRADLE, "temurin-17"));
    }

    @Test
    void duplicateOptionsAreCollapsed() throws IOException {
        String text = "<project version=\"4\"><component name=\"MavenImportPreferences\">"
                + "<option name=\"generalSettings\"><MavenGeneralSettings>"
                + "<option name=\"customMavenHome\" value=\"A\"/><option name=\"customMavenHome\" value=\"B\"/>"
                + "</MavenGeneralSettings></option></component></project>";
        Document d = Xml.parse(ProjectFiles.workspace(text, MAVEN, "temurin-17"));
        long n = all(d, "option").stream().filter(o -> o.getAttribute("name").equals("customMavenHome")).count();
        assertEquals(1, n);
    }
}
