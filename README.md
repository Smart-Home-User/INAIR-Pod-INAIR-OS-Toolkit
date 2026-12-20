# INAIR OS Toolkit

> **Unofficial project:** INAIR OS Toolkit is a vibe-coded community project for the INAIR Pod. Its code was generated through AI-guided development and tested on the INAIR Pod.
>
> **Security & privacy:** Codex and Claude reviewed the code several times and fixed potential security and privacy issues. These AI-assisted reviews do not constitute an independent security audit.

INAIR OS Toolkit is a free, open-source Android app that expands the functionality and customization options of the INAIR Pod, both on its own and when connected to XR glasses, monitors or TVs.

Customize button mappings and touch gestures, manage app windows and display modes, create automations, use voice commands, and extend the Pod’s touchscreen with interactive widgets, remote controls and utilities.

**[GitHub Releases](https://github.com/Smart-Home-User/INAIR-Pod-INAIR-OS-Toolkit/releases)** · **[Pair Shizuku](#6-pair-shizuku)** · **[Full user guide](docs/USER_GUIDE.md)** · **[Contributing](#contributing)**

## Requirements

- An **INAIR Pod** running INAIR OS.
- **Shizuku or root access** for features that require elevated permissions, including button remapping, gesture controls and the full Widget Deck.

**Root is optional.** Shizuku allows you to use Toolkit without rooting your INAIR Pod.

## Get started

1. Install the APK on your Pod and open **INAIR OS Toolkit**.
2. Choose **Shizuku** or, if your Pod is rooted, **Root**.
3. Follow the setup instructions and authorize Toolkit. On the first successful connection, Toolkit starts its service automatically and briefly displays **TOOLKIT IS READY**.
4. Open **⋮ → Permissions** and grant the permissions needed for the features you want to use.

Hold the center of the Pod screen and press the **Home button**. By default, this opens **Window & Display** with a display connected. With the Pod alone, it opens your preferred widget if Widget Deck is enabled.

Shizuku and root both support automatic startup. Root may be more reliable after a reboot.

If you follow the [unofficial INAIR Pod rooting guide](https://xrealguide.wixsite.com/unofficial/how-to-root-inair-pod), use the file for your exact INAIR OS build. Back up your Pod first because unlocking the bootloader erases your data.

## Visual guides

Tap or click any image to view it at full resolution.

[Quick guide](#1-toolkit-shortcuts-and-startup) · [Window & Display](#2-window-and-display) · [Draw gestures](#3-draw-your-own-shortcuts) · [Voice commands](#4-voice-commands) · [Pod widgets](#5-pod-widgets) · [Shizuku](#6-pair-shizuku)

### 1. Toolkit shortcuts and startup

[![Hold the Toolkit icon for Android app info, tap the circular arrow for updates, or open the three-dot menu for settings. The startup guide shows where to find Start on boot and the optional Watchdog setting in Shizuku-Next and Shizuku (thedjchi).](docs/images/01-quick-guide.webp)](docs/images/01-quick-guide.webp)

### 2. Window and display

[![Compare XR tracking controls with HDMI and Miracast output options. Use the Window tab for app shape and distance, and Hidden for supported resolutions.](docs/images/02-window-and-display.webp)](docs/images/02-window-and-display.webp)

### 3. Draw your own shortcuts

[![Record a gesture with one to three fingers. Pause for half a second to preview its action and lift to run it. Hold two fingers still for two seconds before drawing to see saved gestures.](docs/images/03-custom-gestures.webp)](docs/images/03-custom-gestures.webp)

### 4. Voice commands

[![Assign Voice commands in Button and touch remapping, then speak after Listening appears. Examples include moving windows, setting a timer and changing TV channels. Test a command previews the action without running it.](docs/images/04-voice-commands.webp)](docs/images/04-voice-commands.webp)

### 5. Pod widgets

[![Navigate the Widget Deck, choose a preferred page and configure screenshots. Explore Sketchpad, Bluetooth Input, media controls, USB cameras, utility measurements and IR remotes.](docs/images/05-pod-widgets.webp)](docs/images/05-pod-widgets.webp)

Learn more about [Media controls](docs/USER_GUIDE.md#choose-a-media-source) and [IR remotes](docs/USER_GUIDE.md#ir-remotes).

### 6. Pair Shizuku

If Android blocks a permission, see [Pairing with restricted access](docs/USER_GUIDE.md#if-android-restricts-toolkit). For help after pairing, see [Startup and troubleshooting](docs/USER_GUIDE.md#startup-and-troubleshooting).

[![Pair through Android Wireless debugging. Enter the six-digit code in Toolkit for Shizuku-Next or in Shizuku for thedjchi. Tap Pair (Pairing on RikkaApps). Keep the Android pairing dialog open until pairing finishes.](docs/images/06-pair-shizuku.webp)](docs/images/06-pair-shizuku.webp)

## More you can do

- [Automations](docs/USER_GUIDE.md#automations) can change window layouts or gesture modes when apps open or close. You can also run actions when you enter or leave 3D. In 2D Multi-window, launch up to six apps in order when a display connects and show your preferred widget when it disconnects.
- [Button & touch remapping](docs/USER_GUIDE.md#remap-home-and-touch-edges) lets you assign Voice commands or another action to a long press of the **INAIR Pod’s Home button**. You can also customize what happens when you hold the center of the Pod screen and press the **Home button** or either **Volume button**. With an external display, you can assign different actions for Single-window and Multi-window in both 2D and 3D.
- [Touch edge zones](docs/USER_GUIDE.md#remap-home-and-touch-edges) give you four more shortcuts with an external display. Hold the middle of any edge of the Pod screen for two seconds, then lift to open an app or run an automation. Resize each zone in **Touch zones**.
- [Bluetooth Input](docs/USER_GUIDE.md#bluetooth-input) turns your Pod into a remote for a paired computer, phone or tablet. Open it under **Remote Controls**, then tap the mode name at the top of the Pod screen to choose Trackpad, Air mouse, D-pad, Media, Volume, Reader (turn pages) or Voice (dictate text).

## Privacy and backups

Toolkit uses GitHub for updates and can connect to devices on your local network. Online speech recognition may send audio to your speech provider. See [Permissions and privacy](docs/USER_GUIDE.md#permissions-and-privacy).

[Settings backups](docs/USER_GUIDE.md#settings-backup-and-restore) can include automation names and favorites. Choose a password to encrypt the file. Pairings and saved credentials stay on the Pod.

## Beta and feedback

Toolkit is in beta. Share feedback or report bugs on [GitHub Issues](https://github.com/Smart-Home-User/INAIR-Pod-INAIR-OS-Toolkit/issues). Please [report security issues privately](SECURITY.md).

## Contributing

You’re welcome to fork Toolkit, fix bugs, add features or continue development independently. To share a change here, open a pull request and tell us what changed and how you tested it.

The [Developer Guide](docs/DEVELOPER_GUIDE.md) shows where to find each feature, how a setting changes gesture recognition and how to run your first emulator check.

## Build and license

Toolkit’s original code is licensed under the [MIT License](LICENSE). Third-party libraries, fonts and other assets retain their own licenses. You can also view licenses in the app under **Settings → Resources → Open-source licenses**.

[Build the app](docs/BUILDING.md) · [Third-party notices](THIRD_PARTY_NOTICES.txt) · [Image credits](docs/ASSETS.md)

Toolkit is independent of INAIR and other manufacturers. Features vary by firmware. Sensor readings are estimates.
