# Veax AI — Android APK

Android app source extracted from `veax-ai-updated.zip`. This version includes AI chat, API provider configuration, conversation history, saved items, voice features and tools. Availability of AI features depends on provider configuration and network access.

## APK details

| Item | Value |
| --- | --- |
| Version | 2.0.0 (versionCode 2) |
| Application ID | `com.aistudio.veaxai.krmvtz` |
| Minimum Android | Android 7.0 (API 24) |
| Target SDK | 36 |
| Source | `veax-ai-updated.zip` |

## Download APK (test only)

[**Download Veax AI v2.0.0 test APK**](https://github.com/HasibApps/apk-08/releases/download/v2.0.0-test/veax-ai-v2.0.0-test.apk) · [Test release and checksum](https://github.com/HasibApps/apk-08/releases/tag/v2.0.0-test)

This APK is signed with a **new one-off test key**, not the v1 key. It is not a verified update and may conflict with an existing installation. **Do not uninstall v1** to install it: uninstalling may erase your data. Try it on a separate device. The one-off key is not retained, so future builds cannot update this test APK. The production v2.0.0 release has not yet been published.

## Updating from v1.0.0

Do not uninstall v1 to try an update. Android requires the **same application ID and signing certificate** and a higher version code. The v1 APK and its signing key are not included in this repository, so compatibility cannot currently be confirmed. In particular, the separate Phase 1 ZIP uses `com.veax.ai`, which differs from this project's ID. If your actual v1 APK uses that ID, the current v2 build cannot update it; the app's configuration (including Firebase) must first be adapted and tested. Uninstalling an app may delete its data.

## Build and release with GitHub Actions

The workflow builds an unsigned APK on branch pushes and signs a one-off test prerelease if it does not already exist. The test release is not a production update. A manually dispatched production publish run signs the APK and checks its certificate, package ID and version code against the original v1 reference before creating release `v2.0.0`. The production publish run fails rather than generating a new key or publishing an incompatible APK.

Repository administrators should configure these **Actions secrets** using the original v1 signing key; never commit the key or passwords:

- `ANDROID_KEYSTORE_BASE64`: base64-encoded original signing keystore (`base64 -w 0 your-release.jks` on Linux).
- `ANDROID_STORE_PASSWORD`: keystore password.
- `ANDROID_KEY_ALIAS`: original signing key alias.
- `ANDROID_KEY_PASSWORD`: signing key password.

Set these **Actions variables** from the actual installed/distributed v1 APK, not from guesses:

- `V1_APPLICATION_ID`: package name.
- `V1_VERSION_CODE`: numeric version code.
- `V1_CERT_SHA256`: signer certificate SHA-256 digest (one signer only).

With Android SDK build tools installed, inspect the trusted original v1 APK with `aapt dump badging v1.apk` and `apksigner verify --verbose --print-certs v1.apk`. Record the package name, versionCode and `Signer #1 certificate SHA-256 digest`. Confirm they describe the copy installed by users. If the v1 versionCode is 2 or higher, raise the v2 versionCode above it in `app/build.gradle.kts` before releasing. If v1 has multiple signers or uses signing-certificate rotation, the workflow's single-certificate check is not sufficient; do not publish until the signing lineage is assessed.

After configuration, make the workflow available on the repository’s default branch (for example, by merging this branch). GitHub only offers `workflow_dispatch` for workflows present on the default branch. Then select **Actions → Build and verify Veax AI APK → Run workflow**, choose the desired branch and enable `publish`. The workflow uploads `veax-ai-v2.0.0.apk` and a SHA-256 checksum only if all checks pass. Repository Actions settings must permit the workflow to write contents. Verify on a test device by installing over v1 without uninstalling and checking existing data before broad distribution.

For local development, open the extracted project in Android Studio with JDK 21 and Gradle 9.3.1. API functionality may require provider credentials and Firebase/App Check configuration. Do not embed private API keys or keystores in source control.
