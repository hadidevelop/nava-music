# Third-party licenses

| Component | License | Where |
|---|---|---|
| Estedad font (subset: Regular, Medium, Bold, ExtraBold) | SIL OFL 1.1 | `licenses/Estedad-OFL.txt`, also shipped in the APK at `assets/licenses/Estedad-OFL.txt` |
| Material Symbols Rounded (icon shapes) | Apache 2.0 | https://github.com/google/material-design-icons |
| Haze (dev.chrisbanes.haze) | Apache 2.0 | https://github.com/chrisbanes/haze |
| AndroidX, Jetpack Compose, Media3, Room, Paging | Apache 2.0 | https://developer.android.com |
| Kotlin Coroutines | Apache 2.0 | https://github.com/Kotlin/kotlinx.coroutines |

The Apache License 2.0 text ships in the APK at `assets/licenses/Apache-2.0.txt`;
the app shows every notice under Settings > Licenses.

The font files in `app/src/main/res/font/` are subsets of Estedad
(https://github.com/aminabedi68/Estedad) made with fontTools `pyftsubset`
(Latin, Persian/Arabic and punctuation kept, all OpenType layout features
kept, TrueType hinting dropped). Under the OFL they remain "Estedad"-derived Font Software and are
distributed under the same license.
