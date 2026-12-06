# 1video

A minimalistic Android video folder-player. Pick a folder, the app remembers it,
plays the videos inside sequentially, and resumes where you left off.

Inspired by the [mpesch 1by1 directory-player](https://mpesch3.de/1by1-android.html)
concept (folder-based sequential playback of media files), but scoped to
**video only** and built on modern AndroidX (Media3 / ExoPlayer + Jetpack
Compose).

## Features

- **Folder-based playback.** Scan `Downloads`, `Movies`, and `Documents`
  for all folders containing playable videos, or pick any folder manually
  via SAF; the app plays every video in it in natural order, then stops.
- **Video-only.** Audio files and sidecar files (`.srt`, `.txt`, etc.) are
  filtered out of the listing.
- **Free codecs.** Plays whatever Media3's default extractors cover:
  - Containers: MP4, MKV, WebM, OGG, TS, M2TS, FLV, MPG, WAV
  - Video:     H.264, H.265 (HEVC), AV1, VP8, VP9
  - Audio:     AAC, MP3, Opus, Vorbis, FLAC
- **Persists across launches.** The picked folder and the playback
  position of each video are remembered.
- **Resume from MM:SS.** On re-opening a video, if you've watched more
  than 5 seconds of it, you get a "Resume from MM:SS / Start over" choice.
- **Landscape fullscreen player.** Tapping a video rotates the activity
  to landscape, hides the status and navigation bars, extends content
  into the display cutout, keeps the screen awake while playing, and
  letterboxes 16:9 / 4:3 video inside the panel. Pressing back restores
  portrait and the picker.
- **MM:SS / MM:SS overlay** at the top of the player (auto-hides 7 seconds after playback starts; reappears on pause).
- **Bottom-right fill-screen toggle** (crop-to-fill vs letterbox; auto-hides 7 seconds after playback starts and reappears on pause or when controls are shown) and **bottom-left quick-pause button** while playing (auto-hides 7 seconds after playback starts).

## Stack

| Component            | Choice                                  |
| -------------------- | --------------------------------------- |
| Language             | Kotlin 2.0.21                           |
| UI                   | Jetpack Compose (BOM 2024.10.01)        |
| Player               | androidx.media3 1.4.1 (ExoPlayer + UI)  |
| Navigation           | androidx.navigation:navigation-compose  |
| Storage access       | SAF (ACTION_OPEN_DOCUMENT_TREE) only    |
| Min / target SDK     | 33 / 36 (compileSdk 36)                 |
| Build                | AGP 8.7.3, Gradle 8.10.2, JDK 17        |

## Permissions

Strictly minimal, no broad storage access:

| Permission                                  | Why                                                   |
| ------------------------------------------- | ----------------------------------------------------- |
| `FOREGROUND_SERVICE`                        | Promote the media session to a foreground service so  |
|                                             | playback survives when MainActivity is backgrounded.  |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK`         | Android 14+ typed FSP (required by manifest decl.).   |
| `POST_NOTIFICATIONS`                        | Android 13+ runtime prompt so the media notification  |
|                                             | actually shows.                                       |
| `WAKE_LOCK`                                 | Keep playback going with the screen off.              |
| `READ_MEDIA_VIDEO`                          | Optional runtime prompt used only when scanning       |
|                                             | `Downloads`, `Movies`, and `Documents` for folders.   |

Manual folder picking via SAF (`ACTION_OPEN_DOCUMENT_TREE`) still works
without granting `READ_MEDIA_VIDEO`.

The system "Use this folder" sheet inside the SAF picker is part of
Android's scoped-storage model and cannot be removed.

## Project layout

```
app/src/main/
├── AndroidManifest.xml
├── java/com/example/onebyone/
│   ├── MainActivity.kt           # binds PlaybackService -> MediaController
│   ├── PlaybackService.kt        # Media3 MediaSessionService + ExoPlayer
│   ├── data/
│   │   ├── PlaybackSource.kt     # SAF tree enum + VideoItem + size helper
│   │   ├── PrefsStore.kt         # remembers the picked folder URI
│   │   └── ResumeStore.kt        # remembers per-video playback position
│   └── ui/
│       ├── AppRoot.kt            # Compose Navigation, orientation lock
│       ├── CompositionLocals.kt  # MediaController CompositionLocal
│       ├── theme/Theme.kt
│       └── screen/
│           ├── PickerScreen.kt   # folder + video list
│           └── PlayerScreen.kt   # fullscreen player + resume prompt
└── res/                          # icon, theme, backup rules
```

## Build & run

Requires JDK 17 and the Android SDK (API 36 platform + build-tools 36
installed). `local.properties` points at the SDK:

```properties
sdk.dir=C:\\tools\\android-sdk
```

On Windows bash, set `JAVA_HOME` to a Windows-style path or `gradlew.bat`
refuses to start:

```bash
export JAVA_HOME="C:\\tools\\jdk-17.0.2"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On MIUI/Xiaomi devices, `adb install` fails with
`INSTALL_FAILED_USER_RESTRICTED` until
**Settings → Developer options → "Install via USB"** is enabled.

## Verified on

- **Device:** Redmi Note 14 Pro (`25113PN0EG`, codename `pudding`)
- **OS:** Android 17 / HyperOS 3 (`ro.build.version.sdk = 37`)
- **Panel:** 6.3" LTPO AMOLED, 1220×2656 (19.5:9), 120 Hz, HDR10+

End-to-end checks performed:

| Check                                                | Result |
| ---------------------------------------------------- | :----: |
| App launches, no `FATAL EXCEPTION`                   |   ✓    |
| Picker in portrait shows the 2 videos in the folder  |   ✓    |
| Tap video rotates activity to landscape (2656×1220)  |   ✓    |
| ExoPlayer reports `state=PLAYING(3)`, position advances 1× |   ✓    |
| MM:SS overlay updates each second                    |   ✓    |
| Pause button captures timestamp on tap               |   ✓    |
| Pressing back returns to portrait picker             |   ✓    |
| Resume prompt appears on re-open with saved position |   ✓    |

## Known limitations / next steps

- No shuffle / repeat toggle. Playback stops at the end of the last
  video (default ExoPlayer behavior). One line to change:
  `controller.repeatMode = Player.REPEAT_MODE_ALL`.
- No picture-in-picture.
- Resume granularity is per-video; the timestamp advances one position
  per pause, not on every tick (which keeps SharedPreferences light and
  avoids fighting Media3's own resume on rebuffer).
