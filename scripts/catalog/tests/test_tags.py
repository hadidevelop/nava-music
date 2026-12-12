"""Mix hashtags from the bot caption: parsing, stripping, the catalog field."""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import catalogops as co  # noqa: E402
import telegram_bot as tb  # noqa: E402


class TagsTest(unittest.TestCase):
    def test_persian_latin_and_underscores(self):
        self.assertEqual(["شاد", "میکس رانندگی", "Road Trip"], co.hashtags("#شاد #میکس_رانندگی\n#Road_Trip"))
        # Each once, whatever the case or the yeh/kaf spelling.
        self.assertEqual(["شاد", "Chill"], co.hashtags("#شاد #Chill #chill #شاد"))
        self.assertEqual(["پاییز"], co.hashtags("#پاييز #پاییز"))
        # A lone # or one followed by a space is not a tag.
        self.assertEqual([], co.hashtags("# نه #  ___"))
        self.assertEqual(["نیم‌فاصله"], co.hashtags("#نیم\u200cفاصله"))

    def test_caption_fields_never_hold_hashtags(self):
        f = tb.parse_caption("عنوان: کیش #شاد\nخواننده: ابی\n#میکس_رانندگی")
        self.assertEqual("کیش", f["title"])
        self.assertEqual("ابی", f["artist"])
        self.assertEqual(["شاد", "میکس رانندگی"], f["tags"])
        self.assertNotIn("tags", tb.parse_caption("عنوان: کیش"))
        # A caption of hashtags only.
        self.assertEqual({"tags": ["آرام"]}, tb.parse_caption("#آرام"))

    def test_strip(self):
        self.assertEqual("Gole Sang", co.strip_hashtags("Gole Sang #شاد #x_y"))

    def test_set_tags(self):
        cat = {"items": [{"id": "a-b", "title": "B", "artist": "A", "audioUrl": "media/a.mp3"}]}
        out = co.set_tags(cat, "a-b", ["شاد", "میکس رانندگی", "شاد"])
        self.assertEqual(["شاد", "میکس رانندگی"], out["items"][0]["tags"])
        self.assertNotIn("tags", cat["items"][0])
        self.assertNotIn("tags", co.set_tags(out, "a-b", [])["items"][0])
        self.assertEqual([], co.validate(out))
        with self.assertRaises(ValueError):
            co.set_tags(cat, "nope", ["x"])

    def test_admin_edit_for_songs_already_published(self):
        cat = {"serial": 1, "items": [{"id": "a-b", "title": "B", "artist": "A", "audioUrl": "media/a.mp3"}]}
        out = co.edit_field(cat, "a-b", "tags", "#شاد #میکس_رانندگی")
        self.assertEqual(["شاد", "میکس رانندگی"], out["items"][0]["tags"])
        self.assertEqual(2, out["serial"])
        out = co.edit_field(out, "a-b", "tags", "آرام، میکس شب")
        self.assertEqual(["آرام", "میکس شب"], out["items"][0]["tags"])
        self.assertNotIn("tags", co.edit_field(out, "a-b", "tags", "")["items"][0])

    def test_old_entries_without_tags_still_valid(self):
        cat = {"items": [{"id": "a", "title": "T", "audioUrl": "media/a.mp3"}]}
        self.assertEqual([], co.validate(cat))


if __name__ == "__main__":
    unittest.main()
