#!/usr/bin/env bash
# Banc de test : serveur NeoForge headless piloté par RCON.
#
#   tools/test_server.sh start      # prépare run/, lance le serveur, attend "Done"
#   tools/test_server.sh cmd "..."  # envoie des commandes RCON (alias de tools/rcon.py)
#   tools/test_server.sh stop       # sauvegarde et arrête proprement
#   tools/test_server.sh errors     # affiche les exceptions/erreurs du dernier log (code 1 s'il y en a)
#   tools/test_server.sh reset      # supprime le monde de test
set -euo pipefail
cd "$(dirname "$0")/.."
RUN=run
LOG=$RUN/console.log
PIDFILE=$RUN/server.pid

prepare() {
    mkdir -p "$RUN"
    echo "eula=true" > "$RUN/eula.txt"
    if [ ! -f "$RUN/server.properties" ]; then
        cat > "$RUN/server.properties" <<'EOF'
enable-rcon=true
rcon.port=25575
rcon.password=test123
online-mode=false
level-type=minecraft\:flat
spawn-protection=0
view-distance=6
simulation-distance=6
EOF
    fi
}

case "${1:-}" in
start)
    prepare
    : > "$LOG"
    nohup gradle runServer --console=plain > "$LOG" 2>&1 &
    echo $! > "$PIDFILE"
    for _ in $(seq 1 600); do
        if grep -q 'Done (' "$LOG"; then echo "serveur prêt"; exit 0; fi
        if ! kill -0 "$(cat "$PIDFILE")" 2>/dev/null; then echo "le serveur s'est arrêté :"; tail -40 "$LOG"; exit 1; fi
        sleep 1
    done
    echo "délai dépassé"; exit 1
    ;;
cmd)
    shift
    python3 tools/rcon.py "$@"
    ;;
stop)
    python3 tools/rcon.py "save-all flush" "stop" >/dev/null || true
    for _ in $(seq 1 90); do
        pgrep -f "devlaunch.Main @.*/build/moddev/server" >/dev/null || { echo "serveur arrêté"; exit 0; }
        sleep 1
    done
    echo "arrêt forcé"
    pkill -f "devlaunch.Main @.*/build/moddev/server" || true
    kill "$(cat "$PIDFILE")" 2>/dev/null || true
    ;;
errors)
    if grep -nE 'Exception|\[[^]]*/ERROR\]' "$RUN/logs/latest.log" \
        | grep -vE 'RCON|Yggdrasil|minecraftservices' ; then exit 1; fi
    echo "aucune erreur"
    ;;
reset)
    rm -rf "$RUN/world" "$RUN/logs"
    echo "monde de test supprimé"
    ;;
*)
    sed -n '2,9p' "$0"; exit 2
    ;;
esac
