# Multi Folder FTP

An open-source Android FTP server that exposes multiple shared folders as named directories in one FTP login. It uses Apache FtpServer and plain FTP only.

## Features

- On Android 11 and newer, grant Android's **Manage all files** special access and use the in-app file browser to browse mounted shared-storage volumes (internal storage, SD cards, and USB storage). The selected directories become the only paths exposed through FTP.
- The app checks for all-files access when it opens and guides you to Android settings if access is not enabled. The in-app browser does not launch Android's folder picker.
- Give each shared folder a virtual top-level name; rename or stop sharing it without renaming or deleting the underlying storage folder.
- Set each share to read/write or read-only.
- On the first launch with all-files access enabled and no existing shares, adds mounted internal storage and removable storage as read/write shares. Existing folder setups are left unchanged.
- Configure the FTP port (default `2121`), passive port range, username, and password (both default to `ftp`).
- Optionally allow anonymous FTP logins using username `anonymous` and a blank password; this is disabled by default.
- FTP settings can be expanded/collapsed; edits are remembered, and tapping **Start FTP server** validates and saves the settings before starting.
- A QR button beside the primary FTP address displays a scannable code, the address, and a copy action.
- Start/stop from the app, the persistent foreground-service notification, or the optional Quick Settings tile. The notification shows the primary address with copy and stop actions. A partial wake lock is held while the server runs.
- Displays one preferred IPv4 FTP URL, prioritizing private Wi-Fi and then hotspot/Ethernet; **Show all addresses** expands the other active interface addresses, including IPv6. The FTP listener binds to `0.0.0.0` so it accepts connections on every interface.
- Uses passive FTP, UTF-8 control/data listings, buffered transfers, SAF directory-listing caching, and supports FTP rename/delete operations when the selected document provider implements the corresponding SAF operations.
- Release builds use R8 and resource shrinking.

The virtual FTP root is `/`. For example, a folder shared as `Camera` appears at `/Camera`. Requests are normalized and rejected if they traverse above the virtual root or address a name that is not a configured share.

## Build and test

Requirements: Android Studio with Android SDK Platform 36 and JDK 17, or JDK 17 (the included Gradle wrapper downloads Gradle 8.13; the Android SDK is still required).

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

On macOS/Linux, run `bash ./gradlew :app:testDebugUnitTest`.

The focused unit tests cover virtual path mapping, unknown shares, path traversal attempts, Windows-safe share names, and blocking filesystem paths or symlinks that escape a selected share.

The release workflow also runs the unit tests and builds `:app:assembleRelease` with code shrinking and resource shrinking enabled. A release build intentionally fails if signing credentials are absent. For a local signed release, set these environment variables to the same values used in GitHub:

