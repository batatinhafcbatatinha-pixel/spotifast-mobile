# Performance notes

## 2026-12-16 — Android release APK size

| Metric (release APK, signed with the debug key) | Before | After |
| --- | --- | --- |
| `app-arm64-v8a-release.apk` | 11,004,231 B | 10,629,811 B (-374,420 B, -3.4%) |
| `app-x86_64-release.apk` | 11,694,145 B | 11,319,725 B (-374,420 B, -3.2%) |
| `resources.arsc` (stored uncompressed, also mapped at runtime) | 534,028 B | 159,608 B (-70%) |
| Resource configurations in the APK (`aapt2 dump configurations`) | 92 | 11 |

Change: `androidResources.localeFilters` in `android/app/build.gradle.kts` keeps only the
languages the app is translated into (en, de, es, fr, it, pt). AndroidX, Material 3 and
Media3 shipped their own strings for ~80 more locales, which could never appear next to an
interface that is only in those six languages. `aapt2 dump resources` confirms every app
string still has its de/fr/es/it/pt translation; Brazilian and European Portuguese
resolve to `values-pt` as before.

Method:

- Built from a clean `git archive HEAD` copy (the working tree has unrelated in-progress
  files), with the same prebuilt `libspotifast_android.so` on both sides:
  `JAVA_HOME=<jdk 21> ./gradlew assembleRelease -PskipRust`, then `stat -c %s` on the APKs
  and `unzip -lv` / `aapt2 dump configurations` on the arm64 APK. Builds are deterministic:
  rebuilding the baseline reproduced the earlier APK byte for byte (11,004,231 B).
- `./gradlew testDebugUnitTest -PskipRust`: 53 tests, 0 failures after the change.

Looked at and left alone:

- **Rust release profile** (`android/core/Cargo.toml`) is already `opt-level = "s"`,
  `lto = "fat"`, `codegen-units = 1`, `strip = true`. `panic = "abort"` is not safe here:
  `jni_api.rs` and `ffi.rs` turn panics into Java exceptions / errors with `catch_unwind`,
  which abort would replace with a crash.
- **`opt-level = "z"`** measured for arm64 (`CARGO_PROFILE_RELEASE_OPT_LEVEL=z cargo ndk -t
  arm64-v8a -P 26 build --release`): 8,629,080 B -> 8,291,632 B (-337 KB, -3.9%). Not
  adopted: the library decrypts and decodes the audio stream, and the speed cost on a phone
  could not be measured here (no device or emulator used).
- **Compressed native libraries** (`jniLibs.useLegacyPackaging = true`): the 8.6 MB library
  gzips to ~3.7 MB, so the download would shrink by ~4.9 MB, but Android would then extract
  it on install (more storage in total, slower install, no direct mmap from the APK). A
  trade-off for the maintainer, not a clear win, so unchanged.
- **R8 / resource shrinking** are already on for release. `classes.dex` is 3.3 MB (mostly
  Compose and Material 3 after shrinking).
- **Polling**: `NativePlayer` asks the core for its state every 500 ms while the playback
  service lives (needed to count listening time), and `AppViewModel` every 500 ms while
  the app is visible. Each is one JNI call returning a small JSON object; the media session
  is only invalidated when the JSON changes. Its CPU/battery cost could not be measured
  without a device, so nothing was changed.
- **Startup**: `SpotifastApp.onCreate` loads the native library and builds the tokio runtime
  and HTTP client on the main thread; `PlayLog` already reads its file on a background
  thread. Not measurable without a device, so unchanged.
- iOS could not be built here.
