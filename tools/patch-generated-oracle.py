#!/usr/bin/env python3
"""Bind generated CICS stubs and repair generated host writes on the scratch copy."""
import argparse
from pathlib import Path
import re

# LGCMAREA's relative customer overlay locations. The count at byte 72
# is updated by the business entry and deliberately skipped by the SELECT.
POLICY_TEXT = {
    "caIssueDate": (10, 10), "caExpiryDate": (20, 10), "caBrokersref": (66, 10),
    "caMMake": (82, 15), "caMModel": (97, 15), "caMRegnumber": (118, 7),
    "caMColour": (125, 8), "caMManufactured": (137, 10),
}

CONTACT = {
    "caFirstName": (0, 10), "caLastName": (10, 20), "caDob": (30, 10),
    "caHouseName": (40, 20), "caHouseNum": (60, 4), "caPostcode": (64, 8),
    "caPhoneMobile": (75, 20), "caPhoneHome": (95, 20), "caEmailAddress": (115, 100),
}


def patch(path):
    source = path.read_text()
    source, count = re.subn(
        r"(private Integer cics_eibCalen\(\) \{\s*)return (?:0|free\.cobol2java\.java\.CicsEib\.current\(\)\.commareaLength\(\));",
        r"\1return OracleEnvironment.commareaLength;", source,
    )
    if count > 1 or (count == 0 and "cics_eibCalen()" in source):
        raise ValueError(f"Unexpected converter EIBCALEN implementation in {path}")
    # The decimal diagnostic clock receiver is generated as Integer.
    source = source.replace("(System.currentTimeMillis() / 1000L)", "Math.toIntExact(System.currentTimeMillis() / 1000L)")
    source = source.replace("String.valueOf(default_)", "null")
    source = re.sub(r'throw new IllegalStateException\("CICS ABEND " \+ "([A-Z0-9]{4})"\);',
                    r'OracleEnvironment.abend("\1");', source)
    source = source.replace('Inspector.converting(CobolString.value(dfhcommarea.caRequestId), "abcdefghijklmnopqrstuvwxyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ")',
                            'OracleEnvironment.asciiUpper(dfhcommarea.caRequestId)')
    if path.name == "Lgacvs01.java":
        source = source.replace("write(dfhcommarea.caCustomerNum, dfhcommarea.caCustomerNum)",
                                "write(dfhcommarea.caCustomerNum, dfhcommarea)")
    if path.name == "Lgucvs01.java":
        source = source.replace('VsamRecordOperations.updateRepository("KSDSCUST", accessStatus)',
                                'ServiceManager.getBean(pilot.oracle.KsdscustRepository.class)')
        source = source.replace('rewriteRecord("KSDSCUST", dfhcommarea.caCustomerNum, accessStatus)',
                                'rewriteRecord(dfhcommarea, accessStatus)')
    if path.name in ("Lgapvs01.java", "Lgupvs01.java", "Lgdpvs01.java"):
        key = ('wfPolicyInfo.wfPolicyKey.wfRequestId + '
               'pilot.PilotFixture.digits(dfhcommarea.caCustomerNum, 10) + dfhcommarea.caRequestSpecific.state(0, 10)')
        source = source.replace("write(wfPolicyInfo.wfPolicyKey, wfPolicyInfo)",
                                f"write({key}, wfPolicyInfo.wfPolicyData.$cobolBytes())")
        source = source.replace("delete(wfPolicyInfo.wfPolicyKey)", f"delete({key})")
        source = source.replace('readRecord("KSDSPOLY", wfPolicyInfo.wfPolicyKey',
                                f'readRecord("KSDSPOLY", {key}')
        source = source.replace('VsamRecordOperations.updateRepository("KSDSPOLY", accessStatus)',
                                'ServiceManager.getBean(pilot.oracle.KsdspolyRepository.class)')
        source = source.replace('rewriteRecord("KSDSPOLY", wfPolicyInfo, accessStatus)',
                                f'rewriteRecord({key}, wfPolicyInfo.wfPolicyData.$cobolBytes(), accessStatus)')
    if path.name in ("Lgacdb01.java", "Lgucdb01.java"):
        for field, (offset, width) in CONTACT.items():
            source = source.replace(f"String.valueOf({field})",
                                    f"dfhcommarea.caRequestSpecific.state({offset}, {width})")
    if path.name == "Lgucdb01.java":
        old = "db2CustomernumInt=CobolNumeric.toInteger(dfhcommarea.caCustomerNum);"
        assert source.count(old) == 1
        source = source.replace(old, "db2CustomernumInt=(int) (dfhcommarea.caCustomerNum % 1_000_000_000L);")
        old = "sqlErrd3 = sqlWriteResult.affectedRows();\n                    sqlExecution = SqlExecution.success();"
        assert source.count(old) == 1
        source = source.replace(old, "sqlErrd3 = sqlWriteResult.affectedRows();\n"
                                "                    sqlExecution = SqlExecution.fromSourceCode(sqlErrd3 == 0 ? 100 : 0);")
    if path.name == "Lgapdb01.java":
        source = source.replace("SqlExecution.fromFailure(sqlRuntimeException)",
                                "OracleEnvironment.policyInsertFailure(sqlRuntimeException)", 1)
        source = re.sub(r"lgpolicy\.wsPolicyLengthsWs(Full\w+Len)\(\)",
                        r"lgpolicy.wsPolicyLengths.ws\1", source)
    if path.name in ("Lgapdb01.java", "Lgupdb01.java"):
        for field, (offset, width) in POLICY_TEXT.items():
            source = source.replace(f"String.valueOf({field})",
                                    f"dfhcommarea.caRequestSpecific.state({offset}, {width})")
        source = source.replace("String.valueOf(SqlRuntime.currentTimestamp())", "OracleEnvironment.clock")
        source = source.replace("caLastchanged = policyRow.getLastchanged();",
                                "dfhcommarea.caRequestSpecific.characters(30, 26, OracleEnvironment.formatRevision(policyRow.getLastchanged()), false);")
    if path.name == "Lgupdb01.java":
        source = source.replace('!CobolString.equalsPadded(dfhcommarea.getCaReturnCode(),"00")',
                                'dfhcommarea.getCaReturnCode() != 0')
        source = source.replace("// TODO SQL FETCH target mapping unsupported for cursor POLICY_CURSOR",
                                "lgpolicy.db2Policy.db2PolicyCommon.db2Lastchanged = OracleEnvironment.formatRevision(policyRowFetch.getLastchanged());")
    if path.name == "Lgipdb01.java":
        source = source.replace("= genappMotorRow.getLastchanged();",
                                "= OracleEnvironment.formatRevision(genappMotorRow.getLastchanged());")
    if path.name == "Lgicdb01.java":
        old = "db2CustomernumberInt=CobolNumeric.toInteger(dfhcommarea.caCustomerNum);"
        assert source.count(old) == 1
        source = source.replace(old, "db2CustomernumberInt=(int) (dfhcommarea.caCustomerNum % 1_000_000_000L);")
        reads = re.findall(r"= (customerRow\.get\w+\(\));", source)
        if len(reads) != len(CONTACT):
            raise ValueError(f"Unexpected converter SELECT fields in {path}")
        guard = " || ".join(f"{read} == null" for read in reads)
        source = source.replace("if (customerRow != null) {",
            "if (customerRow != null) {\n"
            f"                        if ({guard}) {{\n"
            '                            throw new SqlRuntimeException(-305, "NULL host needs indicator");\n'
            "                        }")
        for field, (offset, width) in CONTACT.items():
            source, count = re.subn(
                rf"\b{field} = (customerRow\.get\w+\(\));",
                rf"dfhcommarea.caRequestSpecific.characters({offset}, {width}, \1, false);", source,
            )
            if count != 1:
                raise ValueError(f"Unexpected converter host output for {field} in {path}")
    path.write_text(source)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("generated", type=Path)
    root = parser.parse_args().generated
    for path in sorted((root / "pilot/oracle").glob("Lg*.java")):
        patch(path)
    update_mapper = root / "pilot/oracle/sql/lgupdb01/PolicyMapper.java"
    if update_mapper.exists():
        source = update_mapper.read_text()
        source = source.replace('SELECT ISSUEDATE AS issuedate,',
                                'SELECT POLICYNUMBER AS policynumber, CUSTOMERNUMBER AS customernumber, ISSUEDATE AS issuedate,')
        source = source.replace('" AND POLICYNUMBER = #{policynumber1}", "</script>"',
                                '" AND POLICYNUMBER = #{policynumber1} FOR UPDATE", "</script>"')
        update_mapper.write_text(source)
    for path in sorted(root.rglob("SysibmSysdummy1Mapper.java")):
        path.write_text(path.read_text().replace("IDENTITY_VAL_LOCAL()", "SCOPE_IDENTITY()"))


if __name__ == "__main__":
    main()
