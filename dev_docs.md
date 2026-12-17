# Developer Documentation

This document covers the project architecture, local build and test commands, and release maintenance. The consumer guide is in [README.md](README.md).

## Project overview

Multi Folder FTP is a native Android application written in Kotlin with Android XML layouts. It runs Apache FtpServer and exposes configured shared folders as named directories beneath one virtual FTP root. FTP is plain, unencrypted FTP.

### Main components

- `MainActivity.kt` owns the UI, settings editor, theme, storage browser, network address display, QR generation, and server controls.
- `FtpServerService.kt` runs the FTP server as a foreground service, validates configured shares, holds a partial wake lock, and manages the running notification.
- `FtpQuickSettingsTileService.kt` implements the optional Quick Settings toggle.
- `AppSettings.kt` stores FTP settings, in-progress settings drafts, folder definitions, and server state in private shared preferences.
- `SharedFolder.kt` represents a share backed either by a filesystem path or a Storage Access Framework (SAF) tree URI.
- `SafFileSystemFactory.kt` maps FTP paths to configured shares and implements FTP file operations over filesystem and SAF-backed folders.
- `VirtualPathResolver.kt` normalizes FTP paths and blocks traversal outside the virtual root.
- `FileSharePathResolver.kt` keeps filesystem shares within their selected roots, including protection against escaping paths and symlinks.
- `PrimaryNetworkAddressSelector.kt` chooses the preferred IPv4 address shown in the app and running notification.

### Technical details

- Android application ID and namespace: `io.github.dp_sys.multifolderftp`.
- Minimum Android version: API 26 (Android 8.0).
- Compile and target SDK: API 36.
- Java and Kotlin bytecode target: Java 17.
- Gradle wrapper: Gradle 8.13.
- Main dependencies: AndroidX Core KTX 1.17.0, AndroidX Activity 1.10.1, Apache FtpServer 1.2.0, SLF4J Android 1.7.36, and ZXing Core 3.5.4.

## FTP behavior

- The virtual FTP root is `/`. A share named `Camera` appears as `/Camera`.
- The listener binds to `0.0.0.0` and uses passive FTP. Defaults are control port `2121` and passive range `50000-50100`.
- Listings use UTF-8 and buffered file transfers. SAF listings use a short-lived cache.
- Filesystem shares require Android 11 or newer and all-files access. SAF shares require valid persisted read and write URI grants.
- Read-only shares reject mutating FTP operations even though the configured FTP user has write authority for writable shares.
- SAF rename, delete, and other mutations depend on the selected document provider supporting those operations.
- Anonymous login is optional and disabled by default. The regular account defaults to `ftp` / `ftp`.
- The service declares the `connectedDevice` foreground-service type, returns `START_STICKY`, posts an ongoing notification while starting/running, and uses a partial wake lock while active. The manifest sets `stopWithTask="false"` so dismissing the app task does not normally stop the service. Android system stop controls, force-stop, reboot, or manufacturer-specific background policies can still stop it.
- The Quick Settings tile must be added by the user through Android’s tile editor.

## Settings and storage

FTP settings and folder definitions are saved in the `multi_folder_ftp` preferences file. Valid FTP settings are saved as edits are made, while invalid in-progress values are stored as a draft so they can be restored and corrected later. Starting the server validates and saves the current settings. Theme and UI appearance preferences use the `appearance` preferences file.

On Android 11 and newer, the app asks for Android’s special **Manage all files** access to browse mounted storage volumes. On first launch after access is enabled, it adds mounted internal and removable volumes as read/write shares. Existing shares and their saved read-only choices are preserved. Users can browse to a more specific directory instead.

Filesystem and SAF shares are represented differently in preferences. SAF grants are managed by Android and may become invalid if the provider or permission changes. The app checks grants and filesystem availability before starting the server.

## Build and test

### Requirements

- JDK 17.
- Android SDK Platform 36 and Android Build Tools 36.0.0.
- The included Gradle wrapper downloads Gradle 8.13. The Android SDK remains a separate requirement.

Run the unit tests on Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Run the unit tests on macOS or Linux:

```bash
bash ./gradlew :app:testDebugUnitTest
```

Build a debug APK:

```bash
./gradlew :app:assembleDebug
```

The unit tests cover FTP settings validation, virtual path mapping, unknown shares, path traversal attempts, Windows-safe share names, network address selection, and protection against filesystem paths or symlinks escaping a selected share.

Release builds enable R8 and resource shrinking. The Gradle configuration intentionally fails release builds without all four signing environment variables:

```text
ANDROID_KEYSTORE_PATH
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

Do not commit keystores or secret values. Keep a secure backup of the release key; the same signing key is needed for users to install updates over an existing release.

## GitHub Actions release workflow

The workflow is `.github/workflows/release.yml`. It runs on every push to `main` and:

1. Checks that the four signing secrets are configured and decodes the original upload/release keystore into a temporary file.
2. Sets up JDK 17 and Android SDK Platform 36 / Build Tools 36.0.0.
3. Runs `:app:testDebugUnitTest`.
4. Builds a minified, signed release APK with `:app:assembleRelease`.
5. Publishes the APK as a GitHub Release and removes the temporary keystore.

The Android version code is the GitHub Actions run number. Release tags start at `1.0` if no numeric `major.minor` tag exists and then increment the minor number. The release title and version name use the tag, and the APK asset is named `Multi Folder FTP <version>.apk`.

### Initial release signing setup

Create one release key in a secure directory outside the repository. Never commit the generated keystore.

```powershell
keytool -genkeypair -v `
  -keystore .\multifolderftp-release.jks `
  -storetype JKS `
  -alias multifolderftp `
  -keyalg RSA `
  -keysize 4096 `
  -validity 10000
```

Base64-encode the keystore and add it to repository Actions secrets:

```powershell
$base64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes(".\multifolderftp-release.jks"))
gh secret set ANDROID_KEYSTORE_BASE64 --body $base64
```

Add these additional repository Actions secrets using the values from key creation:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | `multifolderftp` |
| `ANDROID_KEY_PASSWORD` | Key password |

The workflow also requires `ANDROID_KEYSTORE_BASE64`. Confirm all four names are configured. Never print secret values in workflow logs or include them in source control.

The `applicationId` is `io.github.dp_sys.multifolderftp`; changing it creates a different Android app and prevents normal install-over updates. R8 rules in `app/proguard-rules.pro` preserve reflective Apache MINA constructors needed by the FTP server.
