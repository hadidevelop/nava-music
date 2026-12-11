import datetime
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import catalogops as co  # noqa: E402
import navacat as nc  # noqa: E402

T = co.TEHRAN


def cat():
    return {
        "version": 1, "updated": "", "serial": 5,
        "items": [
            {"id": "a-one", "title": "One", "artist": "A", "album": "", "audioUrl": "media/a-one.mp3", "coverUrl": "media/a-one.jpg", "rev": "abc1234"},
            {"id": "b-two", "title": "Two", "artist": "B", "album": "", "audioUrl": "media/b-two.m4a"},
            {"id": "s-x", "title": "خداحافظ", "artist": "محسن", "audioUrl": "https://github.com/o/r/releases/download/catalog/s-x.mp3"},
        ],
        "playlists": [], "sections": [],
    }


class SongTest(unittest.TestCase):
    def test_find_by_id_and_short(self):
        c = cat()
        self.assertEqual("a-one", co.find(c, "a-one")[0]["id"])
        self.assertEqual("b-two", co.find(c, co.short("b-two"))[0]["id"])
        self.assertEqual((None, None), co.find(c, "zzz"))
        self.assertEqual(10, len(co.short("x")))

    def test_search_folds_persian(self):
        r = co.search(cat(), "خدا", nc.norm)
        self.assertEqual(["s-x"], [s["id"] for s in r])
        self.assertEqual(["a-one"], [s["id"] for s in co.search(cat(), "one a", nc.norm)])

    def test_edit_field_raises_serial(self):
        c = co.edit_field(cat(), "a-one", "title", " New ")
        self.assertEqual("New", co.find(c, "a-one")[0]["title"])
        self.assertEqual(6, c["serial"])
        self.assertEqual("One", co.find(cat(), "a-one")[0]["title"])

    def test_year(self):
        c = co.edit_field(cat(), "a-one", "year", "۲۰۲۴")
        self.assertEqual(2024, co.find(c, "a-one")[0]["year"])
        with self.assertRaises(ValueError):
            co.edit_field(cat(), "a-one", "year", "1403")
        c = co.edit_field(c, "a-one", "year", "")
        self.assertNotIn("year", co.find(c, "a-one")[0])

    def test_title_cannot_be_empty(self):
        with self.assertRaises(ValueError):
            co.edit_field(cat(), "a-one", "title", " ")

    def test_hide_moves_out_of_items(self):
        c = co.hide(cat(), "a-one", True)
        self.assertNotIn("a-one", [s["id"] for s in c["items"]])
        self.assertEqual("hiddenItems", co.find(c, "a-one")[1])
        c = co.hide(c, "a-one", False)
        self.assertEqual("items", co.find(c, "a-one")[1])
        self.assertEqual([], co.validate(c))

    def test_schedule_and_due(self):
        now = datetime.datetime(2026, 12, 12, 10, 0, tzinfo=T)
        c = co.schedule(cat(), "b-two", now + datetime.timedelta(hours=2))
        self.assertEqual("scheduled", co.find(c, "b-two")[1])
        self.assertEqual([], co.due(c, now))
        later = now + datetime.timedelta(hours=3)
        c2, ids = co.publish_due(c, later)
        self.assertEqual(["b-two"], ids)
        s, where = co.find(c2, "b-two")
        self.assertEqual("items", where)
        self.assertNotIn("publishAt", s)

    def test_parse_time(self):
        now = datetime.datetime(2026, 12, 12, 20, 0, tzinfo=T)
        self.assertEqual(datetime.datetime(2026, 12, 20, 18, 30, tzinfo=T), co.parse_time("2026-12-20 18:30", now))
        self.assertEqual(datetime.datetime(2026, 12, 13, 9, 0, tzinfo=T), co.parse_time("09:00", now))
        self.assertEqual(datetime.datetime(2026, 12, 12, 21, 0, tzinfo=T), co.parse_time("21:00", now))
        self.assertEqual(now + datetime.timedelta(hours=2), co.parse_time("+2h", now))
        self.assertEqual(datetime.datetime(2026, 12, 20, 18, 30, tzinfo=T), co.parse_time("۲۰۲۶-۱۲-۲۰ ۱۸:۳۰", now))
        for bad in ("tomorrow", "1405-01-01"):
            with self.assertRaises(ValueError):
                co.parse_time(bad, now)

    def test_remove_cleans_lists_and_returns_files(self):
        c = cat()
        c, _ = co.add_section(c, "Top")
        c = co.toggle_member(c, "sections", c["sections"][0]["id"], "a-one")
        c = co.toggle_pin(c, "a-one")
        c = co.set_featured(c, song="a-one")
        c2, files = co.remove(c, "a-one")
        self.assertEqual(["catalog/media/a-one.mp3", "catalog/media/a-one.jpg"], files)
        self.assertIsNone(co.find(c2, "a-one")[0])
        self.assertNotIn("pinned", c2)
        for s in c2["sections"]:
            self.assertNotIn("a-one", s["items"])
        _, files = co.remove(cat(), "s-x")
        self.assertEqual([], files)

    def test_album(self):
        c = co.set_album(cat(), ["a-one", co.short("b-two")], "Best")
        self.assertEqual(["Best", "Best"], [co.find(c, x)[0]["album"] for x in ("a-one", "b-two")])

    def test_lrc_kind(self):
        self.assertEqual("synced", co.lrc_kind("[00:01.00] a\n[00:05.20] b\n"))
        self.assertEqual("plain", co.lrc_kind("line one\nline two"))
        self.assertIsNone(co.lrc_kind("  \n"))

    def test_media_and_pin(self):
        c = co.set_media(cat(), "b-two", "lyricsUrl", "media/b-two-1.lrc")
        self.assertEqual("media/b-two-1.lrc", co.find(c, "b-two")[0]["lyricsUrl"])
        c = co.pin_rev(c, "b-two", "f" * 40)
        self.assertEqual("f" * 40, co.find(c, "b-two")[0]["rev"])
        c = co.set_media(c, "b-two", "lyricsUrl", None)
        self.assertNotIn("lyricsUrl", co.find(c, "b-two")[0])


