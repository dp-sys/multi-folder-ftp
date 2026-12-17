# Multi Folder FTP

Turn your Android phone into a simple FTP server and share selected storage folders with computers and other devices on your local network.

[Download the latest official APK](https://github.com/dp-sys/multi-folder-ftp/releases/latest)

<p align="center"><a href="https://github.com/dp-sys/multi-folder-ftp/releases/download/1.18/Multi.Folder.FTP.1.18.apk"><img src="img/download.webp" alt="Download Multi Folder FTP APK" width="70%"></a></p>

## Screenshots

### Light theme

| App | App | App |
|---|---|---|
| ![Light theme screenshot 1](img/L1.jpg) | ![Light theme screenshot 2](img/L2.jpg) | ![Light theme screenshot 3](img/L3.jpg) |

#### Notifications

| Running server notification | MF-FTP Quick Settings tile |
|---|---|
| ![Running server notification](img/Notification.jpg) | ![MF-FTP Quick Settings tile](img/Notification_Tile.jpg) |

### In Windows File Explorer

![FTP server in Windows File Explorer](img/winFileExplorer.png)

### Dark theme

| App | App | App |
|---|---|---|
| ![Dark theme screenshot 1](img/D1.jpg) | ![Dark theme screenshot 2](img/D2.jpg) | ![Dark theme screenshot 3](img/D3.jpg) |

## Requirements

The app requires **Android 8.0 Oreo (API 26) or newer**. The release is a **universal APK**, not limited to one CPU architecture; the project doesn’t configure ABI-specific APK splits or filters in `app/build.gradle.kts`.

## What you can do

- Share more than one folder in a single FTP connection. Each folder appears under the name you choose.
- Choose whether each shared folder is read/write or read-only.
- See your FTP address in the app, show other network addresses, or display a QR code for the primary address.
- Start and stop the server in the app, from its notification, or from the optional **MF-FTP** Quick Settings tile.
- Choose light or dark appearance. Your FTP settings are remembered between launches.

## Get started

1. Install the app. The default FTP username and password are both `ftp`.
2. On Android 11 or newer, allow **Manage all files** access when Android asks. This lets the in-app browser find storage folders.
3. On first launch after storage access is enabled, the app automatically adds mounted internal and removable storage as **read/write** shares. Any folders you already shared are kept. You can change a share to read-only in the app. To share a specific folder instead, tap **Add folder**, browse to it, and choose **Share this folder**.
4. Expand **FTP settings** to change the port, username, password, or anonymous access option. Changes are remembered as you edit them. The default FTP port is `2121`.
5. Tap **Start FTP server**. The app saves and checks your settings before starting.
6. Connect from an FTP client on the same Wi-Fi network or connected to your phone’s hotspot. Enter the address shown in the app and sign in with your FTP password. When anonymous access is off, the address includes your configured username. In Windows File Explorer, uncheck **Log on anonymously** if asked. Use passive mode in your FTP client if it offers a connection-mode option.

Tap the QR icon beside the primary address to show its QR code and copy the address. You can also copy the address from the running notification.

The app selects a preferred IPv4 address for quick connection. Tap **Show all addresses** to see other active network addresses, including IPv6 addresses. Changes to shared-folder access take effect after you stop and start the server again.

To add the **MF-FTP** Quick Settings tile, open Android’s Quick Settings panel, tap its edit button, and add the tile. Android requires users to add tiles themselves. Tapping the tile toggles the server.

## Security and network access

FTP does not encrypt passwords or file transfers. Use the server only on a trusted private network. Avoid exposing it to the public internet or forwarding its ports through a router unless you understand the risks.

The first-launch storage shares are read/write. Set them to read-only if FTP clients should not change their contents. Anonymous access is off by default; when enabled, anyone who can reach the server can sign in as `anonymous` with a blank password. Anonymous users can modify any share that is not read-only.

The app uses Android’s **Manage all files** access to browse mounted storage on Android 11 and newer. FTP clients can access only configured shares, and Android continues to restrict protected locations such as `/Android/data`. You can remove a share from the app without deleting its original files.

## Help

- **No FTP address appears:** connect the phone to Wi-Fi or turn on its hotspot, then check **Show all addresses**.
- **A computer cannot connect:** confirm both devices are on the same local network and that the FTP server is running. Check that the client uses passive mode.
- **A folder is unavailable:** make sure its storage is mounted and that Android storage access is still enabled.
- **The server stops:** Android lets users stop foreground services from system controls. Some device manufacturers also apply additional background restrictions.

For build instructions, project structure, tests, and release maintenance, see [Developer documentation](dev_docs.md).

## 🔒 APK Security & Release Transparency

### Official APK Build Process

All official release APKs are generated through **GitHub Actions**, using automated workflows.

- **No pre-built APKs are manually uploaded as official releases.**
- **APK generation is performed through GitHub Actions workflows**, not through a manually modified APK.
- The release build process is automated and associated with this project's GitHub repository.
- Official APKs are published through the GitHub Releases page after the automated build process.
- The APK build process is intended to maintain transparency and reduce the risk of unauthorized or modified APK distribution.

### 🛡️ Security & Trust

We prioritize user security and transparency.

- Official APKs are distributed through this project's GitHub Releases page.
- Users are encouraged to download APKs only from the official repository.
- The source code and GitHub Actions workflows are available for public inspection.
- Avoid downloading APKs from unofficial websites or third-party sources.
- Users can inspect the release workflow and build logs to understand how official APKs are generated.

### Important Security Statement

The official release APKs are built using the GitHub Actions CI/CD pipeline associated with this repository. This provides transparency into the build and release process.

**Our goal is to provide trustworthy, transparent, and secure APK releases.**

Automated builds and publicly available source code help users independently review the build process. However, no software can be guaranteed 100% malware-free solely because it is built using GitHub Actions.
