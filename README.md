![OperaGram](media/readme/operagram-banner.png)

# OperaGram for Android

Signed universal Android client. Choose between the official Telegram network and the OperaGram server at operagram.nightwolf.shop:2398. Adding or editing other servers is disabled.

Download builds from [GitHub Releases](https://github.com/ImSoheilPx/operagram-android-client/releases).

App links use `oprag://`; official Telegram links continue to use `tg://`.

## Build and release

Run the **Build and release** workflow from the Actions tab with version `v0.1.0`. GitHub Actions compiles the application and publishes the release only after the build succeeds.

The Android workflow requires repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD`. The signing alias is `operagram`. Keep a private backup of the signing key for future updates.

For a local build, use JDK 21, the Android SDK 36, NDK 27.2.12479018 and CMake 3.22.1, then run `./gradlew :TMessagesProj_AppStandalone:assembleAfatStandalone`.

## Verify a download

Download `OperaGram.apk` and `SHA256SUMS` from the same GitHub release. Compare the APK's SHA-256 with the value in `SHA256SUMS` before installing. On Windows, run `Get-FileHash .\OperaGram.apk -Algorithm SHA256`; on Linux, run `sha256sum --check SHA256SUMS`. A damaged download can have the expected file size while Android rejects its signature.

Release publication now requires APK signature and ZIP integrity checks, plus an installation test on an Android 16 emulator. The **Verify published Android APK** workflow can repeat those checks for an existing release.

## License

See `LICENSE` and the retained source copyright notices.