class CurationTest(unittest.TestCase):
    def test_sections_and_playlists(self):
        c, sid = co.add_section(cat(), "Top Hits")
        self.assertEqual("top-hits", sid)
        c, sid2 = co.add_section(c, "Top Hits")
        self.assertNotEqual(sid, sid2)
        c, pid = co.add_playlist(c, "آرام")
        self.assertTrue(pid.startswith("l-"))
        c = co.toggle_member(c, "playlists", pid, "a-one")
        c = co.toggle_member(c, "playlists", pid, "b-two")
        c = co.move_member(c, "playlists", pid, "b-two", -1)
        self.assertEqual(["b-two", "a-one"], co.find_list(c, "playlists", pid)["items"])
        c = co.toggle_member(c, "sections", sid, pid, "playlists")
        c = co.move_list(c, "sections", sid2, -1)
        self.assertEqual([sid2, sid], [s["id"] for s in c["sections"]])
        c = co.delete_list(c, "playlists", co.short(pid))
        self.assertEqual([], co.find_list(c, "sections", sid)["playlists"])
        self.assertEqual([], co.validate(c))
        with self.assertRaises(ValueError):
            co.add_section(cat(), "x", "grid")

    def test_reserved_ids_are_never_taken(self):
        c, sid = co.add_section(cat(), "Today")
        self.assertNotEqual("today", sid)

    def test_pin_and_featured_write_sections_for_older_apps(self):
        c, sid = co.add_section(cat(), "Mine")
        c = co.toggle_pin(c, "b-two")
        c = co.set_featured(c, song="a-one", artist="A", today=datetime.date(2026, 12, 12))
        self.assertEqual(["today", "pinned", sid], [s["id"] for s in c["sections"]])
        self.assertEqual({"songId": "a-one", "artist": "A", "date": "2026-12-12"}, c["featured"])
        c = co.toggle_pin(c, "b-two")
        c = co.set_featured(c, song="", artist="")
        self.assertEqual([sid], [s["id"] for s in c["sections"]])
        self.assertNotIn("featured", c)
        self.assertNotIn("pinned", c)

    def test_artists(self):
        c = co.set_artist(cat(), "A", "bio", "Singer")
        self.assertEqual([{"name": "A", "bio": "Singer"}], c["artists"])
        c = co.set_artist(c, "A", "bio", "")
        self.assertNotIn("artists", c)
        self.assertEqual(["A", "B", "محسن"], co.artists(cat()))

    def test_validate_catches_duplicates(self):
        c = cat()
        c["hiddenItems"] = [dict(c["items"][0])]
        self.assertTrue(co.validate(c))


if __name__ == "__main__":
    unittest.main()
