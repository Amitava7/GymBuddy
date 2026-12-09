#!/usr/bin/env node
/*
 * Runs the Galaxy Watch3 app (tizen/) on Node, against a stand-in for the parts
 * of Tizen and of the page it uses: the message format, the lines on the
 * Bluetooth socket, and the app itself talking to a pretend phone. Stops at the
 * first thing that is not right.
 *
 *   node tools/watch3_test.js
 */
'use strict';

const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const ROOT = path.join(__dirname, '..');
const TIZEN = path.join(ROOT, 'tizen');
const read = (...p) => fs.readFileSync(path.join(...p), 'utf8');
const WatchMessage = require(path.join(TIZEN, 'js', 'message.js'));

const bytes = (s) => Array.from(Buffer.from(s, 'utf8'));
const text = (b) => Buffer.from(b).toString('utf8');
const unline = (b) => WatchMessage.decode(b.slice(0, -1));

// ---- the message format ----------------------------------------------------

const sent = {type: 'text', text: 'Bench "PR" 100 kg ✓', ts: 1764095112000};
const line = WatchMessage.line(sent);
assert.strictEqual(line[line.length - 1], 10, 'a message ends its line');
assert.ok(!line.slice(0, -1).includes(10), 'and has no other line break');
assert.deepStrictEqual(unline(line), sent);

// what the phone's org.json writes: slashes escaped, keys in any order
const fromPhone = WatchMessage.decode(bytes('{"ts":5,"type":"set_done","text":"#3 \\/ 5"}'));
assert.deepStrictEqual(fromPhone, {type: 'set_done', text: '#3 / 5', ts: 5});
assert.strictEqual(WatchMessage.label(fromPhone), 'Set done #3 / 5');

const ping = unline(WatchMessage.line(WatchMessage.now(WatchMessage.PING)));
assert.strictEqual(ping.type, 'ping');
assert.strictEqual(ping.text, null);
assert.strictEqual(WatchMessage.label(ping), 'Ping');
assert.strictEqual(WatchMessage.label({type: 'pong'}), 'Pong');
assert.strictEqual(WatchMessage.label({type: 'set_done', text: null}), 'Set done');

// anything else comes through as text
assert.deepStrictEqual([WatchMessage.decode(bytes('hello')).type, WatchMessage.decode(bytes('hello')).text],
    ['text', 'hello']);
assert.strictEqual(WatchMessage.decode(bytes('5')).text, '5');
assert.strictEqual(WatchMessage.decode([0xC3]).type, 'text', 'half a character');

// ---- lines, however the reads split them ------------------------------------

const two = WatchMessage.line({type: 'text', text: 'ä✓', ts: 1}).concat(WatchMessage.line({type: 'ping', ts: 2}));
for (let cut = 0; cut <= two.length; cut++) {
    const lines = new WatchMessage.Lines();
    const got = lines.add(two.slice(0, cut)).concat(lines.add(two.slice(cut)));
    assert.deepStrictEqual(got.map(WatchMessage.decode),
        [{type: 'text', text: 'ä✓', ts: 1}, {type: 'ping', text: null, ts: 2}], 'cut at byte ' + cut);
}
assert.deepStrictEqual(new WatchMessage.Lines().add(bytes('a\r\n\nb\nc')).map(text), ['a', 'b'],
    'CR and empty lines are skipped; an unfinished line waits');

// ---- config.xml and index.html ---------------------------------------------

