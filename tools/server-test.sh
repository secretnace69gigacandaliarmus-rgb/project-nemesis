#!/usr/bin/env bash
# Tests the finished jar the way a server owner uses it: installs a real Forge server, puts the jar into its mods
# folder, creates a Nemesis, restarts the server and checks that he is still the same.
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
java -jar installer.jar --installServer > install.log 2>&1 || { tail -n 40 install.log; exit 1; }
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

# run <log file> <command>...   starts the server, types the commands into its console and stops it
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
        echo "$command" >&3
        sleep 1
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

NEMESIS='@e[type=projectnemesis:nemesis,limit=1]'

echo "First start"
run first.log \
    "forceload add 0 0" \
    "summon projectnemesis:nemesis 0.5 -60 0.5 {NoAI:1b,Health:31f,CustomName:'{\"text\":\"Varok\"}',Nemesis:{Skin:\"Notch\",SkinArms:2b,Bag:[{Slot:4b,id:\"minecraft:golden_apple\",Count:3b}]}}" \
    "item replace entity $NEMESIS weapon.mainhand with minecraft:diamond_sword" \
    "attribute $NEMESIS minecraft:generic.attack_speed get" \
    "data get entity $NEMESIS Nemesis" \
    "save-all flush"
expect first.log "Summoned new Varok" "A Nemesis can be summoned"
expect first.log "is 1.5999" "A sword slows his attack speed from 4.0 to 1.6"
expect first.log 'Skin: "Notch"' "His data is readable"

echo "Restart"
run second.log \
    "data get entity $NEMESIS Nemesis" \
    "data get entity $NEMESIS HandItems" \
    "data get entity $NEMESIS Health" \
    "kill $NEMESIS"
expect second.log 'Skin: "Notch"' "Skin survives the restart"
expect second.log 'minecraft:golden_apple' "Bag survives the restart"
expect second.log 'minecraft:diamond_sword' "Weapon survives the restart"
expect second.log '31.0f' "Health survives the restart"
expect second.log 'Killed Varok' "Name survives the restart"

for log in first.log second.log; do
    if grep -n -E '(/ERROR\]|/FATAL\]|Exception)' "$log"; then
        echo "FAILED  Errors in $log, see above"
        FAILED=1
    else
        echo "OK      No errors in $log"
    fi
done
exit $FAILED
