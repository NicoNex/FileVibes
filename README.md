<p align="center"><img src="docs/icon.svg" width="128" alt="FileVibes app icon: a half-open blue folder"></p>

<h1 align="center">FileVibes</h1>

<p align="center">
  <strong>An open source Android file manager for your phone, your NAS and your USB drives. Browse SMB, NFS, SFTP, FTP and WebDAV like any folder, and eject drives safely.</strong>
</p>

<p align="center">
  <a href="https://github.com/NicoNex/FileVibes/releases/tag/latest"><img alt="Download APK" src="https://img.shields.io/badge/download-APK-2ea44f?logo=android&logoColor=white"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
  <img alt="Android 11+" src="https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white">
  <a href="https://github.com/NicoNex/FileVibes/actions/workflows/release.yml"><img alt="Release build" src="https://github.com/NicoNex/FileVibes/actions/workflows/release.yml/badge.svg"></a>
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white">
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_home.png" width="240" alt="FileVibes home screen: free space on the phone, downloads, favorite folders and a USB drive with an eject button">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_server_files.png" width="240" alt="Photo thumbnails from a Windows SMB share in the FileVibes Android file manager">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/08_files_dark.png" width="240" alt="Three photos selected in FileVibes, each still showing its picture, with the dark theme">
</p>

Your photos are on the phone, your films are on the NAS and the file you need is on a USB stick. FileVibes puts them on one screen, and copies between any two of them.

