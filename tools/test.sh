#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
./tools/build.sh
mkdir -p build/test-deps build/test-classes build/test-tmp
JUNIT_CONSOLE_JAR="${JUNIT_CONSOLE_JAR:-$PWD/build/test-deps/junit-platform-console-standalone-1.9.3.jar}"
XTEXT_TESTING_JAR="${XTEXT_TESTING_JAR:-$PWD/build/test-deps/org.eclipse.xtext.testing-2.31.0.jar}"
if [[ ! -f "$JUNIT_CONSOLE_JAR" ]]; then
  curl -fsSL -o "$JUNIT_CONSOLE_JAR" https://repo.maven.apache.org/maven2/org/junit/platform/junit-platform-console-standalone/1.9.3/junit-platform-console-standalone-1.9.3.jar
fi
if [[ ! -f "$XTEXT_TESTING_JAR" ]]; then
  curl -fsSL -o "$XTEXT_TESTING_JAR" https://repo.maven.apache.org/maven2/org/eclipse/xtext/org.eclipse.xtext.testing/2.31.0/org.eclipse.xtext.testing-2.31.0.jar
fi
cp="$PWD/build/classes:$PWD/litellab.jar:$JUNIT_CONSOLE_JAR:$XTEXT_TESTING_JAR"
sources=(LiTeLLab/test/liTeLLab/*.java
  org.xtext.example.LiTeLLab.tests/src-gen/org/xtext/example/mydsl/tests/LiTeLLabInjectorProvider.java
  org.xtext.example.LiTeLLab.tests/xtend-gen/org/xtext/example/mydsl/tests/LiTeLLabParsingTest.java)
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -17 -nowarn -cp "$cp" -d build/test-classes "${sources[@]}"
else
  javac --release 17 -cp "$cp" -d build/test-classes "${sources[@]}"
fi
java -Djava.io.tmpdir="$PWD/build/test-tmp" -Dlitellab.root="$PWD" -Dlitellab.test.classpath="$PWD/build/classes:$PWD/litellab.jar" \
  -jar "$JUNIT_CONSOLE_JAR" --class-path "$cp:$PWD/build/test-classes" \
  --select-package liTeLLab --select-class org.xtext.example.mydsl.tests.LiTeLLabParsingTest \
  --reports-dir build/test-results --disable-banner --disable-ansi-colors
