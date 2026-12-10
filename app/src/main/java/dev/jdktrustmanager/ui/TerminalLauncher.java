package dev.jdktrustmanager.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Opens a profile script in a console window of its own. A seam so tests never open windows. */
interface TerminalLauncher {

    void open(Path script) throws IOException;

    /** {@code start} gives the script its own console; the script's last lines keep that console open. */
    static List<String> command(Path script) {
        return List.of("cmd.exe", "/c", "start", "", script.toString());
    }

    TerminalLauncher SYSTEM = script -> new ProcessBuilder(command(script)).start();
}
