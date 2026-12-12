"""The admin panel against a fake Telegram and a throwaway git repo with
its own "origin", so each button really commits, pushes and undoes."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
os.environ.setdefault("TELEGRAM_BOT_TOKEN", "123:test-token")
import admin  # noqa: E402
import appconfig as ac  # noqa: E402
import catalogops as co  # noqa: E402
import ghops as gh  # noqa: E402
import navacat as nc  # noqa: E402
import repo  # noqa: E402
import roles as rl  # noqa: E402
import tg  # noqa: E402

OWNER, EDITOR, STRANGER = 1001, 2002, 3003


def sh(cwd, *args):
    subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", *args], cwd=cwd, check=True, capture_output=True)


class FakeTelegram:
    def __init__(self):
        self.out = []
        self.answers = []
        self.n = 100

    def send(self, chat, text, keyboard=None, reply_to=None, force_reply=False, placeholder=None):
        self.n += 1
        self.out.append(("send", chat, text, keyboard, force_reply))
        return {"message_id": self.n}

    def edit(self, chat, msg_id, text, keyboard=None):
        self.out.append(("edit", chat, text, keyboard, False))
        return {"message_id": msg_id}

    def answer(self, cb_id, text=None, alert=False):
        self.answers.append(text)

    def last(self):
        return self.out[-1]

    def buttons(self):
        kb = self.last()[3] or {}
        return [b.get("callback_data") for row in kb.get("inline_keyboard", []) for b in row]


class AdminTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        origin = os.path.join(self.tmp, "origin.git")
        work = os.path.join(self.tmp, "work")
        sh(self.tmp, "init", "-q", "--bare", "-b", "main", origin)
        sh(self.tmp, "clone", "-q", origin, work)
        os.makedirs(os.path.join(work, "catalog", "media"))
        cat = {"version": 1, "updated": "", "serial": 7, "playlists": [], "sections": [], "items": [
            {"id": "a-one", "title": "One", "artist": "A", "album": "", "audioUrl": "media/a-one.mp3", "coverUrl": "media/a-one.jpg"},
            {"id": "b-two", "title": "Two", "artist": "B", "album": "", "audioUrl": "media/b-two.mp3"},
        ]}
        for name, data in (("catalog.json", cat), ("covers-index.json", {"version": 1, "covers": {}})):
            with open(os.path.join(work, "catalog", name), "w", encoding="utf-8") as f:
                json.dump(data, f, ensure_ascii=False, indent=2)
        c = ac.default()
        c["serial"] = 2
        with open(os.path.join(work, "catalog", "app-config.json"), "w", encoding="utf-8") as f:
            json.dump(c, f, indent=2)
        for n in ("a-one.mp3", "a-one.jpg", "b-two.mp3"):
            with open(os.path.join(work, "catalog", "media", n), "wb") as f:
                f.write(b"x" * 10)
        sh(work, "add", "-A")
        sh(work, "commit", "-q", "-m", "start")
        sh(work, "push", "-q", "origin", "HEAD:main")
        self.origin, self.work = origin, work
        self.saved = {}
        patches = [
            (repo, "ROOT", work), (admin, "ROOT", work), (nc, "ROOT", work),
            (nc, "CATALOG", os.path.join(work, "catalog", "catalog.json")),
            (nc, "COVERS", os.path.join(work, "catalog", "covers-index.json")),
            (ac, "PATH", os.path.join(work, "catalog", "app-config.json")),
            (rl, "PATH", os.path.join(work, "bot", "roles.json")),
            (admin, "SECRET", "123:test-token"), (admin, "ALLOWED", {OWNER}),
            (gh, "purge", lambda paths: None), (gh, "audit", lambda line: self.audit.append(line)),
        ]
        self.tg = FakeTelegram()
        patches += [(tg, "send", self.tg.send), (tg, "edit", self.tg.edit), (tg, "answer", self.tg.answer)]
        self.audit = []
        for mod, name, val in patches:
            self.saved[(mod, name)] = getattr(mod, name)
            setattr(mod, name, val)

    def tearDown(self):
        for (mod, name), val in self.saved.items():
            setattr(mod, name, val)
        shutil.rmtree(self.tmp, ignore_errors=True)

    # helpers
    def origin_json(self, path):
        r = subprocess.run(["git", "--git-dir", self.origin, "show", f"main:{path}"], capture_output=True, text=True, check=True)
        return json.loads(r.stdout)

    def press(self, data, role="owner", user=OWNER, text=""):
        cq = {"id": "cb", "from": {"id": user}, "data": data, "message": {"message_id": 50, "chat": {"id": user}, "text": text}}
        admin.handle_callback_query(cq, role)

    def command(self, text, role="owner", user=OWNER):
        msg = {"message_id": 9, "chat": {"id": user}, "from": {"id": user}, "text": text}
        return admin.handle_update_message(msg, role, 777)

    def answer(self, ref, text="", role="owner", user=OWNER, **extra):
        msg = {"message_id": 10, "chat": {"id": user}, "from": {"id": user}, "text": text,
               "reply_to_message": {"from": {"id": 777}, "text": f"question\n\n#ref {ref}"}}
        msg.update(extra)
        return admin.handle_update_message(msg, role, 777)

    def ok(self, user=OWNER, role="owner"):
        """Presses "save" on the confirmation the bot just showed."""
        tok = [b for b in self.buttons_all() if b.startswith("ok:")][-1]
        self.press(tok, role=role, user=user)

    def buttons_all(self):
        out = []
        for o in self.tg.out:
            kb = o[3] or {}
            out += [b.get("callback_data") for row in kb.get("inline_keyboard", []) for b in row if b.get("callback_data")]
        return out

    # tests
    def test_menu_and_roles(self):
        self.command("/admin")
        self.assertIn("adv", self.tg.buttons())
        self.command("/admin", role="editor", user=EDITOR)
        self.assertNotIn("adv", self.tg.buttons())
        self.press("adv", role="editor", user=EDITOR)
        self.assertIn("فقط برای مالک", self.tg.answers[-1])
        self.command("/config", role="editor", user=EDITOR)
        self.assertIn("فقط برای مالک", self.tg.last()[2])

    def test_role_storage_is_hashed(self):
        self.command(f"/addeditor {EDITOR}")
        data = rl.load()
        self.assertEqual(["editor"], list(data["members"].values()))
        self.assertNotIn(str(EDITOR), json.dumps(data))
        self.assertEqual("editor", rl.role_of(EDITOR, "123:test-token", {OWNER}))
        self.assertEqual("owner", rl.role_of(OWNER, "123:test-token", {OWNER}))
        self.assertIsNone(rl.role_of(STRANGER, "123:test-token", {OWNER}))
        self.assertIsNone(rl.role_of(EDITOR, "other-token", {OWNER}))

    def test_edit_title_commits_and_pushes(self):
        k = co.short("a-one")
        self.press(f"se:{k}:title")
        self.assertIn(f"#ref e.title.{k}", self.tg.last()[2])
        self.answer(f"e.title.{k}", "Uno")
        self.assertIn("می‌شود: Uno", self.tg.last()[2])
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual("Uno", co.find(c, "a-one")[0]["title"])
        self.assertEqual(8, c["serial"])
        self.assertTrue(self.audit)

    def test_mood_button(self):
        k = co.short("a-one")
        self.press(f"s:{k}")
        self.assertIn(f"smd:{k}", self.tg.buttons())
        self.assertIn("حال‌وهوا: خودکار", self.tg.last()[2])
        self.press(f"smd:{k}")
        self.assertEqual([f"smv:{k}:{m}" for m in ("sad", "happy", "romantic", "calm", "energetic")] + [f"smv:{k}:-"],
                         [b for b in self.tg.buttons() if b.startswith("smv:")])
        self.press(f"smv:{k}:romantic")
        self.assertIn("عاشقانه", self.tg.last()[2])
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual("romantic", co.find(c, "a-one")[0]["mood"])
        self.assertIn("حال‌وهوا: عاشقانه", self.tg.last()[2])
        # The chosen one is marked; "automatic" takes it off.
        self.press(f"smd:{k}")
        self.assertIn("✓ عاشقانه", [b["text"] for row in self.tg.last()[3]["inline_keyboard"] for b in row])
        self.press(f"smv:{k}:-")
        self.ok()
        self.assertNotIn("mood", co.find(self.origin_json("catalog/catalog.json"), "a-one")[0])

    def test_mood_button_for_editors_and_bad_values(self):
        k = co.short("b-two")
        self.press(f"smv:{k}:energetic", role="editor", user=EDITOR)
        self.ok(user=EDITOR, role="editor")
        self.assertEqual("energetic", co.find(self.origin_json("catalog/catalog.json"), "b-two")[0]["mood"])
        n = len(self.tg.out)
        self.press(f"smv:{k}:jazz")
        self.assertTrue(any(b.startswith("smv:") for b in self.tg.buttons()))
        self.assertGreater(len(self.tg.out), n)
        self.press(f"smv:{k}:energetic")
        self.assertIn("تغییری نبود", self.tg.last()[2])

    def test_hide_then_undo(self):
        k = co.short("b-two")
        self.press(f"sh:{k}")
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual("hiddenItems", co.find(c, "b-two")[1])
        self.command("/undo")
        self.assertIn("uny:", "".join(self.tg.buttons()))
        cid = [b for b in self.tg.buttons() if b.startswith("uny:")][0]
        self.press(cid)
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual("items", co.find(c, "b-two")[1])
        self.assertGreater(c["serial"], 8)

    def test_undo_refuses_when_changed_later(self):
        self.press(f"sh:{co.short('b-two')}")
        self.ok()
        sh(self.work, "pull", "-q", "origin", "main")
        p = os.path.join(self.work, "catalog", "catalog.json")
        c = nc.load(p)
        c["items"][0]["title"] = "by hand"
        nc.save(p, c)
        sh(self.work, "commit", "-qam", "manual edit")
        sh(self.work, "push", "-q", "origin", "HEAD:main")
        with self.assertRaises(ValueError):
            repo.plan_undo()

    def test_lyrics_reply_synced(self):
        k = co.short("b-two")
        self.answer(f"lyr.{k}", "[00:01.00] a\n[00:03.00] b")
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        s = co.find(c, "b-two")[0]
        self.assertTrue(s["lyricsUrl"].startswith("media/b-two-"))
        self.assertTrue(s["lyricsSynced"])
        head = subprocess.run(["git", "--git-dir", self.origin, "rev-parse", "main~1"], capture_output=True, text=True).stdout.strip()
        self.assertEqual(head, s["rev"])

    def test_delete_removes_files(self):
        k = co.short("a-one")
        self.press(f"sd:{k}")
        self.assertIn(f"sdy:{k}", self.tg.buttons())
        self.assertIn("x", self.tg.buttons())
        self.press(f"sdy:{k}")
        c = self.origin_json("catalog/catalog.json")
        self.assertIsNone(co.find(c, "a-one")[0])
        r = subprocess.run(["git", "--git-dir", self.origin, "ls-tree", "-r", "--name-only", "main"], capture_output=True, text=True).stdout
        self.assertNotIn("a-one.mp3", r)

    def test_config_flags_and_banner(self):
        self.press("flt:lyrics")
        self.ok()
        cfg = self.origin_json("catalog/app-config.json")
        self.assertFalse(cfg["flags"]["lyrics"])
        self.assertEqual(3, cfg["serial"])
        self.answer("msg.banner", "عنوان: سلام\nمتن: آهنگ‌های تازه\nلینک: https://t.me/nava\nپایان: 2030-01-01 10:00")
        cfg = self.origin_json("catalog/app-config.json")
        self.assertEqual("banner", cfg["messages"][0]["kind"])
        self.assertEqual("2030-01-01T10:00+03:30", cfg["messages"][0]["end"])
        self.answer("msg.popup", "لینک: javascript:x\nعنوان: بد")
        self.assertIn("ثبت نشد", self.tg.last()[2])
        self.assertEqual(1, len(self.origin_json("catalog/app-config.json")["messages"]))

    def test_mirrors_never_disable_github(self):
        self.press("mrt:raw")
        self.assertIn("GitHub", self.tg.answers[-1])
        self.press("mrt:gcore")
        self.press("mrm:gcore:u")
        cfg = self.origin_json("catalog/app-config.json")
        self.assertEqual(["gcore"], cfg["mirrors"]["disabled"])
        self.assertEqual("gcore", cfg["mirrors"]["order"][2])

    def test_album_checklist(self):
        k1, k2 = co.short("a-one"), co.short("b-two")
        self.answer("alb", "Best Of")
        text = self.tg.last()[2]
        self.press(f"alt:{k1}:0", text=text)
        text = self.tg.last()[2]
        self.press(f"alt:{k2}:0", text=text)
        text = self.tg.last()[2]
        self.press("ald", text=text)
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual(["Best Of", "Best Of"], [s["album"] for s in c["items"]])

    def test_schedule_publishes_when_due(self):
        k = co.short("b-two")
        self.answer(f"sch.{k}", "+1m")
        self.ok()
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual("scheduled", co.find(c, "b-two")[1])
        import datetime
        real = co.TEHRAN
        s = co.find(c, "b-two")[0]
        s["publishAt"] = (datetime.datetime.now(real) - datetime.timedelta(minutes=1)).isoformat(timespec="minutes")
        nc.save(nc.CATALOG, c)
        sh(self.work, "commit", "-qam", "due now")
        sh(self.work, "push", "-q", "origin", "HEAD:main")
        self.assertEqual(["b-two"], admin.run_schedule([OWNER]))
        self.assertEqual("items", co.find(self.origin_json("catalog/catalog.json"), "b-two")[1])

    def test_shelf_flow(self):
        self.answer("new.s", "Top")
        c = self.origin_json("catalog/catalog.json")
        sid = c["sections"][0]["id"]
        lk = co.short(sid)
        self.press(f"lt:s:{lk}:{co.short('a-one')}:0")
        self.press(f"lk:{lk}")
        c = self.origin_json("catalog/catalog.json")
        self.assertEqual(["a-one"], c["sections"][0]["items"])
        self.assertEqual("featured", c["sections"][0]["kind"])

    def test_callback_data_fits(self):
        k = co.short("a-one")
        self.press(f"s:{k}")
        for b in self.tg.buttons():
            self.assertLessEqual(len(b.encode()), 64)

    def test_release_token(self):
        tok = admin.release_token("abc", 99)
        self.assertEqual(tok, admin.release_token("abc", 99))
        self.assertNotEqual(tok, admin.release_token("abd", 99))

    def test_stranger_reply_not_from_bot_is_ignored(self):
        msg = {"message_id": 10, "chat": {"id": OWNER}, "from": {"id": OWNER}, "text": "x",
               "reply_to_message": {"from": {"id": 5}, "text": "#ref e.title.x"}}
        self.assertFalse(admin.handle_update_message(msg, "owner", 777))


if __name__ == "__main__":
    unittest.main()
