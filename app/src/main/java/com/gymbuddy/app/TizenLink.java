package com.gymbuddy.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reaches the GymBuddy app on a Galaxy Watch3 and older, which run Tizen
 * rather than Wear OS (tizen/): a plain Bluetooth (RFCOMM) socket to the
 * service the watch app opens while it is on screen, with one WatchMessage per
 * line. Only the Android framework is involved, but it takes the Nearby devices
 * permission. Connecting and reading happen on a thread of their own; whatever
 * the listener hears, it hears on the main thread.
 */
final class TizenLink extends WatchLink {

    /** The watch app's Bluetooth service (tizen/js/main.js has the same one). */
    static final UUID SERVICE = UUID.fromString("c5316f1f-ea84-4394-86ff-25a958d83912");
    private static final long RETRY_MS = 4000;

    static final Status NEEDS_PERMISSION = new Status(Status.HINT, "Allow Nearby devices",
            "GymBuddy needs it to reach a Galaxy Watch3 over Bluetooth. Tap here.");

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private Thread thread;
    private ExecutorService writer;
    /** Package-private for the tests, which play the watch on the other end of it. */
    volatile BluetoothSocket socket;
    private volatile OutputStream out;

    TizenLink(Context context, Listener listener) {
        super(listener, new Status(Status.NOTHING, "Looking for your watch…", null));
        this.context = context.getApplicationContext();
    }

    static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    void start() {
        if (running) return;
        if (!permitted(context)) {
            status = NEEDS_PERMISSION;
            listener.onStatus();
            return;
        }
        running = true;
        writer = Executors.newSingleThreadExecutor();
        thread = new Thread(new Runnable() {
            public void run() {
                loop();
            }
        }, "GymBuddy watch link");
        thread.start();
    }

    @Override
    void stop() {
        if (!running) return;
        running = false;
        close();
        thread.interrupt();
        writer.shutdown();
    }

    @Override
    boolean connected() {
        return running && out != null;
    }

    /** Finds the watch, connects, reads until the watch app goes away, and starts over. */
    private void loop() {
        while (running) {
            String name = null;
            try {
                BluetoothManager m = context.getSystemService(BluetoothManager.class);
                BluetoothAdapter adapter = m == null ? null : m.getAdapter();
                if (adapter == null) {
                    post(Status.UNAVAILABLE, "This phone has no Bluetooth", null);
                    return;
                }
                if (!adapter.isEnabled()) {
                    post(Status.HINT, "Bluetooth is off", "Turn it on to reach the watch.");
                } else {
                    Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                    BluetoothDevice watch = pick(bonded == null ? Collections.<BluetoothDevice>emptySet() : bonded);
                    if (watch == null) {
                        post(Status.NOTHING, "No watch connected",
                                "Pair the watch with this phone in the Galaxy Wearable app.");
                    } else {
                        name = watch.getName() != null ? watch.getName() : "your watch";
                        post(Status.HINT, "Open GymBuddy on " + name,
                                "The phone connects over Bluetooth as soon as it is open.");
                        BluetoothSocket s = watch.createRfcommSocketToServiceRecord(SERVICE);
                        socket = s;
                        s.connect();
                        out = s.getOutputStream();
                        post(Status.CONNECTED, "Connected to " + name,
                                "Over Bluetooth, while GymBuddy is open on the watch.");
                        read(s.getInputStream());
                    }
                }
            } catch (IOException e) {
                // the watch app is not open, or it has just closed: try again shortly
            } catch (SecurityException e) {
                main.post(new Runnable() {
                    public void run() {
                        if (!running) return;
                        status = NEEDS_PERMISSION;
                        listener.onStatus();
                    }
                });
                return;
            } finally {
                close();
            }
            if (name != null) {
                post(Status.HINT, "Open GymBuddy on " + name, "The phone connects over Bluetooth as soon as it is open.");
            }
            pause();
        }
    }

    private void read(InputStream in) throws IOException {
        Lines lines = new Lines();
        byte[] buf = new byte[1024];
        int n;
        while (running && (n = in.read(buf)) > 0) {
            for (byte[] line : lines.add(buf, n)) {
                final WatchMessage m = WatchMessage.decode(line);
                main.post(new Runnable() {
                    public void run() {
                        if (running) listener.onMessage(TizenLink.this, m);
                    }
                });
            }
        }
    }

    @Override
    void send(WatchMessage m) {
        final OutputStream o = out;
        if (!running || o == null) {
            listener.onError("The watch is not connected.");
            return;
        }
        final byte[] line = line(m);
        writer.execute(new Runnable() {
            public void run() {
                try {
                    o.write(line);
                    o.flush();
                } catch (final IOException e) {
                    close();   // the reading side notices and starts over
                    main.post(new Runnable() {
                        public void run() {
                            if (running) listener.onError("Could not send: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void post(final int rank, final String line, final String sub) {
        main.post(new Runnable() {
            public void run() {
                if (running) report(rank, line, sub);
            }
        });
    }

    private void close() {
        BluetoothSocket s = socket;
        socket = null;
        out = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // already gone
            }
        }
    }

    private void pause() {
        try {
            Thread.sleep(RETRY_MS);
        } catch (InterruptedException e) {
            // stop(): the loop ends
        }
    }

    // ------------------------------------------------------------- pieces

    /** A message on the wire: its JSON, then '\n'. */
    static byte[] line(WatchMessage m) {
        byte[] json = m.encode();
        byte[] line = Arrays.copyOf(json, json.length + 1);
        line[json.length] = '\n';
        return line;
    }

    /** The bonded device most like a watch, or null when none is. */
    static BluetoothDevice pick(Iterable<BluetoothDevice> bonded) {
        BluetoothDevice best = null;
        int bestScore = 0;
        for (BluetoothDevice d : bonded) {
            BluetoothClass c = d.getBluetoothClass();
            int score = score(d.getName(), c == null ? 0 : c.getMajorDeviceClass(), d.getType());
            if (score > bestScore) {
                best = d;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * How much a bonded device looks like a watch: it says it is a wearable, or
     * its name has "watch" in it. The socket takes classic Bluetooth, so a device
     * known only over Bluetooth LE (the watch's "... LE" twin) never counts.
     */
    static int score(String name, int majorClass, int type) {
        if (type == BluetoothDevice.DEVICE_TYPE_LE) return 0;
        int s = 0;
        if (majorClass == BluetoothClass.Device.Major.WEARABLE) s += 2;
        if (name != null && name.toLowerCase(Locale.ROOT).contains("watch")) s += 1;
        return s;
    }

    /** Cuts a byte stream into the lines between '\n's, however the reads happen to split it. */
    static final class Lines {
        private static final int MAX = 1 << 16;
        private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

        List<byte[]> add(byte[] chunk, int length) {
            List<byte[]> out = new ArrayList<byte[]>();
            for (int i = 0; i < length; i++) {
                byte b = chunk[i];
                if (b == '\n') {
                    if (pending.size() > 0) out.add(pending.toByteArray());
                    pending.reset();
                } else if (b != '\r') {
                    if (pending.size() >= MAX) pending.reset();   // no message of ours is this long
                    pending.write(b);
                }
            }
            return out;
        }
    }
}
