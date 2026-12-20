package dev.jdktrustmanager.intellij;

import java.io.IOException;

/** IntelliJ already has a JDK with this name that points somewhere else. */
public class SdkNameTakenException extends IOException {

    private final String name;
    private final String home;

    /**
     * {@code home} uses backslashes, or is null when the entry has no folder; {@code config} is the IntelliJ
     * config folder name, or null if unknown.
     */
    public SdkNameTakenException(String name, String home, String config) {
        super("IntelliJ already has a JDK called " + name
                + (home == null ? " with no folder set" : " that points to " + home)
                + (config == null ? "" : " in " + config) + ". Rename it in IntelliJ, then apply again.");
        this.name = name;
        this.home = home;
    }

    /** The same clash, now naming the IntelliJ config folder it was found in. */
    public SdkNameTakenException in(String config) {
        SdkNameTakenException e = new SdkNameTakenException(name, home, config);
        e.initCause(this);
        return e;
    }
}
