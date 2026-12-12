#!/usr/bin/env python3
"""Splits catalog/catalog.json into an index and pages of songs.

The app (1.4.0 and later) reads either form. With pages it downloads only the
pages whose sha1 changed since last time, which matters once the catalog holds
thousands of songs. Older app versions read only the single-file form, so keep
publishing that until they are gone.

usage: paginate.py <catalog.json> <out-dir> [page-size]
writes <out-dir>/catalog.json (the index) and <out-dir>/pages/<sha1>.json
"""
import hashlib
import json
import os
import sys


def main():
    src, out = sys.argv[1], sys.argv[2]
    size = int(sys.argv[3]) if len(sys.argv) > 3 else 500
    with open(src, encoding="utf-8") as f:
        cat = json.load(f)
    items = cat.pop("items", [])
    os.makedirs(os.path.join(out, "pages"), exist_ok=True)
    pages = []
    for i in range(0, len(items), size):
        text = json.dumps({"items": items[i:i + size]}, ensure_ascii=False, separators=(",", ":"))
        sha = hashlib.sha1(text.encode("utf-8")).hexdigest()
        path = f"pages/{sha}.json"
        with open(os.path.join(out, path), "w", encoding="utf-8") as f:
            f.write(text)
        pages.append({"path": path, "sha1": sha})
    cat["items"] = []
    cat["pages"] = pages
    with open(os.path.join(out, "catalog.json"), "w", encoding="utf-8") as f:
        json.dump(cat, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"{len(items)} songs in {len(pages)} pages")


if __name__ == "__main__":
    main()
