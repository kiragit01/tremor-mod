#!/usr/bin/env bash
# Two scripted clients, Alice and Bob, on a running server (tools/neo-server.sh): both client slots are taken
# (.claude/handoff/tools/mc-client.sh) before either starts, so that one is never left waiting for the other; the
# script returns when both have quit. Game directories run-mp/qa-alice and run-mp/qa-bob.
# Usage: tools/neo-mp.sh <Alice's script> <Bob's script> <host:port> [time limit in seconds, default 1600]
set -u
cd "$(dirname "$0")/.."
LOCK=/d/code/java/Tremor/.claude/handoff/tools/mc-client.sh
LIMIT=${4:-1600}
bash "$LOCK" acquire
bash "$LOCK" acquire
timeout $((LIMIT + 100)) tools/neo-client.sh run-mp/qa-alice Alice "$1" "$3" -Dtremor.autotest.timeout=$LIMIT &
A=$!
sleep 20
timeout $((LIMIT + 100)) tools/neo-client.sh run-mp/qa-bob Bob "$2" "$3" -Dtremor.autotest.timeout=$LIMIT &
B=$!
wait $A $B
bash "$LOCK" release
