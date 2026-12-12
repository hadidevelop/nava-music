"""The simple admin panel: Jalali dates and Tehran time in the picker, and
the button flows (no typed formats, Back and Cancel everywhere, a summary
before saving)."""
import datetime
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
sys.path.insert(0, HERE)
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import admin  # noqa: E402
import appconfig as ac  # noqa: E402
import catalogops as co  # noqa: E402
import roles as rl  # noqa: E402
import timepick as tp  # noqa: E402
import test_admin as ta  # noqa: E402

UTC = datetime.timezone.utc


class JalaliTest(unittest.TestCase):
    def test_known_dates(self):
        self.assertEqual((1403, 1, 1), tp.g2j(2024, 3, 20))
        self.assertEqual((1404, 1, 1), tp.g2j(2025, 3, 21))
        self.assertEqual((1402, 12, 29), tp.g2j(2024, 3, 19))
        self.assertEqual((1357, 11, 22), tp.g2j(1979, 2, 11))
        self.assertEqual((1405, 9, 21), tp.g2j(2026, 12, 12))
        self.assertEqual((1403, 12, 30), tp.g2j(2025, 3, 20))  # leap year Esfand 30

    def test_labels(self):
        dt = datetime.datetime(2026, 12, 12, 7, 0, tzinfo=UTC)  # 10:30 in Tehran
        self.assertEqual("شنبه ۲۱ آذر ۱۴۰۵، ساعت ۱۰:۳۰", tp.when_text(dt))
        d = datetime.date(2026, 12, 12)
        self.assertEqual("امروز", tp.day_label(d, d))
        self.assertEqual("فردا", tp.day_label(d + datetime.timedelta(days=1), d))
        self.assertEqual("دوشنبه ۲۳ آذر", tp.day_label(d + datetime.timedelta(days=2), d))


class TehranTimeTest(unittest.TestCase):
    def test_tonight_only_before_nine(self):
        early = datetime.datetime(2026, 12, 12, 16, 0, tzinfo=UTC)   # 19:30 Tehran
        late = datetime.datetime(2026, 12, 12, 18, 0, tzinfo=UTC)    # 21:30 Tehran
        self.assertIn("tn", [c for _, c in tp.quick_options(early)])
        self.assertNotIn("tn", [c for _, c in tp.quick_options(late)])
        t = tp.quick("tn", early)
        self.assertEqual((21, 0), (t.hour, t.minute))
        self.assertEqual(datetime.timedelta(hours=3, minutes=30), t.utcoffset())
        self.assertEqual(datetime.timedelta(hours=1), tp.quick("1h", early) - tp.quick("now", early))

    def test_days_follow_tehran_date(self):
        t = datetime.datetime(2026, 12, 12, 22, 0, tzinfo=UTC)       # already the 13th in Tehran
        ds = tp.days(t)
        self.assertEqual(30, len(ds))
        self.assertEqual(datetime.date(2026, 12, 13), ds[0])
        self.assertEqual(datetime.date(2027, 1, 11), ds[-1])

    def test_hours_and_minutes_skip_the_past(self):
        t = datetime.datetime(2026, 12, 12, 7, 20, tzinfo=UTC)       # 10:50 Tehran
        today = datetime.date(2026, 12, 12)
        self.assertEqual(11, tp.hours(today, t)[0])
        self.assertEqual(list(range(24)), tp.hours(today + datetime.timedelta(days=1), t))
        self.assertEqual([0, 15, 30, 45], tp.minutes(today, 12, t))
        self.assertEqual([], tp.minutes(today, 10, t))
        m = tp.parse_moment("202612131845")
        self.assertEqual("2026-12-13T18:45+03:30", m.isoformat(timespec="minutes"))
        self.assertEqual("202612131845", tp.moment(m))

    def test_durations(self):
        s = datetime.datetime(2026, 12, 12, 10, 0, tzinfo=tp.TEHRAN)
        self.assertEqual(s + datetime.timedelta(days=3), tp.duration_end(s, "3d"))
        self.assertEqual(s + datetime.timedelta(days=7), tp.duration_end(s, "1w"))
        self.assertIsNone(tp.duration_end(s, "0"))


