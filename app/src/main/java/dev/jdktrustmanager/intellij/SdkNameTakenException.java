package dev.jdktrustmanager.intellij;

import java.io.IOException;

/** IntelliJ already has a JDK with this name that points somewhere else. */
public class SdkNameTakenException extends IOException {

    public SdkNameTakenException(String message) {
        super(message);
    }
}
