# Kessoku Wave

An offline-first, open-source Android music player built for local lossless libraries (FLAC/WAV), structured folder browsing, signal path transparency, and hands-on DSP experimentation.

> **Free forever. No ads, no paywalls, no tracking.**  
> Built as an open-source portfolio & learning project for fellow audiophiles and IEM enthusiasts who want a clean, honest offline player without locking basic audio quality behind a pro subscription.

## 📦 Downloads & Releases
- **[Download APK (v0.1 Pre-release)](https://github.com/Sakiaihara12/kessoku-wave/releases)** — Installable Android APK under the release **Assets** (or browse [Tags](https://github.com/Sakiaihara12/kessoku-wave/tags)).
- **[Source Code ZIP (tag v0.1)](https://github.com/Sakiaihara12/kessoku-wave/archive/refs/tags/v0.1.zip)** — Direct source archive snapshot at tag `v0.1`.
- **[All Releases](https://github.com/Sakiaihara12/kessoku-wave/releases)** — Browse builds, changelogs, and upcoming DSP milestones.

---

## 🎯 Vision & Core Principles
- **100% Offline & Folder-First:** Designed for people who organize their local FLAC collections in folders (classic folder-hierarchy browsing), not just messy ID3 tags.
- **Signal Path Transparency:** Clearly displays source file specs (codec, sample rate, bit depth, bitrate) alongside the active DSP and output status.
- **No System Limiter Squashing:** Uses a **32-bit float** internal pipeline (`ENCODING_PCM_FLOAT`) with safe preamp headroom so dynamic range stays intact—whether you're using a 3.5mm jack, a basic Type-C dongle, or a dedicated USB DAC.
- **Honest Engineering:** Kessoku Wave does *not* claim to replace mature native C++ engines from (Any Music Player) overnight. Instead, it documents a transparent, phased journey into Android audio pipelines, gain staging, and DSP design.

---

## 🎧 Audio Pipeline & "Bypass" Strategy
A common frustration with stock Android players is the **Android AudioFlinger (System Mixer)**—which resamples audio (typically to 48 kHz) and applies a system limiter when signals approach `0 dBFS`. 

Kessoku Wave tackles this pragmatically in stages:
1. **Clean Lossless Decode (v0.1):** Decodes local FLAC/WAV to pure PCM via AndroidX Media3 without relying on stock Android `audiofx` sound effects.
2. **32-bit Float & Safe Headroom (v0.2):** Processes internal gain staging and custom EQ in 32-bit float with negative preamp headroom to prevent Android's system limiter from compressing dynamics on any device/IEM.
3. **USB Bit-Perfect Output (v0.3):** Utilizes Android 14+ official `AudioMixerAttributes` (`MIXER_BEHAVIOR_BIT_PERFECT`) to request a direct bypass path when connected to supported USB DACs.
4. **Native Audio Exploration (Long-Term):** Exploring C++ DSP via Android NDK and Google Oboe for low-latency / exclusive output paths.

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
- **Audio Engine:** AndroidX Media3 (ExoPlayer + `MediaSessionService`)
- **Future Exploration:** Custom Media3 `AudioProcessor` → C++ / Android NDK / Google Oboe

---

## 🗺️ Development Roadmap

### Phase 0 — Foundation (`v0.1`: "It Plays FLAC")
- [ ] Local music scanner with **Folder Hierarchy** browsing
- [ ] Lossless playback (FLAC, WAV, Opus, MP3) with 32-bit float output enabled
- [ ] Background playback & auto-pause on headphone/DAC disconnect
- [ ] Technical metadata display (Codec, Sample Rate, Bit Depth, Bitrate)

### Phase 1 — Signal Path & Custom DSP (`v0.2`)
- [ ] Custom Media3 `AudioProcessor` pipeline
- [ ] True A/B **DSP Bypass** toggle
- [ ] Preamp gain staging & clipping indicator (safe headroom)
- [ ] Parametric EQ foundation + *"150% Neutral"* reference preset

### Phase 2 — Direct Output & Polish (`v0.3`)
- [ ] Android 14+ USB DAC **Bit-Perfect** mode detection & toggle
- [ ] Detailed Signal Path view (Source → DSP → Output Device)
- [ ] EQ preset import/export

### Phase 3 — Native C++ Exploration (Long-Term)
- [ ] Porting DSP math to C++ via JNI / Android NDK
- [ ] Evaluating Google Oboe for exclusive audio output

---

## 📄 License
Distributed under the **MIT License** (or **GPLv3** if you want forks to stay open-source). Feel free to inspect, fork, and learn from the code.
