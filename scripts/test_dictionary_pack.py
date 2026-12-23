import gzip
import hashlib
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path
from build_dictionary_pack import build, extract_rows

class PackTest(unittest.TestCase):
    def test_native_entries_and_index(self):
        with tempfile.TemporaryDirectory() as root:
            out = Path(root)
            source = out / "input.gz"
            data = [
                {"word": "Café", "lang_code": "nl", "pos": "noun", "senses": [{"glosses": ["gelegenheid om iets te drinken"]}]},
                {"word": "Café", "lang_code": "fr", "pos": "noun", "senses": [{"glosses": ["boisson"]}]},
                {"word": "lopen", "lang_code": "nl", "pos": "verb", "senses": [{"glosses": ["zich te voet verplaatsen"]}]},
            ]
            with gzip.open(source, "wt", encoding="utf-8") as f:
                for obj in data:
                    f.write(json.dumps(obj, ensure_ascii=False) + "\n")
            manifest = build("nl", source, out, "https://kaikki.org/example", "a" * 64, minimum_entries=1)
            self.assertEqual(2, manifest["entries"])
            archive = out / manifest["filename"]
            self.assertEqual(hashlib.sha256(archive.read_bytes()).hexdigest(), manifest["sha256"])
            db = out / "verify.sqlite"
            db.write_bytes(gzip.decompress(archive.read_bytes()))
            self.assertEqual(db.stat().st_size, manifest["databaseBytes"])
            with sqlite3.connect(db) as conn:
                self.assertEqual(conn.execute("SELECT gloss FROM entries WHERE key=?", ("café",)).fetchall(),
                                 [("gelegenheid om iets te drinken",)])
                self.assertIn("entries_key", conn.execute("EXPLAIN QUERY PLAN SELECT gloss FROM entries WHERE key=?", ("café",)).fetchone()[3])
                self.assertEqual(conn.execute("SELECT value FROM metadata WHERE name='version'").fetchone()[0], manifest["version"])

if __name__ == "__main__":
    unittest.main()
