#!/usr/bin/env python3
"""Add one song to the Nava catalog.

  pip install mutagen
  export GITHUB_TOKEN=...            # contents:write on the repo
  python3 scripts/catalog/add_song.py song.mp3 [--cover cover.jpg] [--title ..] [--artist ..]
        [--album ..] [--genre ..] [--lyrics song.lrc] [--host release|repo] [--id my-id]
        [--section new] [--dry-run]

Only publish songs you have the right to distribute.

--host release (default): audio and cover are uploaded as assets of the
GitHub release tagged "catalog". --host repo: they are copied into
catalog/media/ and served through jsDelivr (works better in Iran, but every
file stays in the git history; keep files under 20 MB).
Then commit and push catalog/catalog.json (and catalog/media/ for --host repo).
"""
import argparse, os, shutil, sys, tempfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import navacat as nc


def read_tags(path):
    try:
        import mutagen
    except ImportError:
        sys.exit("pip install mutagen")
    f = mutagen.File(path)
    if f is None:
        sys.exit(f"not an audio file: {path}")
    tags, cover = {}, None
    dur = int(round(getattr(f.info, "length", 0) or 0))
    t = f.tags or {}
    def first(*names):
        for n in names:
            v = t.get(n)
            if v:
                v = v.text[0] if hasattr(v, "text") else (v[0] if isinstance(v, list) else v)
                return str(v).strip()
        return ""
    tags["title"] = first("TIT2", "\xa9nam", "title", "TITLE")
    tags["artist"] = first("TPE1", "\xa9ART", "artist", "ARTIST")
    tags["album"] = first("TALB", "\xa9alb", "album", "ALBUM")
    tags["genre"] = first("TCON", "\xa9gen", "genre", "GENRE")
    # Embedded cover: ID3 APIC, MP4 covr, FLAC pictures.
    for k in list(getattr(t, "keys", lambda: [])()):
        if str(k).startswith("APIC"):
            cover = (t[k].data, "image/png" in t[k].mime and ".png" or ".jpg")
            break
    if cover is None and "covr" in t and t["covr"]:
        cover = (bytes(t["covr"][0]), ".jpg")
    if cover is None and hasattr(f, "pictures") and f.pictures:
        cover = (f.pictures[0].data, ".jpg")
    return tags, dur, cover


def song_id(artist, title):
    """A file-safe id. Persian names have no Latin letters to slug, so the id
    then comes from a hash of the normalized artist and title (one per song,
    and the same song sent again replaces itself)."""
    a, t = nc.slug(artist), nc.slug(title)
    if a != "x" and t != "x":
        return a + "-" + t
    import hashlib
    return "s-" + hashlib.sha1(nc.key(artist, title).encode("utf-8")).hexdigest()[:12]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("audio")
    for a in ("cover", "title", "artist", "album", "genre", "lyrics", "id", "section"):
        ap.add_argument("--" + a)
    ap.add_argument("--host", choices=["release", "repo"], default="release")
    ap.add_argument("--dry-run", action="store_true")
    o = ap.parse_args()

    tags, dur, embedded = read_tags(o.audio)
    title = o.title or tags["title"] or os.path.splitext(os.path.basename(o.audio))[0]
    artist = o.artist or tags["artist"]
    if not artist:
        sys.exit("no artist in the tags; pass --artist")
    sid = o.id or song_id(artist, title)
    ext = os.path.splitext(o.audio)[1].lower() or ".mp3"

    tmp = tempfile.mkdtemp()
    cover_path = o.cover
    if not cover_path and embedded:
        cover_path = os.path.join(tmp, "cover" + embedded[1])
        with open(cover_path, "wb") as f:
            f.write(embedded[0])
    cat = nc.load(nc.CATALOG)
    for where in ("items", "hiddenItems", "scheduled"):
        if any(i["id"] == sid for i in cat.get(where, [])):
            print(f"replacing existing item {sid}")
            cat[where] = [i for i in cat[where] if i["id"] != sid]

    def publish(path, name):
        if o.dry_run:
            return f"(dry-run)/{name}"
        if o.host == "repo":
            dst = os.path.join(nc.ROOT, "catalog", "media", name)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(path, dst)
            return "media/" + name  # relative: the app resolves it against the mirror it used
        return nc.upload_asset(path, name)

    item = {"id": sid, "title": title, "artist": artist, "album": o.album or tags["album"],
            "audioUrl": publish(o.audio, sid + ext), "durationSec": dur}
    if cover_path:
        item["coverUrl"] = publish(cover_path, sid + os.path.splitext(cover_path)[1].lower())
    if o.lyrics:
        item["lyricsUrl"] = publish(o.lyrics, sid + ".lrc")
    if o.genre or tags["genre"]:
        item["genre"] = o.genre or tags["genre"]
    cat["items"].append(item)
    if o.section:
        sec = next((s for s in cat.setdefault("sections", []) if s["id"] == o.section), None)
        if sec is None:
            sec = {"id": o.section, "title": o.section, "kind": "row", "items": []}
            cat["sections"].append(sec)
        sec["items"] = [sid] + [x for x in sec.get("items", []) if x != sid]
    import datetime
    cat["updated"] = datetime.date.today().isoformat()
    # The app takes the copy with the highest serial when mirrors disagree.
    cat["serial"] = int(cat.get("serial", 0)) + 1
    if not o.dry_run:
        nc.save(nc.CATALOG, cat)
        # A catalog song's cover also serves the phone-songs cover index.
        if "coverUrl" in item and item["coverUrl"].startswith("http"):
            idx = nc.load(nc.COVERS)
            idx["covers"][nc.key(artist, title)] = item["coverUrl"]
            nc.save(nc.COVERS, idx)
    print(item)
    print("now: git add catalog && git commit -m 'catalog: add song' && git push")


if __name__ == "__main__":
    main()
