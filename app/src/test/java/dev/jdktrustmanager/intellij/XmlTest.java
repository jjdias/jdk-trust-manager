package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class XmlTest {

    @Test
    void keepsWhitespaceOnlyTextInLeafElement() throws IOException {
        String out = Xml.write(Xml.parse("<a>\n  <b>  </b>\n  <c/>\n</a>"));
        assertTrue(out.contains("<b>  </b>"), out);
    }

    @Test
    void refusedDoctypePrintsNothing() {
        PrintStream old = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            IOException e = assertThrows(IOException.class, () -> Xml.parse("<!DOCTYPE x [<!ENTITY e \"y\">]><x>&e;</x>"));
            assertTrue(e.getMessage().startsWith("Not valid XML: ") && e.getMessage().contains("DOCTYPE"), e.getMessage());
        } finally {
            System.setErr(old);
        }
        assertEquals("", err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void parseErrorSaysNotValidXml() {
        IOException e = assertThrows(IOException.class, () -> Xml.parse("<a>"));
        assertTrue(e.getMessage().startsWith("Not valid XML: "), e.getMessage());
        assertFalse(e.getMessage().contains("Can't read"), e.getMessage());
    }

    @Test
    void commentsGainNoBlankLines() throws IOException {
        String once = Xml.write(Xml.parse("<a>\n\n  <!-- one -->\n  <b>\n    <!-- two -->\n  </b>\n  <c/>\n</a>"));

        assertEquals("""
                <?xml version="1.0" encoding="UTF-8"?>
                <a>
                  <!-- one -->
                  <b>
                    <!-- two -->
                  </b>
                  <c/>
                </a>
                """, once);
        assertEquals(once, Xml.write(Xml.parse(once)));
    }
}
