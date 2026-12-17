import importlib.util
from pathlib import Path
import unittest


def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).resolve().parents[1] / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


audit = load("audit_dependencies").audit
verify = load("verify_public_security").verify


class DependencyAuditTests(unittest.TestCase):
    packages = [{"name": "org.example:library", "version": "1.0"}]

    def test_clean_response(self):
        self.assertEqual(audit(self.packages, lambda _: {"results": [{}]})["findings"], [])

    def test_variant_file_path_is_not_a_maven_coordinate(self):
        packages = [{"name": "org.example:variant/library", "version": "1.0"}]
        with self.assertRaises(ValueError):
            audit(packages, lambda _: self.fail("Expected a coordinate error before any lookup"))

    def test_pagination_does_not_hide_findings(self):
        def query(items):
            if items[0].get("page_token"):
                return {"results": [{"vulns": [{"id": "GHSA-second"}]}]}
            return {"results": [{"vulns": [{"id": "GHSA-first"}], "next_page_token": "next"}]}
        self.assertEqual(audit(self.packages, query)["findings"][0]["vulnerabilities"], ["GHSA-first", "GHSA-second"])

    def test_incomplete_response_cannot_pass(self):
        with self.assertRaises(ValueError):
            audit(self.packages, lambda _: {"results": []})
        with self.assertRaises(ValueError):
            audit([], lambda _: {"results": []})


class PublicSecurityTests(unittest.TestCase):
    def good(self, url):
        if url.startswith("http:"):
            return 308, {"Location": "https://example.test/"}
        return 401, {"Strict-Transport-Security": "max-age=31536000; includeSubDomains"}

    def test_protected_origin_passes(self):
        self.assertEqual(verify("https://example.test", self.good)["findings"], [])

    def test_forbidden_root_is_healthy(self):
        def forbidden(url):
            status, headers = self.good(url)
            return (403, headers) if url == "https://example.test/" else (status, headers)
        self.assertEqual(verify("https://example.test", forbidden)["findings"], [])

    def test_exposed_stomp_test_page_is_reported(self):
        def exposed(url):
            return (200, {}) if "/stomp-test.html" in url else self.good(url)
        self.assertTrue(any("/stomp-test.html" in finding for finding in verify("https://example.test", exposed)["findings"]))

    def test_unsafe_http_redirect_or_missing_hsts_fails(self):
        report = verify("https://example.test", lambda _: (200, {}))
        self.assertEqual(len(report["findings"]), 3)


if __name__ == "__main__":
    unittest.main()
