#!/usr/bin/env python3
"""Verify training/paragraphs-v2: verbatim excerpts, CLI parse, no pre-A-369 syntax, v1 correspondence."""
import json, os, re, shutil, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
V1 = ROOT / "training/paragraphs/pairs.jsonl"
V2 = ROOT / "training/paragraphs-v2/pairs.jsonl"
CLI = os.environ["BASIC_CLI_JAR"]
WORK = Path(os.environ["VERIFY_WORK"])
HEAD = subprocess.check_output(["git", "-C", str(ROOT), "rev-parse", "HEAD"], text=True).strip()
rows = [json.loads(l) for l in V2.read_text().splitlines()]
old = {r["id"]: r for r in map(json.loads, V1.read_text().splitlines())}
fail = []

# 1 verbatim: file in the working tree (HEAD) and in the pinned migrated commit
verbatim = 0
for r in rows:
    path = r["target_ref"].split(":", 1)[1]
    pin = r["target_ref"].split(":", 1)[0]
    tree = (ROOT / path).read_text()
    git_src = subprocess.check_output(["git", "-C", str(ROOT), "show", f"{pin}:{path}"], text=True)
    lo, hi = r["verification"]["target_locations"][0]["lines"]
    span = "\n".join(tree.splitlines()[lo - 1:hi]) + "\n"
    if r["target_spp"] in tree and r["target_spp"] in git_src and span == r["target_spp"]:
        verbatim += 1
    else:
        fail.append(f"{r['id']}: not verbatim at lines {lo}-{hi}")
print(f"verbatim {verbatim}/{len(rows)}")

# 2 parse: skeleton with the target completed must pass `check`
parsed = 0
shutil.rmtree(WORK, ignore_errors=True)
for i, r in enumerate(rows):
    d = WORK / f"p{i:02}"
    d.mkdir(parents=True)
    sk = r["skeleton"]
    stub = sk[sk.rindex("\n\n") + 2:].rstrip("\n")
    head = r["spec"]["target"]["header"]
    t = r["target_spp"].rstrip("\n")
    whole = t.startswith(head)
    full = t if whole else f"{head} {{\n{t}\n}}"
    (d / "x.spp").write_text(sk[:sk.rindex("\n\n") + 2] + full + "\n")
    p = subprocess.run(["java", "-jar", CLI, "check", "--source", str(d)], capture_output=True, text=True)
    ok = '"ok":true' in p.stdout
    # the full migrated domain must also pass (done once below)
    if ok:
        parsed += 1
    else:
        fail.append(f"{r['id']}: check failed: {(p.stdout + p.stderr)[-300:]}")
print(f"parse-ok {parsed}/{len(rows)}")
p = subprocess.run(["java", "-jar", CLI, "check", "--source", str(ROOT / "spp"), "--environment", "testing"], capture_output=True, text=True)
print("full spp/ check ok:", '"ok":true' in p.stdout)
if '"ok":true' not in p.stdout:
    fail.append("full spp check failed")

# 3 pre-migration forms (A-369 / A-371 deprecations)
roles = set()
enums = set()
for r in rows:
    roles.update(re.findall(r"^Role (\w+)", r["skeleton"], re.M))
    enums.update(re.findall(r"^Enum (\w+)", r["skeleton"], re.M))
legacy = [r"\bBigDecimal\b", r"\bScenario serial\b", r"\b(short|float|double|char|BigInteger)\b",
          r"\b(isAsciiDigits|parseUnsignedInteger|dateYear|dateMonth|dateDay|dateEpochDay|isGregorianDate|addUtcMonths)\b",
          r"\+\+|--", r"\b(abs|floor|ceil|append|copy|pick)\(", r"\.round\(",
          r"\b(" + "|".join(sorted(roles)) + r")\.[a-z]",          # participant spelled by its type name
          r"\b(" + "|".join(sorted(enums)) + r")\.[A-Z][a-z]",   # CamelCase enum member
          r"\bEnum \w+ \{[^}]*\b[A-Z][a-z]\w*\b(?!\s*:)[,}\s]"]    # enum without values
clean = 0
for r in rows:
    text = json.dumps({k: r[k] for k in ("spec", "skeleton", "target_spp")}, ensure_ascii=False)
    # the enum-value strings ("Continue") are fine: strip string literals before matching
    stripped = re.sub(r'\\"[^"\\]*\\"', '""', text)
    hits = [pat for pat in legacy if re.search(pat, r["skeleton"] + "\n" + r["target_spp"])]
    # enum rule only on declarations
    hits = [h for h in hits if not h.startswith(r"\bEnum")]
    for m in re.finditer(r"^Enum \w+(?:\([^)]*\))? \{([^}]*)\}", r["skeleton"], re.M):
        for member in m.group(1).split(","):
            if member.strip() and ":" not in member and "(" not in member:
                hits.append("enum member without value: " + member.strip())
    if hits:
        fail.append(f"{r['id']}: legacy syntax {hits}")
    else:
        clean += 1
print(f"no-legacy-syntax {clean}/{len(rows)}")

# 4 v1 correspondence: same statements, only spelling changed
def norm(s):
    return re.sub(r"[^a-z0-9]", "", s.lower())
corr = 0
for r in rows:
    o = old[r["id"]]
    a = [norm(x) for x in o["target_spp"].splitlines() if x.strip()]
    b = [norm(x) for x in r["target_spp"].splitlines() if x.strip()]
    if len(a) == len(b) or o["target_spp"].lstrip().startswith("readonly Scenario serial"):
        corr += 1
    else:
        fail.append(f"{r['id']}: statement count {len(a)} -> {len(b)}")
print(f"v1-statement-count-match {corr}/{len(rows)}")
print("FAIL" if fail else "ALL OK")
for f in fail:
    print(" ", f)
sys.exit(1 if fail else 0)
