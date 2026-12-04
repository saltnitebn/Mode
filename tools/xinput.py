#!/usr/bin/env python3
"""Envoie clavier/souris au client de test (Xvfb) via l'extension XTest.

Usage : DISPLAY=:99 python3 tools/xinput.py <action> ...
  key <keysym> [ms]      appuie sur une touche (ex. e, Escape, Return, Shift_L) pendant ms
  down <keysym> / up <keysym>
  click <1|2|3> [ms]     clic gauche / milieu / droit
  move <x> <y>           place le pointeur
  type <texte>           tape du texte (lettres, chiffres, espace, /)
Plusieurs actions peuvent s'enchaîner, séparées par « , ».
"""
import ctypes
import sys
import time

x11 = ctypes.CDLL("libX11.so.6")
xtst = ctypes.CDLL("libXtst.so.6")
x11.XOpenDisplay.restype = ctypes.c_void_p
x11.XStringToKeysym.restype = ctypes.c_ulong
x11.XKeysymToKeycode.argtypes = [ctypes.c_void_p, ctypes.c_ulong]
for f in (xtst.XTestFakeKeyEvent, xtst.XTestFakeButtonEvent):
    f.argtypes = [ctypes.c_void_p, ctypes.c_uint, ctypes.c_int, ctypes.c_ulong]
xtst.XTestFakeMotionEvent.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_ulong]
x11.XFlush.argtypes = [ctypes.c_void_p]

d = x11.XOpenDisplay(None)
if not d:
    sys.exit("affichage X introuvable (DISPLAY ?)")

# Sans gestionnaire de fenêtres, le clavier n'a pas de cible : le focus suit le pointeur.
x11.XSetInputFocus.argtypes = [ctypes.c_void_p, ctypes.c_ulong, ctypes.c_int, ctypes.c_ulong]
x11.XSetInputFocus(d, 1, 1, 0)  # PointerRoot, RevertToPointerRoot, CurrentTime
x11.XFlush(d)

CHARS = {" ": "space", "/": "slash", "_": "underscore", ".": "period", "-": "minus", ":": "colon", "@": "at",
         "[": "bracketleft", "]": "bracketright", "=": "equal", ",": "comma"}
SHIFTED = {"@": "2", "!": "1"}  # clavier US : ces signes demandent Maj


def keycode(name):
    return x11.XKeysymToKeycode(d, x11.XStringToKeysym(name.encode()))


def key(name, down):
    xtst.XTestFakeKeyEvent(d, keycode(name), 1 if down else 0, 0)
    x11.XFlush(d)


def press(name, ms=60):
    key(name, True)
    time.sleep(ms / 1000)
    key(name, False)
    time.sleep(0.05)


def click(button, ms=80):
    xtst.XTestFakeButtonEvent(d, button, 1, 0)
    x11.XFlush(d)
    time.sleep(ms / 1000)
    xtst.XTestFakeButtonEvent(d, button, 0, 0)
    x11.XFlush(d)
    time.sleep(0.05)


def run(args):
    action, rest = args[0], args[1:]
    if action == "key":
        press(rest[0], int(rest[1]) if len(rest) > 1 else 60)
    elif action == "down":
        key(rest[0], True)
    elif action == "up":
        key(rest[0], False)
    elif action == "click":
        click(int(rest[0]), int(rest[1]) if len(rest) > 1 else 80)
    elif action == "move":
        xtst.XTestFakeMotionEvent(d, -1, int(rest[0]), int(rest[1]), 0)
        x11.XFlush(d)
    elif action == "type":
        for ch in " ".join(rest):
            if ch.isupper() or ch in SHIFTED:
                key("Shift_L", True)
                press(SHIFTED.get(ch, ch.lower()), 30)
                key("Shift_L", False)
            else:
                press(CHARS.get(ch, ch), 30)
    elif action == "sleep":
        time.sleep(float(rest[0]))
    else:
        sys.exit(f"action inconnue : {action}")


argv, cur = sys.argv[1:], []
for a in argv + [","]:
    if a == ",":
        if cur:
            run(cur)
        cur = []
    else:
        cur.append(a)
