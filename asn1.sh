#!/usr/bin/env sh
# Runs the asnOneJava CLI. Build it first with: mvn clean verify
JAR="$(dirname "$0")/asn1-cli/target/asn1-cli.jar"
if [ ! -f "$JAR" ]; then echo "CLI jar not found: $JAR - run: mvn clean verify"; exit 2; fi
exec java -jar "$JAR" "$@"
