#!/usr/bin/env python3
"""Add a cover to the community cover index (catalog/covers-index.json).

The app looks songs on people's phones up here (via jsDelivr, which works in
Iran) before anything else online. The key is the normalized
"artist|title"; the app also matches Finglish against Persian.

  python3 scripts/catalog/add_cover.py "محسن یگانه" "بهت قول میدم" cover.jpg
  python3 scripts/catalog/add_cover.py "Mohsen Yeganeh" "Behet Ghol Midam" https://.../cover.jpg

A local image is copied to catalog/covers/<slug>.jpg (commit and push it);
a url is stored as is. Only add covers that belong to that exact song.
"""
import os, shutil, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import navacat as nc


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    artist, title, src = sys.argv[1:]
    k = nc.key(artist, title)
    if src.startswith("http://") or src.startswith("https://"):
        url = src
    else:
        ext = os.path.splitext(src)[1].lower() or ".jpg"
        name = nc.slug(artist) + "-" + nc.slug(title)
        if name.strip("-x") == "":
            import hashlib
            name = hashlib.sha1(k.encode()).hexdigest()[:16]
        dst = os.path.join(nc.ROOT, "catalog", "covers", name + ext)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copyfile(src, dst)
        url = nc.JSD + "catalog/covers/" + name + ext
    idx = nc.load(nc.COVERS)
    idx["covers"][k] = url
    import datetime
    idx["updated"] = datetime.date.today().isoformat()
    nc.save(nc.COVERS, idx)
    print(k, "->", url)
    print("now: git add catalog && git commit -m 'covers: add' && git push")


if __name__ == "__main__":
    main()
