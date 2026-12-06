#!/usr/bin/env bash
set -euo pipefail
work=${1:?missing converter workspace}
jar=${2:?missing converter jar}
h2=${3:?missing H2 jar}
compiled="$work/oracle-compiled"
rm -rf -- "$compiled"
mkdir -p "$compiled/source/pilot/oracle/models" "$compiled/classes"
for program in LGICUS01 LGICDB01 LGACUS01 LGACDB01 LGACDB02 LGACVS01 LGDPOL01 LGDPDB01 LGDPVS01 LGAPOL01 LGAPDB01 LGAPVS01 LGIPOL01 LGIPDB01 LGUPOL01 LGUPDB01 LGUPVS01 LGUCUS01 LGUCDB01 LGUCVS01 LGTESTC1 LGTESTP1 LGTESTP3 LGTESTP2 LGTESTP4 LGASTAT1 LGICVS01 LGIPVS01 LGSETUP LGSTSQ LGWEBST5; do
    origin="$work/units/$program/generated/pilot/oracle"
    program_java="${program,,}"
    program_java="${program_java^}.java"
    cp -- "$origin/$program_java" "$compiled/source/pilot/oracle/"
    if [[ -d "$origin/models" ]]; then
        cp -- "$origin/models/"*.java "$compiled/source/pilot/oracle/models/"
    fi
    if [[ -d "$origin/sql" ]]; then
        cp -r -- "$origin/sql" "$compiled/source/pilot/oracle/"
    fi
done
cp -- "$work/units/LGIPDB01/generated/pilot/oracle/models/Lgpolicy.java" "$compiled/source/pilot/oracle/models/"
python3 tools/patch-generated-oracle.py "$compiled/source"
find "$compiled/source" -type f -name '*.java' | sort > "$compiled/sources"
printf '%s\n' oracle/OracleEnvironment.java oracle/OracleRunner.java oracle/KsdscustRepository.java \
    oracle/KsdspolyRepository.java oracle/OracleCustomerMenu.java oracle/OraclePolicyMenu.java oracle/OracleStatistics.java oracle/OracleVsamLookup.java oracle/OracleSetup.java oracle/OracleDiagnostic.java oracle/OracleMonitor.java \
    runner/PilotFixture.java runner/LookupHarness.java runner/CustomerMenuArea.java runner/PolicyMenuArea.java >> "$compiled/sources"
"${JAVA_HOME:-/home/lidong/sppj/jdk/current}/bin/javac" -cp "$jar:$h2" -d "$compiled/classes" @"$compiled/sources"
printf '%s\n' "$compiled/classes:$jar:$h2" > "$compiled/classpath"
