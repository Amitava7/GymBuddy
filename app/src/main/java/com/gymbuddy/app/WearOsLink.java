package com.gymbuddy.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailabilityLight;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.android.gms.tasks.SuccessContinuation;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.CapabilityClient;
import com.google.android.gms.wearable.CapabilityInfo;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.NodeClient;
import com.google.android.gms.wearable.Wearable;

import java.util.ArrayList;
import java.util.List;

/**
 * Reaches the GymBuddy watch app (wear/) on a Galaxy Watch4 and later, which
 * run Wear OS, through the Wear OS Data Layer over the Bluetooth link the watch
 * already has with the phone.
 */
final class WearOsLink extends WatchLink {

    /** What the watch app advertises (wear/src/main/res/values/wear.xml). */
    static final String WATCH_CAPABILITY = "gymbuddy_wear";
    private static final long REFRESH_MS = 5000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final boolean available;
    private MessageClient messages;
    private CapabilityClient capabilities;
    private NodeClient nodes;
    private boolean running, connected;

    private final MessageClient.OnMessageReceivedListener onMessage = new MessageClient.OnMessageReceivedListener() {
        public void onMessageReceived(MessageEvent e) {
            if (running && WatchMessage.PATH.equals(e.getPath())) {
                listener.onMessage(WearOsLink.this, WatchMessage.decode(e.getData()));
            }
        }
    };

    private final CapabilityClient.OnCapabilityChangedListener onCapability =
            new CapabilityClient.OnCapabilityChangedListener() {
                public void onCapabilityChanged(CapabilityInfo info) {
                    refresh();
                }
            };

    // The Data Layer does not always say when a watch comes or goes, so look again now and then.
    private final Runnable poll = new Runnable() {
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private final OnFailureListener failed = new OnFailureListener() {
        public void onFailure(Exception e) {
            if (!running) return;
            connected = false;
            if (e instanceof ApiException
                    && ((ApiException) e).getStatusCode() == CommonStatusCodes.API_NOT_CONNECTED) {
                report(Status.UNAVAILABLE, "Wear OS is not set up on this phone",
                        "Pair the watch with this phone in the Galaxy Wearable app.");
            } else {
                report(Status.NOTHING, "Could not reach the watch", e.getMessage());
            }
        }
    };

    WearOsLink(Context context, Listener listener) {
        super(listener, new Status(Status.UNAVAILABLE, "Google Play services is missing",
                "Talking to a Wear OS watch needs Google Play services on this phone."));
        available = GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context)
                == ConnectionResult.SUCCESS;
        if (available) {
            // The application context: the Activity versions tie the clients to the screen's lifecycle.
            Context app = context.getApplicationContext();
            messages = Wearable.getMessageClient(app);
            capabilities = Wearable.getCapabilityClient(app);
            nodes = Wearable.getNodeClient(app);
        }
    }

    @Override
    void start() {
        if (!available || running) return;
        running = true;
        messages.addListener(onMessage);
        capabilities.addListener(onCapability, WATCH_CAPABILITY);
        handler.post(poll);
    }

    @Override
    void stop() {
        if (!running) return;
        running = false;
        messages.removeListener(onMessage);
        capabilities.removeListener(onCapability);
        handler.removeCallbacks(poll);
    }

    @Override
    boolean connected() {
        return running && connected;
    }

    /** Asks the Data Layer which watches are connected and which of them have GymBuddy. */
    private void refresh() {
        capabilities.getCapability(WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener(new OnSuccessListener<CapabilityInfo>() {
                    public void onSuccess(CapabilityInfo info) {
                        if (!running) return;
                        connected = !info.getNodes().isEmpty();
                        if (connected) {
                            Node watch = info.getNodes().iterator().next();
                            report(Status.CONNECTED, "Connected to " + watch.getDisplayName(),
                                    "Open GymBuddy on the watch, then tap Ping watch.");
                            return;
                        }
                        nodes.getConnectedNodes().addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                            public void onSuccess(List<Node> found) {
                                if (!running) return;
                                if (found.isEmpty()) {
                                    report(Status.NOTHING, "No watch connected",
                                            "Pair the watch with this phone in the Galaxy Wearable app.");
                                } else {
                                    report(Status.HINT, found.get(0).getDisplayName() + " is connected",
                                            "GymBuddy is not installed on it yet.");
                                }
                            }
                        }).addOnFailureListener(failed);
                    }
                })
                .addOnFailureListener(failed);
    }

    /** Sends to every watch that has GymBuddy. */
    @Override
    void send(WatchMessage m) {
        final byte[] data = m.encode();
        capabilities.getCapability(WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .onSuccessTask(new SuccessContinuation<CapabilityInfo, List<Object>>() {
                    public Task<List<Object>> then(CapabilityInfo info) {
                        List<Task<Integer>> sends = new ArrayList<Task<Integer>>();
                        for (Node n : info.getNodes()) sends.add(messages.sendMessage(n.getId(), WatchMessage.PATH, data));
                        return Tasks.whenAllSuccess(sends);
                    }
                })
                .addOnSuccessListener(new OnSuccessListener<List<Object>>() {
                    public void onSuccess(List<Object> sent) {
                        if (running && sent.isEmpty()) listener.onError("No watch with GymBuddy is in reach.");
                    }
                })
                .addOnFailureListener(new OnFailureListener() {
                    public void onFailure(Exception e) {
                        if (running) listener.onError("Could not send: " + e.getMessage());
                    }
                });
    }
}
