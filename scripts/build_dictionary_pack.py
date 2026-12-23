#!/usr/bin/env python3
"""Build a read-only GoblinReader dictionary from a monolingual Wiktionary extract."""
import argparse
import gzip
import hashlib
import json
import shutil
import sqlite3
import unicodedata
import urllib.parse
import urllib.request
from html.parser import HTMLParser
from pathlib import Path

LANGUAGES = {"nl", "de", "fr", "es", "it"}
MAX_COMPRESSED = 300 * 1024 * 1024
MAX_DATABASE = 1024 * 1024 * 1024
MAX_RAW = 12 * 1024 * 1024 * 1024
MAX_SOURCE = 2 * 1024 * 1024 * 1024

def key(word):
    return " ".join(unicodedata.normalize("NFC", word).strip().lower().split())

class DownloadLinks(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links = []
        self.href = None
        self.label = []
    def handle_starttag(self, tag, attrs):
        if tag == "a":
            self.href = dict(attrs).get("href")
            self.label = []
    def handle_data(self, data):
        if self.href:
            self.label.append(data)
    def handle_endtag(self, tag):
        if tag == "a" and self.href:
            self.links.append((self.href, "".join(self.label).strip()))
            self.href = None

def source_url(lang):
    page = f"https://kaikki.org/{lang}wiktionary/rawdata.html"
    parser = DownloadLinks()
    with urllib.request.urlopen(page, timeout=60) as response:
        parser.feed(response.read(2 * 1024 * 1024).decode("utf-8"))
    for href, label in parser.links:
        if label == "compressed .gz":
            url = urllib.parse.urljoin(page, href)
            p = urllib.parse.urlparse(url)
            if p.scheme == "https" and p.hostname == "kaikki.org" and p.path.endswith(".jsonl.gz"):
                return url
    raise RuntimeError(f"No raw JSONL gzip link in {page}")

def download(url, destination):
    digest = hashlib.sha256()
    total = 0
    with urllib.request.urlopen(url, timeout=120) as response, destination.open("wb") as output:
        final = urllib.parse.urlparse(response.geturl())
        if final.scheme != "https" or final.hostname != "kaikki.org":
            raise RuntimeError("Unexpected dictionary source redirect")
        while chunk := response.read(1024 * 1024):
            total += len(chunk)
            if total > MAX_SOURCE:
                raise RuntimeError("Source archive exceeds limit")
            digest.update(chunk)
            output.write(chunk)
    return digest.hexdigest()

def extract_rows(obj, lang):
    if obj.get("lang_code") != lang:
        return
    word = obj.get("word")
    if not isinstance(word, str) or not word.strip() or len(word) > 160:
        return
    normalized = key(word)
    pos = str(obj.get("pos", ""))[:80]
    for sense in obj.get("senses", []):
        glosses = sense.get("glosses") or sense.get("raw_glosses") or []
        if not isinstance(glosses, list):
            continue
        gloss = " · ".join(g.strip() for g in glosses if isinstance(g, str) and g.strip())
        if not gloss or len(gloss) > 4000:
            continue
        yield normalized, word, pos, gloss

def build(lang, source, out, upstream, source_hash, minimum_entries=1000):
    database = out / f"{lang}.sqlite"
    database.unlink(missing_ok=True)
    conn = sqlite3.connect(database)
    try:
        conn.executescript("""
            PRAGMA journal_mode=OFF;
            PRAGMA synchronous=OFF;
            PRAGMA page_size=4096;
            CREATE TABLE entries (key TEXT NOT NULL, lemma TEXT NOT NULL, pos TEXT NOT NULL, gloss TEXT NOT NULL);
            CREATE TABLE metadata (name TEXT PRIMARY KEY, value TEXT NOT NULL);
        """)
        count = raw_bytes = 0
        batch = []
        with gzip.open(source, "rb") as stream:
            for line in stream:
                raw_bytes += len(line)
                if raw_bytes > MAX_RAW or len(line) > 16 * 1024 * 1024:
                    raise RuntimeError("Expanded source exceeds limit")
                obj = json.loads(line)
                batch.extend(extract_rows(obj, lang))
                if len(batch) >= 5000:
                    conn.executemany("INSERT INTO entries VALUES (?,?,?,?)", batch)
                    count += len(batch)
                    batch.clear()
            conn.executemany("INSERT INTO entries VALUES (?,?,?,?)", batch)
            count += len(batch)
        if count < minimum_entries:
            raise RuntimeError(f"Too few native-language definitions: {count}")
        conn.execute("CREATE INDEX entries_key ON entries(key)")
        version = hashlib.sha256((source_hash + hashlib.sha256(Path(__file__).read_bytes()).hexdigest()).encode()).hexdigest()[:20]
        source_page = f"https://{lang}.wiktionary.org/"
        license_url = "https://creativecommons.org/licenses/by-sa/4.0/"
        conn.executemany("INSERT INTO metadata VALUES (?,?)", {
            "format": "1", "language": lang, "version": version,
            "source": source_page, "license": license_url,
            "upstream": upstream, "source_sha256": source_hash,
        }.items())
        conn.commit()
        assert conn.execute("PRAGMA quick_check").fetchone()[0] == "ok"
    finally:
        conn.close()
    if database.stat().st_size > MAX_DATABASE:
        raise RuntimeError("Database exceeds device storage limit")
    archive = out / f"lexicon-{lang}-{version}.sqlite.gz"
    with database.open("rb") as src, archive.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as dst:
            shutil.copyfileobj(src, dst, 1024 * 1024)
    if archive.stat().st_size > MAX_COMPRESSED:
        raise RuntimeError("Pack exceeds download limit")
    with archive.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    manifest = dict(format=1, language=lang, version=version, filename=archive.name,
                    sha256=digest, bytes=archive.stat().st_size, databaseBytes=database.stat().st_size,
                    entries=count, source=source_page, license=license_url)
    (out / f"lexicon-{lang}.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    database.unlink()
    print(f"{lang}: {count:,} definitions, {archive.stat().st_size:,} bytes")
    return manifest

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("language", choices=sorted(LANGUAGES))
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    source = args.output / "source.jsonl.gz"
    url = source_url(args.language)
    try:
        digest = download(url, source)
        build(args.language, source, args.output, url, digest)
    finally:
        source.unlink(missing_ok=True)

if __name__ == "__main__":
    main()
