package com.gymbuddy.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The messages the phone and the watch apps send each other, and how they travel over Bluetooth. */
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

    @Test
    public void oneMessagePerLineOverBluetooth() {
        byte[] a = TizenLink.line(new WatchMessage(WatchMessage.TEXT, "ä✓ two\nlines", 1));
        byte[] b = TizenLink.line(new WatchMessage(WatchMessage.PING, null, 2));
        assertEquals('\n', a[a.length - 1]);
        // the JSON never holds a raw line break, so a line is exactly one message
        for (int i = 0; i < a.length - 1; i++) assertNotEquals('\n', a[i]);
        byte[] both = new byte[a.length + b.length];
        System.arraycopy(a, 0, both, 0, a.length);
        System.arraycopy(b, 0, both, a.length, b.length);
        // however the reads split the stream, even inside a character
        for (int cut = 0; cut <= both.length; cut++) {
            TizenLink.Lines lines = new TizenLink.Lines();
            List<byte[]> got = new ArrayList<byte[]>(lines.add(Arrays.copyOfRange(both, 0, cut), cut));
            byte[] rest = Arrays.copyOfRange(both, cut, both.length);
            got.addAll(lines.add(rest, rest.length));
            assertEquals("cut at byte " + cut, 2, got.size());
            assertEquals("ä✓ two\nlines", WatchMessage.decode(got.get(0)).text);
            assertEquals(WatchMessage.PING, WatchMessage.decode(got.get(1)).type);
        }
        byte[] crlf = "a\r\n\nb\nc".getBytes(StandardCharsets.UTF_8);
        List<byte[]> got = new TizenLink.Lines().add(crlf, crlf.length);
        assertEquals(2, got.size());
        assertEquals("a", new String(got.get(0), StandardCharsets.UTF_8));
        assertEquals("b", new String(got.get(1), StandardCharsets.UTF_8));
    }

    @Test
    public void whichPairedDeviceIsTheWatch() {
        int wearable = BluetoothClass.Device.Major.WEARABLE;
        assertTrue(TizenLink.score("Galaxy Watch3 (A1B2)", 0, BluetoothDevice.DEVICE_TYPE_DUAL) > 0);
        assertTrue(TizenLink.score("Gear S3 (12AB)", wearable, BluetoothDevice.DEVICE_TYPE_CLASSIC) > 0);
        assertTrue(TizenLink.score("Galaxy Watch3 (A1B2)", wearable, BluetoothDevice.DEVICE_TYPE_DUAL)
                > TizenLink.score("Kitchen watch", 0, BluetoothDevice.DEVICE_TYPE_CLASSIC));
        // the socket needs classic Bluetooth: the watch's LE twin never counts
        assertEquals(0, TizenLink.score("Galaxy Watch3 (A1B2) LE", wearable, BluetoothDevice.DEVICE_TYPE_LE));
        assertEquals(0, TizenLink.score("Galaxy Buds2 Pro", BluetoothClass.Device.Major.AUDIO_VIDEO,
                BluetoothDevice.DEVICE_TYPE_DUAL));
        assertEquals(0, TizenLink.score(null, 0, BluetoothDevice.DEVICE_TYPE_UNKNOWN));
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
