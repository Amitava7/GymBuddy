/*
 * GymBuddy for Galaxy Watch3 and older (Tizen). While it is open it offers a
 * Bluetooth service that the phone app's Watch screen connects to, then trades
 * WatchMessages with the phone: a ping it answers, a finished set, and whatever
 * the phone sends. The phone's side is
 * app/src/main/java/com/gymbuddy/app/TizenLink.java.
 */
(function () {
    'use strict';

    /** The service the phone connects to; TizenLink.SERVICE is the same one. */
    var SERVICE = 'c5316f1f-ea84-4394-86ff-25a958d83912';
    var MAX_LOG = 20;

    var page = document.getElementById('page');
    var statusView = document.getElementById('status');
    var errorView = document.getElementById('error');
    var setButton = document.getElementById('set');
    var log = document.getElementById('log');

    var adapter = null, service = null, socket = null, sets = 0;

    function showStatus(text, connected) {
        statusView.textContent = text;
        statusView.className = connected ? 'status on' : 'status';
    }

    function showError(text) {
        errorView.textContent = text || '';
        errorView.style.display = text ? 'block' : 'none';
    }

    function two(n) {
        return (n < 10 ? '0' : '') + n;
    }

    /** Newest at the top: "↓ Ping  16:45" from the phone, "↑ ..." to it. */
    function add(incoming, m) {
        var d = new Date(m.ts);
        var item = document.createElement('li');
        item.className = incoming ? 'in' : 'out';
        item.textContent = (incoming ? '↓ ' : '↑ ') + WatchMessage.label(m) + '  '
            + d.getHours() + ':' + two(d.getMinutes());
        log.insertBefore(item, log.firstChild);
        while (log.childNodes.length > MAX_LOG) log.removeChild(log.lastChild);
    }

    function send(m) {
        if (!socket) {
            showError('The phone is not connected');
            return;
        }
        try {
            socket.writeData(WatchMessage.line(m));
            showError(null);
            add(false, m);
        } catch (e) {
            showError('Could not send: ' + e.message);
        }
    }

    function onConnect(s) {
        var lines = new WatchMessage.Lines();
        socket = s;
        showError(null);
        showStatus('Phone: ' + (s.peer && s.peer.name ? s.peer.name : 'connected'), true);
        s.onmessage = function () {
            var got = lines.add(s.readData());
            for (var i = 0; i < got.length; i++) {
                var m = WatchMessage.decode(got[i]);
                add(true, m);
                if (navigator.vibrate) navigator.vibrate(60);
                if (m.type === WatchMessage.PING) send(WatchMessage.now(WatchMessage.PONG));
            }
        };
        s.onclose = function () {
            if (socket === s) socket = null;
            showStatus('Waiting for the phone…', false);
        };
    }

    /** Offers the service; the phone connects whenever its Watch screen is open. */
    function register() {
        adapter.registerRFCOMMServiceByUUID(SERVICE, 'GymBuddy', function (handler) {
            service = handler;
            handler.onconnect = onConnect;
            showStatus('Waiting for the phone…', false);
        }, function (e) {
            showStatus('Bluetooth is not available', false);
            showError(e.message);
        });
    }

    function start() {
        try {
            adapter = tizen.bluetooth.getDefaultAdapter();
        } catch (e) {
            showStatus('Bluetooth is not available', false);
            showError(e.message);
            return;
        }
        // Offer the service once Bluetooth comes on, if it is off now.
        adapter.setChangeListener({
            onstatechanged: function (powered) {
                if (powered && !service) register();
                if (!powered) showStatus('Bluetooth is off', false);
            },
            onnamechanged: function () {
            },
            onvisibilitychanged: function () {
            }
        });
        if (adapter.powered) register();
        else showStatus('Bluetooth is off', false);
    }

    function stop() {
        if (socket) {
            try {
                socket.close();
            } catch (e) {
                // already closed
            }
            socket = null;
        }
        if (service) {
            try {
                service.unregister();
            } catch (e) {
                // already gone
            }
            service = null;
        }
    }

    document.getElementById('ping').addEventListener('click', function () {
        send(WatchMessage.now(WatchMessage.PING));
    });

    setButton.addEventListener('click', function () {
        sets++;
        setButton.textContent = 'Set done (' + sets + ')';
        send(WatchMessage.now(WatchMessage.SET_DONE, '#' + sets));
    });

    // The bezel scrolls the page.
    document.addEventListener('rotarydetent', function (e) {
        page.scrollTop += e.detail.direction === 'CW' ? 60 : -60;
    });

    // Back closes the app, and the Bluetooth service with it.
    window.addEventListener('tizenhwkey', function (e) {
        if (e.keyName !== 'back') return;
        stop();
        try {
            tizen.power.release('SCREEN');
        } catch (ignored) {
            // nothing was held
        }
        tizen.application.getCurrentApplication().exit();
    });

    window.addEventListener('unload', stop);

    // Stay on while open, so messages keep arriving without a tap.
    try {
        tizen.power.request('SCREEN', 'SCREEN_NORMAL');
    } catch (e) {
        // the screen only dims sooner
    }

    start();
}());
