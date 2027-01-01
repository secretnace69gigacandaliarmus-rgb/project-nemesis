#!/usr/bin/env bash
# Tests the finished jar the way a server owner uses it: installs a real Forge server, puts the jar into its mods
# folder, calls Nemesis, lets him fight, makes teams, switches them off, restarts the server and checks that they are back
# and remember everything.
#
# Usage: tools/server-test.sh build/libs/projectnemesis-....jar
# Needs Java 17 and an internet connection. Starting the server means accepting https://aka.ms/MinecraftEULA
set -euo pipefail

JAR=$(realpath "$1")
cd "$(dirname "$0")/.."
property() { grep "^$1=" gradle.properties | cut -d= -f2 | tr -d '\r'; }
FORGE="$(property minecraft_version)-$(property forge_version)"

rm -rf run-server-test
mkdir -p run-server-test/mods
cd run-server-test
cp "$JAR" mods/
echo "Installing Forge $FORGE"
curl -fsSL --retry 3 -o installer.jar "https://maven.minecraftforge.net/net/minecraftforge/forge/$FORGE/forge-$FORGE-installer.jar"
for try in 1 2 3; do
    java -jar installer.jar --installServer > install.log 2>&1 && break
    [ "$try" = 3 ] && { tail -n 40 install.log; exit 1; }
    echo "A download was interrupted, trying again"
    sleep 15
done
echo "eula=true" > eula.txt
cat > server.properties <<'PROPERTIES'
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:dirt","height"\:2},{"block"\:"minecraft\:grass_block","height"\:1}]}
generate-structures=false
online-mode=false
difficulty=normal
view-distance=4
simulation-distance=4
PROPERTIES

# Nobody plays on this server, so he has to be allowed to stay alone
mkdir -p config
cat > config/projectnemesis-common.toml <<'CONFIG'
[world]
	playsAlone = true
CONFIG

# run <log file> <command>...   starts the server, types the commands into its console and stops it
# The command "wait 10" types nothing for ten seconds.
run() {
    local log=$1
    shift
    rm -f console
    mkfifo console
    java -Xmx2G @user_jvm_args.txt "@libraries/net/minecraftforge/forge/$FORGE/unix_args.txt" nogui < console > "$log" 2>&1 &
    local server=$!
    exec 3> console
    for _ in $(seq 240); do
        if grep -q 'Done (' "$log" || ! kill -0 "$server" 2> /dev/null; then break; fi
        sleep 1
    done
    if ! grep -q 'Done (' "$log"; then
        tail -n 80 "$log"
        echo "FAILED  The server did not start"
        exit 1
    fi
    sleep 3
    local command
    for command in "$@"; do
        if [[ $command == wait\ * ]]; then
            sleep "${command#wait }"
        else
            echo "$command" >&3
            sleep 1
        fi
    done
    echo "stop" >&3
    exec 3>&-
    wait "$server"
}

FAILED=0
# expect <log file> <text> <what it proves>
expect() {
    if grep -qF -- "$2" "$1"; then
        echo "OK      $3"
    else
        echo "FAILED  $3 (missing in $1: $2)"
        FAILED=1
    fi
}

echo "First start"
run first.log \
    "gamerule doMobSpawning false" \
    "time set day" \
    "nemesis summon" \
    "wait 2" \
    "list" \
    "nemesis status" \
    "nemesis brain" \
    "give Nemesis minecraft:diamond 5" \
    "execute at Nemesis run summon minecraft:husk ~6 ~ ~" \
    "nemesis hunt @e[type=minecraft:husk,limit=1]" \
    "wait 25" \
    "nemesis memory" \
    "nemesis evolution" \
    "nemesis tactics" \
    "nemesis reload" \
    "nemesis off Nemesis" \
    "nemesis summon" \
    "nemesis summon" \
    "nemesis team split 2" \
    "nemesis order all battle" \
    "wait 40" \
    "nemesis kit list" \
    "nemesis kit give all Tank" \
    "nemesis game start boss" \
    "wait 15" \
    "nemesis game stop" \
    "nemesis director" \
    "nemesis order red survive" \
    "nemesis off" \
    "wait 2" \
    "nemesis status" \
    "save-all flush"
expect first.log "Nemesis has joined." "The command calls him"
expect first.log "There are 1 of a max of 21 players online: Nemesis" "The server counts him as a player, and he brings his own place"
# Waiting, or walking around
expect first.log "Nemesis: wa" "The status is readable"
expect first.log "a network of 6010472 values" "The finished jar contains his trained brain"
expect first.log "Nemesis now hunts Husk." "He can be set on a mob"
expect first.log "Husk: fights 1, won 1, lost 0." "He has beaten it and remembers"
expect first.log "Everything he has learned is saved" "His memory can be saved"
expect first.log "Everybody is in one of 2 teams now." "There can be teams"
expect first.log "Everybody: Fight each other" "They can be set on each other"
expect first.log "was slain by ● Nemesis " "And they do fight"
expect first.log "Alchemist (" "There are example kits"
expect first.log "Everybody now bring along: Tank" "Everybody can get a starter kit"
expect first.log "Game started: Boss fight" "A game can be started from the console"
expect first.log "Everybody: switched off." "They can be switched off"
expect first.log "Nemesis: switched off" "Then they do nothing"

echo "Restart"
run second.log \
    "nemesis status" \
    "nemesis team list" \
    "nemesis on" \
    "wait 1" \
    "nemesis status" \
    "nemesis forget \"Nemesis 2\"" \
    "nemesis forget \"Nemesis 3\"" \
    "nemesis memory" \
    "clear Nemesis minecraft:diamond 0" \
    "nemesis dismiss" \
    "list" \
    "nemesis summon" \
    "wait 1" \
    "nemesis memory" \
    "nemesis forget" \
    "nemesis status"
expect second.log "Nemesis: switched off" "He is back after the restart, and still switched off"
expect second.log "Red: 2 Nemesis, 0 players. Survive" "Teams and orders survive the restart"
expect second.log "Everybody: switched on." "They can be switched on again"
expect second.log "Husk: fights 1, won 1, lost 0." "His memory survives the restart"
expect second.log "Found 5 matching item(s) on player ● Nemesis" "His inventory survives the restart"
expect second.log "Nemesis has left. He keeps his memory." "He can be sent away"
expect second.log "There are 0 of a max of 20 players online" "Then he is gone"
expect second.log "Nemesis and everything he has learned are gone." "He can be erased"
expect second.log "There is no Nemesis." "Then nobody is left"

for log in first.log second.log; do
    if grep -n -E '(/ERROR\]|/FATAL\]|Exception)' "$log"; then
        echo "FAILED  Errors in $log, see above"
        FAILED=1
    else
        echo "OK      No errors in $log"
    fi
done
if [ $FAILED -ne 0 ]; then
    grep -E "Nemesis|nemesis" first.log second.log | tail -n 60
fi
exit $FAILED
