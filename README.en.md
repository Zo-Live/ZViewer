<div align="center">

<img src="assets/icon.svg" alt="ZViewer icon" width="96" height="96">

# ZViewer

[简体中文](README.md) | [**English**](README.en.md)

[![Release](https://img.shields.io/github/v/release/Zo-Live/ZViewer?label=release&style=flat-square)](https://github.com/Zo-Live/ZViewer/releases/latest) [![License](https://img.shields.io/github/license/Zo-Live/ZViewer?style=flat-square)](LICENSE) [![Platform](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white&style=flat-square)](#install-and-start-reading) [![Kotlin](https://img.shields.io/badge/Kotlin-2.1.21-7F52FF?logo=kotlin&logoColor=white&style=flat-square)](https://kotlinlang.org) [![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white&style=flat-square)](https://developer.android.com/compose)

**A native Android comic reader with support for animated images.**

</div>

## Install and Start Reading

Supports Android 10 and later; the universal APK works on mainstream phones and emulators.

On first launch, tap "Select library folder", navigate to your comic directory in the system file picker, tap "Use this folder", and grant access. The app scans the directory and remembers the permission, so later launches open directly to the library.

Android usually does not allow granting access to the internal storage root, the Download root, or Android/data. Create a specific comic subfolder, such as `Download/comics`, and select that. The app does not need the "All files access" permission.

## Features

| Category        | Support                                                                                                  |
| --------------- | -------------------------------------------------------------------------------------------------------- |
| Comic sources   | ZIP / CBZ, RAR / CBR, 7Z, PDF, image folders, video folders                                              |
| Static images   | JPG, JPEG, PNG, WebP, BMP, HEIF, HEIC, AVIF                                                              |
| Animated images | APNG, Animated WebP, GIF, Animated AVIF                                                                  |
| Video           | MP4, M4V, MKV, WebM, AVI, MOV, 3GP, MPG, MPEG, TS, MTS, M2TS, FLV, WMV, OGV, and more                    |
| Library         | Recursive scan, search, reading-status filter, recently read, favorites                                  |
| Reading         | Vertical or horizontal scrolling and paging, right-to-left navigation, mixed images and videos, looping, auto-saved progress |

- The interface defaults to Simplified Chinese. Choose Traditional Chinese, English, or Japanese under Settings → Preferences → Language.
- Long-press any comic cover to manage favorites in bulk.
- Tap the page number in the reader toolbar, then enter the page number you want to jump to.
- On the video screen, press and hold, then swipe up and release to keep the current video at 2× speed. Press and hold, then swipe down and release to return to 1× speed.
- Long-press the playback speed in the video toolbar to lock or unlock that speed for all videos in the comic.
- If something goes wrong, enable "Diagnostic log" in Settings and pick a log folder, then share the log file with the developer after reproducing the issue.

## Format Support and Limitations

- Images or videos directly contained in a folder form one book. Each subdirectory is scanned separately. The same book can contain both images and videos.
- Video codec support depends on the device's Media3 / system decoders; HEIF / HEIC display also depends on the device, and animated HEIF is not supported.
- PDFs are supported only at the library root or in uncompressed subdirectories; PDFs inside archives must be extracted first.
- 7Z solid archives need their whole content prepared on first open, so larger books take longer to open.
- Encrypted archives, multi-volume files, password-protected PDFs, and DRM content are not supported yet; decrypt or extract them to a folder first.

## Privacy and Data

ZViewer contains no accounts or ads. Reading history, covers, and caches stay on the device. Network access is used only to check for and download updates from GitHub; reading files are never uploaded. Checking for updates at startup is off by default and can be enabled in Settings.

- Archives are fully extracted on first read, and the extracted content counts toward the reading cache.
- When the reading cache reaches the configured limit, cleanup removes idle files and preserves originals, covers, reading history, and favorites. A setting can remove other libraries’ cached files and covers when you switch libraries.

## Local Build

Requires JDK 17 and Android SDK 36; the project ships with a Gradle wrapper.

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME="$HOME/Android"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

You can also set `sdk.dir` in an untracked `local.properties`.

## Release Build and Signing

The key is located at `.signing/zviewer-release.jks` with alias `zviewer`; passwords are passed via `ZVIEWER_STORE_PASSWORD` and `ZVIEWER_KEY_PASSWORD`.

```sh
./gradlew :app:assembleRelease
```

Development release builds go to `app/build/outputs/apk/release/`. Download official APKs from GitHub Releases and find their SHA-256 checksums in `dist/`.

The private key and passwords must not be committed to Git, and `.signing/` must be backed up separately and securely. Later releases must use the same key and an incremented `versionCode`, or installed apps cannot be upgraded in place.

## Testing and Implementation Docs

- [Development plan](docs/开发计划.md) · [Architecture and compatibility](docs/架构与兼容性.md) · [Test log](docs/测试记录.md)
- Core logic tests are in `app/src/test/`, device format integration tests are in `app/src/androidTest/`, and fixtures are generated by `tools/generate_fixtures.py`.

## Open Source Components

Built on open source components including [AndroidX / Compose](https://github.com/androidx/androidx), [Media3](https://github.com/androidx/media), the [Android Open Source Project](https://android.googlesource.com/platform/frameworks/base/), [Kotlin](https://github.com/JetBrains/kotlin), [libarchive](https://github.com/libarchive/libarchive), [APNG4Android](https://github.com/penfeizhou/APNG4Android), and [libavif](https://github.com/AOMediaCodec/libavif).

## License

MIT
