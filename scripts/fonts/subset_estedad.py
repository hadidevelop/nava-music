#!/usr/bin/env python3
"""Cuts the Estedad fonts in app/src/main/res/font down to what the app draws.

Kept: Basic Latin and Latin-1 (song titles in English and other Latin
languages), the Persian letters plus the Arabic letters and marks that turn up
in Persian text, Arabic and Persian digits and separators, and the
punctuation and direction marks the strings use (ZWNJ, ZWJ, LRM, RLM,
guillemets, dashes, quotes, ellipsis). Any other character falls back to the
system font.

Kept OpenType features: only the ones text shaping turns on by itself
(joining forms, required and standard ligatures, contextual forms, marks,
kerning). The app never asks for the optional ones (small caps, old-style or
tabular figures, fractions, stylistic sets), so they are dropped.

Licence: Estedad is under the SIL OFL 1.1 without a Reserved Font Name, so a
subset may keep the name. The copyright and licence name records are kept and
licenses/Estedad-OFL.txt ships in the APK.

Running it again on its own output changes nothing. Needs fontTools
(pip install fonttools).

usage: scripts/fonts/subset_estedad.py [font dir]
"""
import os
import subprocess
import sys


def span(a, b):
    return list(range(a, b + 1))


UNICODES = sorted(set(
    span(0x20, 0x7E)            # Basic Latin
    + span(0xA0, 0xFF)          # Latin-1 (accented letters, guillemets, copyright, times)
    + span(0x621, 0x63A)        # hamza .. ghain
    + span(0x640, 0x652)        # tatweel, feh .. yeh, harakat
    + [0x654, 0x670]            # hamza above, superscript alef
    + span(0x660, 0x66C)        # Arabic digits, percent, decimal and thousands separators
    + [0x60C, 0x61B, 0x61F]     # Arabic comma, semicolon, question mark
    + [0x67E, 0x686, 0x698, 0x6A9, 0x6AF, 0x6C0, 0x6CC]  # pe che zhe keheh gaf heh-yeh farsi yeh
    + span(0x6F0, 0x6F9)        # Persian digits
    + span(0x200C, 0x200F)      # ZWNJ, ZWJ, LRM, RLM
    + span(0x202A, 0x202E) + span(0x2066, 0x2069)  # direction embeddings and isolates
    + [0x2013, 0x2014, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2026, 0x2039, 0x203A]
))

FEATURES = "ccmp,locl,rlig,liga,clig,calt,rclt,init,medi,fina,isol,curs,kern,mark,mkmk,dist"


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    font_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "..", "..", "app", "src", "main", "res", "font")
    for name in sorted(os.listdir(font_dir)):
        if not (name.startswith("estedad_") and name.endswith(".ttf")):
            continue
        path = os.path.join(font_dir, name)
        before = os.path.getsize(path)
        tmp = path + ".tmp"
        subprocess.run([
            sys.executable, "-m", "fontTools.subset", path,
            "--unicodes=" + ",".join("%04X" % u for u in UNICODES),
            "--layout-features=" + FEATURES,
            "--no-hinting",
            "--no-glyph-names",
            "--name-IDs=0,1,2,3,4,5,6,13,14",
            "--output-file=" + tmp,
        ], check=True)
        os.replace(tmp, path)
        print("%s: %d -> %d bytes" % (name, before, os.path.getsize(path)))


if __name__ == "__main__":
    main()
