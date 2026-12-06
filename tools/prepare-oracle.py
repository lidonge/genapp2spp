#!/usr/bin/env python3
"""Prepare only pinned public source for the copied cobol2java executable."""
import argparse
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
TOKEN = re.compile(r"'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\"|[\w-]+|\s+|.", re.S)
START = re.compile(r"\bEXEC\s+CICS\b", re.I)
END = re.compile(r"\bEND-EXEC\b", re.I)


def normalize(source, name):
    statements = []
    previous = ""
    in_cics = False
    for line in source.splitlines(keepends=True):
        if len(line) < 7 or line[6] not in " -":
            statements.append(line)
            continue
        if line[7:].strip() == "PROCESS SQL":
            # The converter reads EXEC SQL directly. Preserve physical line numbers.
            statements.append(line[:6] + "*" + line[7:])
            continue
        result = []
        for token in TOKEN.findall(line[7:72]):
            word = token.upper()
            if word == "CICS" and previous == "EXEC":
                in_cics = True
            # EXEC may start the CICS phrase or an unaffected SQL phrase.
            result.append(word if in_cics or word == "EXEC" else token)
            if word == "END-EXEC":
                in_cics = False
            if not token.isspace():
                previous = word
        statements.append(line[:7] + "".join(result) + line[72:])
    output = "".join(statements)
    # The converter rejects the +9(5) SQLCODE receiving picture in the
    # diagnostic paragraph. CS(M)T/TSQ bytes are outside the comparison.
    output = re.sub(r"(?m)^( {7,}MOVE) SQLCODE TO EM-SQLRC$",
                    r"\1 ZERO TO EM-SQLRC", output)
    # Name the existing entry paragraph. Without it the converter starts
    # at MAINLINE-EXIT and skips the actual body of the MAINLINE section.
    output = re.sub(r"(?im)^( {7}MAINLINE SECTION\. *\r?\n)",
                    r"\1       PILOT-ENTRY.\n", output, count=1)
    # Db2 permits the short host-indicator syntax. The converter accepts
    # this spelling and rejects the optional INDICATOR keyword.
    output = re.sub(r"(?m)^( +:[\w-]+) INDICATOR (:[\w-]+,?)$", r"\1 \2", output)
    # Use COBOL's in-place character conversion to express the same ASCII
    # case-folding as UPPER-CASE for the six-byte request ID.
    output = re.sub(
        r"(?m)^ +MOVE FUNCTION UPPER-CASE\(CA-REQUEST-ID\) TO CA-REQUEST-ID$",
        "           INSPECT CA-REQUEST-ID CONVERTING\n"
        "             'abcdefghijklmnopqrstuvwxyz' TO\n"
        "             'ABCDEFGHIJKLMNOPQRSTUVWXYZ'", output
    )
    # The parser accepts SELECT INTO but rejects the equivalent Db2 SET
    # host-variable form. The H2 adapter supplies the last generated key.
    output = re.sub(
        r"(?m)^( +)SET (:[\w-]+) = IDENTITY_VAL_LOCAL\(\)$",
        r"\1SELECT IDENTITY_VAL_LOCAL()\n\1  INTO \2\n\1  FROM SYSIBM.SYSDUMMY1", output
    )
    # The converter SQL grammar only accepts one FROM item. Use views
    # which preserve the corresponding inner join on the policy number.
    def join_view(match):
        sql = match[0]
        join = re.search(r"FROM +POLICY,(ENDOWMENT|HOUSE|MOTOR|COMMERCIAL)", sql, re.I)
        if join is None:
            return sql
        table = join[1].upper()
        sql = sql[:join.start()] + "FROM GENAPP_" + table + sql[join.end():]
        sql, count = re.subn(rf"(?i)(WHERE\s*\(\s*)POLICY\.POLICYNUMBER\s*=\s*{table}\.POLICYNUMBER\s+AND",
                             r"\1", sql)
        if count != 1:
            raise ValueError(f"Unexpected joined policy predicate in {sql}")
        return re.sub(rf"(?i)\b(?:POLICY|{table})\.(\w+)", r"\1", sql)
    output = re.sub(r"(?is)\bEXEC SQL\b.*?\bEND-EXEC\b", join_view, output)
    # The CICS parser rejects GET COUNTER. The experiment uses the
    # unconfigured pool path, which returns INVREQ and selects Db2 identity.
    output, counter = re.subn(
        r"(?im)^ +EXEC CICS GET COUNTER\(GENACOUNT\)[\s\S]*?^ +END-EXEC\.",
        "           MOVE 16 TO WS-RESP.", output,
    )
    if name == "lgipdb01.cbl":
        # Omit non-motor cursor and query code in the motor-only oracle.
        # The Db2 conversion aborts on commercial DECLARE/CLOSE contracts.
        before = output.count("END-EXEC")
        output = re.sub(r"(?ims)^ +EXEC SQL\s+DECLARE \w+_CURSOR\b.*?^ +END-EXEC\.", "", output)
        motor = output.index("       GET-MOTOR-DB2-INFO.")
        diagnostics = output.index("       WRITE-ERROR-MESSAGE.")
        first = output.index("       GET-ENDOW-DB2-INFO.")
        # Preserve the motor paragraph and diagnostic path verbatim.
        end = motor + re.search(r"(?im)^ {7}GET-COMMERCIAL-DB2-INFO-1\.", output[motor:]).start()
        output = output[:first] + output[motor:end] + output[diagnostics:]
        output = re.sub(r"(?im)^( +)PERFORM GET-(?:ENDOW|HOUSE|COMMERCIAL)-DB2-INFO(?:-\d)?$",
                        r"\1MOVE '99' TO CA-RETURN-CODE", output)
        assert len(END.findall(output)) < before
        return output
    if name == "lgapdb01.cbl":
        start = output.index("       INSERT-ENDOW.")
        motor = output.index("       INSERT-MOTOR.")
        end = output.index("       INSERT-COMMERCIAL.")
        diagnostics = output.index("       WRITE-ERROR-MESSAGE.")
        output = output[:start] + output[motor:end] + output[diagnostics:]
        return re.sub(r"(?im)^( +)PERFORM INSERT-(?:ENDOW|HOUSE|COMMERCIAL)$",
                      r"\1MOVE '99' TO CA-RETURN-CODE", output)
    if name == "lgupdb01.cbl":
        start = output.index("       UPDATE-ENDOW-DB2-INFO.")
        motor = output.index("       UPDATE-MOTOR-DB2-INFO.")
        output = output[:start] + output[motor:]
        return re.sub(r"(?im)^( +)PERFORM UPDATE-(?:ENDOW|HOUSE)-DB2-INFO$",
                      r"\1MOVE '99' TO CA-RETURN-CODE", output)
    if name == "lgtestc1.cbl":
        # The pinned CICS grammar accepts ITEM but cannot parse NEXT or
        # NOSUSPEND. This fixture has sequential access and no contention.
        output, read = re.subn(
            r"(?im)^( +)(EXEC CICS READQ TS QUEUE\(STSQ-NAME\)\n"
            r" +INTO\(READ-MSG\)\n +RESP\(WS-RESP\)\n)"
            r" +NEXT\n( +END-EXEC)\n +ADD 1 TO WS-ITEM-COUNT",
            r"\1ADD 1 TO WS-ITEM-COUNT\n\1\2                     ITEM(WS-ITEM-COUNT)\n\3",
            output,
        )
        output, writes = re.subn(r"(?m)^ +NOSUSPEND\n", "", output)
        if (read, writes) != (1, 3):
            raise ValueError("Unexpected LGTESTC1 queue command layout")
    # These markers permit a quick assertion that normalization preserved command boundaries.
    assert len(START.findall(output)) + counter == len(START.findall(source))
    assert len(END.findall(output)) + counter == len(END.findall(source))
    return output


