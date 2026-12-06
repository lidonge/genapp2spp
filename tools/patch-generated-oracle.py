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
    "caHPropertyType": (82, 15), "caHHouseName": (108, 20),
    "caHHouseNumber": (128, 4), "caHPostcode": (132, 8),
    "caEWithProfits": (82, 1), "caEEquities": (83, 1), "caEManagedFund": (84, 1),
    "caEFundName": (85, 10), "caELifeAssured": (103, 31),
    "caBAddress": (82, 255), "caBPostcode": (337, 8), "caBLatitude": (345, 11),
    "caBLongitude": (356, 11), "caBCustomer": (367, 255), "caBProptype": (622, 255),
    "caBRejectreason": (929, 255),
}

CONTACT = {
    "caFirstName": (0, 10), "caLastName": (10, 20), "caDob": (30, 10),
    "caHouseName": (40, 20), "caHouseNum": (60, 4), "caPostcode": (64, 8),
    "caPhoneMobile": (75, 20), "caPhoneHome": (95, 20), "caEmailAddress": (115, 100),
}


def headless_menu(source, handler, adapter, field, extent, transaction, expected_sends, expected_receives=2):
    # Inject the two receives and capture business sends before COBOL resets
    # the map. Keep the generated option dispatch, contact MOVEs and TSQ loop.
    source = source.replace(
        f"    class {handler}{{",
        f"    {adapter} headless;\n"
        "    Lgcmarea workingArea() { return commArea; }\n"
        f"    class {handler}{{",
    )
    source, receives = re.subn(
        r"(?m)^( +)// RECEIVE MAP uses the procedure input payload directly\.$",
        rf"\1headless.receive({field});", source,
    )
    first, business = source.split("        public void aGain(){", 1)
    first = first.replace("                aGain();\n", "                aGain();\n                return;\n", 1)
    first = first.removesuffix("        }\n") + "            aGain();\n        }\n"
    business, sends = re.subn(
        rf"(?m)^( +)var cicsFromValue = {re.escape(field)}\.state\(0, {extent}\);$",
        rf"\1headless.send({field});\n\g<0>", business,
    )
    if (receives, sends) != (expected_receives, expected_sends):
        raise ValueError(f"Unexpected {handler} SEND/RECEIVE lowering")
    source = first + "        public void aGain(){" + business
    # Preserve the unwind at pseudo-conversational RETURN.
    source, returns = re.subn(
        rf'CicsRuntime\.Response<\?> cicsResponse = CicsRuntime\.returnControl\("{transaction}", commArea, null\);'
        r"[\s\S]*?if \(CicsRuntime\.dispatchHandle\(cicsRespCode\)\) \{\s+return;\s+\}",
        "cobolProgramReturn();", source,
    )
    if returns != 2:
        raise ValueError(f"Unexpected {handler} RETURN lowering")
    return source


