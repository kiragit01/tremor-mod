#!/usr/bin/env bash
# A NeoForge dedicated server of this checkout's dev build (as tools/mp-test.sh starts one: the classes of
# build/classes, the dist cleaner keeping client classes out), driven from a file: every line appended to
# <dir>/commands.in is typed into the server's console. Offline mode, a fixed seed, the players named op.
# The world is kept between runs (delete <dir>/world for a new one, or copy an old world there first).
# Usage: tools/neo-server.sh <dir> [port, default 25575] [op names, default "Alice Bob"]
#   then: echo "tremor spawn 0 70 0" >> <dir>/commands.in ; echo stop >> <dir>/commands.in, and once the log says
#   "All dimensions are saved" one more line (echo >> <dir>/commands.in) so that the feeding tail ends too.
# Ops must be named here (offline UUIDs): "op <name>" typed into an offline server looks up the online UUID instead.
# The log is <dir>/logs/latest.log, the console <dir>/server.out. Needs build/moddev/serverClasspathArg.txt
# (see tools/mp-test.sh). Build first: tools/gradle-locked.sh compileJava processResources prepareServerRun.
set -u
cd "$(dirname "$0")/.."
ROOT=$(pwd -W 2>/dev/null || pwd)
DIR=${1:?run directory}
PORT=${2:-25575}
OPS=${3:-Alice Bob}
MD="$ROOT/build/moddev"
[ -f "$MD/serverClasspathArg.txt" ] || { echo "[neo-server] $MD/serverClasspathArg.txt is missing (see tools/mp-test.sh)"; exit 1; }
MODS="-Dfml.modFolders=tremor%%$ROOT/build/classes/java/main;tremor%%$ROOT/build/resources/main"
mkdir -p "$DIR"
cd "$DIR"
echo "eula=true" > eula.txt
[ -f server.properties ] || cat > server.properties <<PROPS
online-mode=false
level-seed=20261004
gamemode=survival
difficulty=normal
spawn-protection=0
allow-flight=true
view-distance=8
simulation-distance=8
motd=tremor server test
PROPS
sed -i "s/^server-port=.*//" server.properties
echo "server-port=$PORT" >> server.properties
python -I - $OPS <<'PY'
import hashlib, json, sys, uuid
def offline(name):
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode()).digest())
    h[6] = h[6] & 0x0f | 0x30
    h[8] = h[8] & 0x3f | 0x80
    return str(uuid.UUID(bytes=bytes(h)))
ops = [{"uuid": offline(n), "name": n, "level": 4, "bypassesPlayerLimit": False} for n in sys.argv[1:]]
open("ops.json", "w").write(json.dumps(ops, indent=2))
PY
: > commands.in
echo "[neo-server] $DIR on port $PORT"
tail -f commands.in | java "$MODS" @"$MD/serverRunVmArgs.txt" @"$MD/serverClasspathArg.txt" net.neoforged.devlaunch.Main \
    @"$MD/serverRunProgramArgs.txt" > server.out 2>&1
echo "[neo-server] exit $?"