```text
ANDROID_KEYSTORE_PATH
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

The app's `applicationId` is `io.github.dp_sys.multifolderftp`; do not change it. Android preserves app data, including saved settings and folder definitions, when an APK with this ID is updated using the same signing key.

## One-time release signing setup

Create one upload/release key and keep a secure backup of the keystore and passwords. Never commit the keystore. The same key must be used for every release APK; losing it prevents install-over updates for users of the existing APK.

1. Install a JDK 17 and the GitHub CLI (`gh`), then authenticate for the `dp-sys/multi-folder-ftp` repository:

   ```powershell
   gh auth login
   ```

2. From a secure directory outside the repository, create the keystore. `keytool` prompts for the keystore password, certificate details, and key password. Record the alias and both passwords in a password manager. Use the same key password for each release:

   ```powershell
   keytool -genkeypair -v `
     -keystore .\multifolderftp-release.jks `
     -storetype JKS `
     -alias multifolderftp `
     -keyalg RSA `
     -keysize 4096 `
     -validity 10000
   ```

3. Base64-encode the keystore for the GitHub secret:

   ```powershell
   $base64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes(".\multifolderftp-release.jks"))
   ```

   Add it as a repository Actions secret:

   ```powershell
   gh secret set ANDROID_KEYSTORE_BASE64 --body $base64
   ```

4. In **GitHub → dp-sys/multi-folder-ftp → Settings → Secrets and variables → Actions**, choose **New repository secret** and add these three secrets:

   | Secret name | Value |
   | --- | --- |
   | `ANDROID_KEYSTORE_PASSWORD` | Password entered for the keystore |
   | `ANDROID_KEY_ALIAS` | `multifolderftp` |
   | `ANDROID_KEY_PASSWORD` | Password entered for the key |

5. Confirm all four secret names are present. Do not put secret values in workflow files, commits, or build logs.

On every push to `main`, GitHub Actions checks that all signing secrets exist, decodes the original keystore, runs the path tests, builds the minified signed release APK, and publishes it as a GitHub Release. Release tags start at `1.0` if no numeric version tag exists, then increment the minor number (`1.1`, `1.2`, ...); existing `build-*` tags do not affect this sequence. The release title and app version name match the tag, for example `Multi Folder FTP 1.0`, and the APK asset is named `Multi Folder FTP 1.0.apk`. The Android `versionCode` remains `github.run_number` and always increases. A missing secret or invalid keystore fails the workflow instead of producing an unsigned APK. The temporary decoded key is removed after the job.

## Connect

1. Install the app. The default username and password are both `ftp`; change them before using the server on a network you do not fully trust. To allow passwordless access, enable **Allow anonymous login**; FTP clients connect as `anonymous` with a blank password.
2. On Android 11+, approve **Allow access to manage all files** when prompted. On a first launch with no existing shares, mounted internal storage and removable storage are added as read/write shares. To add a specific folder, tap **Add folder** beside **Shared folders**, choose a mounted storage volume in the in-app browser, navigate to a directory, and choose **Share this folder**. The browser requires Android 11 or newer.
3. Choose the virtual name. Use **Read only** for any share that must not be modified.
4. Settings are remembered as you edit them; **Save settings** remains available. Starting the server also validates and saves the current settings. Use one of the displayed interface addresses on the same Wi-Fi or the phone's hotspot.
5. In a compatible FTP client or Windows File Explorer address bar, enter the displayed address, for example `ftp://192.168.1.23:2121`, then sign in using the configured FTP username and password. Use passive mode in clients that offer a connection-mode setting.
6. If connecting across a router rather than the same local network, forward the FTP control port and the entire configured passive range to the phone. Phone hotspot clients generally connect directly to the hotspot address shown by the app.
7. To use the Quick Settings tile, add **FTP server** from Android's tile editor. Tapping it toggles the server; if no folders are shared, it opens the app with a reminder to add one.

## Security and storage notes

- FTP is unencrypted: credentials and file contents travel in clear text. Use only on trusted private networks; do not expose this service directly to the public internet.
- Anonymous FTP access is disabled by default. When enabled, anyone who can reach the server can log in as `anonymous` with a blank password and modify shares unless they are marked read-only.
- **Manage all files** is a powerful Android special access. It allows the app to browse shared storage volumes; FTP users can only access the folders explicitly added to the virtual FTP root. Android still blocks protected app-data directories such as `/Android/data`. Google Play restricts this permission to qualifying core use cases, such as file managers; obtain it from Android Settings when installing outside Google Play.
- The app stores FTP settings, selected folder paths, and SAF tree URIs in private app preferences. Android's all-files access and persisted SAF grants are managed separately and normally survive an app update.
- The server uses a sticky foreground service with a partial wake lock and is configured to remain running when the app is dismissed from Recents. Android can still stop it after a force-stop, reboot, or device-specific background restriction; no app can guarantee survival in those cases.
- Previously saved SAF folder shares remain available, but new folders are added with the in-app browser and all-files access. Android still restricts protected locations such as `/Android/data`.
- Changes to sharing settings take effect after stopping and starting the FTP server.
