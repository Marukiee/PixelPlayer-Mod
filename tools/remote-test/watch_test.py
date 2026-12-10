#!/usr/bin/env python3
"""Several controllers on one remote player over TCP: two that only look (like the Mac's Connect and another phone's
search) side by side, then a third that takes over with a queue and lets go again. See README.md for the TCP route.

usage: watch_test.py HOST:PORT
Prints for each step what both watchers see: still connected, and the song "own" says plays (or that there is none)."""
import json, socket, sys, time

host, port = sys.argv[1].rsplit(":", 1)


class Line:
    def __init__(self, name, session=False):
        self.name = name
        self.sock = socket.create_connection((host, int(port)), timeout=5)
        self.buf = b""
        self.state = None
        self.queue = None
        self.closed = False
        self.send({"t": "hello", "v": 1, "name": name, "role": "controller", **({"session": True} if session else {})})

    def send(self, obj):
        try:
            self.sock.sendall((json.dumps(obj) + "\n").encode())
        except OSError:
            self.closed = True

    def pump(self):
        self.sock.settimeout(0.05)
        while True:
            try:
                chunk = self.sock.recv(65536)
            except (socket.timeout, TimeoutError):
                return
            except OSError:
                self.closed = True
                return
            if not chunk:
                self.closed = True
                return
            self.buf += chunk
            while b"\n" in self.buf:
                line, self.buf = self.buf.split(b"\n", 1)
                if not line.strip():
                    continue
                m = json.loads(line)
                if m.get("t") == "state":
                    self.state = m
                elif m.get("t") == "own_queue":
                    self.queue = m
                elif m.get("t") == "bye":
                    self.closed = True

    def seen(self):
        if self.closed:
            return "%s: closed" % self.name
        own = (self.state or {}).get("own")
        return "%s: open, own=%s" % (self.name, own["song"]["ti"] if own else "none")


def wait(lines, seconds):
    end = time.time() + seconds
    while time.time() < end:
        for l in lines:
            l.pump()
            l.send({"t": "ping"})
        time.sleep(0.4)


def report(step, lines):
    print("--", step)
    for l in lines:
        print("  ", l.seen())


mac = Line("Mac (looks)")
wait([mac], 2)
phone = Line("Other phone (looks)")
wait([mac, phone], 2)
report("two watchers side by side", [mac, phone])

phone.send({"t": "own", "do": "next"})
wait([mac, phone], 2)
report("the other phone skipped the phone's own music", [mac, phone])

taker = Line("Controller (takes over)", session=True)
items = [dict(t, id="mine-%d" % i) for i, t in enumerate(mac.queue["items"][:3])]
taker.send({"t": "queue", "qid": 1, "items": items, "index": 0, "pos": 0, "play": True})
wait([mac, phone, taker], 3)
report("a third line took over with its own queue", [mac, phone, taker])

taker.send({"t": "bye"})
wait([mac, phone], 2.5)
report("the controller let go; its songs play on as the phone's own", [mac, phone])

for l in (mac, phone):
    l.send({"t": "bye"})
