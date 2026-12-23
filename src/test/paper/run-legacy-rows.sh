#!/usr/bin/env bash
set -euo pipefail

if (( $# != 4 )) || [[ ! $1 =~ ^(seed|verify)$ ]] || [[ ! $2 =~ ^(sqlite|json|mysql)$ ]]; then
    echo 'Usage: bash src/test/paper/run-legacy-rows.sh <seed|verify> <sqlite|json|mysql> <isolated-server-directory> <paper-jar>' >&2
    exit 2
fi

operation=$1
backend=$2
server=$(realpath -e -- "$3")
paper=$(realpath -e -- "$4")
log=$(mktemp "$server/legacy-${operation}-${backend}.XXXXXX.log")

if [[ ${ULTITOOLS_ACCEPT_MOJANG_EULA:-} != true ]] || ! grep -qx 'eula=true' "$server/eula.txt"; then
    echo 'This test requires explicit Minecraft EULA acceptance in the isolated server.' >&2
    exit 2
fi
if ! grep -qx 'server-ip=127.0.0.1' "$server/server.properties" ||
   ! grep -qxE 'server-port=2590[1-9]' "$server/server.properties" ||
   ! grep -qx 'enable-rcon=false' "$server/server.properties" ||
   ! grep -qx 'enable-query=false' "$server/server.properties"; then
    echo 'This test requires a loopback server on ports 25901–25909 with RCON and query disabled.' >&2
    exit 2
fi
if ! grep -qx 'enable-trade-log: false' "$server/plugins/UltiTools/pluginConfig/UltiTrade/config/trade.yml"; then
    echo 'This test requires enable-trade-log: false in UltiTrade'"'"'s config/trade.yml: the rows have fixed dates, and' \
        'the log cleanup that runs one second after startup deletes them once they are older than log-retention-days.' >&2
    exit 2
fi

send_commands() {
    local deadline=$((SECONDS + 275))
    until grep -Eq 'Done \([0-9.]+s\)! For help' "$log"; do
        if (( SECONDS >= deadline )); then
            echo 'Paper did not reach the console-ready marker' >&2
            return 1
        fi
        sleep 1
    done
    printf 'tradepaperprobe %s %s\nstop\n' "$operation" "$backend"
}

send_commands | (
    cd "$server"
    timeout --kill-after=30s 300s "${JAVA_HOME:?Set JAVA_HOME for this Paper version}/bin/java" \
        -Xms512m -Xmx1200m -Dterminal.jline=false -Dterminal.ansi=false -jar "$paper" nogui
) 2>&1 | tee "$log"

grep -Fq "Legacy Trade rows verified: $backend" "$log"
grep -Fq 'Stopping server' "$log"
if grep -Eq 'Legacy Trade probe failed:|\[[^]]+ ERROR\]:' "$log"; then
    echo "Real Paper reported errors: $log" >&2
    exit 1
fi
