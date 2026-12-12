"""Song moods from the bot: caption parsing and the catalog field."""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import catalogops as co  # noqa: E402
import telegram_bot as tb  # noqa: E402


class MoodTest(unittest.TestCase):
    def test_caption(self):
        f = tb.parse_caption("عنوان: کیش\nmood: عاشقانه")
        self.assertEqual("عاشقانه", f["mood"])
        self.assertEqual("شاد", tb.parse_caption("حال: شاد")["mood"])
        self.assertEqual("آرام", tb.parse_caption("حال\u200cوهوا: آرام")["mood"])

    def test_keys(self):
        self.assertEqual("romantic", co.mood_key("عاشقانه"))
        self.assertEqual("energetic", co.mood_key("پر\u200cانرژی"))
        self.assertEqual("energetic", co.mood_key(" Energetic "))
        self.assertEqual("calm", co.mood_key("ارام"))
        self.assertIsNone(co.mood_key("jazz"))

    def test_set_mood(self):
        cat = {"items": [{"id": "a-b", "title": "B", "artist": "A", "audioUrl": "media/a.mp3"}]}
        out = co.set_mood(cat, "a-b", "غمگین")
        self.assertEqual("sad", out["items"][0]["mood"])
        self.assertNotIn("mood", cat["items"][0])
        with self.assertRaises(ValueError):
            co.set_mood(cat, "a-b", "jazz")

    def test_clear_mood(self):
        cat = {"items": [{"id": "a-b", "title": "B", "artist": "A", "audioUrl": "media/a.mp3", "mood": "sad"}]}
        out = co.clear_mood(cat, "a-b")
        self.assertNotIn("mood", out["items"][0])
        self.assertEqual("sad", cat["items"][0]["mood"])
        with self.assertRaises(ValueError):
            co.clear_mood(cat, "nope")


if __name__ == "__main__":
    unittest.main()