const config = read(TIZEN, 'config.xml');
assert.match(/package="([^"]*)"/.exec(config)[1], /^[0-9A-Za-z]{10}$/, 'a Tizen package id is 10 letters and digits');
assert.match(config, /<tizen:application id="GymBuddyW3\.[0-9A-Za-z]+"/, 'the app id starts with the package id');
assert.match(config, /required_version="5\.5"/, 'the Galaxy Watch3 runs Tizen 5.5');
assert.match(config, /<tizen:profile name="wearable"\/>/);
for (const p of ['bluetooth', 'power', 'haptic']) {
    assert.ok(config.includes('"http://tizen.org/privilege/' + p + '"'), 'config.xml asks for ' + p);
}
assert.match(config, /hwkey-event="enable"/, 'back reaches the app');
const html = read(TIZEN, 'index.html');
for (const file of [/<content src="([^"]+)"/.exec(config)[1], /<icon src="([^"]+)"/.exec(config)[1]]
    .concat([...html.matchAll(/(?:src|href)="([^"]+)"/g)].map((m) => m[1]))) {
    assert.ok(fs.existsSync(path.join(TIZEN, file)), file + ' is missing');
}

// ---- the app, against a pretend Tizen and a pretend phone ------------------

const main = read(TIZEN, 'js', 'main.js');
const phoneUuid = /UUID\.fromString\("([0-9a-f-]{36})"\)/
    .exec(read(ROOT, 'app/src/main/java/com/gymbuddy/app/TizenLink.java'))[1];
const ids = [...main.matchAll(/getElementById\('([^']+)'\)/g)].map((m) => m[1]);
for (const id of ids) assert.ok(html.includes('id="' + id + '"'), 'index.html has no #' + id);

class Node {
    constructor(id) {
        this.id = id;
        this.textContent = '';
        this.className = '';
        this.style = {};
        this.childNodes = [];
        this.listeners = {};
        this.scrollTop = 0;
    }

    addEventListener(type, f) {
        (this.listeners[type] = this.listeners[type] || []).push(f);
    }

    fire(type, e) {
        (this.listeners[type] || []).forEach((f) => f(e || {}));
    }

    get firstChild() {
        return this.childNodes[0] || null;
    }

    get lastChild() {
        return this.childNodes[this.childNodes.length - 1] || null;
    }

    insertBefore(n, ref) {
        this.childNodes.splice(ref ? this.childNodes.indexOf(ref) : this.childNodes.length, 0, n);
        return n;
    }

    removeChild(n) {
        this.childNodes.splice(this.childNodes.indexOf(n), 1);
        return n;
    }
}

/** Starts the app; Bluetooth is on unless told otherwise. */
function run(powered) {
    const calls = [];
    const els = {};
    for (const id of ids) els[id] = new Node(id);
    const document = new Node('document');
    document.getElementById = (id) => els[id];
    document.createElement = () => new Node(null);
    const app = {calls, els, document, window: new Node('window'), service: null, changes: null};
    app.adapter = {
        powered: powered !== false,
        setChangeListener(l) {
            app.changes = l;
        },
        registerRFCOMMServiceByUUID(uuid, name, ok) {
            calls.push(['register', uuid, name]);
            app.service = {
                unregister() {
                    calls.push(['unregister']);
                }
            };
            ok(app.service);
        }
    };
    const tizen = {
        bluetooth: {getDefaultAdapter: () => app.adapter},
        power: {
            request: (r, s) => calls.push(['request', r, s]),
            release: (r) => calls.push(['release', r])
        },
        application: {getCurrentApplication: () => ({exit: () => calls.push(['exit'])})}
    };
    const navigator = {vibrate: (ms) => calls.push(['vibrate', ms])};
    const context = vm.createContext({document, window: app.window, navigator, tizen});
    vm.runInContext(read(TIZEN, 'js', 'message.js'), context, {filename: 'message.js'});
    vm.runInContext(main, context, {filename: 'main.js'});
    return app;
}

/** The phone's end of the socket. */
function phone(name) {
    const p = {written: [], incoming: [], closed: false};
    p.socket = {
        peer: {name},
        readData() {
            const d = p.incoming;
            p.incoming = [];
            return d;
        },
        writeData(d) {
            p.written.push(d);
            return d.length;
        },
        close() {
            p.closed = true;
        }
    };
    p.say = (b) => {
        p.incoming = b;
        p.socket.onmessage();
    };
    return p;
}

const app = run();
const {els, calls} = app;
assert.deepStrictEqual(calls[0], ['request', 'SCREEN', 'SCREEN_NORMAL'], 'the screen stays on');
assert.deepStrictEqual(calls[1], ['register', phoneUuid, 'GymBuddy'], 'the service is the one TizenLink connects to');
assert.strictEqual(els.status.textContent, 'Waiting for the phone…');

const p = phone('Galaxy S24 Ultra');
app.service.onconnect(p.socket);
assert.strictEqual(els.status.textContent, 'Phone: Galaxy S24 Ultra');
assert.strictEqual(els.status.className, 'status on');

// a ping in two pieces: logged once, a buzz, and a pong goes back
const pingLine = bytes(JSON.stringify({type: 'ping', ts: 7}) + '\n');
p.say(pingLine.slice(0, 5));
assert.strictEqual(els.log.childNodes.length, 0, 'half a line is not a message');
p.say(pingLine.slice(5));
assert.match(els.log.childNodes[1].textContent, /^↓ Ping {2}\d+:\d\d$/);
assert.match(els.log.childNodes[0].textContent, /^↑ Pong /);
assert.deepStrictEqual(p.written.map((w) => unline(w).type), ['pong']);
assert.ok(calls.some((c) => c[0] === 'vibrate'), 'the watch buzzes');

// the buttons
els.ping.fire('click');
els.set.fire('click');
els.set.fire('click');
assert.deepStrictEqual(p.written.slice(1).map((w) => [unline(w).type, unline(w).text]),
    [['ping', null], ['set_done', '#1'], ['set_done', '#2']]);
assert.strictEqual(els.set.textContent, 'Set done (2)');

// text from the phone, and the bezel
p.say(bytes('{"type":"text","text":"Last set!","ts":9}\n'));
assert.match(els.log.childNodes[0].textContent, /^↓ Last set! /);
assert.strictEqual(els.log.childNodes[0].className, 'in');
app.document.fire('rotarydetent', {detail: {direction: 'CW'}});
app.document.fire('rotarydetent', {detail: {direction: 'CW'}});
app.document.fire('rotarydetent', {detail: {direction: 'CCW'}});
assert.strictEqual(els.page.scrollTop, 60, 'the bezel scrolls the page');
app.window.fire('tizenhwkey', {keyName: 'menu'});
assert.ok(!calls.some((c) => c[0] === 'exit'), 'only back closes the app');

// only the last 20 lines are kept
for (let i = 0; i < 30; i++) p.say(bytes('{"type":"text","text":"n' + i + '","ts":1}\n'));
assert.strictEqual(els.log.childNodes.length, 20);
assert.match(els.log.childNodes[0].textContent, /^↓ n29 /);

// the phone goes away
p.socket.onclose();
assert.strictEqual(els.status.textContent, 'Waiting for the phone…');
assert.strictEqual(els.status.className, 'status');
els.ping.fire('click');
assert.strictEqual(els.error.textContent, 'The phone is not connected');
assert.strictEqual(els.error.style.display, 'block');

// and comes back
const again = phone('Galaxy S24 Ultra');
app.service.onconnect(again.socket);
els.ping.fire('click');
assert.strictEqual(els.error.style.display, 'none');
assert.strictEqual(unline(again.written[0]).type, 'ping');

// back closes the socket, the service and the app
app.window.fire('tizenhwkey', {keyName: 'back'});
assert.ok(again.closed, 'the socket is closed');
assert.deepStrictEqual(calls.slice(-3), [['unregister'], ['release', 'SCREEN'], ['exit']]);

// with Bluetooth off it waits for it to come on
const off = run(false);
assert.strictEqual(off.els.status.textContent, 'Bluetooth is off');
assert.ok(!off.calls.some((c) => c[0] === 'register'));
off.adapter.powered = true;
off.changes.onstatechanged(true);
assert.deepStrictEqual(off.calls.filter((c) => c[0] === 'register'), [['register', phoneUuid, 'GymBuddy']]);
assert.strictEqual(off.els.status.textContent, 'Waiting for the phone…');

console.log('Galaxy Watch3 app: message format, lines, and the app against a pretend phone: all good');
