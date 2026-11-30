package io.droidme.maestrogateway.service;

import java.util.Map;

/** Receives complete text frames or pre-parsed fields from the stove WebSocket. */
@FunctionalInterface
public interface FrameSink {

    void accept(String frame);

    default void acceptFields(Map<String, Object> fields) {
    }
}
