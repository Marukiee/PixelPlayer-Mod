#!/usr/bin/env python3
"""Plays a controller that only looks (like the Mac's Connect) against a remote player over TCP, and tries the commands
for the player's own queue. See README.md for the TCP route (remote_listen_port.txt and adb forward).

usage: own_test.py HOST:PORT [command ...]
  commands: get | jump:N | next | prev | move:FROM:TO | remove:N | playnext:N | clear | play | pause
  N, FROM and TO count from 0 in the player's whole queue, as own_queue gives them.
Prints the player's hello caps, its own queue after every change, and the song the state says plays."""
import json, socket, sys, time

host, port = sys.argv[1].rsplit(":", 1)
sock = socket.create_connection((host, int(port)), timeout=5)
buffer = b""
queue = {}


def send(obj):
    sock.sendall((json.dumps(obj) + "\n").encode())


def read_for(seconds):
    """Reads messages for a while; keeps the newest own queue and state."""
    global buffer
    end = time.time() + seconds
    state = None
    sock.settimeout(0.3)
    while time.time() < end:
        try:
            chunk = sock.recv(65536)
        except (socket.timeout, TimeoutError):
            continue
        if not chunk:
            raise SystemExit("player closed the line")
        buffer += chunk
        while b"\n" in buffer:
            line, buffer = buffer.split(b"\n", 1)
            if not line.strip():
                continue
            m = json.loads(line)
            if m.get("t") == "hello":
                # The Navidrome address only goes over paired Bluetooth, never over the network (server in hello).
                if "server" in m:
                    raise SystemExit("FAIL: the player sent its server address over TCP")
                print("hello from", m.get("name"), "caps", m.get("caps"), "(no server field, right for TCP)")
            elif m.get("t") == "own_queue":
                queue.clear()
                queue.update(m)
            elif m.get("t") == "state":
                state = m
    return state


def show(state):
    if queue:
        items = queue["items"]
        off = queue["offset"]
        print("  own queue rev %d, playing %d of %d:" % (queue["rev"], queue["index"], queue["total"]))
        for i, t in enumerate(items):
            mark = ">" if off + i == queue["index"] else " "
            print("   %s %2d %s - %s  [%s]" % (mark, off + i, t["ti"], t["ar"], t["p"]))
    own = (state or {}).get("own")
    if own:
        print("  state: playing %s (index %d, rev %d), play=%s" % (own["song"]["ti"], own["index"], own["rev"], state.get("play")))
    else:
        print("  state: no own song", "" if state else "(no state)")


def song_at(n):
    return queue["items"][n - queue["offset"]]["id"]


send({"t": "hello", "v": 1, "name": "own_test", "role": "controller"})
show(read_for(2.5))
for cmd in sys.argv[2:]:
    parts = cmd.split(":")
    c = parts[0]
    if c == "get":
        send({"t": "own_get"})
    elif c in ("play", "pause"):
        send({"t": c})
    elif c in ("next", "prev", "clear"):
        send({"t": "own", "do": c})
    elif c in ("jump", "remove", "playnext"):
        n = int(parts[1])
        send({"t": "own", "do": c, "id": song_at(n), "index": n})
    elif c == "move":
        a, b = int(parts[1]), int(parts[2])
        send({"t": "own", "do": "move", "id": song_at(a), "index": a, "to": b})
    print("--", cmd)
    send({"t": "ping"})
    show(read_for(2.0))
send({"t": "bye"})
