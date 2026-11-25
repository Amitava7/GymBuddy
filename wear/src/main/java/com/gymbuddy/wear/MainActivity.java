package com.gymbuddy.wear;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.icu.text.DateFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailabilityLight;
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
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The watch side of GymBuddy, for while the phone app's Watch screen is open:
 * whether the phone can be reached, a ping it answers, a finished set, and
 * everything that came from the phone. One scrolling column built in code, the
 * way the phone app builds its screens.
 */
public final class MainActivity extends Activity {

    /** What the phone app advertises (app/src/main/res/values/wear.xml). */
    private static final String PHONE_CAPABILITY = "gymbuddy_phone";
    private static final long REFRESH_MS = 5000;
    private static final int MAX_LOG = 20;

    // The phone app's colours (app/src/main/java/com/gymbuddy/app/Ui.java).
    private static final int PRIMARY = 0xFF3DC2EC;
    private static final int BACKGROUND = 0xFF0A0A0A;
    private static final int SURFACE = 0xFF161616;
    private static final int TEXT = 0xFFF5F5F5;
    private static final int TEXT_SECONDARY = 0xFF8A8A8A;
    private static final int DANGER = 0xFFEF4444;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean available;
    private MessageClient messages;
    private CapabilityClient capabilities;
    private NodeClient nodes;

    private ScrollView scroll;
    private TextView status, error, ping, setDone;
    private LinearLayout log;
    private int sets;

    private final MessageClient.OnMessageReceivedListener onMessage = new MessageClient.OnMessageReceivedListener() {
        public void onMessageReceived(MessageEvent e) {
            if (!WatchMessage.PATH.equals(e.getPath())) return;
            WatchMessage m = WatchMessage.decode(e.getData());
            add(true, m);
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE));
            if (WatchMessage.PING.equals(m.type)) send(WatchMessage.now(WatchMessage.PONG, null));
        }
    };

    private final CapabilityClient.OnCapabilityChangedListener onCapability =
            new CapabilityClient.OnCapabilityChangedListener() {
                public void onCapabilityChanged(CapabilityInfo info) {
                    refresh();
                }
            };

    // The Data Layer does not always say when the phone app comes or goes, so look again now and then.
    private final Runnable poll = new Runnable() {
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private final OnFailureListener failed = new OnFailureListener() {
        public void onFailure(Exception e) {
            if (isDestroyed()) return;
            showStatus(false, "Can't reach the phone");
            showError(e.getMessage());
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Stay on while open, so messages keep arriving without a tap.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        // A round screen loses its corners: keep the column inside the circle,
        // with room below so the last line can scroll up to the middle.
        int w = getResources().getDisplayMetrics().widthPixels;
        if (getResources().getConfiguration().isScreenRound()) {
            int side = Math.round(w * 0.146f);
            col.setPadding(side, Math.round(w * 0.12f), side, w / 3);
        } else {
            col.setPadding(dp(8), dp(8), dp(8), dp(8));
        }

        col.addView(text("GymBuddy", 16, PRIMARY, true), wrap(0));
        status = text("Looking for the phone…", 13, TEXT_SECONDARY, false);
        col.addView(status, wrap(4));
        error = text("", 11, DANGER, false);
        error.setVisibility(View.GONE);
        col.addView(error, wrap(4));
        ping = button("Ping phone", PRIMARY, BACKGROUND, new View.OnClickListener() {
            public void onClick(View v) {
                send(WatchMessage.now(WatchMessage.PING, null));
            }
        });
        col.addView(ping, full(10));
        setDone = button("Set done", SURFACE, TEXT, new View.OnClickListener() {
            public void onClick(View v) {
                sets++;
                setDone.setText("Set done (" + sets + ")");
                send(WatchMessage.now(WatchMessage.SET_DONE, "#" + sets));
            }
        });
        col.addView(setDone, full(8));
        log = new LinearLayout(this);
        log.setOrientation(LinearLayout.VERTICAL);
        col.addView(log, full(10));

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        // Focus lets the crown or the rotating bezel scroll it.
        scroll.setFocusable(true);
        scroll.setFocusableInTouchMode(true);
        scroll.addView(col);
        setContentView(scroll);

        available = GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(this)
                == ConnectionResult.SUCCESS;
        if (available) {
            Context app = getApplicationContext();
            messages = Wearable.getMessageClient(app);
            capabilities = Wearable.getCapabilityClient(app);
            nodes = Wearable.getNodeClient(app);
        } else {
            showStatus(false, "Google Play services is missing");
            for (View b : new View[]{ping, setDone}) {
                b.setEnabled(false);
                b.setAlpha(0.4f);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        scroll.requestFocus();
        if (!available) return;
        messages.addListener(onMessage);
        capabilities.addListener(onCapability, PHONE_CAPABILITY);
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

    /** Asks the Data Layer whether the phone is connected and has GymBuddy. */
    private void refresh() {
        capabilities.getCapability(PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener(new OnSuccessListener<CapabilityInfo>() {
                    public void onSuccess(CapabilityInfo info) {
                        if (isDestroyed()) return;
                        if (!info.getNodes().isEmpty()) {
                            showStatus(true, "Phone: " + info.getNodes().iterator().next().getDisplayName());
                            return;
                        }
                        nodes.getConnectedNodes().addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                            public void onSuccess(List<Node> connected) {
                                if (isDestroyed()) return;
                                showStatus(false, connected.isEmpty() ? "Phone not connected"
                                        : "GymBuddy is not on " + connected.get(0).getDisplayName());
                            }
                        }).addOnFailureListener(failed);
                    }
                })
                .addOnFailureListener(failed);
    }

    /** Sends to the phone app; the log shows it once the phone has it. */
    private void send(final WatchMessage m) {
        if (!available) return;
        final byte[] data = m.encode();
        capabilities.getCapability(PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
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
                            showError("The phone app is not in reach");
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

    /** Newest at the top: "↓ Ping 4:45 PM" from the phone, "↑ ..." to it. */
    private void add(boolean incoming, WatchMessage m) {
        if (isDestroyed()) return;
        String time = DateFormat.getInstanceForSkeleton("jm", Locale.getDefault()).format(new Date(m.ts));
        TextView t = text((incoming ? "↓ " : "↑ ") + m.label() + "  " + time, 12,
                incoming ? PRIMARY : TEXT_SECONDARY, false);
        log.addView(t, 0, full(4));
        while (log.getChildCount() > MAX_LOG) log.removeViewAt(log.getChildCount() - 1);
    }

    private void showStatus(boolean connected, String line) {
        status.setText(line);
        status.setTextColor(connected ? PRIMARY : TEXT_SECONDARY);
    }

    private void showError(String message) {
        error.setText(message);
        error.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- views

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? 700 : 400, false));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** A rounded full-width button with the watch's ripple. */
    private TextView button(String label, int fill, int color, View.OnClickListener click) {
        TextView b = text(label, 15, color, true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(24));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setOnClickListener(click);
        return b;
    }

    private LinearLayout.LayoutParams wrap(float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }

    private LinearLayout.LayoutParams full(float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }
}