class ButtonFlowTest(unittest.TestCase):
    setUp = ta.AdminTest.setUp
    tearDown = ta.AdminTest.tearDown
    origin_json = ta.AdminTest.origin_json
    press = ta.AdminTest.press
    command = ta.AdminTest.command
    answer = ta.AdminTest.answer
    ok = ta.AdminTest.ok
    buttons_all = ta.AdminTest.buttons_all

    def buttons(self):
        return self.tg.buttons()

    def text(self):
        return self.tg.last()[2]

    def plain(self, text=None, user=ta.OWNER, role="owner", **extra):
        msg = {"message_id": 12, "chat": {"id": user}, "from": {"id": user}}
        if text is not None:
            msg["text"] = text
        msg.update(extra)
        return admin.handle_update_message(msg, role, 777)

    def test_main_menu_without_bottom_keyboard(self):
        self.command("/admin")
        marks = [o[3] for o in self.tg.out if o[3]]
        self.assertFalse([m for m in marks if "keyboard" in m])
        self.assertIn({"remove_keyboard": True}, marks)
        self.assertEqual(["add", "sl:0", "cu", "ms", "up", "sts", "bu", "adv"], self.buttons())
        # A section name typed as text still opens it.
        self.assertTrue(self.plain("آهنگ‌های من"))
        self.assertIn("آهنگ‌های من", self.text())
        self.command("/admin", role="editor", user=ta.EDITOR)
        self.assertEqual(["add", "sl:0", "cu", "ms", "sts"], self.buttons())

    def test_remove_keyboard_once_per_chat(self):
        import tg
        tg.CLEARED.clear()
        self.assertEqual({"remove_keyboard": True}, tg.clear_markup(5))
        self.assertIsNone(tg.clear_markup(5))

    def test_tour_on_start(self):
        self.command("/start")
        self.assertIn("راهنمای شروع (۱", self.text().replace("1", "۱"))
        self.assertIn("اویکو بیت", self.text())
        for i in range(1, len(admin.TOUR)):
            self.press(f"tour:{i}")
        self.assertEqual(["m"], self.buttons())
        self.command("/start", role="editor", user=ta.EDITOR)
        self.assertNotIn("tour:1", self.buttons())

    def test_back_and_cancel_everywhere(self):
        k = co.short("a-one")
        for data in ["add", "sl:0", f"s:{k}", f"scm:{k}", f"sy:{k}", f"sm:{k}", f"ss:{k}", f"tq:ss:{k}:cal",
                     f"td:ss:{k}:{tp.ymd(tp.now().date() + datetime.timedelta(days=2))}", "cu", "lsl:s", "lsl:p", "ho",
                     "ar:0", "ms", "mn", "up", "bu", "adv", "fl", "df", "dfs:theme", "mr", "cv", "mt", "ks", "ro",
                     f"sd:{k}", f"se:{k}:title", "sq", "alq", "roa:editor"]:
            self.press(data)
            b = self.buttons()
            self.assertIn("x", b, data)
            self.assertTrue(any(x != "x" for x in b), data)

    def test_schedule_with_calendar(self):
        k = co.short("b-two")
        self.press(f"ss:{k}")
        self.assertIn(f"tq:ss:{k}:cal", self.buttons())
        self.press(f"tq:ss:{k}:cal")
        days = [b for b in self.buttons() if b.startswith("td:")]
        self.assertEqual(16, len(days))
        self.assertIn(f"tc:ss:{k}:1", self.buttons())
        self.press(f"tc:ss:{k}:1")
        self.assertEqual(14, len([b for b in self.buttons() if b.startswith("td:")]))
        day = tp.now().date() + datetime.timedelta(days=3)
        self.press(f"td:ss:{k}:{tp.ymd(day)}")
        self.assertEqual(24, len([b for b in self.buttons() if b.startswith("th:")]))
        self.press(f"th:ss:{k}:{tp.ymd(day)}18")
        self.assertEqual([f"tt:ss:{k}:{tp.ymd(day)}18{m:02d}" for m in (0, 15, 30, 45)],
                         [b for b in self.buttons() if b.startswith("tt:")])
        self.press(f"tt:ss:{k}:{tp.ymd(day)}1830")
        y, mo, d = tp.g2j(day.year, day.month, day.day)
        self.assertIn(f"{tp.fa(d)} {tp.MONTHS[mo - 1]} {tp.fa(y)}، ساعت ۱۸:۳۰", self.text())
        self.ok()
        s, where = co.find(self.origin_json("catalog/catalog.json"), "b-two")
        self.assertEqual("scheduled", where)
        self.assertEqual(f"{day.isoformat()}T18:30+03:30", s["publishAt"])

    def test_past_time_is_refused(self):
        k = co.short("b-two")
        self.press(f"tt:ss:{k}:202001011200")
        self.assertIn("گذشته", self.tg.out[-2][2])
        self.assertNotIn("ok:", " ".join(self.buttons()))

    def test_edit_by_just_sending_text(self):
        k = co.short("a-one")
        self.press(f"se:{k}:title")
        self.assertTrue(self.plain("Uno"))
        self.assertIn("می‌شود: Uno", self.text())
        self.ok()
        self.assertEqual("Uno", co.find(self.origin_json("catalog/catalog.json"), "a-one")[0]["title"])

    def test_year_buttons_and_jalali_year(self):
        k = co.short("a-one")
        self.press(f"sy:{k}")
        self.assertTrue(any(b.startswith(f"syv:{k}:") for b in self.buttons()))
        self.press(f"syt:{k}")
        self.plain("۱۳۹۷")
        self.assertIn("می‌شود: 2018", self.text())
        self.ok()
        self.assertEqual(2018, co.find(self.origin_json("catalog/catalog.json"), "a-one")[0]["year"])

    def test_lyrics_by_pasting(self):
        k = co.short("b-two")
        self.press(f"sly:{k}")
        self.plain("line one\nline two")
        self.assertIn("ساده", self.text())
        self.ok()
        s = co.find(self.origin_json("catalog/catalog.json"), "b-two")[0]
        self.assertTrue(s["lyricsUrl"].endswith(".lrc"))
        self.assertNotIn("lyricsSynced", s)

    def test_cancel_drops_the_question(self):
        k = co.short("a-one")
        self.press(f"se:{k}:title")
        self.press("x")
        self.assertIn("لغو شد", self.text())
        self.assertFalse(self.plain("Uno"))

    def test_banner_wizard(self):
        self.press("mn")
        self.press("mwk:banner")
        self.plain("سلام")
        self.plain("آهنگ‌های تازه آمد")
        self.assertIn("mwl0", self.buttons())
        self.press("mwl0")
        self.press("tq:mg:0:now")
        self.assertEqual(["mwd:1d", "mwd:3d", "mwd:1w", "mwd:0"], [b for b in self.buttons() if b.startswith("mwd:")])
        self.press("mwd:3d")
        self.assertIn("از:", self.text())
        self.ok()
        m = self.origin_json("catalog/app-config.json")["messages"][0]
        self.assertEqual(("banner", "سلام", "آهنگ‌های تازه آمد"), (m["kind"], m["title"], m["body"]))
        start = datetime.datetime.fromisoformat(m["start"])
        self.assertEqual(datetime.timedelta(days=3), datetime.datetime.fromisoformat(m["end"]) - start)
        self.assertEqual(datetime.timedelta(hours=3, minutes=30), start.utcoffset())

    def test_message_link_to_song_until_off(self):
        self.press("mn")
        self.press("mwk:popup")
        self.press("mwt0")
        self.plain("متن")
        self.press("mwls:0")
        self.press(f"mwlp:{co.short('a-one')}")
        self.press("tq:mg:0:1h")
        self.press("mwd:0")
        self.ok()
        m = self.origin_json("catalog/app-config.json")["messages"][0]
        self.assertEqual("nava://song/a-one", m["link"])
        self.assertNotIn("end", m)

    def test_wizard_lost_after_restart(self):
        self.press("mwd:1d")
        self.assertIn("دوباره شروع کن", self.text())

    def test_add_editor_by_forward(self):
        self.press("roa:editor")
        self.plain("hi", forward_origin={"type": "user", "sender_user": {"id": ta.EDITOR, "first_name": "Sara"}})
        self.assertIn("Sara ویرایشگر شود", self.text())
        self.ok()
        self.assertEqual("editor", rl.role_of(ta.EDITOR, "123:test-token", {ta.OWNER}))

    def test_add_owner_by_contact_and_hidden_forward(self):
        self.press("roa:owner")
        self.plain("hi", forward_origin={"type": "hidden_user", "sender_user_name": "X"})
        self.assertIn("Contact", self.tg.last()[2])
        self.plain(None, contact={"phone_number": "+98", "first_name": "Ali", "user_id": ta.STRANGER})
        self.ok()
        self.assertEqual("owner", rl.role_of(ta.STRANGER, "123:test-token", {ta.OWNER}))
        self.press("roa:none")
        self.plain(None, contact={"phone_number": "+98", "first_name": "Ali", "user_id": ta.STRANGER})
        self.assertIn("برداشته شود", self.text())
        self.ok()
        self.assertIsNone(rl.role_of(ta.STRANGER, "123:test-token", {ta.OWNER}))

    def test_flags_and_defaults_by_buttons(self):
        self.press("fl")
        self.assertIn("روشن: متن آهنگ", [b for row in self.tg.last()[3]["inline_keyboard"] for b in [x["text"] for x in row]])
        self.press("flt:lyrics")
        self.assertIn("«متن آهنگ» خاموش شود", self.text())
        self.ok()
        self.press("dfs:theme")
        self.press("dfv:theme:1")
        self.assertIn("رنگ برنامه: روشن", self.text())
        self.ok()
        cfg = self.origin_json("catalog/app-config.json")
        self.assertFalse(cfg["flags"]["lyrics"])
        self.assertEqual("LIGHT", cfg["defaults"]["theme"])

    def test_old_confirmation_is_refused(self):
        self.press("ok:deadbeef")
        self.assertIn("قدیمی", self.text())

    def test_friendly_errors(self):
        self.assertNotRegex(admin.friendly(ValueError("x: title and audioUrl are needed")), "[A-Za-z]")
        self.assertNotRegex(admin.friendly(RuntimeError("git push: rejected")), "[A-Za-z]")
        self.assertNotRegex(admin.friendly(KeyError("a-one")), "[A-Za-z]")
        self.assertEqual("2018", admin.year_value("۱۳۹۷"))
        with self.assertRaises(ValueError):
            admin.year_value("97")

    def test_help_mentions_buttons_and_new_name(self):
        text = admin.help_text("owner")
        self.assertIn("اویکو بیت", text)
        self.assertIn("/admin", text)
        self.assertNotRegex(text, "نوا(?!ر)")
        self.assertEqual(set(ac.FLAGS), set(ac.FLAGS))


if __name__ == "__main__":
    unittest.main()
