#!/usr/bin/env python3
"""Export exact GENAPP excerpts and run the named cb2j cases for each excerpt."""
import argparse
import base64
from collections import Counter, defaultdict
import csv
import json
from pathlib import Path
import random
import re
import subprocess

import difftest

ROOT = difftest.ROOT
SOURCE_TRAINING = ROOT / "training/paragraphs"  # v1 alignments (pre-A-369 line numbers)
TRAINING = ROOT / "training/paragraphs-v2"
OLD_PIN = "5b66d5d0f5b4a8586cf7b6162b6a3da473a763b6"  # v1: pre-A-369 syntax
# v2: A-369/A-371 migrated syntax; its spp/ tree is identical to genapp2spp feat/pilot 710c58d
PIN = "93e2c24c239f995547ba6ca395b1c3adf97944bd"
SOURCE_URL = "https://github.com/cicsdev/cics-genapp"
MODEL_TAG = "qwen3-coder-spp-c:latest"
TOKENS = re.compile(r'//[^\n]*|/\*.*?\*/|"(?:[^"\\]|\\.)*"|\w+|[^\s]', re.S)
DECLARATION = re.compile(
    r"^(?:(?:Role|Entity|Contract|Enum) (\w+)[^\n{]*\{[^{}]*\}"
    r"|const \w+ (\w+)\s*=\s*[^;]+;)", re.M
)
CALLABLE = re.compile(r"^((?:atomic calculate) (\w+)\([^\n]*\)) \{\n.*?^}", re.M | re.S)
AREA_FIELDS = {"request": (0, 6), "returnCode": (6, 8), "customerNumber": (8, 18),
               "policyNumber": (18, 28), "policyCount": (90, 93)}


V1_K2 = {row["id"]: row["review"]["k2_comparison"] for row in map(
    json.loads, (SOURCE_TRAINING / "pairs.jsonl").read_text().splitlines())}


ALIAS = re.compile(r"^(readonly Scenario (\w+)) = \w+;$", re.M)  # A-371 one-line calculate alias


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args], text=True)


def encode(value):
    return json.dumps(value, sort_keys=True, ensure_ascii=False).encode()


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + "\n")


def catalog(pin=PIN):
    declarations = {}
    callables = {}
    paths = git(ROOT, "ls-tree", "--name-only", "-r", pin, "spp").splitlines()
    for path in paths:
        if not path.endswith(".spp"):
            continue
        source = git(ROOT, "show", f"{pin}:{path}")
        for item in DECLARATION.finditer(source):
            declarations[item[1] or item[2]] = item[0], path
        for item in CALLABLE.finditer(source):
            callables[item[2]] = (item[1], item[0], path, source.count("\n", 0, item.start()) + 1)
        for item in ALIAS.finditer(source):
            callables[item[2]] = (item[1], item[0], path, source.count("\n", 0, item.start()) + 1)
    return declarations, callables


def select_target(row, declarations, callables, old_callables):
    name, _, span = row["target"].partition("@")
    signature, body, path, start = callables[name]
    lines = body.splitlines()
    if path != f"spp/{row['spp_file']}":
        raise ValueError(f"{name} resolved to the wrong file")
    if span:
        # v1 span = file lines in the pre-migration callable. A-369 rewrote each
        # statement in place (no line added or removed inside a calculate), so keep the
        # same offsets inside the callable and move them to the callable's new start.
        old_start = old_callables[name][3]
        old_lines = old_callables[name][1].splitlines()
        if len(old_lines) != len(lines):
            raise ValueError(f"{name}: callable length changed {len(old_lines)} -> {len(lines)}")
        old_first, old_last = map(int, span.split("-"))
        first, last = old_first - old_start + start, old_last - old_start + start
        row["target"] = f"{name}@{first}-{last}"
    else:
        first, last = start, start + len(lines) - 1
    if not start <= first <= last < start + len(lines):
        raise ValueError(f"{name}: target range outside declaration")
    excerpt = "\n".join(lines[first - start:last - start + 1]) + "\n"
    dependencies = {}
    known = declarations | {
        symbol: (f"{head} {{\n    /* Existing dependency. */\n}}", source)
        for symbol, (head, body, source, _) in callables.items()
        if symbol != name and not ALIAS.fullmatch(body)
    }
    references = set(re.findall(r"\b\w+\b", signature + "\n" + excerpt))
    while pending := (references & known.keys()) - dependencies.keys():
        for symbol in sorted(pending):
            definition, file = known[symbol]
            dependencies[symbol] = definition, file
            references.update(re.findall(r"\b\w+\b", definition))
    context = [definition for definition, _ in dependencies.values()]
    if ALIAS.fullmatch(body):
        stub = f"{signature} = /* Name the existing calculate that implements the selected business section. */;"
    else:
        stub = f"{signature} {{\n    /* Complete the selected business section. */\n}}"
    skeleton = "\n\n".join(["domain genapp;", *context, stub]) + "\n"
    shared = sorted({f"{PIN}:{file}" for _, file in dependencies.values()} - {f"{PIN}:{path}"})
    return excerpt, skeleton, shared, {"declaration": name, "lines": [first, last]}, signature


