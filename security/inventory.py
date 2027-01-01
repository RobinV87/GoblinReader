"""Generate a CycloneDX component inventory or summarize an OSV result."""
import argparse
import json
from pathlib import Path
from urllib.parse import quote


def part(value):
    if not isinstance(value, str) or not value:
        raise ValueError("Missing Maven coordinate")
    return quote(value, safe="")


def build(rows, engine):
    if not isinstance(rows, list) or not rows:
        raise ValueError("Missing resolved dependency inventory")
    components = {}
    engine_modules = set()
    for row in rows:
        group, name, version = (row[k] for k in ("group", "name", "version"))
        purl = f"pkg:maven/{part(group)}/{part(name)}@{part(version)}"
        components[purl] = {"type": "library", "group": group, "name": name,
                            "version": version, "purl": purl, "bom-ref": purl}
        if group == "com.goblinengine":
            engine_modules.add(name)
    if engine and not {"goblinengine-core", "goblinengine-android"} <= engine_modules:
        raise ValueError("Engine-enabled graph is missing required engine artifacts")
    if not engine and engine_modules:
        raise ValueError("Standalone graph unexpectedly contains engine artifacts")
    return {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1,
            "components": [components[k] for k in sorted(components)]}


def summarize(report):
    results = report.get("results", [])
    if not isinstance(results, list):
        raise ValueError("Malformed OSV report")
    affected = 0
    for result in results:
        for entry in result.get("packages", []):
            findings = entry.get("vulnerabilities", [])
            if not findings:
                continue
            affected += 1
            package = entry["package"]
            print("Affected package: " + json.dumps(
                {k: package.get(k) for k in ("ecosystem", "name", "version")}))
            for advisory in findings:
                print("Advisory: " + json.dumps(advisory["id"]))
    print(f"Packages with reported vulnerabilities: {affected}")
    return affected


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    b = sub.add_parser("build")
    b.add_argument("--input", type=Path, required=True)
    b.add_argument("--output", type=Path, required=True)
    b.add_argument("--variant", choices=("standalone", "engine"), required=True)
    s = sub.add_parser("summarize")
    s.add_argument("report", type=Path)
    args = parser.parse_args()
    if args.command == "build":
        result = build(json.loads(args.input.read_text(encoding="utf-8")),
                       args.variant == "engine")
        args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        print(f"Inventoried {len(result['components'])} resolved runtime components")
    else:
        summarize(json.loads(args.report.read_text(encoding="utf-8")))


if __name__ == "__main__":
    main()
