"""Extract a single unambiguous certificate from successful verbose apksigner output."""
import re
import sys
from pathlib import Path

COUNT = re.compile(r"Number of signers:\s*(\d+)")
CERT = re.compile(
    r"(?:Signer #1|V\d+(?:\.\d+)? Signer(?: #1)?):?"
    r"\s+certificate SHA-256 digest:\s*([0-9a-fA-F]{64})"
)


def fingerprint(report: str) -> str:
    lines = [line.strip() for line in report.splitlines()]
    counts = [COUNT.fullmatch(line).group(1) for line in lines if COUNT.fullmatch(line)]
    if counts != ["1"]:
        raise ValueError("Expected exactly one verified APK signer")
    digests = set()
    for line in lines:
        if "certificate SHA-256 digest:" not in line:
            continue
        match = CERT.fullmatch(line)
        if not match:
            raise ValueError("Unrecognized APK signer certificate record")
        digests.add(match.group(1).lower())
    if len(digests) != 1:
        raise ValueError("Expected one unambiguous APK signer certificate fingerprint")
    return digests.pop()


if __name__ == "__main__":
    try:
        print(fingerprint(Path(sys.argv[1]).read_text(encoding="utf-8")))
    except (ValueError, OSError) as exc:
        sys.exit(str(exc))
