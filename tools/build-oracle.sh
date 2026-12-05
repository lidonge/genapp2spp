#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
export JAVA_HOME="${JAVA_HOME:-/home/lidong/sppj/jdk/current}"
export PATH="$JAVA_HOME/bin:$PATH"
work="${GENAPP_WORK:-$PWD/.work/genapp-feat-pilot}"
converter="${GENAPP_CONVERTER_JAR:?Set GENAPP_CONVERTER_JAR to the pinned cobol2java build described in README.md}"
h2="${GENAPP_H2_JAR:-$HOME/sppj/m2/difftest/com/h2database/h2/2.2.224/h2-2.2.224.jar}"
mkdir -p "$work/converter"
if [[ "$converter" != "$work/converter/convertor-1.0-SNAPSHOT.jar" ]]; then
    cp -- "$converter" "$work/converter/convertor-1.0-SNAPSHOT.jar"
fi
jar="$work/converter/convertor-1.0-SNAPSHOT.jar"
python3 tools/prepare-oracle.py "${GENAPP_UPSTREAM:-.work/upstream}" "$work/source"
mkdir -p "$work/units"
for spec in specs/LG*.json oracle/LGSTSQ; do
    name=${spec##*/}
    name=${name%.json}
    unit="$work/units/$name"
    mkdir -p "$unit"
    rm -rf -- "$unit/generated"
    sed -e "s@../generated\"@../units/$name/generated\"@" \
        -e "s@compileFiles = .*@compileFiles = \"${name,,}.cbl\"@" \
        oracle/genapp.conf > "$unit/config.conf"
    printf '\napplication.sql.mybatis.packageName = "pilot.oracle.sql.%s"\n' "${name,,}" >> "$unit/config.conf"
    status=0
    java -Djava.io.tmpdir="$work" -jar "$jar" -c "$unit/config.conf" -r "$work/converter" \
        > "$unit/convert.log" 2>&1 || status=$?
    printf '%s\t%s\n' "$name" "$status"
done > "$work/unit-results.tsv"
tools/compile-oracle.sh "$work" "$jar" "$h2"
