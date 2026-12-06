#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
export JAVA_HOME="${JAVA_HOME:-/home/lidong/sppj/jdk/current}"
export PATH="$JAVA_HOME/bin:$PATH"
cli="${BASIC_CLI_JAR:?Set BASIC_CLI_JAR to the Basic SDK CLI jar}"
deps="${GENAPP_SDK_M2:-$HOME/sppj/m2/difftest}"
work="${GENAPP_WORK:-$PWD/.work/genapp-feat-pilot}"
generated="$work/spp-generated"
mkdir -p "$work"
rm -rf -- "$generated"
jars=(
    com/h2database/h2/2.2.224/h2-2.2.224.jar
    jakarta/annotation/jakarta.annotation-api/2.1.1/jakarta.annotation-api-2.1.1.jar
    jakarta/validation/jakarta.validation-api/3.0.2/jakarta.validation-api-3.0.2.jar
    io/swagger/core/v3/swagger-annotations/2.2.17/swagger-annotations-2.2.17.jar
    org/openapitools/jackson-databind-nullable/0.2.6/jackson-databind-nullable-0.2.6.jar
    org/mybatis/mybatis/3.5.15/mybatis-3.5.15.jar
)
classpath="$cli"
for jar in "${jars[@]}"; do
    [[ -r "$deps/$jar" ]] || { echo "Missing dependency $deps/$jar" >&2; exit 2; }
    classpath="$classpath:$deps/$jar"
done
java -Djava.io.tmpdir="$work" -jar "$cli" generate --source spp \
    --output "$generated" --package pilot.spp --environment testing
mkdir -p "$generated/classes"
find "$generated/src/main/java/pilot/spp" -type f -name '*.java' \
    ! -name ApiUtil.java ! -name '*Api.java' ! -name '*ApiController.java' | sort > "$generated/sources"
printf '%s\n' "$PWD/runner/"{ScenarioRunner,CandidateRunner,PilotFixture,LookupHarness,PolicyArea,CustomerMenuArea,PolicyMenuArea}.java >> "$generated/sources"
javac -cp "$classpath" -d "$generated/classes" @"$generated/sources"
printf '%s\n' "$generated/classes:$generated/src/main/resources:$classpath" > "$generated/classpath"
