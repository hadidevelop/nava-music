"""Spotify link import: parsing saved Spotify pages, LRCLIB matching and the
three bot flows, all against fixtures (no network)."""
import json
import os
import shutil
import subprocess
import sys
import time
import unittest
import wave

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
sys.path.insert(0, HERE)
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import catalogops as co  # noqa: E402
import lyrics as ly  # noqa: E402
import spotify as sp  # noqa: E402
import spotimport as si  # noqa: E402
import telegram_bot as tb  # noqa: E402
import tg  # noqa: E402
import test_admin as ta  # noqa: E402

FIX = os.path.join(HERE, "fixtures", "spotify")
BOHEMIAN = "4u7EnebtmKWzUH433cf5Qv"
ROCKSTAR = "0e7ipj03S05BNilyu5bRzt"
SICKO = "2xLMifQCjDGFmkHkpNLD9h"
OPERA = "1GbtB4zTqAsyfZEsm1RZfx"
JPEG = b"\xff\xd8\xff\xe0" + b"\x00" * 4000


def fixture(name):
    with open(os.path.join(FIX, name), "rb") as f:
        return f.read()


class FakeWeb:
    """Answers Spotify, LRCLIB, Deezer and image urls from fixtures."""

    def __init__(self, pages=None, lrclib=True):
        self.pages = {
            f"https://open.spotify.com/track/{BOHEMIAN}": fixture("track_bohemian.html"),
            f"https://open.spotify.com/embed/track/{BOHEMIAN}": fixture("embed_bohemian.html"),
            f"https://open.spotify.com/track/{ROCKSTAR}": fixture("track_rockstar.html"),
            f"https://open.spotify.com/track/{SICKO}": fixture("track_sicko.html"),
            f"https://open.spotify.com/embed/track/{SICKO}": fixture("embed_sicko.html"),
            f"https://open.spotify.com/album/{OPERA}": fixture("album_opera.html"),
            "https://open.spotify.com/oembed": fixture("oembed_bohemian.json"),
        }
        if lrclib:
            self.pages["https://lrclib.net/api/get"] = fixture("lrclib_get_bohemian.json")
            self.pages["https://lrclib.net/api/search"] = fixture("lrclib_search_bohemian.json")
        self.pages.update(pages or {})
        self.asked = []

    def __call__(self, url, headers=None):
        self.asked.append(url)
        if url.startswith("https://i.scdn.co/") or url.startswith("https://image-cdn"):
            return 200, url, JPEG
        if url.startswith("https://api.deezer.com/"):
            return 404, url, b""
        if url.startswith("https://spotify.link/abc"):
            return 200, f"https://open.spotify.com/track/{BOHEMIAN}?si=x", b"<html></html>"
        key = url.split("?", 1)[0]
        body = self.pages.get(key)
        if body is None:
            return 404, url, b""
        if isinstance(body, tuple):
            return body
        return 200, url, body


