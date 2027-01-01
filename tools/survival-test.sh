#!/usr/bin/env bash
# Lets them survive what other mods do to them, on a real Forge server with the finished jars.
#
# Usage: SCENES="people|seconds|blocks aside|command|gear|order;..." [WORLD=normal] tools/survival-test.sh <finished jar> <test mod jar> <other mods>...
# Needs Java 17 and an internet connection. Starting the server means accepting https://aka.ms/MinecraftEULA
set -euo pipefail

JARS=()
for jar in "$@"; do JARS+=("$(realpath "$jar")"); done
cd "$(dirname "$0")/.."
property() { grep "^$1=" gradle.properties | cut -d= -f2 | tr -d '\r'; }
FORGE="$(property minecraft_version)-$(property forge_version)"

rm -rf run-survival-test
mkdir -p run-survival-test/mods run-survival-test/config
cd run-survival-test
cp "${JARS[@]}" mods/
ls -l mods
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
online-mode=false
difficulty=normal
view-distance=10
simulation-distance=10
PROPERTIES
if [ "${WORLD:-flat}" = flat ]; then
    cat >> server.properties <<'PROPERTIES'
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:stone","height"\:50},{"block"\:"minecraft\:dirt","height"\:3},{"block"\:"minecraft\:grass_block","height"\:1}]}
generate-structures=false
spawn-monsters=false
spawn-animals=false
PROPERTIES
else
    echo "level-seed=${SEED:-34}" >> server.properties
fi
cat > config/projectnemesis-common.toml <<'CONFIG'
[world]
	playsAlone = true
	chat = false
[learning]
	learning = false
[return]
	minSeconds = 600
CONFIG

timeout "${MINUTES:-20}m" java -Xmx4G "-Dnemesis.disasters=$SCENES" "@libraries/net/minecraftforge/forge/$FORGE/unix_args.txt" nogui > server.log 2>&1 < /dev/null || true
if [ ! -f survivaltest.txt ]; then
    tail -n 150 server.log
    echo "FAILED  The test did not reach its end"
    exit 1
fi
if grep -n -E 'projectnemesis.*(Exception|Error)|got confused' server.log; then
    echo "FAILED  Something went wrong, see above" >> survivaltest.txt
fi
grep -F "[Measured]" server.log | sed 's/.*\[Measured\]//' || true
cat survivaltest.txt
! grep -q FAILED survivaltest.txt
