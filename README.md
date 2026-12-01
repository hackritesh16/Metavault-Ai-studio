# MetaVault — Metadata Cleaner & Privacy Vault

**Clean • Protect • Stay Private**

MetaVault is a 100% offline, privacy-first native Android application built with Kotlin, Jetpack Compose, and Material 3. All metadata inspection, editing, removal, compression, conversion, and output verification runs strictly on the user's Android device with zero internet permissions, zero cloud APIs, zero analytics, and zero ads.

---

## Core Architecture

- **UI Layer (`ui/`)**: Aurora Glass theme (Dark/Light/System), locally bundled Nunito & JetBrains Mono fonts, custom wallpaper engine with natural brightness + manual dimming & blur sliders, and a spring-animated floating Liquid Glass bottom navigation dock.
- **Strict Workflow Separation**:
  - **Metadata Workflow**: `Select File → Metadata Inspector → Processing & Verification → Result Comparison`
  - **Compression Workflow**: `Select File → Compression Settings → Dedicated Compression Window → Result Comparison`
  - **Batch Workflow**: `Multi-select → Batch Queue (Per-File Verification, Cancel & Retry)`
- **Metadata Engines (`engine/metadata/`)**: Modular per-format binary/container parsers & writers with `VerificationEngine` reopening and checking every saved copy before reporting success.
- **Compression Engine (`engine/compression/`)**: Bounded-memory image compression/conversion, Android `MediaExtractor`/`MediaCodec`/`MediaMuxer` video & audio compression, and PDFBox lossless stream / optional image optimization.
- **Local Persistence (`data/local/`)**: Room SQLite for processing history (never retaining sensitive extracted metadata values) and Jetpack DataStore Preferences for appearance & processing settings.
- **Zero-Permission File Access (`data/files/`)**: Uses Android Photo Picker (`PickVisualMedia`) and Storage Access Framework (`OpenDocument`, `OpenDocumentTree`, `CreateDocument`) for internal storage, Downloads, SD cards, and document providers without requesting broad storage permissions.

---

## Supported Format Matrix

| Format | Category | Inspect | Edit | Clean Metadata | Lossless Clean | Compress | Convert | Notes |
| --- | --- | :---: | :---: | :---: | :---: | :---: | :---: | --- |
| **JPEG (.jpg/.jpeg)** | Image | Yes | Yes | Yes | Yes | Yes | JPG/PNG/WebP | EXIF, GPS, XMP, IPTC (APP13), COM, thumbnail, C2PA (opt-in) |
| **PNG (.png)** | Image | Yes | Yes | Yes | Yes | Yes | JPG/PNG/WebP | `tEXt`, `zTXt`, `iTXt` (XMP), `eXIf`, `tIME`, C2PA (opt-in); preserves alpha |
| **WebP (.webp)** | Image | Yes | Yes | Yes | Yes | Yes | JPG/PNG/WebP | RIFF `EXIF`, `XMP `, `C2PA`; updates `VP8X` flags without recompressing pixels |
| **MP4 (.mp4)** | Video | Yes | Yes | Yes | Yes | Yes (H.264) | — | ISO-BMFF tags, GPS (`©xyz`), timestamps; preserves all tracks, subtitles, chapters & rotation |
| **MOV (.mov)** | Video | Yes | Yes | Yes | Yes | Yes (to MP4) | — | QuickTime container metadata, GPS & timestamps; preserves tracks & rotation |
| **MP3 (.mp3)** | Audio | Yes | Yes | Yes | Yes | Yes (to M4A) | — | ID3v2.3/2.4, ID3v1, artwork (`APIC`); preserves MP3 frames bit-for-bit |
| **M4A (.m4a)** | Audio | Yes | Yes | Yes | Yes | Yes (AAC) | — | ISO-BMFF iTunes tags & artwork; preserves audio stream |
| **FLAC (.flac)** | Audio | Yes | Yes | Yes | Yes | Yes (to M4A) | — | `VORBIS_COMMENT` & `PICTURE` blocks; preserves `STREAMINFO` & audio frames |
| **OGG (.ogg/.opus)** | Audio | Yes | Yes | Yes | Yes | Yes (to M4A) | — | VorbisComment / OpusTags with Ogg page CRC-32 recalculation |
| **PDF (.pdf)** | PDF | Yes | Yes | Yes | Yes | Yes | — | Info dictionary & XMP via PDFBox; blocks encrypted PDFs; warns on digital signatures |
| **DOCX / XLSX / PPTX** | Document | Yes | Yes | Yes | Yes | No | — | `docProps/core.xml`, `app.xml`, `custom.xml` with ZIP path-traversal & memory guards |

---

## Building & Testing

**Requirements**: JDK 17, Android SDK (compileSdk 36, minSdk 26).

```bash
# Run unit & Robolectric integration tests
gradle :app:testDebugUnitTest

# Build universal debug APK (no architecture-specific native libraries bundled)
gradle :app:assembleDebug
```

The debug APK output is generated at `app/build/outputs/apk/debug/app-debug.apk`.

---

## Open-Source Licenses

- **Nunito** & **JetBrains Mono**: SIL Open Font License 1.1
- **Apache PDFBox-Android**: Apache License 2.0
- **AndroidX (Compose, Material 3, Room, DataStore, ExifInterface, DocumentFile, SplashScreen)**: Apache License 2.0
- **Coil**: Apache License 2.0
- **Kotlin / Kotlinx Coroutines / Serialization**: Apache License 2.0

---

## Known Limitations

- **Encrypted / Password-Protected PDFs**: Detected safely and blocked from modification to avoid document corruption.
- **Digitally Signed PDFs**: Require explicit user confirmation because modifying any PDF dictionary invalidates existing cryptographic signatures.
- **PDF & Office Hidden Content**: Metadata cleaning removes Info/XMP dictionaries (PDF) and `docProps/*` XML parts (OOXML); it does not alter inline comments, tracked document revisions, JavaScript, attachments, or visual redactions.
- **Video & Audio Compression**: Uses Android's on-device `MediaCodec` encoders (H.264/AAC). Codec availability and speed depend on the device's hardware/software codec support; exotic containers such as MKV/AVI/HEIC are currently read-only/unsupported for modification.
- **Wallpaper Blur**: Live GPU blur uses Android 12+ (`RenderEffect` / `Modifier.blur`); on Android 8–11, dimming and frosted glass cards still operate cleanly without GPU wallpaper blur.
- **Anonymity Scope**: Stripping embedded metadata prevents accidental EXIF/GPS/author leakage but cannot guarantee complete anonymity (visual details, filenames, or visible watermarks remain in the file).
