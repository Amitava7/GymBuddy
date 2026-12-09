package com.gymbuddy.app;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Talks to the GymBuddy watch app over Bluetooth while both are open: whether
 * the watch is there, a ping it answers, a line of text, and everything that
 * came back from it. A Galaxy Watch4 and later run Wear OS and are reached
 * through the Wear OS Data Layer; a Galaxy Watch3 and older run Tizen and are
 * reached over a plain Bluetooth socket. Both links run, and the screen shows
 * whichever has got further.
 */
public final class WatchActivity extends Screen implements WatchLink.Listener {

    private static final int MAX_LOG = 50;
    private static final int ASK_BLUETOOTH = 1;

    /** One line of the log: which way it went and what it was. */
    private static final class Entry {
        final boolean incoming;
        final WatchMessage message;

        Entry(boolean incoming, WatchMessage message) {
            this.incoming = incoming;
            this.message = message;
        }
    }

    private final List<Entry> log = new ArrayList<Entry>();
    private WatchLink[] links;
    /** Package-private for the tests, which play a Galaxy Watch3 on the other end of it. */
    TizenLink tizen;
    private boolean askedByTap;

    private View statusBox;
    private ImageView statusIcon;
    private TextView status, statusSub, error;
    private EditText input;
    private ListView list;
    private View emptyView;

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
        status = Ui.text(this, "", 16, Ui.TEXT, 600);
        statusSub = Ui.text(this, "", 13, Ui.TEXT_SECONDARY, 400);
        text.addView(status);
        text.addView(statusSub, Ui.margins(this, Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
        card.addView(text, Ui.lp(0, Ui.WRAP, 1f));
        // Tapping the card asks for Bluetooth again while it is missing.
        Ui.touch(card, 0.7f, new View.OnClickListener() {
            public void onClick(View v) {
                if (!TizenLink.permitted(WatchActivity.this)) askForBluetooth(true);
            }
        });
        col.addView(card, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        error = Ui.text(this, "", 13, Ui.DANGER, 400);
        error.setVisibility(View.GONE);
        col.addView(error, Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        col.addView(button("Ping watch", new View.OnClickListener() {
            public void onClick(View v) {
                send(WatchMessage.now(WatchMessage.PING, null));
            }
        }), Ui.margins(this, Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        LinearLayout sendRow = Ui.gap(Ui.row(this), 8);
        input = Ui.input(this, "Message to watch", 16, 14, 12, Ui.SURFACE, false);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                sendText();
                return true;
            }
        });
        sendRow.addView(input, Ui.lp(0, Ui.WRAP, 1f));
        sendRow.addView(button("Send", new View.OnClickListener() {
            public void onClick(View v) {
                sendText();
            }
        }));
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

        tizen = new TizenLink(this, this);
        links = new WatchLink[]{new WearOsLink(this, this), tizen};
        onStatus();
        // A Galaxy Watch3 is reached over Bluetooth, which Android asks about first.
        if (state == null && !TizenLink.permitted(this)) askForBluetooth(false);
    }

    private TextView button(String label, View.OnClickListener click) {
        TextView b = Ui.text(this, label, 16, Ui.BACKGROUND, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.box(this, Ui.PRIMARY, 10));
        Ui.pad(b, 24, 14, 24, 14);
        return Ui.touch(b, 0.8f, click);
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (WatchLink l : links) l.start();
    }

    @Override
    protected void onPause() {
        for (WatchLink l : links) l.stop();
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
        log.add(0, new Entry(incoming, m));
        while (log.size() > MAX_LOG) log.remove(log.size() - 1);
        load();
    }

    // ---------------------------------------------------------------- links

    /** Shows the link that has got furthest; on a tie, the first one. */
    @Override
    public void onStatus() {
        if (isDestroyed()) return;
        WatchLink.Status best = links[0].status;
        for (WatchLink l : links) if (l.status.rank > best.rank) best = l.status;
        boolean connected = best.rank == WatchLink.Status.CONNECTED;
        Ui.setIcon(statusIcon, R.drawable.ic_watch_outline, connected ? Ui.PRIMARY : Ui.TEXT_SECONDARY);
        statusBox.setBackground(Ui.box(this, connected ? Ui.PRIMARY_15 : Ui.BORDER, 12));
        status.setText(best.line);
        statusSub.setText(best.sub);
        statusSub.setVisibility(best.sub == null || best.sub.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Logs what came in; a ping is answered on the link it came from. */
    @Override
    public void onMessage(WatchLink from, WatchMessage m) {
        if (isDestroyed()) return;
        add(true, m);
        if (WatchMessage.PING.equals(m.type)) {
            WatchMessage pong = WatchMessage.now(WatchMessage.PONG, null);
            from.send(pong);
            add(false, pong);
        }
    }

    @Override
    public void onError(String message) {
        if (!isDestroyed()) showError(message);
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

    /** Sends to every connected watch and logs it once. */
    private void send(WatchMessage m) {
        boolean sent = false;
        for (WatchLink l : links) {
            if (l.connected()) {
                l.send(m);
                sent = true;
            }
        }
        if (!sent) {
            showError("No watch with GymBuddy is in reach.");
            return;
        }
        showError(null);
        add(false, m);
    }

    // ----------------------------------------------------------- permission

    private void askForBluetooth(boolean tapped) {
        askedByTap = tapped;
        requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, ASK_BLUETOOTH);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        // Granted: onResume starts the Bluetooth link. Refused twice: Android stops
        // asking, and the switch is in the app's settings.
        if (code == ASK_BLUETOOTH && !TizenLink.permitted(this) && askedByTap
                && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        }
    }
}
