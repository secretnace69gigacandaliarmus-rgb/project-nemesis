#!/usr/bin/env bash
# Trains the instinct that ships with the mod and puts it into the resources.
#
# Usage: tools/training/train.sh <hours>
# Needs Java 17 or newer, gcc, and OpenBLAS from "pip install scipy-openblas32". Linux only. An interrupted training goes on
# where it was. With two processor cores, two hours are about 25 million decisions.
set -euo pipefail

HOURS=$1
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
WORK="$ROOT/run-training"
BRAIN="$ROOT/src/main/java/com/projectnemesis/brain"
JAVA_HOME=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
INCLUDE=$(python3 -c "import scipy_openblas32 as blas; print(blas.get_include_dir())")
LIBRARY=$(python3 -c "import scipy_openblas32 as blas; print(blas.get_lib_dir())")

mkdir -p "$WORK/classes" "$WORK/run"
gcc -O2 -shared -fPIC -o "$WORK/libkernel.so" "$HERE/kernel.c" -I"$INCLUDE" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    -L"$LIBRARY" -lscipy_openblas -Wl,-rpath,"$LIBRARY"
# The same classes that run in the game. None of them needs Minecraft.
"$JAVA_HOME/bin/javac" -d "$WORK/classes" $(find "$BRAIN/net" "$BRAIN/fight" "$BRAIN/dream" "$HERE/src" -name "*.java") "$BRAIN/Instinct.java"

run() { "$JAVA_HOME/bin/java" -Xmx3g -cp "$WORK/classes" "com.projectnemesis.training.$1" "${@:2}"; }
# 1. Fight: against scripted humans, older versions of himself, mobs and bosses
run Pretrain "$WORK/libkernel.so" "$WORK/run" "$HOURS" $([ -f "$WORK/run/instinct.bin" ] && echo warm)
# 2. Learn to read humans from the outside, the way they are recorded in the game
run Copycat "$WORK/libkernel.so" "$WORK/run/instinct.bin" "$WORK/run/finished.bin" 10
# 3. Pack it for the mod
run Export "$WORK/run/finished.bin" "$ROOT/src/main/resources/data/projectnemesis/brain/instinct.bin"
