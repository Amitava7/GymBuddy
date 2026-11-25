package com.gymbuddy.app;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * One message between the phone and the watch app. It travels over the Wear OS
 * Data Layer on {@link #PATH} as UTF-8 JSON: {"type":"ping","ts":1764095112000},
 * with "text" for a line of text or a finished set.
 * wear/src/main/java/com/gymbuddy/wear/WatchMessage.java is the watch's copy of
 * this class; the two have to stay the same.
 */
final class WatchMessage {

    static final String PATH = "/gymbuddy/msg";

    static final String PING = "ping";
    static final String PONG = "pong";
    static final String TEXT = "text";
    static final String SET_DONE = "set_done";

    final String type;
    final String text;
    final long ts;

    WatchMessage(String type, String text, long ts) {
        this.type = type;
        this.text = text;
        this.ts = ts;
    }

    static WatchMessage now(String type, String text) {
        return new WatchMessage(type, text, System.currentTimeMillis());
    }

    byte[] encode() {
        JSONObject o = new JSONObject();
        try {
            o.put("type", type);
            if (text != null) o.put("text", text);
            o.put("ts", ts);
        } catch (JSONException e) {
            throw new IllegalStateException(e);   // only thrown for NaN and infinite numbers
        }
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Anything that is not one of these messages comes through as plain text. */
    static WatchMessage decode(byte[] data) {
        String s = new String(data, StandardCharsets.UTF_8);
        try {
            JSONObject o = new JSONObject(s);
            return new WatchMessage(o.optString("type", TEXT), o.isNull("text") ? null : o.optString("text"),
                    o.optLong("ts", System.currentTimeMillis()));
        } catch (JSONException e) {
            return now(TEXT, s);
        }
    }

    /** How the log shows it: "Ping", "Set done #3", or the text itself. */
    String label() {
        switch (type) {
            case PING:
                return "Ping";
            case PONG:
                return "Pong";
            case SET_DONE:
                return text == null ? "Set done" : "Set done " + text;
            default:
                return text == null ? "" : text;
        }
    }
}