**[Download filevibes.apk](https://github.com/NicoNex/FileVibes/releases/download/latest/filevibes.apk)** (Android 11 or newer). It's free software, with no ads and no trackers.

## What you can do with it

### Open your NAS and servers

| Protocol | Works with |
|---|---|
| **SMB 2 and 3** | Windows shares, macOS, Samba, most NAS boxes |
| **NFS v3 and v4** | Linux and Unix servers, NAS boxes. No root needed |
| **SFTP** | Any computer you reach over SSH, with a password or a private key |
| **FTP and FTPS** | Routers, cameras, web hosts |
| **WebDAV** | Nextcloud, ownCloud, web servers |
| **Other apps** | Any folder an app shares through Android's file picker, such as a cloud drive |

- **FileVibes looks for servers on your Wi-Fi.** Pick one from the list, or type its address.
- **Films play straight from the server.** Your video player can skip ahead without downloading the whole file.
- **Photos on a server get thumbnails**, kept on the phone for the next visit.
- **You decide which servers to trust.** FileVibes shows the fingerprint of a new SSH key or self-signed certificate and asks. It warns you if the key ever changes.
- **Passwords are encrypted** with a key held in the Android Keystore.

### Unplug USB drives without losing files

Tap eject. FileVibes lets go of the drive and writes everything still in memory out to it. If a copy is running, you choose whether to wait or stop it.

Android lets only the system unmount a drive, so FileVibes then opens the drive's own page in Settings, where you tap **Eject**. If you use [Shizuku](https://shizuku.rikka.app), that last tap goes away and the drive is ejected from inside FileVibes.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_safe_eject.png" width="240" alt="Safely ejecting a USB drive on Android with FileVibes">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_add_server.png" width="240" alt="Adding an SMB, NFS, SFTP, FTP or WebDAV server in FileVibes">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06_storage_analysis.png" width="240" alt="Storage analysis listing the largest files on an Android phone">
</p>

### Edit config files where they are

Tap `known_hosts`, `authorized_keys` or any other file without an extension. FileVibes looks at what is inside, not at the name, and opens it in its own editor. Change it, tap save, and it's saved on the phone, the NAS or the SSH server it came from, with its permissions kept.

- **Open as text** in a file's menu opens anything in the editor, whatever FileVibes makes of it.
- **Line numbers and a monospaced font.** Long lines run on sideways, so code keeps its shape. **Wrap lines** folds them instead.
- **Pinch to change the text size.** FileVibes remembers it.
- **Find and undo**, in files up to 8 MB. Up to 16 MB you can read them.
- **Encoding and line endings stay as they were**, Windows ones included.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/09_text_editor.png" width="240" alt="Editing an SSH config file on Android in the FileVibes text editor, with line numbers">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/07_home_dark.png" width="240" alt="Favorite folders, a USB drive and SFTP, SMB and NFS servers on the FileVibes home screen, dark theme">
</p>

### Use the whole width of a tablet

On a wide screen FileVibes shows your drives and servers in a column beside the files. Turn on **Two panes** to keep two folders open, a server on the left and the tablet on the right, for example. Everything adapts when you rotate or fold the device.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/02_two_panes.png" width="760" alt="Dual pane file manager on an Android tablet: an SMB share on the left, local documents on the right">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/01_home.png" width="376" alt="FileVibes home screen on an Android tablet">
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/03_two_panes_dark.png" width="376" alt="Two panes on an Android tablet with the dark theme">
</p>

### Get everyday work done

- **Cut, copy and paste, or pick "Move to…"** and choose the folder, on the phone, a USB drive or a server. Duplicate files and copy their path from the same menu.
- **Sort by name, date modified, date added, size or type**, in either direction, with folders first.
- **Copy, move and delete in the background**, with progress and a cancel button in the notification. A cancelled or interrupted copy leaves no half-written file.
- **Undo a deletion.** Files deleted from the phone or a USB drive wait in the trash for 30 days.
- **Rename one file or a hundred.** "Trip" becomes `Trip 01.jpg`, `Trip 02.jpg` and so on.
- **Search** by name and kind, on the phone and on servers.
- **Zip and unzip.** FileVibes creates zip files and unpacks zip, 7z, tar, gz, bz2 and xz.
- **Find what fills your storage.** The analysis lists the largest files and folders.
- **Keep favorite folders on the home screen.** Tap the star in any folder, on the phone or on a server.
- **View pictures, JPEG XL included**, without leaving the app.
- **Compute a file's SHA-256** from its details.

### Make it your default files app

In **Settings**, tap **Default files app**, choose FileVibes and then **Always**. When another app opens a folder, it opens in FileVibes. Android asks again the first time an app opens your downloads or a whole drive.

### Make it yours

FileVibes follows Material 3 Expressive, with springy motion and a shape for each kind of file. Take the colours from your wallpaper or use FileVibes' own ink and manila, in light or dark. It speaks English and Italian.

## Install and update

1. Download **[filevibes.apk](https://github.com/NicoNex/FileVibes/releases/download/latest/filevibes.apk)** and open it. Android asks once whether your browser may install apps.
2. Open FileVibes and allow access to all files.
3. Tap **+** next to **Network** to add a server.

Every commit builds a new APK, signed with the same key. To update, download it again and install it over the old one. Your servers and settings stay. [docs/signing.md](docs/signing.md) has the details.

## FAQ

**Do I need root?**
No, for NFS included. The NFS client runs inside the app.

**Why does ejecting a USB drive need one more tap in Settings?**
Android doesn't let apps unmount drives. By the time that page opens, your files are already written to the drive. Shizuku removes the extra step.

**FileVibes can't connect to my NFS server. Why?**
Many NFS servers refuse connections from high port numbers, the only ones Android apps can use. On Linux, add `insecure` to the export in `/etc/exports` and run `sudo exportfs -ra`. On a Synology NAS, turn on *Allow connections from non-privileged ports*.

**An NFS server lists a file but won't let me open it. Why?**
NFS goes by user numbers, and private files such as those in `~/.ssh` open only for their owner. Edit the server in FileVibes and set **User and group number** to the owner's, as `id` prints it on the server: `1000:1000`, for example.

**How does it relate to VibeNFS?**
[VibeNFS](https://github.com/NicoNex/VibesNFS) is a sibling app that puts NFS shares in Android's own Files app and file picker. FileVibes uses the same NFS client and can also open folders mounted by VibeNFS.

**Can it replace Android's file picker?**
Android keeps the window where apps ask you to pick or save a file for its own Files app. FileVibes can be the default for opening folders, drives and downloads.

**Can it open password-protected archives?**
Not yet.

**Has it been tested with my NAS?**
FileVibes is tested on emulated phones and tablets against Samba, NFS-Ganesha and small SFTP, FTP, FTPS and WebDAV servers. Reports from Synology, QNAP, TrueNAS and Unraid owners are welcome.

**What does it do with my data?**
FileVibes connects only to the servers you add. While the **Add server** screen is open it also looks for servers on your local network. It collects nothing.

## Build from source

You need JDK 21, the Android SDK (compile SDK 37), NDK `29.0.14206865` and CMake `4.1.2`.

```sh
# with submodules: libnfs lives in app/src/main/cpp/libnfs
git clone --recursive https://github.com/NicoNex/FileVibes.git
cd FileVibes
make debug          # builds filevibes-debug.apk
make install-debug  # builds and installs on the connected phone
```

| Command | What it does |
|---|---|
| `make apk` | Release APK → `filevibes.apk` (signed with `keystore.properties` if present, debug key otherwise) |
| `make debug` | Debug APK → `filevibes-debug.apk` |
| `make test` | Unit tests |
| `make install` / `make install-debug` | Build and install on the USB-connected phone |
| `make reinstall` | Uninstall and reinstall, to fix a signature mismatch. Asks before deleting servers and settings. |
| `make bundle` | Play Store bundle → `filevibes.aab` (needs `keystore.properties`) |

The code is Kotlin and Jetpack Compose:

- `fs/` has one class per protocol behind a common `Fs` interface. Start here to add another.
- `ops/` copies, moves, trashes and archives across any two of them.
- `data/` keeps track of drives, servers and passwords, and hands files to other apps.
- `ui/` holds the screens.

## Contributing

Issues and pull requests are welcome. For a server that doesn't work, say which software it runs, the protocol and the error you saw.

## License

FileVibes is free software under the [GNU General Public License v3.0](LICENSE). It builds on [libnfs](https://github.com/sahlberg/libnfs), [smbj](https://github.com/hierynomus/smbj), [sshj](https://github.com/hierynomus/sshj), [Apache Commons Net and Compress](https://commons.apache.org), [OkHttp](https://square.github.io/okhttp/), [Coil](https://coil-kt.github.io/coil/), [jxl-coder](https://github.com/awxkee/jxl-coder), [Shizuku](https://github.com/RikkaApps/Shizuku-API) and [Google Sans Flex](https://fonts.google.com/specimen/Google+Sans+Flex).
