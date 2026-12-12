import datetime
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import appconfig as ac  # noqa: E402

UTC = datetime.timezone.utc


def ok():
    c = ac.default()
    c["serial"] = 3
    return c


class ValidateTest(unittest.TestCase):
    def test_default_is_valid(self):
        self.assertEqual([], ac.validate(ok()))

    def test_repo_file_is_valid(self):
        here = os.path.dirname(os.path.abspath(__file__))
        path = os.path.join(here, "..", "..", "..", "catalog", "app-config.json")
        with open(path, encoding="utf-8") as f:
            self.assertEqual([], ac.validate(json.load(f)))

    def test_schema_and_serial(self):
        c = ok()
        c["schema"] = 2
        c["serial"] = "1"
        errs = ac.validate(c)
        self.assertTrue(any("schema" in e for e in errs))
        self.assertTrue(any("serial" in e for e in errs))

    def test_apk_url_must_be_a_release_of_this_repo(self):
        c = ok()
        c["update"] = {"latestVersionCode": 140, "latestVersionName": "1.4.0", "minVersionCode": 0,
                       "apkUrl": "https://example.com/nava.apk"}
        self.assertTrue(any("apkUrl" in e for e in ac.validate(c)))
        c["update"]["apkUrl"] = ac.APK_PREFIX + "v1.4.0/NavaMusic-1.4.0-universal-release.apk"
        self.assertEqual([], ac.validate(c))

    def test_version_without_apk_is_refused(self):
        c = ok()
        c["update"]["minVersionCode"] = 5
        c["update"]["latestVersionCode"] = 5
        self.assertTrue(any("apkUrl" in e for e in ac.validate(c)))

    def test_min_above_latest(self):
        c = ok()
        c["update"] = {"latestVersionCode": 3, "minVersionCode": 4, "apkUrl": ac.APK_PREFIX + "v1/a.apk"}
        self.assertTrue(any("above" in e for e in ac.validate(c)))

    def test_flags_must_be_bool(self):
        c = ok()
        c["flags"] = {"lyrics": "no"}
        self.assertTrue(ac.validate(c))
        c["flags"] = {"bad name!": True}
        self.assertTrue(ac.validate(c))
        c["flags"] = {"lyrics": False, "future.flag": True}
        self.assertEqual([], ac.validate(c))

    def test_defaults(self):
        c = ok()
        c["defaults"] = {"theme": "LIGHT", "crossfadeSec": 4, "haptics": False}
        self.assertEqual([], ac.validate(c))
        for bad in ({"theme": "PINK"}, {"crossfadeSec": 99}, {"haptics": 1}, {"unknown": 1}):
            c["defaults"] = bad
            self.assertTrue(ac.validate(c), bad)

    def test_github_mirrors_cannot_be_disabled(self):
        c = ok()
        c["mirrors"] = {"order": ["gcore", "cdn"], "disabled": ["fastly"]}
        self.assertEqual([], ac.validate(c))
        c["mirrors"]["disabled"] = ["raw"]
        self.assertTrue(ac.validate(c))
        c["mirrors"] = {"order": ["cdn", "cdn"], "disabled": []}
        self.assertTrue(ac.validate(c))
        c["mirrors"] = {"order": ["evil.example"], "disabled": []}
        self.assertTrue(ac.validate(c))

    def test_messages(self):
        c = ok()
        c["messages"] = [{"id": "m1", "kind": "banner", "title": "سلام", "link": "https://t.me/x",
                          "start": "2026-12-20T18:00+03:30", "end": "2026-12-27T18:00+03:30"}]
        self.assertEqual([], ac.validate(c))
        bad = [
            {"id": "m1", "kind": "toast", "title": "x"},
            {"id": "m1", "kind": "banner"},
            {"id": "m1", "kind": "banner", "title": "x", "link": "javascript:alert(1)"},
            {"id": "m1", "kind": "banner", "title": "x", "start": "tomorrow"},
            {"id": "", "kind": "banner", "title": "x"},
        ]
        for m in bad:
            c["messages"] = [m]
            self.assertTrue(ac.validate(c), m)
        c["messages"] = [{"id": "a", "kind": "popup", "body": "x"}, {"id": "a", "kind": "popup", "body": "y"}]
        self.assertTrue(ac.validate(c))

    def test_home_order(self):
        c = ok()
        c["home"] = {"order": ["mix", "featured"]}
        self.assertEqual([], ac.validate(c))
        self.assertEqual(["mix", "featured", "pinned", "most", "added", "shelves"], ac.home_order(c))
        c["home"] = {"order": ["mix", "nope"]}
        self.assertTrue(ac.validate(c))


