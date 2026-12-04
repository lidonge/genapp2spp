#!/usr/bin/env python3
"""Inventory the pinned public GENAPP tree without changing the checkout."""
import argparse
from collections import Counter
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def git(checkout, *args):
    return subprocess.check_output(["git", "-C", checkout, *args])


def classify(path):
    kind = path.suffix.lower()
    if kind == ".cbl":
        name = path.stem.upper()
        if name.startswith("LGTEST"):
            return "COBOL front end"
        if re.fullmatch(r"LG..DB\d+", name):
            return "COBOL Db2"
        if re.fullmatch(r"LG..VS\d+", name):
            return "COBOL VSAM"
        if re.fullmatch(r"LG[AIUD](CUS|POL)\d+", name):
            return "COBOL business"
        return "COBOL support"
    return {".cpy": "Copybook", ".jcl": "JCL", ".bms": "BMS"}.get(kind)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("checkout", nargs="?", type=Path, default=ROOT / ".work/upstream")
    checkout = parser.parse_args().checkout
    sha = (ROOT / "upstream.sha").read_text().strip()
    paths = git(checkout, "ls-tree", "-r", "-z", "--name-only", sha).decode().split("\0")
    files, counts = [], Counter()
    for name in filter(None, paths):
        path = Path(name)
        kind = classify(path)
        if kind is None:
            continue
        lines = git(checkout, "show", f"{sha}:{name}").decode().splitlines()
        cics = sql = 0
        if kind.startswith("COBOL"):
            # Fixed-form columns 8–72. Ignore indicator-column comments/debug and
            # quoted literals, since the programs also mention EXEC in diagnostics.
            code = "\n".join(line[7:72] for line in lines if len(line) > 6 and line[6] in " -")
            code = re.sub(r"'(?:[^'\n]|'')*'|\"(?:[^\"\n]|\"\")*\"|\*>[^\n]*", "", code)
            cics, sql = (len(re.findall(rf"\bEXEC\s+{keyword}\b", code, re.I))
                         for keyword in ("CICS", "SQL"))
        files.append((name, kind, len(lines), cics, sql))
        counts[kind] += 1
    print("# IBM CICS GENAPP inventory\n")
    print(f"Source revision `{sha}`. Counts use tracked blobs and physical lines. "
          "The EXEC columns count fixed-form noncomment COBOL statements, including embedded SQL declarations.\n")
    print("| Group | Files | Physical lines | EXEC CICS | EXEC SQL |\n| --- | ---: | ---: | ---: | ---: |")
    for kind, count in sorted(counts.items()):
        lines, cics, sql = (sum(row[i] for row in files if row[1] == kind) for i in (2, 3, 4))
        print(f"| {kind} | {count} | {lines:,} | {cics} | {sql} |")
    print("\n## Db2 DDL\n")
    ddl = "base/cntl/db2cre.jcl"
    content = git(checkout, "show", f"{sha}:{ddl}").decode()
    tables = re.findall(r"^\s*CREATE\s+TABLE\s+<DB2DBID>\.(\w+)", content, re.I | re.M)
    indexes = re.findall(r"^\s*CREATE\s+(?:UNIQUE\s+)?INDEX\s+<DB2DBID>\.(\w+)", content, re.I | re.M)
    spaces = re.findall(r"^\s*CREATE\s+TABLESPACE\s+(\w+)", content, re.I | re.M)
    for label, names in (("Tables", tables), ("Indexes", indexes), ("Tablespaces", spaces)):
        print(f"- {len(names)} {label.lower()} in `{ddl}` · " + ", ".join(f"`{name}`" for name in names))
    print("- `base/cntl/db2del.jcl` removes the Db2 objects. `base/cntl/db2bind.jcl` binds packages and plan.")
    print("\n## Tracked files\n")
    print("| Path | Group | Physical lines | EXEC CICS | EXEC SQL |\n| --- | --- | ---: | ---: | ---: |")
    for name, kind, lines, cics, sql in files:
        print(f"| `{name}` | {kind} | {lines} | {cics} | {sql} |")


if __name__ == "__main__":
    main()
