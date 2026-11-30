#!/usr/bin/env python3
"""Mini client RCON pour piloter le serveur de test.

Usage : python3 tools/rcon.py "commande 1" "commande 2" ...
"""
import socket
import struct
import sys

HOST, PORT, PASSWORD = "127.0.0.1", 25575, "test123"


def packet(req_id, ptype, body):
    data = struct.pack("<ii", req_id, ptype) + body.encode() + b"\x00\x00"
    return struct.pack("<i", len(data)) + data


def read(sock):
    raw = b""
    while len(raw) < 4:
        raw += sock.recv(4 - len(raw))
    (length,) = struct.unpack("<i", raw)
    body = b""
    while len(body) < length:
        body += sock.recv(length - len(body))
    req_id, ptype = struct.unpack("<ii", body[:8])
    return req_id, ptype, body[8:-2].decode(errors="replace")


with socket.create_connection((HOST, PORT), timeout=10) as s:
    s.sendall(packet(1, 3, PASSWORD))
    read(s)
    for cmd in sys.argv[1:]:
        s.sendall(packet(2, 2, cmd))
        if cmd == "stop":
            # Le serveur attend la fermeture des connexions RCON pour s'arrêter : on n'attend pas de réponse.
            print("> stop")
            break
        print(f"> {cmd}\n{read(s)[2]}")
