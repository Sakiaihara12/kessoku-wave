# Kessoku Wave

An offline-first, open-source Android music player built for local lossless libraries (FLAC/WAV), structured folder browsing, signal path transparency, and hands-on DSP experimentation.

> **Free forever. No ads, no paywalls, no tracking.**  
> Built as an open-source portfolio & learning project for fellow audiophiles and IEM enthusiasts who want a clean, honest offline player without locking basic audio quality behind a pro subscription.

## 📦 Downloads & Releases
- **[Download APK (v2.0 Release)](https://github.com/Sakiaihara12/kessoku-wave/releases/tag/v2.0)** — Installable Android APK under the release **Assets** (or browse [Tags](https://github.com/Sakiaihara12/kessoku-wave/tags)).
- **[Source Code ZIP (tag v2.0)](https://github.com/Sakiaihara12/kessoku-wave/archive/refs/tags/v2.0.zip)** — Direct source archive snapshot at tag `v2.0`.
- **[All Releases](https://github.com/Sakiaihara12/kessoku-wave/releases)** — Browse builds, changelogs, and upcoming DSP milestones.

---

## 🎯 Vision & Core Principles
- **100% Offline & Folder-First:** Designed for people who organize their local FLAC collections in folders (classic folder-hierarchy browsing), not just messy ID3 tags.
- **Signal Path Transparency:** Clearly displays source file specs (codec, sample rate, bit depth, bitrate) alongside the active DSP and output status.
- **No System Limiter Squashing:** Uses a **32-bit float** internal pipeline (`ENCODING_PCM_FLOAT`) with safe preamp headroom so dynamic range stays intact—whether you're using a 3.5mm jack, a basic Type-C dongle, or a dedicated USB DAC.
- **Honest Engineering:** Kessoku Wave does *not* claim to replace mature native C++ engines from other music players overnight. Instead, it documents a transparent, phased journey into Android audio pipelines, gain staging, and DSP design.

---

## 🎧 Audio Pipeline & "Bypass" Strategy
A common frustration with stock Android players is the **Android AudioFlinger (System Mixer)**—which resamples audio (typically to 48 kHz) and applies a system limiter when signals approach `0 dBFS`. 

Kessoku Wave tackles this pragmatically in stages:
1. **Clean Lossless Decode (v0.1):** Decodes local FLAC/WAV to pure PCM via AndroidX Media3 without relying on stock Android `audiofx` sound effects.
2. **32-bit Float DSP, Limiter & Parametric EQ (v2.0 — Current):** Stable, field-tested 32-bit float internal pipeline verified on both 3.5mm phone jacks and external USB DACs. Includes dedicated Preamp gain staging, a switchable 3-mode Limiter (`TRANSPARENT`, `ANALOG_WARM`, `OFF`) with real-time telemetry, and full Parametric EQ.
3. **USB Bit-Perfect Output (Planned):** Utilizing Android 14+ official `AudioMixerAttributes` (`MIXER_BEHAVIOR_BIT_PERFECT`) to request a direct bypass path when connected to supported USB DACs.
4. **Native Audio Exploration (Long-Term):** Exploring C++ DSP via Android NDK and Google Oboe for low-latency / exclusive output paths.

---

## ✨ What's New in v2.0
- **Core DSP Pipeline:** Field-tested 32-bit float audio processing verified on phone jacks and external USB DACs.
- **3-Mode Limiter:** Switchable `TRANSPARENT`, `ANALOG_WARM`, and `OFF` modes with real-time telemetry.
- **Parametric EQ & Preamp:** Integrated parametric equalizer and dedicated preamp stage.
- **Custom Branding:** Official **Kessoku Wave** adaptive & legacy launcher icon styled in the *Diablo* design language (Obsidian `#070709`, Crimson `#C41E3A`, Brushed Gold `#D4AF37`).

---

## 🚫 Non-Goals
To keep the codebase focused and maintainable, Kessoku Wave intentionally avoids:
- Streaming integrations (Spotify, Tidal, YouTube, etc.)
- Accounts, cloud sync, social features, or analytics
- Writing a custom USB audio driver from scratch in early versions

---

## 🛠️ Tech Stack
- **Language:** Kotlin
- **UI:** Jetpack Compose (Material 3)
- **Audio Engine:** AndroidX Media3 (ExoPlayer + `MediaSessionService`) + Custom DSP Pipeline
- **Future Exploration:** C++ / Android NDK / Google Oboe

---

## 🗺️ Development Roadmap

### Phase 0 — Foundation (`v0.1`: "It Plays FLAC")
- [x] Local music scanner with **Folder Hierarchy** browsing
- [x] Lossless playback (FLAC, WAV, Opus, MP3) with 32-bit float output enabled
- [x] Background playback & auto-pause on headphone/DAC disconnect
- [x] Technical metadata display (Codec, Sample Rate, Bit Depth, Bitrate)

### Phase 1 — Signal Path, Custom DSP & Branding (`v2.0` — Released)
- [x] Custom 32-bit float DSP pipeline (field-tested on 3.5mm & external USB DACs)
- [x] Dedicated Preamp gain staging & safe headroom
- [x] Switchable 3-mode Limiter (`TRANSPARENT`, `ANALOG_WARM`, `OFF`) with real-time telemetry
- [x] Parametric EQ integration
- [x] Custom **Kessoku Wave** app icon & *Diablo* visual identity

### Phase 2 — Direct Output & Polish (Next)
- [ ] Android 14+ USB DAC **Bit-Perfect** mode detection & toggle
- [ ] Detailed Signal Path view (Source → DSP → Output Device)
- [ ] EQ presets & import/export
- [ ] Audio visualizer

### Phase 3 — Native C++ Exploration (Long-Term)
- [ ] Porting DSP math to C++ via JNI / Android NDK
- [ ] Evaluating Google Oboe for exclusive audio output

---

## 📄 License
Distributed under the **MIT License**. Feel free to inspect, fork, and learn from the code.
