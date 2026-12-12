#!/usr/bin/env python3
"""Fails when catalog/catalog.json or catalog/app-config.json would break the
app (run by CI and before the bot starts listening)."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import appconfig as ac  # noqa: E402
import catalogops as co  # noqa: E402
import navacat as nc  # noqa: E402


def main():
    errs = ["catalog.json: " + e for e in co.validate(nc.load(nc.CATALOG))]
    if os.path.exists(ac.PATH):
        errs += ["app-config.json: " + e for e in ac.validate(nc.load(ac.PATH))]
    for e in errs:
        print(e)
    if errs:
        sys.exit(1)
    print("catalog and app config are valid")


if __name__ == "__main__":
    main()
