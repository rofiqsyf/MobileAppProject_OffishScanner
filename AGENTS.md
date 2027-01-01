# OffishScanner — Workspace Rules

## Build & Distribution
- **APK ABI target:** For `.apk` builds, export **`arm64-v8a` only** (`splits.abi.include("arm64-v8a")`, `isUniversalApk = false`). Keep `bundle.abi.enableSplit = true` for `.aab` Play Store builds.
- **Native libraries (`.so`):** Never commit prebuilt `.so` binaries to Git (`app/src/main/jniLibs/**/*.so` stays in `.gitignore`). Build them via GitHub Actions (`.github/workflows/build-wordcraft-android.yml`).

## Machine & Shell Constraints (Windows)
- **Drive `D:` only:** Put all tool installations, downloads, `GRADLE_USER_HOME`, `TEMP`, `TMP`, and `java.io.tmpdir` on drive `D:` (e.g., `D:\Ngoding\offish\.gradle\user-home` and `D:\Ngoding\offish\.gradle\tmp`). Do not write caches or toolchains to drive `C:`.
- **Low-memory Gradle flags (PowerShell 5.1):** Run Gradle with `--max-workers=1 --no-daemon` and quote the JVM flag: `"-Dorg.gradle.jvmargs=-Xmx576m -XX:+UseSerialGC"` (use lower heap if virtual memory is tight). Do not use bash `&&` or `||` chaining in PowerShell 5.1.

## UI Copy
- Keep all user-facing strings minimal and professional. Never display internal engine, model, library, or algorithm names to end users.
