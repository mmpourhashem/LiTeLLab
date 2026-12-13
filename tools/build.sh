#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/classes
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -17 -nowarn -cp litellab.jar -d build/classes LiTeLLab/src/liTeLLab/*.java
else
  javac --release 17 -cp litellab.jar -d build/classes LiTeLLab/src/liTeLLab/*.java
fi
# Reuse the repository's bundled Xtext/EMF/Guice dependencies. Never replace it in place.
python3 tools/package_jar.py
