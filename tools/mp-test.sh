#!/usr/bin/env bash
# Multiplayer test (SPEC 15, stage 5): a dedicated server on localhost and two scripted autotest clients, Alice and
# Bob, each running its own script from ./autotest (see tremor.client.dev.AutoTest; the client joins the server
# given by -Dtremor.autotest.server instead of opening a world). Everything lives under run-mp/: server/ (offline
# mode, both players op, a fixed seed) and alice/, bob/ (their game directories, with their reports in
# tremor-autotest/<time>/). The server is stopped when both clients have quit (or after the time limit).
# Usage: tools/mp-test.sh <script for Alice> <script for Bob> [time limit in seconds, default 900]
# A script may be several joined by "+" (a.txt+b.txt): the client is started again with the next once it quits (a
# logout and a login again). MP_PORT sets the server's port (default 25565), MP_DIR the run directory instead of
# run-mp (two runs at once), MP_SEED the world. The clients join 127.0.0.1 (localhost tries IPv6 first and times out).
set -u
cd "$(dirname "$0")/.."
ROOT=$(pwd -W 2>/dev/null || pwd)
ALICE_SCRIPT=${1:?script for Alice}
BOB_SCRIPT=${2:?script for Bob}
LIMIT=${3:-900}
PORT=${MP_PORT:-25565}
RUN=${MP_DIR:-run-mp}

tools/gradle-locked.sh compileJava processResources prepareServerRun prepareClientAutotestRun -q || exit 1
rm -rf $RUN/server/world
# Forge is told of the mod's folders by the environment, and runs on Java 17 (from the Gradle toolchains, or $JAVA17).
export MOD_CLASSES="tremor%%$ROOT/build/classes/java/main;tremor%%$ROOT/build/resources/main"
JAVA=${JAVA17:-$(ls ~/.gradle/jdks/*17*/bin/java.exe ~/.gradle/jdks/*17*/bin/java 2>/dev/null | head -1)}
MD="$ROOT/build/moddev"
# Gradle passes the game's classpath on the command line; it is kept in build/moddev/serverClasspathArg.txt
# ("-cp <entries>") and clientClasspathArg.txt, written once by tools/class-paths.gradle.
CP="$MD/serverClasspathArg.txt"
CCP="$MD/clientClasspathArg.txt"
[ -f "$CP" ] && [ -f "$CCP" ] || tools/gradle-locked.sh classPaths --no-configuration-cache -I tools/class-paths.gradle -q || exit 1
MAIN=net.neoforged.devlaunch.Main

mkdir -p $RUN/server $RUN/alice $RUN/bob
rm -f $RUN/alice/client.out $RUN/bob/client.out
echo "eula=true" > $RUN/server/eula.txt
cat > $RUN/server/server.properties <<'PROPS'
online-mode=false
level-seed=SEED
gamemode=survival
difficulty=peaceful
spawn-protection=0
allow-flight=true
view-distance=8
simulation-distance=8
motd=tremor mp test
PROPS
sed -i "s/^level-seed=.*/level-seed=${MP_SEED:-20261004}/" $RUN/server/server.properties
echo "server-port=$PORT" >> $RUN/server/server.properties
RUN=$RUN python - <<'PY'
import hashlib, json, os, uuid
def offline(name):
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode()).digest())
    h[6] = h[6] & 0x0f | 0x30
    h[8] = h[8] & 0x3f | 0x80
    return str(uuid.UUID(bytes=bytes(h)))
ops = [{"uuid": offline(n), "name": n, "level": 4, "bypassesPlayerLimit": False} for n in ("Alice", "Bob")]
open(os.environ["RUN"] + "/server/ops.json", "w").write(json.dumps(ops, indent=2))
PY

echo "[mp-test] starting the server"
(cd $RUN/server && exec "$JAVA" @"$MD/serverRunVmArgs.txt" @"$CP" $MAIN @"$MD/serverRunProgramArgs.txt" > server.out 2>&1) &
SERVER=$!
for i in $(seq 1 180); do
  grep -q "Done (" $RUN/server/server.out 2>/dev/null && break
  sleep 2
done
grep -q "Done (" $RUN/server/server.out || { echo "[mp-test] the server did not start"; kill $SERVER; exit 1; }

client() {
  local name=$1 scripts=$2
  (cd "$RUN/$name" && for script in ${scripts//+/ }; do
    for try in 1 2 3; do
      "$JAVA" @"$MD/clientAutotestRunVmArgs.txt" \
      -Dtremor.autotest="$ROOT/autotest/$script" -Dtremor.autotest.server=127.0.0.1:$PORT -Dtremor.autotest.timeout=$LIMIT \
      @"$CCP" $MAIN @"$MD/clientAutotestRunProgramArgs.txt" --username "${name^}" >> client.out 2>&1
      # Forge 1.20.1 loses the first login of a fresh game now and then (the game's own race: reading is left switched off,
      # "Failed to connect to the server" after 30 s, with or without a mod): once more.
      grep -q "world loading failed" "$(ls -td tremor-autotest/2*/ | head -1)report.txt" || break
    done
  done) &
}
echo "[mp-test] starting Alice ($ALICE_SCRIPT) and Bob ($BOB_SCRIPT)"
client alice "$ALICE_SCRIPT"; ALICE=$!
sleep 20
client bob "$BOB_SCRIPT"; BOB=$!

waited=0
while kill -0 $ALICE 2>/dev/null || kill -0 $BOB 2>/dev/null; do
  sleep 5; waited=$((waited + 5))
  if [ $waited -ge "$LIMIT" ]; then echo "[mp-test] time limit"; kill $ALICE $BOB 2>/dev/null; break; fi
done
sleep 5
kill $SERVER 2>/dev/null
echo "[mp-test] done; reports:"
ls -1d $RUN/alice/tremor-autotest/* $RUN/bob/tremor-autotest/* 2>/dev/null | tail -2