def symbolic_map(bms, name, count):
    definition = re.search(rf"(?ms)^{name} +DFHMDI\b(.*?)(?=^\w+ +DFHMDI\b|\Z)", bms)
    fields = re.findall(r"(?m)^(\w+) +DFHMDF .*?\bLENGTH=(\d+)", definition[1])
    if len(fields) != count:
        raise ValueError(f"Unexpected {name} field layout")
    lines = [f"       01  {name}I."]
    for field, width in fields:
        lines += [f"           03 {field}L PIC S9(4) COMP.",
                  f"           03 {field}F PIC X.", f"           03 {field}I PIC X({int(width)})."]
    lines.append(f"       01  {name}O REDEFINES {name}I.")
    for field, width in fields:
        lines += ["           03 FILLER PIC X(3).", f"           03 {field}O PIC X({int(width)})."]
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    sha = (ROOT / "upstream.sha").read_text().strip()
    args.destination.mkdir(parents=True, exist_ok=True)
    units = sorted(spec.stem.lower() + ".cbl" for spec in (ROOT / "specs").glob("LG*.json"))
    if "lgtestc1.cbl" in units or "lgtestp1.cbl" in units:
        bms = subprocess.check_output(
            ["git", "-C", args.checkout, "show", f"{sha}:base/src/ssmap.bms"], text=True
        )
        symbolic = ["      * Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.\n",
                    "      * SPDX-License-Identifier: EPL-2.0\n"]
        for member, mapset, count in (("lgtestc1.cbl", "SSMAPC1", 12), ("lgtestp1.cbl", "SSMAPP1", 15)):
            if member in units:
                symbolic.append(symbolic_map(bms, mapset, count))
        (args.destination / "ssmap.cpy").write_text("".join(symbolic), encoding="utf-8")
    for name in [*units, "lgstsq.cbl", "lgcmarea.cpy", "lgpolicy.cpy"]:
        blob = subprocess.check_output(["git", "-C", args.checkout, "show", f"{sha}:base/src/{name}"])
        source = blob.decode("utf-8")
        if name.endswith(".cbl"):
            source = normalize(source, name)
        (args.destination / name).write_text(source, encoding="utf-8")


if __name__ == "__main__":
    main()
