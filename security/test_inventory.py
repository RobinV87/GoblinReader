import unittest
from inventory import build, summarize


def module(group, name, version="1"):
    return {"group": group, "name": name, "version": version}


class InventoryTest(unittest.TestCase):
    def test_deduplicates(self):
        row = module("example", "sample")
        self.assertEqual(1, len(build([row, row], False)["components"]))

    def test_empty_and_wrong_variant_rejected(self):
        with self.assertRaises(ValueError):
            build([], False)
        with self.assertRaises(ValueError):
            build([module("example", "sample")], True)
        with self.assertRaises(ValueError):
            build([module("com.goblinengine", "goblinengine-core")], False)

    def test_engine_requires_both_artifacts(self):
        rows = [module("com.goblinengine", "goblinengine-core"),
                module("com.goblinengine", "goblinengine-android")]
        self.assertEqual(2, len(build(rows, True)["components"]))
        with self.assertRaises(ValueError):
            build(rows[:1], True)

    def test_summary_counts_affected_packages(self):
        self.assertEqual(0, summarize({"results": []}))
        self.assertEqual(1, summarize({"results": [{"packages": [{
            "package": {"name": "sample", "version": "1", "ecosystem": "Maven"},
            "vulnerabilities": [{"id": "TEST-1"}]}]}]}))


if __name__ == "__main__":
    unittest.main()