def headless_customer_menu(source):
    source = headless_menu(source, "Lgtestc1Handler", "OracleCustomerMenu",
                           "ssmap.ssmapc1i.ssmapc1i", 226, "SSC1", 6)
    source, inspects = re.subn(
        r"commArea = Inspector\.replacingBy\([^\n]+;",
        "OracleCustomerMenu.replaceLowValues(commArea);", source,
    )
    if inspects != 2:
        raise ValueError("Unexpected LGTESTC1 group INSPECT lowering")
    # FROM refers to the contiguous 23/24-byte labelled record, not just
    # its leading text field. The application codec supplies signed-free PIC 9.
    for label, number in (("L", "Low"), ("H", "High")):
        source = source.replace(f"writeTs( stsq.stsqName, writeMsg.writeMsg{label},",
            f"writeTs( stsq.stsqName, OracleCustomerMenu.queueRecord(writeMsg.writeMsg{label}, "
            f"writeMsg.writeMsg{number}),")
    return source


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
    if path.name == "Lgtestc1.java":
        source = headless_customer_menu(source)
    if path.name == "Lgtestp1.java":
        source = headless_menu(source, "Lgtestp1Handler", "OraclePolicyMenu",
                               "ssmap.ssmapp1i.ssmapp1i", 217, "SSP1", 8)
        # An eight-character BMS amount moves as an unsigned integer into
        # the four-digit engine-capacity field. Keep the low four digits.
        old = ("CellNumberCodec.writeDisplayText(commArea.caRequestSpecific, 133, 4, false, "
               "ssmap.ssmapp1i.ssmapp1i.state(131, 8));")
        if source.count(old) != 2:
            raise ValueError("Unexpected LGTESTP1 engine capacity MOVE lowering")
        source = source.replace(old,
            "CellNumberCodec.writeDisplay(commArea.caRequestSpecific, 133, 4, false, "
            "CobolNumeric.toLong(ssmap.ssmapp1i.ssmapp1i.state(131, 8)));")
    if path.name == "Lgtestp2.java":
        source = headless_menu(source, "Lgtestp2Handler", "OraclePolicyMenu",
                               "ssmap.ssmapp2i.ssmapp2i", 166, "SSP2", 7)
    if path.name == "Lgtestp3.java":
        source = headless_menu(source, "Lgtestp3Handler", "OraclePolicyMenu",
                               "ssmap.ssmapp3i.ssmapp3i", 175, "SSP3", 7)
    if path.name == "Lgtestp4.java":
        source = headless_menu(source, "Lgtestp4Handler", "OraclePolicyMenu",
                               "ssmap.ssmapp4i.ssmapp4i", 329, "SSP4", 5, expected_receives=1)
        # The generated comparison collapses the two numeric literals
        # (0 and the full-width string of zeros) into a single Integer.
        source = re.sub(
            r"!CobolString\.equalsPadded\((ssmap\.ssmapp4i\.ssmapp4i\.state\(\d+, (8|10)\)),0\)",
            lambda match: f'(!CobolString.equalsPadded({match[1]},0) && '
                          f'!CobolString.equalsPadded({match[1]},"{"0" * int(match[2])}"))',
            source)
    if path.name == "Lgastat1.java":
        source = source.replace("    class Lgastat1Handler{", "    OracleStatistics statistics;\n    class Lgastat1Handler{")
        source = source.replace("wsResp=91;", 'wsDataReq = statistics.container("eventRequest", 6); wsResp = statistics.status("eventRequest");')
        source = source.replace("wsResp=92;", 'wsDataRc = statistics.container("eventCode", 2); wsResp = statistics.status("eventCode");')
        source = source.replace("wsResp=93;", "wsResp = statistics.increment(genacount.gENAcounter, genacount.gENAtype);")
        source = source.replace("CobolString.fixed(CobolString.value(dfhcommarea.getCaReturnCode()),2)",
                                "pilot.PilotFixture.digits(dfhcommarea.getCaReturnCode(), 2)")
        source = source.replace("java.time.Instant.ofEpochSecond((long) wsAbstime).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()", "statistics.clock()")
        source = source.replace("writeTs( wsQname, wsQarea, 16", 'writeTs( wsQname, wsQarea.wsAreaD + "  " + wsQarea.wsAreaT, 16')
        # Successful READQ does not use the returned group anywhere.
        source = source.replace("wsQarea.copy(cicsQueueValue);", "")
    if path.name == "Lgicvs01.java":
        source = source.replace("    class Lgicvs01Handler{",
                                "    OracleVsamLookup lookup;\n    String response() { return cicsReturnMsg; }\n    class Lgicvs01Handler{")
        source = source.replace('System.getProperty("cics.startcode", "")', "lookup.startCode()")
        source = source.replace('CobolString.fixed("LINK",8)', "lookup.invokingProgram()")
        source = source.replace("CobolNumeric.toInteger(CobolNumeric.toInteger(Function.integer()))",
                                "(int) (Math.abs((long) Math.floor(wsCustLow + lookup.sample() * (wsCustHigh - wsCustLow))) % 100000000L)")
        source = source.replace('readRecord("KSDSCUST", writeMsg.writeMsgHigh, false, accessStatus)',
                                "readAtOrAbove(writeMsg.writeMsgHigh, accessStatus)")
        source = source.replace("Util.writeBackReference(cicsVsamRecord, caArea);",
                                "caArea.caCustomerNum = ((String) cicsVsamRecord).substring(0, 10);")
        source = source.replace("readMsg.copy(cicsQueueValue);",
                                "readMsg.characters(0, 80, (String) cicsQueueValue, false);")
        for suffix, value in (("L", "pilot.PilotFixture.digits(wsCustLow, 10)"),
                              ("H", "pilot.PilotFixture.digits(writeMsg.writeMsgHigh, 10)")):
            source = source.replace(f"writeTs( stsq.stsqName, writeMsg.writeMsg{suffix},",
                                    f"writeTs( stsq.stsqName, writeMsg.writeMsg{suffix} + {value},")
        source = source.replace("var cicsFromValue = writeMsg.getWriteMsgH();",
                                "var cicsFromValue = writeMsg.getWriteMsgH() + pilot.PilotFixture.digits(writeMsg.writeMsgHigh, 10);")
        source = source.replace('CobolUtf8Codec.write(" ".repeat(14), cicsFromValue, 0, 14)',
                                'CobolUtf8Codec.write(" ".repeat(24), cicsFromValue, 0, 24)')
        source = source.replace("stsq.stsqName", "stsq.state(0, 8)")
        # The link reply subsequently overwrites both named fields. Clear
        # the group without decoding all spaces as an unsigned number.
        source = re.sub(r"GroupAccessCodec\.write\(dfhcommarea\.commaData, [^\n]+;",
                        "dfhcommarea.commaData.initializeCobolData();", source)
    if path.name == "Lgipvs01.java":
        source = source.replace("    class Lgipvs01Handler{",
                                "    OracleVsamLookup lookup;\n    String response() { return cicsReturnMsg; }\n    class Lgipvs01Handler{")
        source = source.replace('System.getProperty("cics.startcode", "")', "lookup.startCode()")
        source = source.replace('CobolString.fixed("LINK",8)', "lookup.invokingProgram()")
        source = source.replace("// RECEIVE MAP uses the procedure input payload directly.",
                                "wsRecv.wsRecvData = lookup.terminalKey(); wsRecvLen = 5 + wsRecv.wsRecvData.length();")
        source = source.replace('readRecord("KSDSPOLY", partKey, false, accessStatus)',
                                "readAtOrAbove(partKey.partKeyType + pilot.PilotFixture.digits(partKey.partKeyNum, 10), accessStatus)")
        source = source.replace("Util.writeBackReference(cicsVsamRecord, caArea);",
                                "String data = (String) cicsVsamRecord; caArea.caPolicyType = data.substring(0, 1); "
                                "caArea.caCustomerNum = data.substring(1, 11); caArea.caPolicyNum = data.substring(11, 21);")
    if path.name == "Lgsetup.java":
        source = source.replace("    class LgsetupHandler{",
                                "    OracleSetup setup;\n    String response() { return cicsReturnMsg; }\n    class LgsetupHandler{")
        source = source.replace("// RECEIVE MAP uses the procedure input payload directly.",
                                "wsRecv.wsRecvData = setup.lastCustomer(); wsRecvLen = 5 + wsRecv.wsRecvData.length();")
        source = source.replace("lastCustNum=CobolNumeric.toInteger(getWsRecvDataSlice(1,wsRecvLen));",
                                "lastCustNum=(int) (Long.parseLong(getWsRecvDataSlice(1,wsRecvLen)) % 100000000L);")
        source = source.replace("wsResp=91;", "wsResp = setup.deleteCounter(pilotCounter);")
        source = source.replace("wsResp=92;", "wsResp = setup.defineCounter(pilotCounter, pilotValue);")
        for suffix, value in (("L", "frstCustNum"), ("H", "writeMsg.writeMsgHigh")):
            source = source.replace(f"writeTs( stsq.stsqName, writeMsg.writeMsg{suffix},",
                                    f"writeTs( stsq.stsqName, writeMsg.writeMsg{suffix} + pilot.PilotFixture.digits({value}, 10),")
        source = source.replace("stsq.stsqName", "stsq.state(0, 8)")
        source = source.replace("var cicsFromValue = writeMsg.getWriteMsgH();",
                                "var cicsFromValue = writeMsg.getWriteMsgH() + pilot.PilotFixture.digits(writeMsg.writeMsgHigh, 10);")
        source = source.replace('CobolUtf8Codec.write(" ".repeat(14), cicsFromValue, 0, 14)',
                                'CobolUtf8Codec.write(" ".repeat(24), cicsFromValue, 0, 24)')
    if path.name == "Lgstsq.java":
        source = source.replace("    class LgstsqHandler{",
                                "    OracleDiagnostic diagnostic;\n    String response() { return cicsReturnMsg; }\n    class LgstsqHandler{")
        source = source.replace('writeMsg.writeMsgSysid = System.getProperty("cics.sysid", "");',
                                "writeMsg.characters(0, 4, diagnostic.systemId(), false);")
        source = source.replace('CobolString.fixed("LINK",8)', "diagnostic.invokingProgram()")
        source = source.replace("// RECEIVE MAP uses the procedure input payload directly.",
                                "wsRecv.wsRecvData = diagnostic.terminalData(); wsRecvLen = 5 + wsRecv.wsRecvData.length();")
        source = source.replace("cicsQueueService.writeTd(stdqName, writeMsg, wsRecvLen, cicsQueueStatus);",
                                "diagnostic.writeTd(stdqName, writeMsg.state(0, wsRecvLen), cicsQueueStatus);")
        source = source.replace("if (cicsQueueService.dispatchControlFlow(cicsQueueStatus))", "if (false)")
        source = source.replace("ServiceManager.getService(QueueAccessService.class).writeTs( stsq.stsqName, writeMsg, wsRecvLen, null, cicsQueueStatus);",
                                "diagnostic.writeTs(stsq.state(0, 8), writeMsg.state(0, wsRecvLen), cicsQueueStatus);")
        source = re.sub(r"(?m)^ +QueueAccessService cicsQueueService = [^\n]+;\n", "", source)
        source = re.sub(r"(?m)^ +if \(false\) \{\n +return;\n +\}\n", "", source)
        source = re.sub(r"(?m)^ +if \(ServiceManager.getService\(QueueAccessService.class\).dispatchControlFlow\(cicsQueueStatus\)\) \{\n +return;\n +\}\n", "", source)
    if path.name == "Lgwebst5.java":
        source = source.replace("symbList.", "symblist.")
        source = source.replace("    class Lgwebst5Handler{", "    OracleMonitor monitor;\n    class Lgwebst5Handler{")
        source = source.replace("wsResp=91;", "{ Integer tally = monitor.counter(pilotCounter); "
                                "if (tally != null) { countVal = tally; } wsResp = tally == null ? 16 : 0; }")
        source = source.replace("wsResp=92;", "wsResp = monitor.scheduleRefresh();")
        source = source.replace("java.time.Instant.ofEpochSecond((long) wsAbstime).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()", "monitor.clock()")
        source = source.replace("wsOldv.copy(cicsQueueValue);",
                                "String time = (String) cicsQueueValue; wsOldv.wsOldvhh = time.substring(0, 2); "
                                "wsOldv.wsOldvmm = time.substring(2, 4); wsOldv.wsOldvss = time.substring(4, 6);")
        source = source.replace("writeTs( wsTsqname, wsHhmmss, 6",
                                "writeTs( wsTsqname, wsHhmmss.wsHh + wsHhmmss.wsMm + wsHhmmss.wsSs, 6")
        source = source.replace("CobolString.value(iCountVal)", "pilot.PilotFixture.digits(Math.abs(iCountVal), 6)")
        source = re.sub(r"CobolString\.value\(([nod]RateVal)\)", r"pilot.PilotFixture.digits(Math.abs(\1 % 1000000000), 9)", source)
        source = re.sub(r"(count(?:Inq|Add|Upd|Del))=([\w+]+);", r"\1=(\2) % 100000000;", source)
        source = source.replace("countSuccess=countSuccess+countVal;",
                                "countSuccess=(int) (((long) countSuccess + countVal) % 1000000000L);")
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
        # Match the default z/OS TRUNC(STD) arithmetic receiver and bind
        # the varying SQL host's selected payload, including trailing blanks.
        source = source.replace(
            "wsVaryField.wsVaryLen=CobolNumeric.toInteger(cics_eibCalen()-wsCommareaLengths.wsRequiredCaLen);",
            "wsVaryField.wsVaryLen=(cics_eibCalen()-wsCommareaLengths.wsRequiredCaLen) % 10000;")
        source = source.replace("String.valueOf(wsVaryField.wsVaryChar)",
                                "wsVaryField.getWsVaryChar(1, wsVaryField.wsVaryLen)")
        source = source.replace("String.valueOf(caLastchanged)",
                                "OracleEnvironment.sqlRevision(dfhcommarea.caRequestSpecific.state(30, 26))")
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
        source = re.sub(r"= (genapp(?:Motor|House|Endowment)Row.getLastchanged\(\));",
                        r"= OracleEnvironment.formatRevision(\1);", source)
        source = re.sub(r"= (genappCommercialRow(?:Fetch)?\.getRequestdate\(\));",
                        r"= OracleEnvironment.formatRevision(\1);", source)
        source = re.sub(r"(selectCursor\w+\()caBPostcode\)",
                        r"\1dfhcommarea.caRequestSpecific.state(337, 8))", source)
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
    commercial_mapper = root / "pilot/oracle/sql/lgipdb01/GenappCommercialMapper.java"
    if commercial_mapper.exists():
        source = commercial_mapper.read_text()
        source = re.sub(r'(AND (?:CUSTOMERNUMBER|ZIPCODE) = #\{\w+0\})", "</script>"',
                        r'\1 ORDER BY POLICYNUMBER", "</script>"', source)
        commercial_mapper.write_text(source)
    for path in sorted(root.rglob("SysibmSysdummy1Mapper.java")):
        path.write_text(path.read_text().replace("IDENTITY_VAL_LOCAL()", "SCOPE_IDENTITY()"))


if __name__ == "__main__":
    main()
