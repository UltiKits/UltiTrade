#!/usr/bin/env bash
set -euo pipefail

if (( $# != 4 )); then
    echo 'Usage: verify-file-fixtures.sh <output-directory> <Paper-jar> <UltiTools-jar> <UltiTrade-jar>' >&2
    exit 2
fi
if [[ ${ULTITOOLS_ACCEPT_MOJANG_EULA:-} != true ]]; then
    echo 'This test requires explicit Minecraft EULA acceptance.' >&2
    exit 2
fi

suite=$(cd "$(dirname "$0")" && pwd)
fixtures="$suite/../resources/paper/legacy"
output=$(mktemp -d "$(realpath -e -- "$1")/legacy-paper.XXXXXX")
paper=$(realpath -e -- "$2")
framework=$(realpath -e -- "$3")
module_jar=$(realpath -e -- "$4")
bash "$suite/build-probe.sh" "$output/probe" new

port=25905
for backend in sqlite json; do
    server="$output/$backend"
    module="$server/plugins/UltiTools"
    config="$module/pluginConfig/UltiTrade/config"
    mkdir -p "$module/plugins" "$config"
    cp "$framework" "$output/probe/UltiTradePaperProbe-new.jar" "$server/plugins/"
    cp "$module_jar" "$module/plugins/"
    printf 'datasource:\n  type: "%s"\n  flushRate: 10\nlanguage: "en"\n' "$backend" > "$module/config.yml"
    # The fixtures keep the dates they were written with. Without a trade log no cleanup is scheduled,
    # so the module cannot delete the expired log row before the probe reads it.
    printf 'enable-trade-log: false\n' > "$config/trade.yml"
    if [[ $backend == sqlite ]]; then
        cp -R "$fixtures/sqliteDB" "$module/"
    else
        mkdir -p "$module/data"
        tar -xzf "$fixtures/json-data.tar.gz" -C "$module/data"
    fi
    printf 'eula=true\n' > "$server/eula.txt"
    printf '%s\n' 'server-ip=127.0.0.1' "server-port=$port" 'enable-rcon=false' 'enable-query=false' \
        'online-mode=true' 'view-distance=2' 'simulation-distance=2' > "$server/server.properties"
    if [[ -d $(dirname "$paper")/bundle/cache ]]; then
        cp --reflink=auto -R "$(dirname "$paper")/bundle/cache" "$(dirname "$paper")/bundle/versions" \
            "$(dirname "$paper")/bundle/libraries" "$server/"
    fi
    bash "$suite/run-legacy-rows.sh" verify "$backend" "$server" "$paper"
    (( port += 1 ))
done
