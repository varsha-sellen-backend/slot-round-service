package com.slotsim.analytics;

/** A message that will never be processable. Not retried: it goes straight to the dead letter topic. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
