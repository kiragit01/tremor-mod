#!/usr/bin/env bash
# One scripted autotest client of this checkout's dev build joining a server (tools/neo-server.sh), as tools/mp-test.sh
# starts its clients: its own game directory, the script's report in <dir>/tremor-autotest/<time>/.
# Usage: tools/neo-client.sh <game dir> <name> <script: a path, or a file in ./autotest> <host:port> [extra -D options]
# -Dtremor.autotest.watch=true reports the camera turned and the player moved by the server (tools/lag-test.sh).
set -u
cd "$(dirname "$0")/.."
ROOT=$(pwd -W 2>/dev/null || pwd)
DIR=${1:?game dir}
NAME=${2:?player name}
SCRIPT=${3:?script}
SERVER=${4:?host:port}
shift 4
[ -f "$SCRIPT" ] || SCRIPT="$ROOT/autotest/$SCRIPT"
MD="$ROOT/build/moddev"
[ -f "$MD/clientClasspathArg.txt" ] || { echo "[neo-client] $MD/clientClasspathArg.txt is missing (see tools/mp-test.sh)"; exit 1; }
MODS="-Dfml.modFolders=tremor%%$ROOT/build/classes/java/main;tremor%%$ROOT/build/resources/main"
mkdir -p "$DIR"
cd "$DIR"
java "$MODS" @"$MD/clientAutotestRunVmArgs.txt" "$@" -Dtremor.autotest="$SCRIPT" -Dtremor.autotest.server="$SERVER" \
    @"$MD/clientClasspathArg.txt" net.neoforged.devlaunch.Main @"$MD/clientAutotestRunProgramArgs.txt" \
    --username "$NAME" > client.out 2>&1
echo "[neo-client] $NAME exit $?"
