# VideoPlayerSJ

Video player for a folder of downloaded shows and movies. Point it at a folder and episodes are
grouped into shows automatically, with thumbnails, watch progress and "continue watching".

Available for Android and for desktop (Windows, plus macOS/Linux from source).

## Download the latest build

Every push to `master` automatically builds fresh copies via GitHub Actions:

https://github.com/Amez73/VideoPlayerSJ/releases/latest

- **Android:** on your phone, open the link above in a browser and download `app-debug.apk`.
  You may need to allow "install unknown apps" for your browser in Android settings the first time.
  If Play Protect warns about an unknown app, tap **More details → Install anyway**. If Android
  says the app can't be installed because it conflicts with an existing package, uninstall the old
  copy first (this happened once, when the signing key changed in October 2026).
- **Windows:** download `VideoPlayerSJ-Windows-Installer.msi` and double-click it, or grab
  `VideoPlayerSJ-windows-portable.zip`, unzip it anywhere and run `VideoPlayerSJ.exe`.
  VLC's playback engine is bundled, so nothing else needs installing.

## Desktop app

Built with Compose for Desktop, sharing the Android app's filename parsing and show grouping
(the `core` module). Playback and thumbnails use libVLC, so mkv, HEVC, AC3/DTS and embedded
subtitles all work.

- **Add folder** picks a folder to scan (subfolders included); **Rescan** picks up new files.
- Folders on a drive that's unplugged keep their videos and watch history until it's back.
- Right-click a video to mark it watched/unwatched or show it in Explorer.

Player keyboard shortcuts:

| Key | Action |
| --- | --- |
| Space / K | Play / pause |
| ← / J, → / L | Back / forward 10 seconds |
| ↑ / ↓ | Volume |
| M | Mute |
| F / Enter / double-click | Fullscreen |
| N | Next episode |
| Esc | Exit fullscreen, then back to the library |
| F11 | Fullscreen (anywhere in the app) |

Over the last 5% of an episode an **Up next** card offers the next one (on Android too), and the
control bar's next-episode button is always there, greyed out when there's no next episode.

### Controller and couch mode

The whole app can be used without a mouse. In the library and show pages the arrow keys move
between items, Enter opens or plays, Esc goes back, and the Menu key (or Shift+F10) opens a
video's options.

Controllers work directly, with no Steam needed: PlayStation (DualSense, DualShock 4), Xbox,
Switch Pro and most other USB/Bluetooth pads. Buttons are listed as Xbox / PlayStation:

| Button | Library / show page | Player |
| --- | --- | --- |
| D-pad / left stick | Move | ← → skip 10 seconds, ↑ ↓ volume |
| A / Cross | Open / play | Play / pause (plays the next episode once one finishes) |
| B / Circle | Back, close menu | Back to the library |
| Y / Triangle | Options (mark watched, show in folder) | Next episode |
| X / Square | | Cycle subtitles |
| LT / RT (L2 / R2) | | Back / forward 10 seconds |
| LB / RB (L1 / R1) | | Volume down / up |
| View / Create | | Mute |
| Start / Options | Fullscreen | Fullscreen |

**Couch mode** (the TV button in the library) keeps the whole app fullscreen until you turn it off,
press Esc or F11, or quit; a Quit button appears in the top bar while fullscreen. The app always
opens in a normal window unless started with `--couch`.

To launch it from **Steam Big Picture**: in Steam, *Games → Add a Non-Steam Game to My Library*,
browse to `VideoPlayerSJ.exe` (installed to `%LOCALAPPDATA%\VideoPlayerSJ` by default), and
optionally put `--couch` in the shortcut's launch options to start in couch mode. Steam's default
"Gamepad" controller layout passes the controller straight through to the app.

Run from source with `./gradlew :desktop:run`. On Windows the build downloads libVLC itself; on
macOS/Linux install VLC first. The library is stored in `%APPDATA%\VideoPlayerSJ` (Windows),
`~/Library/Application Support/VideoPlayerSJ` (macOS) or `~/.local/share/VideoPlayerSJ` (Linux).

## Downloads (magnet links)

A small torrent downloader lives behind the download icon in the library's top bar, on both
Android and desktop. It only leeches: when a download completes, the torrent is removed and the
files stay where you put them. Nothing is seeded afterwards.

- Click or tap a magnet link and the app asks where to save it (the last folder is offered first).
  You can also paste a magnet link on the Downloads screen.
- Downloads can be paused, resumed or cancelled (keeping or deleting the partial files), and pick
  up where they left off after the app restarts.
- If the save folder is one of your library folders, the library rescans as soon as a download
  finishes. Otherwise a finished download offers to add its folder to the library.

Making it the default for magnet links:

- **Windows:** on the Downloads screen, click **Set as default**. If another app already owns
  magnet links, Windows opens Default apps so you can pick VideoPlayerSJ for MAGNET.
- **Android:** tap a magnet link in your browser, pick VideoPlayerSJ and choose **Always**. The
  first download asks for "all files access", which is needed to save into your own folders.
- **macOS:** the app registers for magnet links when installed from the DMG.

On Android, downloads continue in the background with a progress notification. On desktop they
pause when the app is closed and resume on next launch.

## Sending files between phone and computer

The phone-link icon in the library's top bar opens **Send files**, on both Android and desktop.
With both devices on the same Wi-Fi and the app open on both, each sees the other in the list.

- Pick a device, choose files, and the other side asks whether to accept. Nothing is received
  without being accepted.
- Received files go into your video folder (the library folder added most recently) and show up
  in the library straight away. With no library folder yet, the prompt asks you to pick one, and
  it becomes your library folder.
- Files go straight between the two devices over the local network, never through the internet.

If the phone never appears on Windows, allow VideoPlayerSJ through Windows Firewall for private
networks (Windows asks the first time the app opens). On Android the phone is visible while the
app is on screen; a transfer that's already running carries on in the background.
