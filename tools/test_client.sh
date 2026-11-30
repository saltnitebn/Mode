#!/usr/bin/env bash
# Client de test dans un écran virtuel (Xvfb, rendu logiciel). Nécessite le serveur de test lancé.
#
#   tools/test_client.sh start          # lance le client, qui rejoint localhost ; attend la connexion
#   tools/test_client.sh shot <fichier> # capture d'écran (png)
#   tools/test_client.sh input ...      # clavier/souris (voir tools/xinput.py)
#   tools/test_client.sh stop
set -euo pipefail
cd "$(dirname "$0")/.."
export DISPLAY=:99
CDIR=run/client
LOG=run/client.log

case "${1:-}" in
start)
    pgrep -f "Xvfb :99" >/dev/null || { Xvfb :99 -screen 0 1280x720x24 >/dev/null 2>&1 & sleep 1; }
    mkdir -p "$CDIR"
    [ -f "$CDIR/options.txt" ] || cat > "$CDIR/options.txt" <<'OPT'
onboardAccessibility:false
lang:fr_fr
pauseOnLostFocus:false
narrator:0
tutorialStep:none
joinedFirstServer:true
renderDistance:4
simulationDistance:5
guiScale:2
OPT
    : > "$LOG"
    LIBGL_ALWAYS_SOFTWARE=1 nohup gradle runClientTest --console=plain > "$LOG" 2>&1 &
    echo $! > run/client.pid
    for _ in $(seq 1 600); do
        if grep -q "joined the game" run/logs/latest.log 2>/dev/null && grep -q "Connecting to" "$LOG"; then
            sleep 5; echo "client connecté"; exit 0
        fi
        if grep -qE "BUILD FAILED|---- Minecraft Crash" "$LOG"; then tail -30 "$LOG"; exit 1; fi
        sleep 1
    done
    echo "délai dépassé"; exit 1
    ;;
shot)
    import -window root "$2"
    ;;
input)
    shift; python3 tools/xinput.py "$@"
    ;;
stop)
    pkill -f "runClientTest" || true
    pkill -f "fml.*client" || true
    pkill -f "neoforge.*clientTest\|ClientTest" || true
    echo "client arrêté"
    ;;
*)
    sed -n '2,8p' "$0"; exit 2
    ;;
esac
