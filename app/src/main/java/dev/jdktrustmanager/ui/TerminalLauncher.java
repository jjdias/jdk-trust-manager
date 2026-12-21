package dev.jdktrustmanager.ui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Opens a profile script in a console window of its own. A seam so tests never open windows. */
interface TerminalLauncher {

    void open(Path script) throws IOException;

    /**
     * {@code cmd /c start "" <script>}, run from the user folder: {@code start} gives the script its own console, and
     * the script's last line keeps that console open. The short-lived {@code cmd /c} gets no pipes worth keeping.
     */
    static ProcessBuilder builder(Path script) {
        return new ProcessBuilder(List.of("cmd.exe", "/c", "start", "", script.toString()))
                .directory(new File(System.getProperty("user.home")))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
    }

    TerminalLauncher SYSTEM = script -> builder(script).start().getOutputStream().close();
}
