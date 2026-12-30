#!/bin/bash
# Recompiles the Filament materials. Needs `matc` from the same Filament release as in app/build.gradle.kts.
# Usage: MATC=/path/to/matc ./compile-materials.sh
set -euo pipefail
cd "$(dirname "$0")/app/src/main"
for name in lit glow; do
  "${MATC:-matc}" -p mobile -a opengl -o "assets/materials/$name.filamat" "materials/$name.mat"
done