class ParseTest(unittest.TestCase):
    def setUp(self):
        self.saved = sp.HTTP
        self.web = FakeWeb()
        sp.HTTP = self.web

    def tearDown(self):
        sp.HTTP = self.saved

    def test_links(self):
        self.assertEqual(("track", BOHEMIAN), sp.find_link(f"look https://open.spotify.com/intl-de/track/{BOHEMIAN}?si=abc"))
        self.assertEqual(("track", BOHEMIAN), sp.find_link(f"spotify:track:{BOHEMIAN}"))
        self.assertEqual(("album", OPERA), sp.find_link(f"open.spotify.com/album/{OPERA}"))
        self.assertEqual(("short", "https://spotify.link/abc"), sp.find_link("https://spotify.link/abc"))
        self.assertEqual(("track", BOHEMIAN), sp.resolve(("short", "https://spotify.link/abc")))
        self.assertIsNone(sp.find_link("https://example.com/track/x"))

    def test_track_page(self):
        info = sp.parse_track_page(fixture("track_bohemian.html").decode())
        self.assertEqual("Bohemian Rhapsody - Remastered 2011", info["title"])
        self.assertEqual(["Queen"], info["artists"])
        self.assertEqual("A Night At The Opera (2011 Remaster)", info["album"])
        self.assertEqual("1975-11-21", info["release_date"])
        self.assertEqual(11, info["track_number"])
        self.assertEqual(354320, info["duration_ms"])
        self.assertFalse(info["explicit"])
        self.assertIn("ab67616d0000b273e319baafd16e84f0408af2a0", info["cover_url"])

    def test_all_artists_and_explicit(self):
        info = sp.parse_track_page(fixture("track_rockstar.html").decode())
        self.assertEqual(["Post Malone", "21 Savage"], info["artists"])
        self.assertTrue(info["explicit"])
        self.assertEqual("Post Malone & 21 Savage", sp.artist_text(info["artists"]))
        self.assertEqual("A, B & C", sp.artist_text(["A", "B", "C"]))

    def test_meta_only_page(self):
        info = sp.parse_track_page(fixture("track_bohemian_metaonly.html").decode())
        self.assertEqual("Bohemian Rhapsody - Remastered 2011", info["title"])
        self.assertEqual(["Queen"], info["artists"])
        self.assertEqual("A Night At The Opera (2011 Remaster)", info["album"])
        self.assertEqual(354000, info["duration_ms"])
        self.assertEqual(11, info["track_number"])
        self.assertNotIn("explicit", info)

    def test_embed_page(self):
        info = sp.parse_embed(fixture("embed_sicko.html").decode())
        self.assertEqual("SICKO MODE", info["title"])
        self.assertTrue(info["explicit"])
        self.assertEqual("2018-08-03", info["release_date"])
        self.assertIn("ab67616d0000b273", info["cover_url"])

    def test_full_cover(self):
        self.assertEqual("https://i.scdn.co/image/ab67616d000082c1e319baafd16e84f0408af2a0",
                         sp.full_cover("https://image-cdn-ak.spotifycdn.com/image/ab67616d00001e02e319baafd16e84f0408af2a0"))

    def test_merged_track(self):
        info = sp.track(BOHEMIAN)
        self.assertEqual([], info["failed"])
        self.assertEqual(["isrc"], info["missing"])
        self.assertEqual(1975, info["year"])
        self.assertTrue(info["cover_full_url"].startswith(sp.FULL_IMAGE))

    def test_page_gone_falls_back_to_embed_and_oembed(self):
        self.web.pages[f"https://open.spotify.com/track/{BOHEMIAN}"] = (500, "", b"")
        info = sp.track(BOHEMIAN)
        self.assertEqual("Bohemian Rhapsody - Remastered 2011", info["title"])
        self.assertEqual(["Queen"], info["artists"])
        self.assertIn("صفحهٔ آهنگ", info["failed"])
        self.assertIn("album", info["missing"])
        self.assertIn("track_number", info["missing"])
        text = si.preview(info, None)
        self.assertIn("خوانده نشد: آلبوم", text)

    def test_all_sources_gone(self):
        for k in list(self.web.pages):
            self.web.pages[k] = (500, "", b"")
        kind, why, _ = si.read(f"https://open.spotify.com/track/{BOHEMIAN}")
        self.assertIsNone(kind)
        self.assertIn("خوانده نشد", why)

    def test_album(self):
        a = sp.album(OPERA)
        self.assertEqual("A Night At The Opera (2011 Remaster)", a["album"])
        self.assertEqual(12, len(a["tracks"]))
        self.assertEqual(11, a["tracks"][10]["track_number"])
        t = si.match_album_track(a, [], ["Bohemian Rhapsody"])
        self.assertEqual(BOHEMIAN, t["id"])
        self.assertIsNone(si.match_album_track(a, [], ["Something Else"]))
        self.assertEqual(a["tracks"][2]["id"], si.match_album_track(a, [], [], number="3")["id"])


