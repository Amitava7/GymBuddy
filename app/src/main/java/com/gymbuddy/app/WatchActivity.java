package com.gymbuddy.app;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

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
 * Talks to the GymBuddy watch app over Bluetooth while both are open, through
 * the Wear OS Data Layer: whether the watch is there, a ping it answers, a line
 * of text, and everything that came back from it.
 */
public final class WatchActivity extends Screen {

    /** What the watch app advertises (wear/src/main/res/values/wear.xml). */
    static final String WATCH_CAPABILITY = "gymbuddy_wear";
    private static final long REFRESH_MS = 5000;
    private static final int MAX_LOG = 50;

    /** One line of the log: which way it went and what it was. */
    private static final class Entry {
        final boolean incoming;
        final WatchMessage message;

        Entry(boolean incoming, WatchMessage message) {
            this.incoming = incoming;
            this.message = message;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Entry> log = new ArrayList<Entry>();
    private boolean available;
    private MessageClient messages;
    private CapabilityClient capabilities;
    private NodeClient nodes;

    private View statusBox;
    private ImageView statusIcon;
    private TextView status, statusSub, error;
    private TextView ping, send;
    private EditText input;
    private ListView list;
    private View emptyView;

    private final MessageClient.OnMessageReceivedListener onMessage = new MessageClient.OnMessageReceivedListener() {
        public void onMessageReceived(MessageEvent e) {
            if (!WatchMessage.PATH.equals(e.getPath())) return;
            WatchMessage m = WatchMessage.decode(e.getData());
            add(true, m);
            if (WatchMessage.PING.equals(m.type)) send(WatchMessage.now(WatchMessage.PONG, null));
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
            if (isDestroyed()) return;
            if (e instanceof ApiException
                    && ((ApiException) e).getStatusCode() == CommonStatusCodes.API_NOT_CONNECTED) {
                showStatus(false, "Wear OS is not set up on this phone",
                        "Pair the watch with this phone in the Galaxy Wearable app.");
            } else {
                showStatus(false, "Could not reach the watch", e.getMessage());
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        header("Watch", true);

        LinearLayout col = Ui.column(this);
        Ui.pad(col, 20, 20, 20, 0);

        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.card(this, 14));
        Ui.pad(card, 16, 16, 16, 16);
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.box(this, Ui.BORDER, 12));
        statusIcon = Ui.icon(this, R.drawable.ic_watch_outline, 24, Ui.TEXT_SECONDARY);
        box.addView(statusIcon, new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44));
        bp.setMarginEnd(Ui.dp(this, 14));
        card.addView(box, bp);
        statusBox = box;
        LinearLayout text = Ui.column(this);
        status = Ui.text(this, "Looking for your watch…", 16, Ui.TEXT, 600);
        statusSub = Ui.text(this, "", 13, Ui.TEXT_SECONDARY, 400);
        text.addView(status);
        text.addView(statusSub, Ui.margins(this, Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
        card.addView(text, Ui.lp(0, Ui.WRAP, 1f));
        col.addView(card, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        error = Ui.text(this, "", 13, Ui.DANGER, 400);
        error.setVisibility(View.GONE);
        col.addView(error, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        ping = button("Ping watch", new View.OnClickListener() {
            public void onClick(View v) {
                send(WatchMessage.now(WatchMessage.PING, null));
            }
        });
        col.addView(ping, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        LinearLayout sendRow = Ui.gap(Ui.row(this), 8);
        input = Ui.input(this, "Message to watch", 16, 14, 12, Ui.SURFACE, false);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                sendText();
                return true;
            }
        });
        sendRow.addView(input, Ui.lp(0, Ui.WRAP, 1f));
        send = button("Send", new View.OnClickListener() {
            public void onClick(View v) {
                sendText();
            }
        });
        sendRow.addView(send);
        col.addView(sendRow, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        col.addView(Ui.text(this, "Messages", 18, Ui.TEXT, 700), Ui.margins(this, Ui.WRAP, Ui.WRAP, 0, 8, 0, 8));
        FrameLayout logBox = new FrameLayout(this);
        list = listView(0, 0, 0, 20);
        logBox.addView(list, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        emptyView = empty(R.drawable.ic_watch_outline, "No messages yet",
                "Open GymBuddy on the watch, then tap Ping watch.", 14);
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP);
        ep.topMargin = Ui.dp(this, 40);
        logBox.addView(emptyView, ep);
        col.addView(logBox, Ui.lp(Ui.MATCH, 0, 1f));
        content.addView(col);

        available = GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(this)
                == ConnectionResult.SUCCESS;
        if (available) {
            // The application context: the Activity versions tie the clients to this screen's lifecycle.
            Context app = getApplicationContext();
            messages = Wearable.getMessageClient(app);
            capabilities = Wearable.getCapabilityClient(app);
            nodes = Wearable.getNodeClient(app);
        } else {
            showStatus(false, "Google Play services is missing",
                    "Talking to the watch needs Google Play services on this phone.");
            ping.setEnabled(false);
            send.setEnabled(false);
        }
    }

    private TextView button(String label, View.OnClickListener click) {
        TextView b = Ui.text(this, label, 16, Ui.BACKGROUND, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.box(this, Ui.PRIMARY, 10));
        Ui.pad(b, 24, 14, 24, 14);
        return Ui.touch(b, 0.8f, 0.4f, click);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!available) return;
        messages.addListener(onMessage);
        capabilities.addListener(onCapability, WATCH_CAPABILITY);
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        if (available) {
            messages.removeListener(onMessage);
            capabilities.removeListener(onCapability);
            handler.removeCallbacks(poll);
        }
        super.onPause();
    }

    @Override
    void load() {
        emptyView.setVisibility(log.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(log.isEmpty() ? View.GONE : View.VISIBLE);
        setItems(list, log, 8, new Render<Entry>() {
            public View view(Entry e) {
                LinearLayout row = Ui.gap(Ui.row(WatchActivity.this), 10);
                row.setBackground(Ui.card(WatchActivity.this, 12));
                Ui.pad(row, 14, 12, 14, 12);
                row.addView(Ui.icon(WatchActivity.this,
                        e.incoming ? R.drawable.ic_download_outline : R.drawable.ic_share_outline, 18,
                        e.incoming ? Ui.PRIMARY : Ui.TEXT_SECONDARY));
                String label = e.message.label();
                row.addView(Ui.text(WatchActivity.this, label, 15, Ui.TEXT, 400), Ui.lp(0, Ui.WRAP, 1f));
                row.addView(Ui.text(WatchActivity.this, Fmt.time(e.message.ts), 12, Ui.TEXT_SECONDARY, 400));
                row.setContentDescription((e.incoming ? "From watch: " : "To watch: ") + label);
                return row;
            }
        });
    }

    /** Newest first; only the last {@link #MAX_LOG} are kept. */
    private void add(boolean incoming, WatchMessage m) {
        if (isDestroyed()) return;
        log.add(0, new Entry(incoming, m));
        while (log.size() > MAX_LOG) log.remove(log.size() - 1);
        load();
    }

    /** Asks the Data Layer which watches are connected and which of them have GymBuddy. */
    private void refresh() {
        capabilities.getCapability(WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener(new OnSuccessListener<CapabilityInfo>() {
                    public void onSuccess(CapabilityInfo info) {
                        if (isDestroyed()) return;
                        if (!info.getNodes().isEmpty()) {
                            Node watch = info.getNodes().iterator().next();
                            showStatus(true, "Connected to " + watch.getDisplayName(),
                                    "Open GymBuddy on the watch, then tap Ping watch.");
                            return;
                        }
                        nodes.getConnectedNodes().addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                            public void onSuccess(List<Node> connected) {
                                if (isDestroyed()) return;
                                if (connected.isEmpty()) {
                                    showStatus(false, "No watch connected",
                                            "Pair the watch with this phone in the Galaxy Wearable app.");
                                } else {
                                    showStatus(false, connected.get(0).getDisplayName() + " is connected",
                                            "GymBuddy is not installed on it yet.");
                                }
                            }
                        }).addOnFailureListener(failed);
                    }
                })
                .addOnFailureListener(failed);
    }

    private void showStatus(boolean connected, String line, String sub) {
        Ui.setIcon(statusIcon, R.drawable.ic_watch_outline, connected ? Ui.PRIMARY : Ui.TEXT_SECONDARY);
        statusBox.setBackground(Ui.box(this, connected ? Ui.PRIMARY_15 : Ui.BORDER, 12));
        status.setText(line);
        statusSub.setText(sub);
        statusSub.setVisibility(sub == null || sub.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showError(String message) {
        error.setText(message);
        error.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    private void sendText() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        send(WatchMessage.now(WatchMessage.TEXT, t));
        input.setText("");
    }

    /** Sends to every watch that has GymBuddy; the log shows it once at least one has it. */
    private void send(final WatchMessage m) {
        if (!available) return;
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
                        if (isDestroyed()) return;
                        if (sent.isEmpty()) {
                            showError("No watch with GymBuddy is in reach.");
                            return;
                        }
                        showError(null);
                        add(false, m);
                    }
                })
                .addOnFailureListener(new OnFailureListener() {
                    public void onFailure(Exception e) {
                        if (!isDestroyed()) showError("Could not send: " + e.getMessage());
                    }
                });
    }
}
