#!/usr/bin/env bash
# Tests the finished jar together with the real gun mod on a real Forge server. A small test mod lets them shoot at targets,
# at each other and at a horde, and writes down what happens.
#
# Usage: tools/gun-test.sh <finished jar> <test mod jar> <jar of Timeless and Classics Zero>
# Needs Java 17 and an internet connection. Starting the server means accepting https://aka.ms/MinecraftEULA
set -euo pipefail

JARS=("$(realpath "$1")" "$(realpath "$2")" "$(realpath "$3")")
cd "$(dirname "$0")/.."
property() { grep "^$1=" gradle.properties | cut -d= -f2 | tr -d '\r'; }
FORGE="$(property minecraft_version)-$(property forge_version)"

rm -rf run-gun-test
mkdir -p run-gun-test/mods run-gun-test/config
cd run-gun-test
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
level-type=minecraft\:flat
generator-settings={"biome"\:"minecraft\:plains","layers"\:[{"block"\:"minecraft\:bedrock","height"\:1},{"block"\:"minecraft\:dirt","height"\:2},{"block"\:"minecraft\:grass_block","height"\:1}]}
generate-structures=false
spawn-monsters=false
spawn-animals=false
online-mode=false
difficulty=normal
view-distance=5
simulation-distance=5
PROPERTIES
cat > config/projectnemesis-common.toml <<'CONFIG'
[world]
	playsAlone = true
	chat = false
[learning]
	learning = false
[return]
	minSeconds = 600
CONFIG

timeout 20m java -Xmx3G "@libraries/net/minecraftforge/forge/$FORGE/unix_args.txt" nogui > server.log 2>&1 < /dev/null || true
grep -F "[Measured]" server.log | sed 's/.*\[Measured\]//' || true
if [ ! -f guntest.txt ]; then
    tail -n 120 server.log
    echo "FAILED  The test did not reach its end"
    exit 1
fi
if grep -n -E 'projectnemesis.*(Exception|Error)|Using guns went wrong|got confused' server.log; then
    echo "FAILED  Something went wrong, see above" >> guntest.txt
fi
cat guntest.txt
! grep -q FAILED guntest.txt
