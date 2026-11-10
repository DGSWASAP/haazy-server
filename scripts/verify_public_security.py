"""Read-only checks for HTTPS, HSTS and anonymous documentation exposure after deployment."""
import argparse
import json
import sys
import urllib.error
import urllib.parse
import urllib.request


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def probe(url):
    opener = urllib.request.build_opener(NoRedirect())
    try:
        with opener.open(urllib.request.Request(url, method="GET"), timeout=15) as response:
            return response.status, dict(response.headers.items())
    except urllib.error.HTTPError as response:
        return response.code, dict(response.headers.items())


def verify(base, request=probe):
    parsed = urllib.parse.urlsplit(base)
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.query or parsed.fragment
            or parsed.path not in ("", "/")):
        raise ValueError("Use the HTTPS origin, without credentials, query parameters or fragments")
    origin = urllib.parse.urlunsplit(("https", parsed.netloc, "", "", ""))
    findings = []
    checks = []
    status, headers = request(origin + "/")
    if status not in (200, 401, 403):
        findings.append(f"HTTPS origin returned an unhealthy status: {status}")
    headers = {key.lower(): value for key, value in headers.items()}
    hsts = headers.get("strict-transport-security", "")
    directives = dict(part.strip().lower().split("=", 1) for part in hsts.split(";") if "=" in part)
    if int(directives.get("max-age", "0")) < 31536000:
        findings.append("HTTPS response does not advertise at least one year of HSTS")
    checks.append({"path": "/", "status": status, "hsts": hsts})
    status, headers = request("http://" + parsed.netloc + "/")
    headers = {key.lower(): value for key, value in headers.items()}
    target = urllib.parse.urlsplit(headers.get("location", ""))
    if status not in (301, 302, 307, 308) or target.scheme != "https" or target.netloc != parsed.netloc:
        findings.append("HTTP does not redirect to HTTPS on the same origin")
    checks.append({"path": "http:/", "status": status})
    for path in ("/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs/haazy",
                 "/v3/api-docs.yaml", "/stomp-test.html"):
        status, _ = request(origin + path)
        checks.append({"path": path, "status": status})
        if status not in (401, 403, 404):
            findings.append(f"Anonymous request to {path} returned {status}")
    return {"origin": origin, "checks": checks, "findings": findings}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("origin")
    args = parser.parse_args()
    try:
        report = verify(args.origin)
    except Exception as error:
        print(f"Public security check incomplete: {error}", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2))
    return 1 if report["findings"] else 0


if __name__ == "__main__":
    sys.exit(main())
