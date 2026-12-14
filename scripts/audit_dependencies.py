"""Check resolved Maven coordinates against OSV; fail on findings or an incomplete check."""
import argparse
import json
from pathlib import Path
import sys
import urllib.request


ENDPOINT = "https://api.osv.dev/v1/querybatch"


def request_batch(queries):
    request = urllib.request.Request(ENDPOINT, json.dumps({"queries": queries}).encode(),
                                     {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def audit(packages, query=request_batch):
    if not isinstance(packages, list) or not packages:
        raise ValueError("Resolved dependency list is empty or invalid")
    queries = []
    for package in packages:
        name = package.get("name")
        if (not isinstance(name, str) or name.count(":") != 1 or not all(name.split(":"))
                or "/" in name or "\\" in name or not package.get("version")):
            raise ValueError("A dependency has no Maven coordinate or version")
        queries.append({"package": {"ecosystem": "Maven", "name": name},
                        "version": package["version"]})
    findings = {}
    pending = list(enumerate(queries))
    seen_pages = set()
    while pending:
        next_pending = []
        for offset in range(0, len(pending), 200):
            batch = pending[offset:offset + 200]
            results = query([item for _, item in batch]).get("results")
            if not isinstance(results, list) or len(results) != len(batch):
                raise ValueError("OSV returned an incomplete response")
            for (index, item), result in zip(batch, results):
                if not isinstance(result, dict) or result.get("error"):
                    raise ValueError("OSV could not check a dependency")
                for vulnerability in result.get("vulns", []):
                    vulnerability_id = vulnerability["id"]
                    findings.setdefault(index, set()).add(vulnerability_id)
                page = result.get("next_page_token")
                if page:
                    if (index, page) in seen_pages:
                        raise ValueError("OSV repeated a pagination token")
                    seen_pages.add((index, page))
                    next_pending.append((index, {**item, "page_token": page}))
        pending = next_pending
    return {"checked_packages": len(packages), "findings": [
        {**packages[index], "vulnerabilities": sorted(ids)} for index, ids in sorted(findings.items())]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("dependencies", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        report = audit(json.loads(args.dependencies.read_text()))
    except Exception as error:
        print(f"Dependency check incomplete: {error}", file=sys.stderr)
        return 2
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))
    return 1 if report["findings"] else 0


if __name__ == "__main__":
    sys.exit(main())
