# Third-party licenses

| Component | License | Where |
|---|---|---|
| Estedad font (subset: Regular, Medium, Bold, ExtraBold) | SIL OFL 1.1 | `licenses/Estedad-OFL.txt`, also shipped in the APK at `assets/licenses/Estedad-OFL.txt` |
| Material Symbols Rounded (icon shapes) | Apache 2.0 | https://github.com/google/material-design-icons |
| Haze (dev.chrisbanes.haze) | Apache 2.0 | https://github.com/chrisbanes/haze |
| AndroidX, Jetpack Compose, Media3, Room, Paging | Apache 2.0 | https://developer.android.com |
| Kotlin Coroutines | Apache 2.0 | https://github.com/Kotlin/kotlinx.coroutines |

The Apache License 2.0 text ships in the APK at `assets/licenses/Apache-2.0.txt`.

The font files in `app/src/main/res/font/` are subsets of Estedad
(https://github.com/aminabedi68/Estedad) made with fontTools `pyftsubset` by `scripts/fonts/subset_estedad.py`
(Basic Latin and Latin-1, the Persian letters and the Arabic letters and marks
used in Persian text, both digit sets and the punctuation the strings use; only
the OpenType features text shaping turns on by itself; TrueType hinting
dropped). Estedad has no Reserved Font Name, so the subsets keep the name;
the copyright and license name records are kept. FontCoverageTest checks that
every string resource and the Persian alphabet are still in each weight. Under the OFL they remain "Estedad"-derived Font Software and are
distributed under the same license.