class ChangeTest(unittest.TestCase):
    def test_save_raises_serial_and_refuses_bad(self):
        d = tempfile.mkdtemp()
        p = os.path.join(d, "app-config.json")
        out = ac.save(ok(), p)
        self.assertEqual(4, out["serial"])
        self.assertEqual(4, ac.load(p)["serial"])
        bad = ok()
        bad["flags"] = {"x": "y"}
        with self.assertRaises(ValueError):
            ac.save(bad, p)
        self.assertEqual(4, ac.load(p)["serial"])

    def test_load_missing_gives_default(self):
        self.assertEqual(ac.default(), ac.load(os.path.join(tempfile.mkdtemp(), "none.json")))

    def test_flags(self):
        c = ac.set_flag(ok(), "lyrics", False)
        self.assertFalse(ac.flag(c, "lyrics"))
        self.assertTrue(ac.flag(c, "downloads"))
        with self.assertRaises(ValueError):
            ac.set_flag(ok(), "a b", True)

    def test_parse_default(self):
        self.assertTrue(ac.parse_default("haptics", "روشن"))
        self.assertFalse(ac.parse_default("haptics", "off"))
        self.assertEqual("LIGHT", ac.parse_default("theme", "light"))
        self.assertEqual(6, ac.parse_default("crossfadeSec", "۶"))
        with self.assertRaises(ValueError):
            ac.parse_default("crossfadeSec", "50")

    def test_move_and_toggle(self):
        self.assertEqual(["b", "a", "c"], ac.move(["a", "b", "c"], "b", -1))
        self.assertEqual(["a", "b", "c"], ac.move(["a", "b", "c"], "a", -1))
        c = ac.toggle_in(ok(), "mirrors", "disabled", "gcore", ac.MIRRORS)
        self.assertEqual(["gcore"], c["mirrors"]["disabled"])
        c = ac.toggle_in(c, "mirrors", "disabled", "gcore", ac.MIRRORS)
        self.assertEqual([], c["mirrors"]["disabled"])
        with self.assertRaises(ValueError):
            ac.toggle_in(ok(), "mirrors", "disabled", "elsewhere", ac.MIRRORS)

    def test_active_messages(self):
        c = ok()
        c["messages"] = [
            {"id": "now", "kind": "banner", "title": "a"},
            {"id": "later", "kind": "banner", "title": "b", "start": "2030-01-01T00:00Z"},
            {"id": "gone", "kind": "banner", "title": "c", "end": "2020-01-01T00:00Z"},
            {"id": "new", "kind": "popup", "title": "d", "minVersionCode": 200},
        ]
        now = datetime.datetime(2026, 12, 12, tzinfo=UTC)
        self.assertEqual(["now"], [m["id"] for m in ac.active_messages(c, now, 140)])
        self.assertEqual(["now", "new"], [m["id"] for m in ac.active_messages(c, now, 200)])

    def test_update_state(self):
        c = ok()
        c["update"] = {"latestVersionCode": 140, "minVersionCode": 130, "apkUrl": ac.APK_PREFIX + "v1.4.0/a.apk"}
        self.assertEqual("forced", ac.update_state(c, 120))
        self.assertEqual("soft", ac.update_state(c, 135))
        self.assertEqual("none", ac.update_state(c, 140))
        c["update"]["apkUrl"] = ""
        self.assertEqual("none", ac.update_state(c, 1))


if __name__ == "__main__":
    unittest.main()