class LyricsTest(unittest.TestCase):
    INFO = {"title": "Bohemian Rhapsody - Remastered 2011", "artists": ["Queen"],
            "album": "A Night At The Opera (2011 Remaster)", "duration_ms": 354320}

    def setUp(self):
        self.saved = sp.HTTP

    def tearDown(self):
        sp.HTTP = self.saved

    def row(self, **kw):
        r = {"id": 1, "trackName": "Bohemian Rhapsody", "artistName": "Queen", "albumName": "A Night at the Opera",
             "duration": 355.0, "instrumental": False, "plainLyrics": "a\nb", "syncedLyrics": "[00:01.00] a\n[00:02.00] b"}
        r.update(kw)
        return r

    def test_synced_from_fixture(self):
        sp.HTTP = FakeWeb()
        got = ly.find(self.INFO)
        self.assertEqual("synced", got["kind"])
        self.assertEqual(1026706, got["id"])
        self.assertEqual(["Lyric line 1", "Lyric line 2"], ly.first_lines(got["text"], 2))

    def test_rejects_other_versions_and_durations(self):
        self.assertTrue(ly.same_song(self.INFO, self.row()))
        self.assertFalse(ly.same_song(self.INFO, self.row(trackName="Bohemian Rhapsody (Remix)")))
        self.assertFalse(ly.same_song(self.INFO, self.row(trackName="Bohemian Rhapsody - Live at Wembley")))
        self.assertFalse(ly.same_song(self.INFO, self.row(albumName="Live Killers")))
        self.assertFalse(ly.same_song(self.INFO, self.row(duration=357.0)))
        self.assertFalse(ly.same_song(self.INFO, self.row(artistName="Panic! at the Disco")))
        self.assertFalse(ly.same_song(self.INFO, self.row(trackName="Bohemian Rhapsody Part 2")))
        live = dict(self.INFO, title="Bohemian Rhapsody - Live Aid")
        self.assertFalse(ly.same_song(live, self.row()))

    def test_no_confident_match(self):
        rows = [self.row(trackName="Bohemian Rhapsody (Remix)"), self.row(duration=340.0), self.row(albumName="Live at the Rainbow '74")]
        sp.HTTP = FakeWeb({"https://lrclib.net/api/get": (404, "", b""),
                           "https://lrclib.net/api/search": json.dumps(rows).encode()})
        got = ly.find(self.INFO)
        self.assertIsNone(got["kind"])
        self.assertIn("پیدا نشد", got["why"])

    def test_plain_when_no_synced(self):
        rows = [self.row(syncedLyrics=None)]
        sp.HTTP = FakeWeb({"https://lrclib.net/api/get": (404, "", b""),
                           "https://lrclib.net/api/search": json.dumps(rows).encode()})
        self.assertEqual("plain", ly.find(self.INFO)["kind"])

    def test_prefers_synced(self):
        rows = [self.row(id=5, syncedLyrics=""), self.row(id=6, albumName="Greatest Hits")]
        sp.HTTP = FakeWeb({"https://lrclib.net/api/get": (404, "", b""),
                           "https://lrclib.net/api/search": json.dumps(rows).encode()})
        got = ly.find(self.INFO)
        self.assertEqual(("synced", 6), (got["kind"], got["id"]))


def make_wav(path, seconds=2):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(8000)
        w.writeframes(b"\x00\x00" * 8000 * seconds)


