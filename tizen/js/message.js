/*
 * The messages the watch and the phone app send each other over the Bluetooth
 * socket, one JSON object per line: {"type":"ping","ts":1764095112000}, with
 * "text" for a line of text or a finished set. The phone's side is
 * app/src/main/java/com/gymbuddy/app/WatchMessage.java (and TizenLink.java for
 * the lines); the two have to agree.
 */
var WatchMessage = (function () {
    'use strict';

    var PING = 'ping', PONG = 'pong', TEXT = 'text', SET_DONE = 'set_done';

    function now(type, text) {
        var m = {type: type, ts: Date.now()};
        if (text !== undefined && text !== null) m.text = text;
        return m;
    }

    /** A message on the wire: the UTF-8 bytes of its JSON, then '\n'. */
    function line(m) {
        var binary = unescape(encodeURIComponent(JSON.stringify(m)));
        var bytes = [];
        for (var i = 0; i < binary.length; i++) bytes.push(binary.charCodeAt(i));
        bytes.push(10);
        return bytes;
    }

    /** Anything that is not one of these messages comes through as plain text. */
    function decode(bytes) {
        var binary = '';
        for (var i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i] & 0xFF);
        var s;
        try {
            s = decodeURIComponent(escape(binary));
        } catch (e) {
            s = binary;   // not UTF-8
        }
        try {
            var o = JSON.parse(s);
            if (o && typeof o === 'object' && typeof o.type === 'string') {
                return {
                    type: o.type,
                    text: typeof o.text === 'string' ? o.text : null,
                    ts: typeof o.ts === 'number' ? o.ts : Date.now()
                };
            }
        } catch (e) {
            // not JSON
        }
        return {type: TEXT, text: s, ts: Date.now()};
    }

    /** How the log shows it: "Ping", "Set done #3", or the text itself. */
    function label(m) {
        switch (m.type) {
        case PING:
            return 'Ping';
        case PONG:
            return 'Pong';
        case SET_DONE:
            return m.text ? 'Set done ' + m.text : 'Set done';
        default:
            return m.text || '';
        }
    }

    /** Cuts a byte stream into the lines between '\n's, however the reads happen to split it. */
    function Lines() {
        this.pending = [];
    }

    Lines.prototype.add = function (bytes) {
        var out = [];
        for (var i = 0; i < bytes.length; i++) {
            var b = bytes[i] & 0xFF;
            if (b === 10) {
                if (this.pending.length) out.push(this.pending);
                this.pending = [];
            } else if (b !== 13) {
                if (this.pending.length >= 65536) this.pending = [];   // no message of ours is this long
                this.pending.push(b);
            }
        }
        return out;
    };

    return {
        PING: PING,
        PONG: PONG,
        TEXT: TEXT,
        SET_DONE: SET_DONE,
        now: now,
        line: line,
        decode: decode,
        label: label,
        Lines: Lines
    };
}());

if (typeof module !== 'undefined') module.exports = WatchMessage;
