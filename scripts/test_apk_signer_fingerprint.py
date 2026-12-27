import unittest

from apk_signer_fingerprint import fingerprint

DIGEST = "1b21e9eb78099aedbd6947c94303dbe6320de8accc69ca075477f59f68b212a3"
OTHER = "b" * 64
HEADER = "Verifies\nNumber of signers: 1\n"


class FingerprintTests(unittest.TestCase):
    def test_legacy(self):
        self.assertEqual(fingerprint(HEADER + f"Signer #1 certificate SHA-256 digest: {DIGEST}"), DIGEST)

    def test_scheme_specific(self):
        self.assertEqual(fingerprint(HEADER + f"V2 Signer: certificate SHA-256 digest: {DIGEST}\nV2 Signer: public key SHA-256 digest: {OTHER}"), DIGEST)

    def test_same_certificate_across_schemes(self):
        self.assertEqual(fingerprint(HEADER + f"V2 Signer: certificate SHA-256 digest: {DIGEST}\nV3.1 Signer: certificate SHA-256 digest: {DIGEST.upper()}"), DIGEST)

    def test_conflicting_certificates(self):
        with self.assertRaises(ValueError):
            fingerprint(HEADER + f"V2 Signer: certificate SHA-256 digest: {DIGEST}\nV3 Signer: certificate SHA-256 digest: {OTHER}")

    def test_multiple_signers(self):
        with self.assertRaises(ValueError):
            fingerprint(f"Number of signers: 2\nSigner #1 certificate SHA-256 digest: {DIGEST}")

    def test_missing_or_malformed_certificate(self):
        for record in ("", "V2 Signer: certificate SHA-256 digest: invalid", f"V2 Signer: public key SHA-256 digest: {DIGEST}", f"Signer #2 certificate SHA-256 digest: {DIGEST}"):
            with self.subTest(record=record), self.assertRaises(ValueError):
                fingerprint(HEADER + record)

    def test_missing_signer_count(self):
        with self.assertRaises(ValueError):
            fingerprint(f"Signer #1 certificate SHA-256 digest: {DIGEST}")


if __name__ == "__main__":
    unittest.main()