def spec_stem(identifier):
    _, program, _, section = identifier.split("/")
    return f"GENAPPFRAG-{program}-{section}"


def prepare_records(upstream):
    pin = git(ROOT, "show", f"{PIN}:upstream.sha").strip()
    declarations, callables = catalog()
    old_callables = catalog(OLD_PIN)[1]
    records = {}
    source_files = {}
    with (SOURCE_TRAINING / "alignments.tsv").open() as stream:
        alignments = list(csv.DictReader(stream, delimiter="\t"))
    sections = set()
    for row in alignments:
        program = row["program"]
        section = "paragraphs/" + row["section"]
        identifier = f"genapp/{program}/{section}"
        if identifier in records:
            raise ValueError(f"duplicate alignment {identifier}")
        target, skeleton, shared, location, signature = select_target(row, declarations, callables, old_callables)
        full_source = git(ROOT, "show", f"{PIN}:spp/{row['spp_file']}")
        if target not in full_source:
            raise ValueError(f"{identifier}: excerpt is not verbatim in {PIN[:7]}:spp/{row['spp_file']}")
        target_key = tuple(tokens(target))
        if target_key in sections:
            raise ValueError(f"duplicate target {identifier}")
        sections.add(target_key)
        file = program.lower() + ".cbl"
        source_path = f"base/src/{file}"
        if source_path not in source_files:
            source_files[source_path] = git(upstream, "show", f"{pin}:{source_path}").splitlines()
        paragraphs = []
        names = row["paragraphs"].split(",")
        source_refs = []
        source_ranges = []
        prefix = f"{SOURCE_URL}/blob/{pin}/{source_path}"
        for index, span in enumerate(row["source_ranges"].split(",")):
            first, last = map(int, span.split("-"))
            if not 1 <= first <= last <= len(source_files[source_path]):
                raise ValueError(f"{identifier}: source range outside {source_path}")
            name = names[min(index, len(names) - 1)]
            paragraphs.append({"name": name, "at": f"{file}:{first}-{last}",
                               "roles": [], "performs": [], "calls": []})
            source_ranges.append((first, last))
            source_refs.append(f"{prefix}#L{first}-L{last}")
        outer_first = min(first for first, _ in source_ranges)
        outer_last = max(last for _, last in source_ranges)
        scope = "Implement the selected branch statements inside this signature." if "@" in row["target"] else ""
        spec = {
            "version": 1, "unit": {"name": f"{program}/{row['section']}", "kind": "paragraph-group",
                                    "language": "cobol", "file": file},
            "purpose": row["section"].replace("-", " ").capitalize(),
            "inputs": [{"name": "Business facts", "type_or_field": row["inputs"]}],
            "outputs": [{"name": "Business result", "type_or_field": row["outputs"]}],
            "rules": [{"when": "The enclosing flow enters this section", "then": row["rule"]}],
            **dict.fromkeys(("branches", "errors", "quantum", "persistence", "calls",
                             "invariants", "differences"), []),
            "evidence": {"entry": names[0], "paragraphs": paragraphs,
                         "errors": [], "callees": [], "segments": []},
            "target": {"header": signature},
        }
        if scope:
            spec["invariants"] = [scope]
        records[identifier] = {
            "id": identifier, "spec": spec, "skeleton": skeleton, "target_spp": target,
            "source_ref": f"{prefix}#L{outer_first}-L{outer_last}", "source_refs": source_refs,
            "target_ref": f"{PIN}:spp/{row['spp_file']}", "shared_refs": shared,
            "slice": section, "verified": False, "target_location": location,
            "suite": row["suite"], "cases": row["cases"].split(","),
            "observations": row["observations"].split(","),
            "license": "EPL-2.0", "attribution": "(C) Copyright IBM Corp. 2011, 2020",
        }
    TRAINING.mkdir(parents=True, exist_ok=True)
    fields = list(alignments[0])
    with (TRAINING / "alignments.tsv").open("w", newline="") as stream:
        writer = csv.DictWriter(stream, fields, delimiter="\t", lineterminator="\n")
        writer.writeheader()
        writer.writerows(alignments)
    return records


