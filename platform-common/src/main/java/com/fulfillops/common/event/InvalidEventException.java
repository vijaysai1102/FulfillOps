package com.fulfillops.common.event;

/** A message that can never succeed. It goes straight to the dead-letter topic without retries. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
