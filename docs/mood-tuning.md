# Mood thresholds (1.5.x)

The mood mixes are heuristic: words in the song's names, the catalog's tag,
the user's correction, and for songs on the phone a 30 s excerpt measured
while charging (tempo, loudness, brightness, major/minor, punch; see
app/.../mood/AudioAnalysis.kt). Only the raw features are cached on the
phone (filesDir/mood), so new thresholds apply at once without measuring
again.

The numbers below were set by reasoning about how released music is made
and checked against hand-made cases in MoodScoringTest. They have not been
checked against a real library; do that next (play the mixes on a phone with
a few hundred Persian and Western songs and note the misses).

## What changed and why

| Part | Before | Now | Why |
|---|---|---|---|
| Loudness range | -30 dB -> 0, -10 dB -> 1 | -24 dB -> 0, -8 dB -> 1 | Released pop (Persian pop too) is mastered around -12..-7 dBFS RMS, ballads included. The old range saturated for nearly every song, so "loud" said nothing and pushed ballads toward energetic. |
| Arousal | 0.40 tempo + 0.35 loud + 0.25 punch | 0.35 tempo + 0.30 loud + 0.35 punch | Autocorrelation tempo is often off by an octave (half or double); the movement of the level (punch) is the steadier sign of beats. |
| Valence | 0.60 major + 0.40 brightness | 0.45 major + 0.35 brightness | Krumhansl key profiles read Persian modes such as Shur and Homayoun as minor, and a lot of 6/8 dance music is in them. |
| Sad | -valence x (1 - arousal) x 2.2 | -valence x slowness x 2.6, slowness = half (1 - arousal) + half (1 - tempo) | A loud master raises arousal even for a slow ballad; slowness keeps a slow minor ballad sad and a fast minor dance song not sad. |
| Energetic | arousal over 0.55, x 4 | arousal over 0.60, x 4.5 | Needs clearly high arousal now that loudness counts less; full-on tracks still score high. |
| Romantic | peak 0.6 at arousal 0.4 | peak 0.9 at arousal 0.45, softer brightness penalty | The old peak was never above the 0.5 threshold, so sound alone could never say romantic. It still rarely does: romantic is mostly decided by words. |
| Sound weight | 1.0 | 0.8 (AUDIO_WEIGHT) | One word in the title or genre (1.0, genre 1.2) should outweigh a middling sound score. |
| Lead to win | 0.1 | max(0.1, 15 % of the best score) | Two strong, close scores are as unsure as two weak ones. |
| Threshold | 0.5 | 0.5 | Unchanged: a song with no clear mood stays out of the mixes rather than going into a wrong one. |

## Cases (MoodScoringTest)

| Case | bpm | dB | bright | major | punch | Before | Now |
|---|---|---|---|---|---|---|---|
| Loud slow minor ballad | 82 | -9 | 0.35 | -0.6 | 0.25 | sad (just) | sad |
| Fast 6/8 dance in a minor-sounding mode | 128 | -8 | 0.55 | -0.4 | 0.65 | energetic | energetic |
| Loud middling pop | 100 | -9 | 0.5 | 0 | 0.5 | none | none |
| Quiet acoustic | 75 | -22 | 0.2 | 0.1 | 0.15 | calm | calm |
| Slow, soft, titled "عشق" | 72 | -10 | 0.35 | -0.5 | 0.25 | romantic | romantic (word wins) |

## On-device model

Not added. A small classifier (under 3 MB, armeabi-v7a) would need labelled
Persian music to train on and the TensorFlow Lite runtime (about 1 MB more per
ABI) in an APK that CI requires to stay smaller than 1.3.0's. Neither the data
nor a way to check such a model on the target phone was available here.
