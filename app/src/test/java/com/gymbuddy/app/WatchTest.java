package com.gymbuddy.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The messages the phone and the watch app send each other. */
@RunWith(RobolectricTestRunner.class)
public class WatchTest {

    @Test
    public void aMessageSurvivesTheTrip() {
        WatchMessage sent = new WatchMessage(WatchMessage.TEXT, "Bench \"PR\" 100 kg ✓", 1764095112000L);
        WatchMessage got = WatchMessage.decode(sent.encode());
        assertEquals(WatchMessage.TEXT, got.type);
        assertEquals("Bench \"PR\" 100 kg ✓", got.text);
        assertEquals(1764095112000L, got.ts);
        assertEquals("Bench \"PR\" 100 kg ✓", got.label());
    }

    @Test
    public void aPingIsJustATypeAndATime() throws Exception {
        WatchMessage ping = new WatchMessage(WatchMessage.PING, null, 5L);
        JSONObject o = new JSONObject(new String(ping.encode(), StandardCharsets.UTF_8));
        assertEquals("ping", o.getString("type"));
        assertEquals(5L, o.getLong("ts"));
        assertFalse(o.has("text"));
        WatchMessage got = WatchMessage.decode(ping.encode());
        assertNull(got.text);
        assertEquals("Ping", got.label());
    }

    @Test
    public void labels() {
        assertEquals("Pong", WatchMessage.now(WatchMessage.PONG, null).label());
        assertEquals("Set done #3", WatchMessage.now(WatchMessage.SET_DONE, "#3").label());
        assertEquals("Set done", WatchMessage.now(WatchMessage.SET_DONE, null).label());
    }

    @Test
    public void anythingElseComesThroughAsText() {
        WatchMessage got = WatchMessage.decode("hello from somewhere".getBytes(StandardCharsets.UTF_8));
        assertEquals(WatchMessage.TEXT, got.type);
        assertEquals("hello from somewhere", got.label());
    }

    /** wear/ has its own copy of WatchMessage; apart from the package and the pointer to the other copy it is this one. */
    @Test
    public void theWatchAppReadsTheSameMessages() throws Exception {
        assertEquals(source("src/main/java/com/gymbuddy/app/WatchMessage.java"),
                source("../wear/src/main/java/com/gymbuddy/wear/WatchMessage.java"));
    }

    private static String source(String path) throws Exception {
        String s = new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
        return s.replaceFirst("package [a-z.]+;", "package ;")
                .replaceFirst(" \\* [a-z/]+/WatchMessage\\.java is the [a-z]+'s copy of\n", "");
    }
}
