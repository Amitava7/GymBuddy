package com.gymbuddy.app;

/**
 * One way of reaching the GymBuddy watch app. There are two: the Wear OS Data
 * Layer for a Galaxy Watch4 and later ({@link WearOsLink}), and a plain
 * Bluetooth socket to the Tizen app on a Galaxy Watch3 and older
 * ({@link TizenLink}). The Watch screen runs both and shows whichever has got
 * furthest. Everything here happens on the main thread.
 */
abstract class WatchLink {

    /** How far a link has got, and what to tell the person about it. The higher rank is shown. */
    static final class Status {
        static final int UNAVAILABLE = 0;   // cannot work on this phone
        static final int NOTHING = 1;       // no watch of this kind
        static final int HINT = 2;          // a watch is there, something is missing
        static final int CONNECTED = 3;

        final int rank;
        final String line;
        final String sub;

        Status(int rank, String line, String sub) {
            this.rank = rank;
            this.line = line;
            this.sub = sub;
        }
    }

    interface Listener {
        void onStatus();

        void onMessage(WatchLink from, WatchMessage m);

        void onError(String message);
    }

    final Listener listener;
    Status status;

    WatchLink(Listener listener, Status status) {
        this.listener = listener;
        this.status = status;
    }

    abstract void start();

    abstract void stop();

    abstract boolean connected();

    /** Sends to the watch; a failure comes back through {@link Listener#onError}. */
    abstract void send(WatchMessage m);

    void report(int rank, String line, String sub) {
        status = new Status(rank, line, sub);
        listener.onStatus();
    }
}
