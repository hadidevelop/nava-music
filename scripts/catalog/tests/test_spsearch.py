"""Spotify search in the bot: query parsing, answer parsing and the text
and buttons the bot sends (no network)."""
import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import spsearch as ss  # noqa: E402

TID = "4u7EnebtmKWzUH433cf5Qv"
ANSWER = {"tracks": {"items": [
    {"id": TID, "name": "Bohemian Rhapsody", "duration_ms": 354320,
     "artists": [{"name": "Queen"}],
     "album": {"name": "A Night At The Opera", "release_date": "1975-11-21",
               "images": [{"url": "https://i.scdn.co/image/small", "width": 64}, {"url": "https://i.scdn.co/image/big", "width": 640}]}},
    {"id": "short", "name": "Broken id"},
    {"id": "0e7ipj03S05BNilyu5bRzt", "name": "rockstar", "artists": [{"name": "Post Malone"}, {"name": "21 Savage"}],
     "album": {"name": "beerbongs & bentleys", "release_date": "2018"}},
]}}


class QueryTest(unittest.TestCase):
    def test_command_and_plain_text(self):
        self.assertEqual("ابی کیش", ss.query_of("/search ابی کیش"))
        self.assertEqual("ebi kish", ss.query_of("/search@AvikoBot   ebi   kish "))
        self.assertEqual("شادمهر", ss.query_of("شادمهر"))
        self.assertIsNone(ss.query_of("/search"))
        self.assertIsNone(ss.query_of("/admin"))
        self.assertIsNone(ss.query_of("https://open.spotify.com/track/" + TID))
        self.assertIsNone(ss.query_of("look https://example.com"))
        self.assertIsNone(ss.query_of("   "))
        self.assertEqual(ss.MAX_QUERY, len(ss.query_of("a" * 300)))


class ParseTest(unittest.TestCase):
    def test_results(self):
        r = ss.parse_results(json.dumps(ANSWER))
        self.assertEqual([TID, "0e7ipj03S05BNilyu5bRzt"], [x["id"] for x in r])
        self.assertEqual(1975, r[0]["year"])
        self.assertEqual("https://i.scdn.co/image/big", r[0]["cover_url"])
        self.assertEqual(["Post Malone", "21 Savage"], r[1]["artists"])
        self.assertEqual(2018, r[1]["year"])
        self.assertEqual([], ss.parse_results(b"not json"))
        self.assertEqual([], ss.parse_results(json.dumps({"error": 1})))


class FormatTest(unittest.TestCase):
    def setUp(self):
        self.r = ss.parse_results(json.dumps(ANSWER))

    def test_buttons(self):
        rows = ss.results_rows(self.r)
        self.assertEqual("Bohemian Rhapsody - Queen (1975)", rows[0][0][0])
        self.assertEqual("ssp:" + TID, rows[0][0][1])
        self.assertEqual(("لغو", "ssn"), rows[-1][0])
        for row in rows:
            for _, data in row:
                self.assertLessEqual(len(data.encode()), 64)
        self.assertEqual([[("تأیید", "ssy:" + TID), ("لغو", "ssn")]], ss.confirm_rows(TID))

    def test_long_label_is_cut(self):
        long = dict(self.r[0], title="x" * 100)
        self.assertEqual(60, len(ss.label(long)))

    def test_texts(self):
        t = ss.results_text("queen", self.r)
        self.assertIn("1. Bohemian Rhapsody - Queen", t)
        self.assertIn("A Night At The Opera · 1975", t)
        self.assertIn("پیدا نشد", ss.results_text("zzz", []))
        c = ss.confirm_text(self.r[0])
        self.assertIn("مدت: 5:54", c)
        self.assertIn("سال: 1975", c)

    def test_search_without_keys(self):
        old = {k: os.environ.pop(k, None) for k in ("SPOTIFY_CLIENT_ID", "SPOTIFY_CLIENT_SECRET")}
        try:
            results, problem = ss.search("x")
            self.assertEqual([], results)
            self.assertIn("SPOTIFY_CLIENT_ID", problem)
        finally:
            for k, v in old.items():
                if v is not None:
                    os.environ[k] = v

    def test_search_with_keys(self):
        calls = []

        def fake(url, data=None, headers=None):
            calls.append(url)
            if "api/token" in url:
                return 200, json.dumps({"access_token": "t", "expires_in": 3600}).encode()
            self.assertEqual("Bearer t", headers["Authorization"])
            return 200, json.dumps(ANSWER).encode()
        os.environ["SPOTIFY_CLIENT_ID"], os.environ["SPOTIFY_CLIENT_SECRET"] = "id", "secret"
        old, ss.HTTP = ss.HTTP, fake
        ss._token.update(value=None, until=0)
        try:
            results, problem = ss.search("queen")
            self.assertIsNone(problem)
            self.assertEqual(2, len(results))
            self.assertIn("type=track", calls[-1])
        finally:
            ss.HTTP = old
            ss._token.update(value=None, until=0)
            del os.environ["SPOTIFY_CLIENT_ID"], os.environ["SPOTIFY_CLIENT_SECRET"]


if __name__ == "__main__":
    unittest.main()


class ForbiddenTest(unittest.TestCase):
    """403 (the Spotify app owner has no Premium): a clear reply, no results."""
    def setUp(self):
        self._http, self._cfg = ss.HTTP, ss.configured
        ss._token["value"] = None

    def tearDown(self):
        ss.HTTP, ss.configured = self._http, self._cfg
        ss._token["value"] = None

    def test_premium_needed(self):
        def fake(url, data=None, headers=None):
            if "accounts.spotify.com" in url:
                return 200, json.dumps({"access_token": "t", "expires_in": 3600}).encode()
            return 403, b'{"error":{"status":403,"message":"Active premium subscription required for the owner of the app"}}'
        ss.HTTP = fake
        ss.configured = lambda: True
        from unittest import mock
        with mock.patch.dict(os.environ, {"SPOTIFY_CLIENT_ID": "test-id", "SPOTIFY_CLIENT_SECRET": "test-secret"}):
            results, problem = ss.search("ebi kish")
        self.assertEqual([], results)
        self.assertEqual(ss.PREMIUM_NEEDED, problem)