class FlowTest(unittest.TestCase):
    setUp_admin = ta.AdminTest.setUp
    tearDown_admin = ta.AdminTest.tearDown
    origin_json = ta.AdminTest.origin_json
    press = ta.AdminTest.press
    command = ta.AdminTest.command
    answer = ta.AdminTest.answer

    def setUp(self):
        self.setUp_admin()
        self.photos = []
        self.web = FakeWeb()
        more = [(sp, "HTTP", self.web), (si, "PATH", os.path.join(self.work, "bot", "spotify-drafts.json")),
                (tg, "send_photo", lambda chat, url, caption="": self.photos.append(url)),
                (tb, "ROOT", self.work), (tb, "HOST", "repo"), (tb, "TOKEN", "123:test-token"), (tb, "ALLOWED", {ta.OWNER}),
                (tb, "purge", lambda: None), (tb, "download", self.fake_download), (tb, "reply", self.fake_reply),
                (tb.gh, "audit", lambda line: self.audit.append(line))]
        for mod, name, val in more:
            self.saved[(mod, name)] = getattr(mod, name)
            setattr(mod, name, val)
        self.env_root = os.environ.get("NAVA_ROOT")
        os.environ["NAVA_ROOT"] = self.work
        self.wav = os.path.join(self.tmp, "song.wav")
        make_wav(self.wav)
        self.replies = []

    def tearDown(self):
        if self.env_root is None:
            os.environ.pop("NAVA_ROOT", None)
        else:
            os.environ["NAVA_ROOT"] = self.env_root
        self.tearDown_admin()

    def fake_download(self, file_id, dest):
        shutil.copyfile(self.wav, dest)

    def fake_reply(self, chat, mid, text):
        self.replies.append(text)

    def texts(self):
        return [o[2] for o in self.tg.out] + self.replies

    def audio(self, caption=None, reply_ref=None, title="Bohemian Rhapsody"):
        msg = {"message_id": 30, "chat": {"id": ta.OWNER}, "from": {"id": ta.OWNER},
               "audio": {"file_id": "f1", "file_name": "song.wav", "title": title, "performer": "Q", "file_size": 1000}}
        if caption:
            msg["caption"] = caption
        if reply_ref:
            msg["reply_to_message"] = {"from": {"id": 777}, "text": f"draft\n\n#ref {reply_ref}"}
        return tb.handle(msg, 777)

    def text(self, text):
        msg = {"message_id": 31, "chat": {"id": ta.OWNER}, "from": {"id": ta.OWNER}, "text": text}
        return tb.handle(msg, 777)

    def song(self, sid):
        return co.find(self.origin_json("catalog/catalog.json"), sid)[0]

    def git_files(self):
        return subprocess.run(["git", "--git-dir", self.origin, "ls-tree", "-r", "--name-only", "main"],
                              capture_output=True, text=True).stdout

    # (a) a published song: reply with a link, preview, Apply, then /undo
    def test_import_into_published_song(self):
        k = co.short("b-two")
        self.answer(f"sp.{k}", f"https://open.spotify.com/track/{BOHEMIAN}?si=1")
        self.assertTrue(self.photos)
        prev = self.tg.last()[2]
        self.assertIn("متن آهنگ: همگام با آهنگ", prev)
        self.assertIn("Lyric line 1", prev)
        self.assertIn(f"spy:{k}:{BOHEMIAN}:ff", self.tg.buttons())
        self.assertIn(f"spf:{k}:{BOHEMIAN}:ff", self.tg.buttons())
        self.press(f"spy:{k}:{BOHEMIAN}:ff")
        s = self.song("b-two")
        self.assertEqual("Bohemian Rhapsody - Remastered 2011", s["title"])
        self.assertEqual("Queen", s["artist"])
        self.assertEqual(1975, s["year"])
        self.assertEqual(f"https://open.spotify.com/track/{BOHEMIAN}", s["spotifyUrl"])
        self.assertEqual(11, s["trackNumber"])
        self.assertTrue(s["lyricsSynced"])
        self.assertTrue(s["coverUrl"].startswith("media/b-two-") and s["coverUrl"].endswith(".jpg"))
        self.assertIn(s["coverUrl"], self.git_files())
        self.assertTrue(any("Spotify import" in a for a in self.audit))
        self.assertIn("کاور: از اسپاتیفای", self.tg.last()[2])
        self.command("/undo")
        cid = [b for b in self.tg.buttons() if b.startswith("uny:")][0]
        self.press(cid)
        s = self.song("b-two")
        self.assertEqual("Two", s["title"])
        self.assertNotIn("coverUrl", s)

    def test_choose_fields(self):
        k = co.short("a-one")
        self.press(f"spq:{k}")
        self.assertIn(f"#ref sp.{k}", self.tg.last()[2])
        self.press(f"spf:{k}:{BOHEMIAN}:ff")
        btn = [b for b in self.tg.buttons() if b.startswith("spf:")]
        self.assertEqual(8, len(btn))
        # keep only lyrics (bit 6)
        self.press(f"spy:{k}:{BOHEMIAN}:{1 << 6:02x}")
        s = self.song("a-one")
        self.assertEqual("One", s["title"])
        self.assertEqual("media/a-one.jpg", s["coverUrl"])
        self.assertTrue(s["lyricsUrl"].endswith(".lrc"))
        self.assertNotIn("spotifyUrl", s)

    # (b) a link alone makes a draft; the next audio is published with it
    def test_link_then_audio(self):
        self.text(f"https://open.spotify.com/track/{BOHEMIAN}")
        drafts = self.origin_json("bot/spotify-drafts.json")["drafts"]
        self.assertEqual(1, len(drafts))
        did = list(drafts)[0]
        self.assertNotIn(str(ta.OWNER), json.dumps(drafts))
        self.assertTrue(any("حالا فایل صوتی" in t and f"#ref spd.{did}" in t for t in self.texts()))
        self.assertTrue(self.audio(title="Some Other Tag"))
        cat = self.origin_json("catalog/catalog.json")
        s = [x for x in cat["items"] if x.get("spotifyUrl")][0]
        self.assertEqual("Bohemian Rhapsody - Remastered 2011", s["title"])
        self.assertEqual("Queen", s["artist"])
        self.assertEqual("A Night At The Opera (2011 Remaster)", s["album"])
        self.assertTrue(s["lyricsSynced"])
        self.assertTrue(s["coverUrl"].startswith("media/"))
        last = self.tg.last()[2]
        self.assertIn("کاور: از اسپاتیفای", last)
        self.assertIn("متن آهنگ: همگام", last)
        self.assertIn("هشدار: مدت فایل", last)
        self.assertEqual({}, self.origin_json("bot/spotify-drafts.json")["drafts"])
        self.assertTrue(any("published" in a for a in self.audit))

    def test_audio_reply_to_expired_draft(self):
        d = si.load_drafts()
        d, did = si.add_draft(d, "k", "track", {"title": "x"}, now=time.time() - 25 * 3600)
        si.save_drafts(d)
        self.assertEqual({}, si.load_drafts()["drafts"])
        self.assertFalse(self.audio(reply_ref=f"spd.{did}"))
        self.assertIn("دیگر نیست", self.replies[-1])

    # (c) audio with the link in its caption
    def test_audio_with_link_in_caption(self):
        self.assertTrue(self.audio(caption=f"https://open.spotify.com/track/{SICKO}\nسبک: Rap"))
        cat = self.origin_json("catalog/catalog.json")
        s = [x for x in cat["items"] if x.get("spotifyUrl")][0]
        self.assertEqual("SICKO MODE", s["title"])
        self.assertEqual("Travis Scott", s["artist"])
        self.assertEqual("Rap", s["genre"])
        self.assertTrue(s["explicit"])
        self.assertIn("متن آهنگ: پیدا نشد", self.tg.last()[2])
        self.assertNotIn("bot/spotify-drafts.json", self.git_files())

    def test_album_link_draft(self):
        self.text(f"https://open.spotify.com/album/{OPERA}")
        drafts = self.origin_json("bot/spotify-drafts.json")["drafts"]
        did = list(drafts)[0]
        self.assertEqual("album", drafts[did]["kind"])
        self.assertFalse(self.audio(title="Not On This Album"))
        self.assertIn("شماره", self.replies[-1])
        self.assertTrue(self.audio(title="Bohemian Rhapsody"))
        drafts = self.origin_json("bot/spotify-drafts.json")["drafts"]
        self.assertEqual([BOHEMIAN], drafts[did]["used"])


if __name__ == "__main__":
    unittest.main()