def extra_cases():
    # The first new Db2 policy ID is 1000001. Seed only the corresponding mirror
    # to isolate the indexed duplicate branch after a successful Db2 insertion.
    case = difftest.motor_input(random.Random(20261215), "LGAPOL01", "duplicate-policy-mirror",
                                32500, 80, seeded=False, indexed=False)
    key = "M00012345670001000001"
    record = (key + "PREEXISTING").ljust(64)
    case["ksdsPolicy"] = [[key, base64.b64encode(record.encode("ascii")).decode("ascii")]]
    return {"LGAPOL01": {case["case"]: case}}


def collect_cases(records):
    requested = defaultdict(set)
    for row in records.values():
        requested[row["suite"]].update(row["cases"])
    extras = extra_cases()
    evidence = {}
    for suite, names in requested.items():
        available = {case["case"]: case for case in difftest.cases(suite)} | extras.get(suite, {})
        fixtures = [available[name] for name in sorted(names)]
        committed = {
            row["case"]: row for row in json.loads((ROOT / "evidence" / f"{suite}-difftest.json").read_text())
        }
        legacy = difftest.run("oracle-compiled", "pilot.oracle.OracleRunner", fixtures)
        candidate = difftest.run("spp-generated", "pilot.spp.CandidateRunner", fixtures)
        evidence[suite] = {}
        for fixture, left, right in zip(fixtures, legacy, candidate, strict=True):
            result = difftest.describe(fixture, left, right)
            name = fixture["case"]
            if result["differences"] or left != right:
                raise ValueError(f"{suite}/{name}: {result['differences']}")
            if name in committed and result != committed[name]:
                raise ValueError(f"{suite}/{name}: current result differs from committed evidence")
            evidence[suite][name] = (result, left, right, name in committed)
        print(f"{suite} {len(fixtures)} targeted cases, 0 diff", flush=True)
    return evidence


def project(data, fields):
    area = base64.b64decode(data["commarea"])
    result = {}
    for field in fields:
        if field in AREA_FIELDS:
            first, last = AREA_FIELDS[field]
            result[field] = area[first:last].decode("ascii")
        elif field == "commarea":
            result[field] = difftest.digest(area)
        elif field == "lookup":
            result[field] = data.get(field)
        else:
            result[field] = data[field]
    return result


def tokens(source):
    return [token for token in TOKENS.findall(source) if not token.startswith(("//", "/*"))]


def compare_drafts(records, directory, model_digest):
    comparison = {}
    for identifier, row in records.items():
        draft = (directory / f"{spec_stem(identifier)}.draft").read_text()
        target = row["target_spp"]
        candidate = tokens(draft)
        expected = tokens(target)
        if not CALLABLE.fullmatch(target.strip()) and CALLABLE.fullmatch(draft.strip()):
            # Leadkit asks for a declaration. A selected inner block is compared
            # to its body, with the enclosing condition described by the SPEC.
            candidate = candidate[candidate.index("{") + 1:-1]
        exact = candidate == expected
        comparison[identifier] = {
            "model": MODEL_TAG, "model_digest": model_digest,
            "status": "accepted" if exact else "replaced",
            "gate": "Exact committed excerpt, ignoring comments and formatting",
            "draft_sha256": difftest.digest(draft.encode()),
        }
    return comparison


