package com.krikbuzz.video;

/** A stream link that is not one of the accepted shapes; the message is shown to the admin. */
public class InvalidStreamLinkException extends RuntimeException {
    public InvalidStreamLinkException(String message) {
        super(message);
    }
}
