# TTML Studio licence notes

## AMLL-into-SPW cover colour behaviour

The TTML Studio colour module follows the cover-derived part of
[GaBoron/AMLL-into-SPW](https://github.com/GaBoron/AMLL-into-SPW) pinned by the project brief at
commit `54d99f40347d6d519e26168152a972a0985b9f2b`.

- The reviewed pinned files are `CoverLyricColor.kt`, `OklabColor.kt`, `ImmersiveInk.kt` and
  `CoverPaletteReader.kt`; `CoverPaletteReader.kt` showed how `dominant` and `accent` are combined.
- The pinned `CoverLyricColor.kt` header identifies GPL-3.0-only while the project brief identifies
  the repository as AGPL-3.0-only. To avoid relying on a narrower reading, Lyrico's adapted colour
  implementation `domain/ttmlstudio/AmllCoverColor.kt` is provided under **AGPL-3.0-only**, and
  the full licence text is at [LICENSES/AGPL-3.0-only.txt](../../LICENSES/AGPL-3.0-only.txt).
- The file is a Kotlin/JVM adaptation for Lyrico, not a byte-for-byte copy of the upstream Android
  Compose/Kotlin code. It implements the 24-family weighted Oklab hue accumulator, neutral fallback,
  foreground (`L=0.88`, capped chroma) and glow (`L=0.76`, lifted chroma). The Oklab conversion
  matrices are Björn Ottosson's MIT-licensed matrices as cited upstream.
- No upstream player-page code is linked into the app. Only the cover-artwork mode is present.
  `ImmersiveInk.kt` and live backdrop samples are **not** integrated, so the Studio does not claim
  real player-background sampling or a complete ImmersiveInk implementation.

Distributing a build that includes this adapted colour module means the AGPL-3.0-only obligations
apply to the combined work: keep the licence and notices, and make the corresponding source
available to recipients. The public Lyrico-Custom repository is the corresponding source for this
adaptation. Other original Lyrico files keep their existing Apache-2.0 notices; third-party native
components keep the licences listed in `THIRD_PARTY_NOTICES.md`.

## Player compatibility wording

Passing XML parsing or unit tests is **not** a claim of playback/import compatibility. Studio's
quality report always includes a `PLAYER_IMPORT_NOT_TESTED` review item until a real import on the
target player build has been performed. The static preview background is only a readability
estimate, not sampled player pixels.
