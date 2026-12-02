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
    # taille de fenêtre : CLIENT_W / CLIENT_H (854×480 par défaut)
    CW=${CLIENT_W:-854}; CH=${CLIENT_H:-480}
    SW=$(( CW > 1280 ? CW : 1280 )); SH=$(( CH > 720 ? CH : 720 ))
    if pgrep -f "Xvfb :99" >/dev/null && ! pgrep -f "Xvfb :99 -screen 0 ${SW}x${SH}x24" >/dev/null; then pkill -f "Xvfb :99"; sleep 1; fi
    pgrep -f "Xvfb :99" >/dev/null || { Xvfb :99 -screen 0 ${SW}x${SH}x24 >/dev/null 2>&1 & sleep 1; }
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
    LIBGL_ALWAYS_SOFTWARE=1 nohup ./gradlew --no-configuration-cache runClient -PtestClient -PtestWidth=$CW -PtestHeight=$CH --console=plain > "$LOG" 2>&1 &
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
    pkill -f "quickPlayMultiplayer" || true
    pkill -f "runClient -PtestClient" || true
    echo "client arrêté"
    ;;
*)
    sed -n '2,8p' "$0"; exit 2
    ;;
esac
