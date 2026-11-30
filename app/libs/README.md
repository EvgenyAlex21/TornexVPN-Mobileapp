# libbox.aar

Native sing-box core (libbox) used through reflection by `LibboxRuntimeInitializer` / `LibboxCommandRuntime`.

* Source: official sing-box **v1.14.6** release, `SFA-1.14.6-arm64-v8a.apk`
  (SHA-256 `8b4d39ac747e86ad88b0f45db299e2cff289dfa9b3ba66e16c612b63b0838f16`).
* `jni/arm64-v8a/libbox.so` SHA-256 `a36f485668bf5893ffd08b6db550390a1f03bf6f793df1b71dd0ac6785acf74f` (16 KB page aligned).
* `classes.jar`: the `go.*` and `io.nekohasekai.libbox.*` classes from that APK, converted with dex2jar.
* ABIs: **arm64-v8a only**. For armeabi-v7a / x86_64 run
  `python3 tools/fetch_libbox.py --abis arm64-v8a armeabi-v7a x86_64` and adjust `ndk.abiFilters` in `app/build.gradle.kts`.
* License: sing-box is GPL-3.0-or-later with the name restriction from its repository; see THIRD_PARTY_NOTICES.md.
  Source: https://github.com/SagerNet/sing-box