def join_evidence(records, evidence, comparison):
    for identifier, row in records.items():
        suite = row.pop("suite")
        fields = row.pop("observations")
        location = row.pop("target_location")
        tests = {}
        for name in row.pop("cases"):
            _, legacy, candidate, archived = evidence[suite][name]
            projections = [project(result, fields) for result in (legacy, candidate)]
            if projections[0] != projections[1]:
                raise ValueError(f"{identifier}/{name}: fragment observations differ")
            test = {
                "file": "training/paragraphs-v2/replay.json", "name": name, "scenario": suite,
                "test_type": "cb2j-difftest", "report_case": f"{suite}/{name}",
                "differences": 0, "observations": fields,
                "oracle_sha256": difftest.digest(encode(projections[0])),
                "spp_sha256": difftest.digest(encode(projections[1])),
            }
            if archived:
                test["archived_report"] = f"{PIN}:evidence/{suite}-difftest.json"
            tests[name] = [test]
        row["verification"] = {
            "cases": len(tests), "differences": 0,
            "oracle": "cobol2java + sppframe + H2 2.2.224",
            "scope": "Named cases exercise the selected decision through its GENAPP entry or linked caller.",
            "report": "training/paragraphs-v2/replay.json",
            "program_spec": f"{PIN}:specs/{identifier.split('/')[1]}.json",
            "tests_that_cover": tests, "target_locations": [location],
        }
        row["review"] = {
            "label": "lead-corrected",
            "label_scope": "Inherited from the reviewed GENAPP translation. Paragraph alignment reviewed against the named cases.",
            "k2_comparison": comparison.get(identifier, {
                "status": "not-run", "model": MODEL_TAG,
                "note": "The v1 drafting gate ran on pre-A-369 excerpts; not repeated on the migrated syntax.",
                "v1": V1_K2.get(identifier)}),
        }
        row["verified"] = True


def check_frozen(records, manifests):
    for path in manifests:
        manifest = json.loads(path.read_text())
        identity_fields = {"id", "program", "flow", "unit"}
        frozen = json.dumps([
            manifest.get("holdout_units", []),
            [{key: value for key, value in row.items() if key in identity_fields}
             for rows in manifest.get("holdouts", {}).values() for row in rows],
        ])
        for identifier in records:
            program = identifier.split("/")[1]
            if re.search(rf"\b{program}\b", frozen, re.I):
                raise ValueError(f"{program} belongs to a frozen evaluation manifest")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--upstream", required=True, type=Path)
    parser.add_argument("--spec-dir", type=Path, help="Write SPECs and skeletons for Leadkit drafting only")
    parser.add_argument("--frozen-manifest", action="append", type=Path, default=[])
    parser.add_argument("--draft-dir", type=Path)
    parser.add_argument("--model-digest")
    parser.add_argument("--converter", type=Path)
    parser.add_argument("--basic", type=Path)
    args = parser.parse_args()
    records = prepare_records(args.upstream)
    check_frozen(records, args.frozen_manifest)
    if args.spec_dir:
        args.spec_dir.mkdir(parents=True, exist_ok=True)
        for identifier, row in records.items():
            stem = spec_stem(identifier)
            write_json(args.spec_dir / f"{stem}.json", row["spec"])
            (args.spec_dir / f"{stem}.spp").write_text(row["skeleton"])
        print(f"{len(records)} fragment SPECs")
        return
    if not args.converter or not args.basic:
        parser.error("--converter and --basic are required for difftest")
    if args.draft_dir and not args.model_digest:
        parser.error("--model-digest is required with --draft-dir")
    comparison = compare_drafts(records, args.draft_dir, args.model_digest) if args.draft_dir else {}
    if comparison:
        print("K2 exact-excerpt gate", dict(Counter(item["status"] for item in comparison.values())), flush=True)
    evidence = collect_cases(records)
    join_evidence(records, evidence, comparison)
    summary = {
        "translation_commit": PIN,
        "upstream_commit": git(ROOT, "show", f"{PIN}:upstream.sha").strip(),
        "converter_sha256": difftest.digest(args.converter.read_bytes()),
        "basic_cli_sha256": difftest.digest(args.basic.read_bytes()),
        "h2_version": "2.2.224",
        "cases": {f"{suite}/{name}": report for suite, cases in evidence.items()
                  for name, (report, _, _, _) in cases.items()},
    }
    write_json(TRAINING / "replay.json", summary)
    (TRAINING / "pairs.jsonl").write_text(
        "".join(json.dumps(row, ensure_ascii=False) + "\n" for row in records.values())
    )
    print(f"{len(records)} fragments, {len(summary['cases'])} distinct cases, 0 differences")


if __name__ == "__main__":
    main()
