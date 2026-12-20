# INAIR OS Toolkit user guide
> **Unofficial project:** INAIR OS Toolkit is a vibe-coded community project for the INAIR Pod. Toolkit was tested on the INAIR Pod. It is not affiliated with or endorsed by INAIR or other device manufacturers. Firmware-specific behavior and sensor readings are not guaranteed.

**Version 1.0-beta · Build 1247** · [Quick start](../README.md#get-started) · [Visual guides](../README.md#visual-guides)

## In this guide

- **Get started** · [Requirements](#requirements) · [Install and setup](#install-and-setup) · [Pair Shizuku](#pair-shizuku) · [Update Toolkit](#update-toolkit) · [Finding your way](#finding-your-way-around-toolkit)
- **Pod controls** · [Default shortcuts](#gesture-controls-and-button-remapping) · [Gesture modes](#gesture-modes) · [Draw](#draw-your-own-shortcuts) · [Home and touch edges](#remap-home-and-touch-edges) · [Window and display](#window-and-display-controls)
- **Shortcuts** · [Voice commands](#voice-commands) · [Automations](#automations) · [Recent runs](#check-why-an-automation-didnt-run) · [App Drawer](#app-drawer-and-folders)
- **Widgets** · [Widget Deck](#pod-widget-deck) · [Widget startup](#open-pod-widgets-at-startup) · [Utilities](#utilities) · [USB Camera](#usb-camera) · [Screenshots](#screenshots-wake-and-display-changes)
- **Connected devices** · [Bluetooth Input](#bluetooth-input) · [Network remotes](#network-remotes) · [Media controls](#network-media-and-wireless-debugging) · [IR remotes](#ir-remotes) · [Wireless debugging](#wireless-debugging-and-shizuku-startup)
- **Settings** · [INAIR settings](#inair-settings) · [Fan controls](#fan-controls) · [All settings](#all-settings) · [Voice search](#voice-search) · [Search keyboard](#search-keyboard)
- **Help** · [Quick fixes](#find-the-cause) · [Startup and troubleshooting](#startup-and-troubleshooting) · [Backup and restore](#settings-backup-and-restore) · [Permissions and privacy](#permissions-and-privacy) · [Community resources](#community-resources)

## Overview

Use this guide to set up your Pod, try a shortcut or look up a setting. Start with [Install and setup](#install-and-setup) if you’re new. If your controls stopped working after a restart, go to [Startup and troubleshooting](#startup-and-troubleshooting).

## Requirements

| To use | You’ll need |
| --- | --- |
| Toolkit | An INAIR Pod running INAIR OS. Compatibility depends on the firmware. |
| Button remapping, protected controls and the full Widget Deck on the Pod | A running, authorized Shizuku, Sui or Root connection and Toolkit’s service |
| Window controls and external gestures | A connected monitor, TV or XR glasses |
| Individual features | The access listed in **⋮ → Permissions**. Some Shizuku options require **Display over other apps**. |

Toolkit supports Android 10 (API 29) and later and targets Android 14. The centered Window & Display popup requires Android 11 or later. [Standard widget startup](#open-pod-widgets-at-startup) requires Android 14 or later.

## Install and setup

### First time on your Pod

1. Install the APK and open **INAIR OS Toolkit**.
2. Choose **Shizuku** or **Root** and approve the request. If Shizuku isn’t set up yet, follow [Pair Shizuku](#pair-shizuku) below.
3. Open **⋮ → Permissions** and grant the access needed for the features you plan to use.
4. Look for **TOOLKIT IS READY**. Toolkit starts its service automatically on the first successful connection. If you stop it later, tap **Start service** to resume.
5. Complete INAIR’s 2D/3D chooser if it appears. Start in **Native Air Mouse**.

**Try it.** Hold the center of the Pod screen and press **Home**. With a display connected, the default shortcut opens [Window & Display](#window-and-display-controls). On the Pod alone, it opens your preferred widget if [Widget Deck](#pod-widget-deck) is on.

### Choose your connection

| Option | What to do |
| --- | --- |
| Shizuku over Wi-Fi | Follow **Install → Pair → Start**. You can use an unrooted Pod. |
| Shizuku already running | Choose **Shizuku** and authorize Toolkit. Check **Manage Shizuku** if permission is still needed. |
| Direct Root | Choose **Root** and approve Toolkit in your root manager. You don’t need the Shizuku app for this connection. |
| Shizuku started with root | On a rooted Pod, choose **Start with root**. To pair wirelessly instead, select **Wireless debugging → Pair and start**. |
| Sui | Choose **Allow Toolkit** and approve on the external display. If both are installed, you can choose **Use the Shizuku app instead**. |

### Pair Shizuku

If your Pod is already paired, try **Start Shizuku** first. [See the illustrated walkthrough](../README.md#6-pair-shizuku) for the window order and code fields.

1. Connect to Wi-Fi. In INAIR **Settings → About device**, tap **Serial number (SN)** seven times if **Developer options** is hidden.
2. In **Developer options**, enable **USB debugging** and **Wireless debugging**. Tap the **Wireless debugging** row to open it.
3. Open **Set up Shizuku** in Toolkit and install your chosen build. In INAIR OS, select Multi-window so you can keep Settings open while entering the code.
4. Follow the steps for your build below. **Keep Android’s code dialog open until pairing finishes.**

#### Shizuku-Next

1. On first launch, continue to **Optional permissions**. Allow notifications and let Shizuku-Next run without battery optimization. Manual pairing works with **Pairing service** off. Tap **Done**.
2. In Toolkit, open **Set up Shizuku → Pair**. Allow notifications for both apps and give Toolkit **Notification access**. [If Android blocks access](#if-android-restricts-toolkit), check your pairing options. Open Settings, then Shizuku-Next last so it appears in the center.
3. If **Default** shows **Wireless**, tap **Pair**. Otherwise expand **Other start methods → Start via Wireless debugging**. Choose **Manual** and wait for the pairing notification.
4. In Settings, tap **Pair device with pairing code**. Enter the six digits in **Toolkit** and tap **Pair**.

Tap the code field to open Toolkit’s number pad. **Close** or Back hides it without clearing digits. Hold Delete to clear the field. Tap the eye to show the digits. Toolkit never logs or saves the code.

#### Shizuku (thedjchi or RikkaApps)

1. Open Shizuku and Android Settings side by side.
2. Under **Start via Wireless debugging**, tap **Pair** or **Pairing**. Leave **Searching for pairing service** open.
3. In Settings, tap **Pair device with pairing code**.
4. When **Pair with device** appears in Shizuku, enter the six digits there and tap **OK**. If your build uses a notification instead, follow Toolkit’s pairing checklist.

#### Finish pairing

- **Start the service.** When Toolkit submits the code, it uses the Start action on Shizuku’s success notification if available. If you still see **Start Shizuku**, tap it. Allow Toolkit access in Shizuku.
- **If the code field disappears**, start the pairing search again and request a fresh code. The Shizuku-Next request can expire after about three minutes. Switching apps or tapping outside Android’s code dialog can close it.
- **After a restart**, check [Automatic startup](#automatic-startup). A stopped service alone doesn’t mean you’ve lost the pairing.

> [!IMPORTANT]
> Use the six-digit code only for pairing. The separate [authentication key](#shizuku-start-and-stop-access) lets Toolkit request Start or Stop on supported builds. Keep it private.

<details>
<summary>Where to find pairing help and return to setup</summary>

- Open **Manage Shizuku → Help → Pairing instructions** for your installed build. If the manager is closed, use **Open Shizuku**. During setup, the circles and **Previous step** let you revisit a step without starting over.
- On the Pair step, check **Pairing setup** while Settings is still open. The Developer options and Wireless debugging checks update as you change them. **How entering the code works** explains where to type the code.
- With no connected helper yet, choose Single-window or Multi-window in INAIR OS. Once Shizuku or Root is connected, Toolkit’s Window & Display controls can switch layouts.
- Selecting **Pair Shizuku** in Manage Shizuku or opening the pairing notification takes you back to setup. If you’re already using Root, Toolkit can open a separate pairing window. See [Pairing problems](#pairing-problems) before changing the selected access method.
- First-time setup can offer Shizuku’s authorization prompt once after a supported built-in build starts. If you missed it, open **Manage Shizuku → Authorize Toolkit**.

</details>

### Check your connection

Open **Manage ›** on the selected card. **Manage Shizuku** reports whether Shizuku is running and whether Toolkit is connected to it separately.

| What you see | What it means or what to do |
| --- | --- |
| **Connected · no root** | Shizuku is running through Android debugging. |
| **Connected · root** on the Shizuku card | The current Shizuku session has root access. |
| **Connected · Sui** | Toolkit is using the Sui Magisk module. |
| **Connected · Service off** | Tap **Start service** for button remaps, gesture modes and Window Controls. |
| **Root permission denied** | Allow Toolkit in your root manager and request access again. You can retry without restarting Toolkit. |
| **Root isn’t available** | Toolkit couldn’t find `su` on the Pod. Use Shizuku on an unrooted Pod. |

If you’re using Root and select a stopped Shizuku, Toolkit keeps Root active until Shizuku runs. Choose **Start Shizuku** or open the Shizuku app if prompted. Toolkit checks a replacement session before using it. Shell and root are supported. A separate System identity is unsupported.

<details>
<summary>Switch between Root, Shizuku and Sui</summary>

Starting Shizuku with root uses the installed app’s own starter and requires a build with a recognized signature. Approve access for Toolkit and Shizuku. Without a display, root must already be allowed for the session because the permission prompt appears on the external display.

- **Manage Shizuku → Advanced → Root** restarts Shizuku with root if Magisk confirms Shizuku also has permission. If that check fails, access expires or you use another root manager, request root from the Shizuku app.
- Revoking a Magisk grant can block the next launch while the current session continues with root. To end it, use **Advanced → No root** or stop the server in Shizuku if Toolkit lacks Start and Stop access. **Stopping the server interrupts other apps using Shizuku.**
- Restart through wireless debugging in Shizuku and check for **Running without root**. The ordinary Start button may select root again.
- Sui always runs as root while its module is active. It has no Start or Stop button. If both are installed, your choice of Sui or the Shizuku app takes effect when Toolkit next starts.

</details>

[Back to contents](#in-this-guide)

## Finding your way around Toolkit

### Update Toolkit

1. Tap the circular arrow beside Toolkit’s version to open **App updates**. To retry a failed check, tap **Check for updates**.
2. Review the release notes. **Open GitHub releases** takes you to the downloads. A newer build can have the same version name.
3. [Back up your settings](#back-up-your-settings) before updating. Install the newer APK over your existing copy to keep your settings. If Android asks you to uninstall Toolkit, stop and check the download. Uninstalling clears app data, and a settings backup can’t restore everything.
4. Reopen Toolkit and [check your connection](#check-your-connection). An update can restart the helper and briefly open Shizuku. If Shizuku is still paired, try **Start Shizuku** before requesting a new code.

For updates to the Shizuku app itself, see [Install, update or switch Shizuku](#install-update-or-switch-shizuku).

### Page top bars

- Open **⋮** to reach **Settings**, **Permissions** and **Resources**. Use the tabs to move between them.
- Hold the Toolkit icon to open Android’s App info page. The circular arrow beside the version opens [App updates](#update-toolkit).
- On pages with drafts, **Save** appears when you have changes. See [Search keyboard](#search-keyboard) for text entry.

### Which screen should I use?

| Goal | Where to start |
| --- | --- |
| Try a shortcut without opening Settings | Use the [default buttons](#default-shortcuts). |
| Change what the Pod shows by itself | Open **Customize Widget Deck**. You can arrange pages while the deck is off. |
| Control an app on a monitor or glasses | Open **Window & Display**. Check the name at the top before making a change. |
| Control another device | Use **Remote Controls** on the Pod. Select Bluetooth Input for a mouse or keyboard, Remotes for device buttons, or Media Controls for a playback source. |
| Look up an option by name | Use search on the main page. Open **All settings** to browse by category or see which values you changed. |

### Hover

Point at an item to highlight it. Switches and checkboxes highlight separately from nearby actions. On an automation, point at an action count to preview it or select the count to keep it open.

### Background

Toolkit pages and the App Drawer share a starfield background. On glasses, black areas can appear transparent. Popups keep their own background for readability.

[Back to contents](#in-this-guide)

## Gesture controls and button remapping

[Default shortcuts](#default-shortcuts) · [Gesture modes](#gesture-modes) · [Draw](#draw-your-own-shortcuts) · [Home and edge zones](#remap-home-and-touch-edges) · [Remote commands](#send-a-remote-command)

### Default shortcuts

Hold the center of the touchscreen **first**, then press the button.

| Button | With an external display | On the Pod alone |
| --- | --- | --- |
| Home | Open Window & Display | Open your preferred widget |
| Volume Up, brief tap | Previous gesture mode | Check your Pod-only assignments |
| Volume Down, brief tap | Next gesture mode | Check your Pod-only assignments |

The optional **service shortcut** in **Button & touch remapping** uses a longer hold. Add either volume button for about one second to start or two seconds to stop, then release both to confirm. This needs a working helper. **Gesture popup duration → Off** hides the countdown and result.

A short Home press closes the widgets and returns to INAIR’s clock. A press that wakes the Pod only wakes it. You can assign a separate action to a long press. Without an external display, holding Home with the Pod screen off only wakes it.

### Gesture modes

Open **Gestures › → Custom gestures**. Show, hide or reorder modes and open the gear for individual settings. **Native Air Mouse** stays first. Open **Guides** for a walkthrough of each mode.

| Mode | Try this |
| --- | --- |
| Native Air Mouse | Move the Pod to point. Tap its screen once if the cursor is still after a mode change. |
| Trackpad | Slide one finger to point, tap to click or tap with two fingers to right-click. |
| Scroll | Start in the left, middle or right third to scroll that part of the focused window. |
| Swipe | Swipe in the direction and at the speed you want the app to receive. |
| D-pad | Swipe to navigate. Double-tap the center for OK. Hold, release and hold again for Back. |
| Media | Double-tap the center to play or pause. Hold, release and hold again to stop. |
| Window distance | In Multi-window, spread two fingers to bring windows closer or pinch to move them farther away. |
| Volume | Swipe or hold up or down. Double-tap the center to mute. |
| Reader | Swipe left for the next page, right for the previous one or vertically to scroll. |
| Draw | Enable Draw, record a shape and lift to run its action. |

**Why did Native Air Mouse come back?** A short Home press temporarily switches to the Air Mouse for INAIR Home. Leaving Home for an app restores your previous mode. Closing the last window keeps the Air Mouse. Changing modes yourself, stopping the service or putting the Pod to sleep cancels the return.

<details>
<summary>Switching modes from a list or from INAIR Home</summary>

Assign **Open gesture list** to Home or an edge. Use vertical swipes or Volume to browse. Tap the center to select or swipe left to cancel. Swipe right to **Show/Hide gestures**. Tap the center to change visibility and swipe left to return. **Show all** restores hidden modes.

The list hides the cursor temporarily. A timed guide opened this way lasts five seconds unless you chose **Off** or **Always**. The list follows **Custom gestures**, including restrictions on Window distance.

A mode you select on INAIR Home lasts for that visit. Focusing an app ends the exception. Automations skip custom gestures while Home has focus. **Recent runs** explains why.

On the return to Native Air Mouse, the red reminder can stay for up to 20 seconds. Tap the Pod screen once to resume pointing. Window Controls normally uses the Air Mouse or its own D-pad. Canceling over an app restores its previous mode.

</details>

### Trackpad, Scroll and Reader

**Trackpad.** Hold until the Pod vibrates. Lift to right-click or move to drag. Pinching works in Trackpad, Swipe and Reader. Lift after zooming to keep the new size.

<details>
<summary>Fine-tune pointing and dragging</summary>

| Trackpad setting | Effect |
| --- | --- |
| Slow-speed precision | Finer motion and less drift on taps. On by default. |
| Cursor smoothing | Choose Off (default), Low or Balanced. |
| Fast swipe acceleration | Fast swipes travel up to 3× farther. Held drags stay the same. Off by default. |
| Two fingers scroll like a mouse wheel | Scroll at the cursor using Scroll settings. When off, drag the content. A two-finger tap still right-clicks. |
| Fix clicks in Flutter apps | Reissues taps as left clicks in affected apps. On by default. |
| Reduce system acceleration | Experimental. May slow ordinary pointing. Adjust cursor speed if needed. Off by default. Physical accuracy and smoothness are unverified. |

If Trackpad receives a sudden coordinate jump during ordinary pointing, it drops that jump and resumes from later consistent samples. That touch cannot become a click, hold, drag or pinch until all fingers lift. Held drags retain their existing cancel-on-jump behavior. This recovery does not disable INAIR's cursor recentering.

Trackpad's optional **Straight-line dragging** setting is off by default. With **Hold to drag** enabled, hold outside the center for about 0.6 seconds, then start horizontally or vertically to keep that direction until you lift. A diagonal start remains a free drag.

This assists sliders. It does not detect their bounds or snap to their knobs. Normal cursor movement and two-finger swipes are unchanged. The option is included in settings backup/restore.

</details>

**Scroll.** The target area stays fixed until you lift. Horizontal scrolling targets the center. **Scroll settings** also affects Reader’s vertical scrolling. Speed starts at 1×. With **Natural scrolling** on, the page follows your finger. Turn it off for mouse-wheel direction.

**Reader.** Hold a swipe to turn pages continuously. Double-tap the center to tap the page. Hold, release and hold again for Back. In **Reader settings**, choose Left/Right keys, Page Up/Down or Scroll. Use **Done** to save changes. Back or tapping outside discards edits.

- Hold the center until it vibrates, then slide up or down to zoom. Move farther to speed up or return to the starting point to stop.
- Choose **Steps** for apps such as Kindle that change text size. Each slide zooms one step and repeats every 0.6 seconds while held.

### Draw your own shortcuts

1. Turn on **Draw** in **Custom gestures**. It starts off.
2. Open **Draw gestures → New gesture**. Draw the same shape three times, then once more to check it. Use one, two or three fingers. You can save up to 30 gestures.
3. Choose the [window and display modes](#choose-when-a-shortcut-applies), assign an action and save. For example, draw a lowercase “a” to open the App Drawer.
4. Choose **Test gestures** to compare your drawing with the saved shapes. Testing runs no actions.
5. Switch to Draw. Draw your shape and lift to run it. You can pause for half a second to check the action first.

**Need a reminder?** Before drawing, hold two fingers still for two seconds. **Your gestures** shows up to eight saved shapes per page with their names and finger counts. Swipe left or right to browse, up or down to close. The list closes after 20 seconds of inactivity. Swipes in the list don’t run actions.

#### Preview an action before lifting

- **Show live drawing preview** starts on for new installs. Your strokes appear inside the small Pod image on the external display. Updates keep your setting.
- Keep all fingers still at the end, including for a pinch or twist. **Lift to run** stays visible while you hold, within the six-second drawing limit. Continue drawing to change the match. Quick gestures work without pausing.
- **No match** or **Too similar** means Toolkit can’t identify one action yet. Lifting checks the final drawing again. If the window or display mode changes, lift and redraw.
- The separate **Show possible match while drawing** option starts off. Turn it on for a thumbnail and action while drawing. A stronger match can replace the hint. If the shape becomes ambiguous, the last hint stays for about half a second. Choose whether to show the result after lifting always, only when a gesture runs, or never.

<details>
<summary>Retry a recording or improve recognition</summary>

| During | Double-tap with one finger | Double-tap with two fingers |
| --- | --- | --- |
| Recording | Retry | Stop without saving |
| Testing | Clear the test drawing | Stop testing |

Confirm within three seconds. Waiting or drawing again cancels the confirmation. After the final recording check you can finish with one tap.

If your shape resembles another saved gesture, compare the example and the yellow hint. The test card compares scores across Loose, Normal (default), Strict and Very strict. Looser settings tolerate more variation. **Off** shapes can be compared but won’t match. If two enabled shapes tie, make their paths more distinct.

**Draw settings → Reset settings** keeps recorded gestures. When Toolkit needs to verify the display format, the live preview can catch up for up to 0.9 seconds on that display. Lifting ends the wait.

</details>

### Remap Home and touch edges

1. Open **Button & touch remapping**. Choose the Pod-only or external-display controls.
2. Select **Long-press Home**, a center-touch button combination or a touch edge. With an external display you can hold the middle of any edge for two seconds, then lift. Adjust the four zones in **Touch zones**.
3. Choose when the shortcut applies. Select the action and any app, remote or automation it needs.
4. Tap **Show selection** to find the current action. Tap **Done** to save or **Cancel** to discard the edits.

**Long-press Home** offers **INAIR default** and **Block native INAIR action** together. Older Media and Volume button mappings return to INAIR defaults, and the corresponding edge mappings turn off, including on restore. Use Media or Volume gesture mode for those controls.

### Choose when a shortcut applies

The blue tabs select the window layout. The teal tabs select 2D or 3D. They change the assignment you’re editing without switching the current display.

| Example assignment | Single-window | Multi-window |
| --- | --- | --- |
| 2D | Open an app | Set window position |
| 3D | Follow the Single-window 2D action | Toggle AI 3D |

- **Not set** means no assignment. **Not saved** can appear on both tabs for one edit. Finish with **Done**.
- **Use same action as 2D** links 3D to the corresponding window mode. Choose a separate action to break the link. In Draw, **Copy to…** copies a compatible action to the other window mode in the same display format.
- In 3D, **3D only** comes first. In Multi-window, **Multi-window only** precedes the shared actions. **Switch to 3D** appears in 2D, **Switch to 2D** in 3D and **Toggle 2D / 3D** in both.
- Toolkit waits for confirmed modes. INAIR may show its own chooser. A canceled secondary picker leaves your previous choice intact.

<details>
<summary>Use one gesture in several layouts</summary>

Suppose you want the same drawing to launch an app in either 2D window layout, but open a different action in 3D.

1. In Draw, open the gesture and select **Single-window → 2D**. Choose **Launch app, activity or shortcut**, then pick the app.
2. If offered, tap **Copy to Multi-window · 2D**. Check the destination in the label before copying. This copies a compatible action once.
3. Select **Single-window → 3D**. Use **Use same action as 2D** if you want future edits to the 2D assignment to carry over.
4. Choose **Multi-window → 3D** and select its own action. An explicit action replaces the link to 2D for that combination.
5. Review each assignment and tap **Done**. **2D & 3D** on the summary means both display formats use the same action in that window layout.

**Why is Copy missing?** A Multi-window-only action such as a window position can’t be copied into Single-window. A new drawing starts unassigned. If the list has moved, **Show selection** takes you to the matching action in the current combination.

</details>

#### Pick an action

- **Set window position** acts on the focused app in supported Multi-window layouts. See [Window positions](#window-positions).
- **Voice commands** has a gear to review [example phrases](#voice-commands). Back returns to the picker. Assistant features depend on the selected assistant and INAIR OS.
- **Run automation** uses a saved rule. Check [Automations](#automations) for modes and conditions.
- **Launch app, activity or shortcut** opens an app, an exported screen or a published launcher shortcut. Search by app or shortcut name. Listing shortcuts requires Shizuku or Root.

> [!WARNING]
> Before sharing your screen with Gemini Live or Grok Live, hide passwords, private notifications and other sensitive information.

<details>
<summary>App permissions and running saved rules</summary>

If Android requires background access for a shortcut, choose **Allow once**, **Always allow** or **Don’t allow**. **Always allow** remembers your choice for that app. Toolkit grants temporary access for the launch and restores it afterward. Check **Shortcuts → Opens without asking** for remembered apps. These choices stay out of backups.

**Run automation** lets you assign a saved automation to a button, touch edge zone, Long Home or drawing on an external display. Pick an automation for the window and display combination you’re editing. It uses that automation’s existing Single-window or Multi-window actions.

If the app is closed, Toolkit opens it and runs its rule. If it’s open, Toolkit brings it to the front and runs its rule again. A display automation (external display connects, 3D display mode starts or ends) runs its actions. When the automation is switched off, has no actions, or was removed, a popup on the external display says so instead.

The automation picker lists external display automations and app automations under their own headings, with each app's icon, in 1, 2 or 3 columns (portrait, landscape, widescreen). With 7 or more, a search finds any word of an automation's name or its app's name, in any order.

A switched-off automation says **Off**. One with nothing set for that window mode is dimmed with a note (you can still choose it). With no automations yet, the picker says so and offers **Open Automations**.

</details>

### Send a remote command

1. Tap the gear beside **Send remote command** to open **Paired devices**. [Pair your remote](#network-remotes) if necessary.
2. Go Back to the picker. Select the device and command or choose a learned [IR button](#ir-remotes). Selecting a command doesn’t send it.
3. Review the command beneath its action and tap **Done**.

Network commands require **Remote Controls**. Each shortcut remembers its chosen device even if you open another remote. **Voice commands** use the last remote. **Automations** support learned IR buttons only.

<details>
<summary>Missing buttons, changed modes and accessories</summary>

Buttons depend on device state and permissions. Some remotes have a single playback or mute toggle. Supported devices accept channel numbers such as **11-1**. A window or display mode change cancels a queued network command.

Backups keep only a local reference. Choose the device again after forgetting it, resetting settings or moving to another Pod.

For learned buttons, use a compatible USB IR blaster or a Bluetooth IR hub such as AnyMote Home. A display plugged directly into the Pod occupies its USB-C port. For USB IR, use a wireless display or a dock that supports both video and USB data. A yellow hint can flag a missing sender for a selected remote.

You can still save the shortcut. If sending fails, Toolkit explains why on the external display.

</details>

### Gesture guides and feedback

- Open **Custom gestures → Popups & cursor** to choose popup style, duration and cursor visibility. For specific hold, repeat and release steps, select **Guides → Overview** and choose a mode.
- Open **Button shortcuts** in the guides to compare assignments and see the optional service and screenshot shortcuts. Previewing the other display setup is read-only. Use **Edit in Button & touch remapping** to change a shortcut.
- Open **⋮ → Settings → Haptic strength** to choose **Off**, **Low**, **Medium** or **High**. Changes apply immediately. The three active levels give a brief sample.
- To reorder a mode, page or shortcut, choose **All**. An arrow swaps it with the next available card in that direction. In portrait, use the up and down arrows. Use **Shown** and **Hidden** to find entries by visibility.

If a full gesture guide cannot be safely displayed, Toolkit may use a brief mode banner instead. This follows INAIR's native notification placement, not the full guide's vertical head-following behavior. Turning gesture feedback Off disables the fallback too.

[Back to contents](#in-this-guide)

## Window and display controls

[Display options](#display-options) · [App windows](#choose-an-app-window) · [Position](#window-positions) · [Distance](#window-distance) · [AI 3D](#ai-3d-for-an-app)

With an external display connected, hold the center of the Pod screen and press **Home**. Choose **Display**, **Window** or **Hidden**. **Open INAIR OS Toolkit** returns to the app and asks before discarding unapplied changes.

### Display options

| Connection | Display tab | Hidden tab |
| --- | --- | --- |
| XR glasses | 0DoF or 3DoF tracking, 2D or 3D, Single or Multi | 1920 × 1080 or 3840 × 1080 |
| HDMI | 2D or side-by-side 3D (SBS), Single or Multi | 1920 × 1080 or 3840 × 2160 |
| Miracast | Output choices for the wireless display and window mode | Check the available choices on your connection |

1. Select the options you want. Unavailable resolutions are dimmed and skipped by the D-pad. Changing one tracking or display option on XR glasses preserves the other choices.
2. On wired glasses or HDMI, use **Detected resolutions ›** to check the display name, resolution and refresh rate. An amber HDMI message means this display lacks the remembered resolution.
3. Select **Apply changes**. The popup closes during INAIR’s transition.

**Missing a wide mode?** Some glasses advertise 3840-wide output only with **Full SBS 3D** or **32:9 ultrawide** enabled on the glasses. INAIR can offer a stereo profile even if Android lists only the current 2D timing. The glasses’ wide mode differs from HDMI 4K.

#### Display Mode Selection

With **wired XR glasses**, the checkbox below **Window mode** follows INAIR Settings. Toggle it and choose **Apply changes**. Changing only this option keeps the launcher open. Changing displays discards an unapplied edit. The setting stays with INAIR OS across Toolkit backups, restores and resets.

### Choose an app window

1. Open **Window**. With at least two windows, tap **App windows ›** and select a name to change the target. In Single-window you can scroll through the stack.
2. Choose **Portrait**, **Landscape** or **Widescreen** if supported. An active INAIR Space PC stream accepts only Widescreen or **Ultrawide**. Other windows don’t offer Ultrawide.
3. In Multi-window, set a position. In 3D you can also change AI 3D. Green shows the current choice. Blue marks pending edits.
4. Apply your changes before closing the list. A shape change can reopen the app. Toolkit applies shapes first, then positions and finally AI 3D. Closing the list discards its pending changes but keeps edits on the Target window bar.

**Close a window.** The × beside the target closes that app. **Close all app windows** requires a second tap and keeps Toolkit open. Closing the last app returns to Display if Toolkit can still verify the target. Back or the popup’s own × dismisses the popup.

### Window positions

In XR Multi-window, choose **Set position** for a particular app in the popup. Button, edge and Draw shortcuts act on the **focused app** under the cursor. Leave fullscreen first if the action requires the desktop.

| Action | What moves |
| --- | --- |
| Top center | Pins the window and replaces any previous pin. Only one window can be pinned. |
| Bottom center | Moves the window to the middle of the bottom row without recentering the group. |
| Center & recenter view | Unpins the target if needed, moves it to the middle of the row and centers the view. |
| Recenter view | Centers your view while leaving each window in its current position. |

**Can’t see a pinned window?** Look up with 3DoF. Without 3DoF, drag down the mini bar under the app windows. Look straight ahead before using **Center & recenter view** to center the window in front of you.

INAIR doesn’t report every window position. A gray value is the last position Toolkit set during this helper session. A confirmed pin shows **Top center** in green. **Set position** means no position is known.

**Make app fullscreen** enters fullscreen for the focused app. **Go to desktop** leaves fullscreen for whichever app is using it. **Toggle app fullscreen** switches the current app and reports if another app is already fullscreen.

### Window distance

In Multi-window, drag **Window distance** from **1.3** (closer) to **9.0** (farther). Regular HDMI displays also support Multi-window.

| Choice | Result |
| --- | --- |
| Disabled | Turns off the preferred-distance rule. |
| Use temporary distance | Changes the current windows. Keeps your preferred distance and timing. |
| Use preferred distance | Saves the distance and lets you choose when to apply it to future windows. |

In the popup, tap **Done** to keep the change or **Cancel** to restore the opening distance. **Settings → Multi-window distance** saves immediately. There, a temporary adjustment moves open windows as you drag, while a preferred distance applies only to windows opened later.

**Try the gesture.** Switch to **Window distance** after Media. Spread two fingers to bring windows closer, pinch to move them farther away, hold to keep moving or reverse direction without lifting. Lift either finger to stop. This keeps your preferred distance and timing.

The live slider shows direction and limits. Turn off **Show live distance popup** in the mode’s gear menu or hide the mode in **Custom gestures**.

### AI 3D for an app

**Toggle AI 3D** changes conversion for the active supported app. Select 3D output first. Turning conversion off leaves the display mode alone. Toolkit, INAIR system windows and Settings aren’t valid targets.

In **Settings → Per-app AI 3D**, search for an app. Choose **Leave unchanged**, **Enable when opened** or **Disable when opened**. Select **Single-window only** (default), **Multi-window only** or **Both modes**.

The rule runs as a window opens or returns to the foreground with the service connected. It skips unsupported firmware or unknown modes. Enabling requires verified 3D output and leaves your display format alone. Backups keep these rules and layout choices.

**Only one window can use AI 3D at a time.** Enabling another can turn conversion off in the first. INAIR may enlarge and center the target. Turning conversion off won’t restore the old layout. Hover over the 3D button on the app’s title bar to adjust depth.

<details>
<summary>Read the AI 3D button and apply a layout</summary>

| Indicator | Meaning |
| --- | --- |
| Green dot | INAIR reports conversion is on. |
| Gray ring | Conversion is off. |
| Blue ring | Toolkit is checking or changing the state. |
| Question mark | INAIR hasn’t confirmed the state. |
| Dimmed control | The target app doesn’t support conversion. |

In **App windows**, a filled blue choice stages On and an outlined blue choice stages Off. Tap a second time to return to the reported value. Review which other window would lose conversion, then tap **Apply**. The list checks the result with INAIR again after a shape change because changing the shape can reopen the app.

On the **Window** tab the shape icon opens the menu of available sizes. Without a chevron, the shape is fixed. Look for **Now** and **To apply**. The footer can read **Apply layout** for a shape or **Apply changes** for a combination of edits.

</details>

### App window behavior

> [!WARNING]
> Closing a window can interrupt playback or lose unsaved work.

Open **⋮ → Settings → App window behavior**. These choices apply to new app windows opened through Toolkit’s App Drawer or an automation. INAIR Home and the Dock keep their own behavior.

- **Single-window** can keep the previous window, ask before closing it (default) or close it automatically. Toolkit skips the prompt for an app the automation just opened.
- **Multi-window** offers **Let INAIR decide**, **Ask which window to close** or **Keep all 6 windows open**. The last option skips the new app when all six slots are full and lets an automation continue. Bringing an open app forward reuses its slot.
- A saved shape applies when the window opens. You can still resize it afterward.

<details>
<summary>Navigate the popup with the Pod D-pad</summary>

Turn on **Use Pod touchscreen as D-pad in this popup** or enter from D-pad gestures. Otherwise the popup uses Native Air Mouse.

- Swipe to move. Hold a swipe to repeat. Double-tap the center for OK.
- On a two-choice row, move left or right, then confirm to move to Apply. For **Display Mode Selection**, move down from Window mode, double-tap the center and move down to Apply.
- In App windows, move vertically between apps and horizontally through controls. Below the last row are Close all and, when applicable, Apply.
- Tapping outside the list closes the list first. If the pointer drifts onto another app you have up to eight seconds to bring it back. A Pod tap with another app focused can close the popup.

</details>

<details>
<summary>Why a popup may disappear</summary>

Toolkit checks the connected output, focus and display format before drawing. If it cannot verify a safe destination, it can skip the popup. A short notice may retry for up to 2.5 seconds after a transition. Keep the display connected, return to your app and try again once the mode settles.

The centered popup keeps its size as the target window changes. Text entry still uses the Android app window for the keyboard. Notices support 2D, Full SBS and Half SBS. Holding a shortcut can keep the release instruction visible until the controls are released.

Popup diagnostics record fixed local surface/focus states and coarse ages of hover/contact events received by Toolkit's own popup or source shield. They do not record coordinates, typed text, app names, keys or head poses, and do not change the closing rules. Missing local contacts do not prove that no input occurred elsewhere. A posted frame does not prove INAIR kept it in view.

</details>

[Back to contents](#in-this-guide)

## Voice commands

[Try a phrase](#using-voice-commands) · [Display and windows](#window-controls-by-voice) · [Custom phrases](#add-your-own-phrase) · [Recognition](#speech-recognition-and-privacy)

### Using voice commands

1. Open **Button & touch remapping**. Assign **Voice commands** to a Home hold or a center-touch combination. You can also use an edge hold with an external display.
2. Use your shortcut, wait for **Listening…** and speak in English. Press again while listening to start over.
3. Ask **“What can I say?”** for commands available now. Say **“Cancel”** or press Home to cancel.

**Try without running anything.** Open the gear beside **Voice commands** or search Toolkit for it. Choose **Test a command** and speak or type. Filter the full list by **All**, **External display** or **Pod screen**.

| Try saying | When it works |
| --- | --- |
| “Make YouTube widescreen” | YouTube is open in a resizable window on an external display. |
| “Make INAIR Space ultrawide” | A PC stream is active in Multi-window. |
| “Switch to trackpad” | The external display is active and the mode is available. |
| “Turn on head tracking” | Supported XR glasses can switch to 3DoF. |
| “Run Movie night” | You’ve saved an automation with that name and an external display is connected. |
| “How loud is it?” | Opens Sound Meter on the Pod without an external display. |
| “Set a timer for 5 minutes” | Starts a timer on the Pod. |
| “Channel 7” | The last TV remote supports channel entry. Use Live TV on LG. |

> [!WARNING]
> Before asking Gemini Live or Grok Live to share your screen, hide sensitive information. Review which app, camera or screen you’re about to share.

### Window Controls by voice

Connect a display and start Toolkit’s controls. Window Controls can stay closed while you speak.

**Display.** “Switch to 2D”, “Switch to 3D”, “Switch to single window”, “Switch to multi-window”, “Set resolution to 1080p” or “Set resolution to 4K”. “Show detected resolutions” opens the wired display list. On compatible XR glasses, try “Enable 3DoF” or “Switch to 0DoF”.

“Enable Display Mode Selection” and “Disable Display Mode Selection” need wired XR glasses. INAIR may still require its own 3D setup. AI 3D is a separate command.

**Window.** Say “Make this window portrait”, “Make YouTube landscape” or “Make YouTube widescreen”. Name an open, resizable app. If it is closed, open it first. With multiple windows of the same app, choose the one you want in Window Controls. “Make INAIR Space ultrawide” requires its active PC stream and Multi-window. A shape change can reopen the app.

**Distance.** In Multi-window the distance applies to all open windows. “Move windows closer”, “Move the window farther five times” and “Bring windows five steps closer” use 0.1 per step, with one step by default. “Set window distance to 6.5” takes a value from 1.3 to 9.0.

“Move windows as close as possible” and “Move windows as far away as possible” go directly to the ends. Larger requests stop at the limit. The readout tracks the submitted value. “Use my preferred window distance” recalls your value.

Only “Save current distance as preferred” changes the saved distance and enables the preference after confirmation, keeping its existing launch timing.

**Hidden.** “Open Hidden display settings” shows the tab. “Set hidden 2D resolution to 1080p” and “Set hidden 3D resolution to 3840 by 1080” choose a mode and size together. Use 4K for compatible HDMI displays. The connected display determines which choices are available.

<details>
<summary>Other command groups and device limits</summary>

| Topic | More commands to try |
| --- | --- |
| Apps and assistants | Open or close an app, show the App Drawer or run an automation. “Open Gemini” opens the app. “Talk to Gemini” starts a conversation. Installed assistants can include Gemini Live, Grok Live, ChatGPT Voice and Google Assistant. |
| Display | Recenter the view or cursor, switch fullscreen or desktop, move a window or go back. “Switch to three degrees of freedom” turns tracking on. “Switch to zero degrees of freedom” turns it off. “Turn on 3D” changes a separate setting. |
| Gestures | Ask for the next or previous mode, show gesture modes, switch to Native Air Mouse or turn custom gestures or AI 3D on or off. |
| Media | Play, pause, stop, skip, go back, mute, unmute or set the volume to a percentage. |
| Pod | Ask for the time or battery level. Adjust brightness, fan, Bluetooth or Wi-Fi. Turning off connected Wi-Fi requires confirmation. |
| Widgets | Open or close widgets, switch pages, use the stopwatch, timer or Utilities, or take a Pod screenshot. The screenshot uses your Widget setup preferences. |

**TV and streaming commands** use the last device you opened in Remotes. Try “Turn up the TV” or “Pause the TV.” Turning a TV on requires Wake-on-LAN. Forgetting the device clears this selection. Backups omit it.

- For channels, try “Channel 11-1” or “Channel eleven point one.” LG and Samsung use a dash. Roku uses a dot. LG requires Live TV. Vizio has channel up and down.
- “Change the input” cycles inputs on LG and Vizio, opens Samsung’s source menu or directs you to Roku’s input list. Streamers have neither channels nor inputs.
- Some devices use a single button for mute and unmute or play and pause. Toolkit reports a toggle when it can’t confirm the resulting state.

See [Network remotes](#network-remotes) for compatibility and untested devices. Search for “bubble level” or “windows closer” in either settings search to find Voice commands.

App, assistant, window, gesture-mode and AI 3D commands need an external display (glasses, a monitor or Pod Miracast). Widget, timer, stopwatch and TV commands work on the Pod screen without one. A command that doesn't fit the current setup says why instead of running.

</details>

### Add your own phrase

Choose **+ Add a phrase** beneath a command and enter your wording. For an app or automation, select its target too. The saved phrase follows that selection even after an automation is renamed.

If two apps have the same name, assign a unique phrase to the one you want. **Open a shortcut or activity** requires a phrase and a specific target.

### Confirm or cancel a command

Toolkit may ask **Did you mean…?** Closing an app asks by default. Turning off Bluetooth or setting the fan to Silent or Off always asks.

- Say **yes** or **no** within ten seconds. Only a final, unambiguous yes approves the command.
- While the question is visible (up to one minute), briefly press **Volume +** for yes or **Volume −** for no with your finger off the touchscreen. Pressing the Voice commands shortcut again also means yes.
- Press **Home** to cancel. A long Volume press, both buttons together or a Volume button already down when the prompt appears won’t answer.

<details>
<summary>Where listening and results appear</summary>

Toolkit listens for up to nine seconds. It normally finishes about a second after you pause. Background noise can extend this to three seconds after the last word. Turn listening and result sounds off on the Voice commands page.

On an external display, **Gesture popup style** controls feedback. Full uses the display card and may look wrong if a 3D format is unknown. Compact uses a banner. Automatic can use the banner until the format is known. The Pod is the fallback.

Without a display, the shortcut wakes the Pod screen. It stays awake for the card. A Pod tap or Home dismisses the card and stops listening. The widget screen consumes that tap. On INAIR’s own screen it can also perform its normal action. On the widgets, tap **Yes** or **No** when shown.

</details>

### Speech recognition and privacy

- **Offline** is the default. Speech stays on the Pod. Check the language status and tap **Download English** if needed. The page tells you if the speech service lacks offline support.
- **Online** requires Wi-Fi and may send speech to Google.

Toolkit uses the method you selected until you change it. It keeps no recordings or transcripts. The first press grants microphone access through Shizuku or Root. Without either, allow **Microphone** in Toolkit’s **Permissions**.

[Back to contents](#in-this-guide)

## Automations

[App rules](#create-an-app-automation) · [Display](#external-display) · [3D](#3d-display-mode) · [Groups](#app-groups) · [Waits](#run-order-and-waits) · [Recent runs](#check-why-an-automation-didnt-run)

Tap **Open Automations** beside **Pod experience** or go to **Settings → Automations**. Rules require Toolkit’s controls running with Shizuku or Root. If you see an amber status message, use **Connect** or **Start** first.

| When you want something to happen | Choose |
| --- | --- |
| An app opens, closes or gains focus | **Add automation** and select the app |
| Several apps need the same settings | **App groups** |
| You plug in or unplug a monitor or glasses, or use Miracast | **External display → Connects** or **Disconnects** |
| INAIR actually enters or leaves 3D | **3D display mode → Starts** or **Ends** |

### Create an app automation

1. Tap **Add automation**. Search for the app. Each app has one rule. Choosing an app with a rule opens it for editing.
2. Choose **Single-window** or **Multi-window**, then **Opens** or **Closes**. The label above the actions tells you which combination you’re editing.
3. Select a value for each action you want. Leave the rest unchanged. **Not saved** means your changes are still in the editor.
4. Open the gear and choose **Preview automation**. Check the actions, waits and any warnings for that tab. The preview includes unsaved changes and doesn’t run them.
5. Tap **Save** to apply all edited tabs. To try the saved rule, open the app or choose [Run now](#run-a-saved-automation).

**Example.** Set a video app to Landscape in Single-window. On its Multi-window tab, choose **Top center** when it opens. Saving once keeps both settings. Entering Multi-window won’t run the Single-window action.

<details>
<summary>Edit an existing rule or copy it to another app</summary>

Select a card to open its rule. From **All**, a rule with actions in only one layout opens on that layout. Otherwise the editor starts on the current mode. A position or fullscreen filter opens Multi-window. Look for the **Setting up** line before editing.

- Use **⋮**, hold the card or press Menu on a keyboard to open the actions. **Show actions** lists every tab and works with D-pad navigation and screen readers.
- To apply the same rule to a second app, choose **Copy to another app**. Check for an existing rule before confirming replacement. Incompatible choices are skipped. For example, Ultrawide belongs to INAIR Space. Toolkit itself can’t have a gesture-mode rule.
- Selecting a different app in the editor can move the automation. If it already has a rule, review the replacement prompt. Use Back to return without applying changes.
- Back asks what to do with unsaved changes. Choose **Save**, **Keep editing** or **Discard changes**. Changing orientation or tabs preserves the draft. Saving returns to your search, filter and list position.

</details>

#### Which settings apply?

| Setting | Single-window | Multi-window |
| --- | --- | --- |
| Window shape | On opening | On opening |
| Position, recenter or fullscreen | Unavailable | On a new window |
| Gesture mode | While focused | While fullscreen |
| AI 3D | Requires 3D output | Requires 3D output |
| Fan mode on supported Pods | Same setting across both modes | Same setting across both modes |

- **Copy from** the other mode copies layout, AI 3D and gesture mode after confirmation. It leaves position and opening actions alone.
- A tab can have its own saved actions even while INAIR is in the other mode. Changing tabs doesn’t change INAIR. If another edit conflicts, reopen the rule before saving.
- **Where is 2D/3D?** The [shortcut picker](#choose-when-a-shortcut-applies) assigns one action per combination. Automations use triggers and individual conditions. For a change of display format, edit **3D display mode**.

#### Window actions and companion apps

Select **Window position** to place the rule’s app. In an app group it applies to the app that triggered the rule. See [Window positions](#window-positions) for the difference between moving a window and recentering the view.

In **Multi-window → Open companion apps**, select up to five apps in launch order. Tap **Done**, then **Save**. Opening a new window for the trigger app in confirmed 2D Multi-window starts the list. Returning to an open window doesn’t.

Toolkit skips open companions and checks your [six-window policy](#app-window-behavior). Companion apps can run their other actions, but can’t start another companion list. Fullscreen or AI 3D on the trigger app can prevent the list from running.

<details>
<summary>Focus, pinning, fullscreen and AI 3D</summary>

INAIR keeps one pin. To move an app to Bottom center, Toolkit briefly pins it and unpins it, then tries to restore the previous pin. Check **Recent runs** for the outcome. Look straight ahead before centering an app and recentering the view.

**Recenter or fullscreen** (Multi-window tab) reads **When it opens · Then [Leave unchanged / Recenter view / Make it fullscreen]** (an older "Fullscreen and recenter" rule becomes fullscreen). It runs once for each new window of the app, about a second after it opens and after its window position.

Coming back to a window that is already open doesn't run it. Fullscreen needs the new window in front and never takes a window out of fullscreen (use **Go to desktop** in INAIR's top bar or as a button action). Another fullscreen window, or Single-window, skips it and the result line says why.

**Run now** runs it too (fullscreen only when the app is in front). INAIR's own launchers have no such rule.

A window’s AI 3D rule can apply when you return to it. Check the [3D requirements](#ai-3d-for-an-app) before choosing On or Off. INAIR Space’s Ultrawide option needs an active PC stream.

</details>

#### Gesture rules when apps change

Choose a visible mode under **Gesture mode**. To enable a hidden choice, open [Custom gestures](#gesture-modes). Gesture switching shortcuts apply to every app and are configured in **Button & touch remapping**.

- **Single-window** changes the gesture when the app gets focus.
- **Multi-window** changes it only when the app is fullscreen. You can make it fullscreen yourself or use **When it opens → Make it fullscreen**. Moving the cursor across windows won’t switch gestures.
- A manual gesture change lasts until you leave the app. **When you leave the app** can restore the earlier mode (default), switch to Native Air Mouse or keep the current mode. Exiting fullscreen counts as leaving in Multi-window.
- The next app’s own rule takes priority. Restoring the earlier mode means the mode before the first app in a series of gesture rules. **Keep this mode** sets a new starting point.

#### When an app closes

The first wait is at least **three seconds**. On the **Closes** tab, select actions for each window mode. Both can show Window Controls or the App Drawer and set gesture or fan mode.

- **Single-window** can open one app or shortcut. Check **Skip if already open** and **When already open**.
- **Multi-window** can close the companion windows this app opened, return to a multi-window layout, open apps or shortcuts in order and recenter.
- The run stops if an app opens first, the display disconnects or changes resolution, the mode changes or you edit the rule. Apps launched by a close action don’t start their own close actions for 60 seconds.
- Groups run close actions after the final group app closes unless it has its own close actions for that mode. Groups have no companion-close step.

### External display

#### When a display connects

1. Select **External display → Connects** and choose the window mode.
2. Choose what to open. Use **Open apps** in Multi-window to select and order up to six distinct apps. Tap **Done** to return to the editor.
3. Set any later actions, such as **Then show** or a gesture mode. Tap **Save**.
4. For a display that’s already attached at boot, turn on **Also run at Pod startup** in the gear menu and enable Toolkit’s **Start on boot**. This option starts off.

**Example.** For a desk monitor, choose two apps in **Multi-window** and then show Window Controls. Toolkit opens the list in order in 2D. The app wait and **Then show** run once after the list. In 3D, only the first app opens.

**When does it run?** Once the controls are running, complete INAIR’s display chooser and wait for Home or an app to come to the front. Starting access manually skips the boot run. Use **Run now** or reconnect the display. Automatic startup can run a saved rule while the Toolkit window is closed.

<details>
<summary>When the selected app is already open</summary>

In Single-window, open **Skip the app when it’s already open**. These choices depend on the windows present when the run starts.

| Choice | Result |
| --- | --- |
| Leave windows as they are | Keep the current view. |
| Bring the app to the front | Show the existing window and leave the others open, even with automatic closing enabled. |
| Close other app windows | Keep the selected app and close other confirmed app windows in the stack. Save your work first. |

If the selected app is missing, Toolkit opens it normally. Choosing a different app clears the close choice. The previous-window question is skipped when an automation launches an app, but **Close automatically** can still close the previous window.

Under **Then show → App Drawer**, you can separately skip the drawer if a non-Toolkit app is open. In Single-window, if both actions run, the drawer appears in front of the app. Older rules and backups use the original on/off choice for both settings until you edit them separately.

</details>

<details>
<summary>When a connection is skipped or delayed</summary>

- The wait begins after INAIR finishes its chooser and shows Home, a window or the renderer. Opening or closing a window during the initial wait can skip the rule.
- If XREAL One glasses show INAIR’s 3DoF guide, press **Done**. The connection rule waits up to two minutes for that guide. Check **Recent runs** to see the reason.
- If INAIR is still rebuilding the display, an automation can retry opening Window Controls up to three times at 1.2-second intervals. It won’t retry a manual opening or an attempt blocked by another Toolkit popup.
- Updating Toolkit, sleeping or losing the display for less than three seconds doesn’t count as a new connection. A replug after at least three seconds does.
- Attaching a display when Android Widget setup, Wallpaper or Remotes asks for one skips that connection’s rule. Check Recent runs. The next normal connection works as usual.
- In 2D, Toolkit checks open windows before each launch. Unknown format, fullscreen or a switch to Single-window stops further launches. Older helpers use the primary app until the updated helper reconnects.
- **Choose shortcut** or **Add shortcut** runs an action published by an app. It can work without opening a window. Toolkit submits it once using the publisher’s background access and reports if you must open the publisher first.

</details>

#### When a display disconnects

Under **Disconnects → Show on the Pod**, choose **Preferred widget**, an individual page or **Nothing**. Keep Widget Deck enabled. See [Opening after unplugging](#open-a-widget-after-unplugging-a-display) for timing.

> [!WARNING]
> **Close apps on the external display** can lose unsaved work. It starts off. When enabled it waits at least five seconds and cancels if the display returns.

Toolkit closes windows without force-stopping apps. It leaves Toolkit, Shizuku, the keyboard, INAIR’s apps and windows being used on the Pod alone. Gesture mode returns to Native Air Mouse. See **Recent runs** for the number closed.

### 3D display mode

| Tab | Trigger |
| --- | --- |
| Starts | INAIR switches to 3D or a display connects in 3D. |
| Ends | INAIR returns to 2D with the display still connected. Unplugging doesn’t count. |

Choose actions separately under each window mode. A tab with no matching actions is skipped. Switching a setting alone is insufficient. Toolkit waits for confirmed output. Starting the helper uses the current format as a baseline.

- Each tab can open one app. **Enable AI 3D after the app opens** on Starts applies only to a supported, newly opened window. It defaults to off. Hover over the window’s **AI 3D** control to adjust depth.
- When both display and 3D rules are due, the display rule goes first. If a step stalls, the 3D rule waits up to 40 seconds beyond that step’s due time.

### App groups

Open **App groups → New group**, give the group a name, choose apps or a Smart folder, set actions and save.

**Which rule wins?** For each action, Toolkit checks the app’s own rule, then its group, then the default. A group can set Landscape and an app can override only the gesture. Use **Skip here** to ignore one inherited action.

<details>
<summary>Moving apps between groups</summary>

Choosing an app that belongs to another group moves it. Check the membership labels before saving. A Smart folder adds its members. If a folder already belongs to another group, open that group first.

**Example.** If a group sets Landscape and Media gestures, an app with its own gesture choice can still inherit Landscape. Look for **Overrides** beside the app’s action. **Skip here** omits only that inherited action for this app. You can return to the group by selecting its name in the app editor.

New apps in a linked Smart folder join automatically. Manually selecting an app from another group moves it. A folder already used elsewhere is dimmed. If older groups share the same folder, the one created first gets those apps.

An app belongs to one group. Turn off its own rule and the group can still apply. Use the **In a group** filter to find members. Choose **Leave group** from an app’s menu for direct membership. Smart folder membership follows the folder.

</details>

### Run order and waits

Read the editor from top to bottom. For display and 3D rules the order is desktop or recenter (Multi-window), app, Window Controls or App Drawer, gesture mode, then fan mode. A requested gesture waits for Window Controls to close because the popup uses the Pod’s input.

1. Tap **wait** or **then wait** beside the relevant condition or step.
2. Enter minutes and seconds or use the slider. The maximum is ten minutes. Tap **Default** to restore built-in timing.
3. Tap **Done**, then **Save**. A custom time replaces the built-in wait. It cannot shorten the minimum.

| Action | Countdown starts when |
| --- | --- |
| Initial display action | The rule can run. Toolkit checks the display and readiness again before acting. |
| App gesture | The app gains focus in Single-window or goes fullscreen in Multi-window. |
| Position, recenter or fullscreen | A new window opens. The relevant window must still be available. |
| AI 3D | The app opens or returns to the foreground. |
| Layout and app fan mode | No wait. These follow launch or visibility. |

<details>
<summary>Built-in delays and examples</summary>

Read the condition printed next to each time. **Wait** applies before a rule or action can run. **Then wait** separates one action from the next.

| Step | Typical built-in time |
| --- | --- |
| After a display connects | 3 seconds |
| After going to the desktop or recentering | 0.6 seconds |
| After launching an app | 1.5 seconds |
| Standalone 3D trigger | 0 seconds |
| 3D trigger following a display automation | 4 seconds after the first automation finishes |

If you choose five seconds for a step with a 1.5-second minimum, the total is five seconds. If you choose one second for that same step, the 1.5-second minimum still applies. Use **Default** to restore the original delay.

Enter the time directly or use the slider. Two digits in the minutes field advance to seconds. Seconds above 59 become 59. The slider adjusts by one second up to a minute and by 15 seconds above that.

App and group rules have separate waits per action. A window must still be open when a position change is due. A recenter or fullscreen request also needs the app in front. A returning app must still be in front for an AI 3D request. A new window must still be open.

</details>

<details>
<summary>Overlapping runs and timing</summary>

- In the gear menu, **If it starts again before it’s done** can **Start over** (default) or **Let it finish**. The latter skips the new start. The full run includes waits and time spent in Window Controls.
- An app’s own setting wins over its group’s. Closing an app, disconnecting the display or leaving the triggering mode can stop remaining actions. A manual gesture choice can override pending work.
- **Switch to multi-window layout first if an app is fullscreen** returns to the desktop after the initial wait and gives INAIR 0.6 seconds before other actions.
- Sleep can stretch a wait. Restarting Toolkit cancels a countdown in progress. Backups keep saved waits. Reset or clearing the associated rules removes them.

</details>

### Send an IR button automatically

Choose **Send an IR button** at the end of an app, external display or 3D rule. Pick one learned button per window mode. App groups don’t have an IR step. The selected remote’s **Send through** setting determines the transmitter.

| Event | When the signal is sent |
| --- | --- |
| App opens, display connects or 3D starts or ends | When the automation reaches the IR step |
| App closes | After the close wait of at least three seconds, provided the app stays closed |
| Display disconnects | After five seconds or the longer Disconnects wait, provided it stays disconnected |

Editing a close rule or changing layouts cancels the waiting close command. Reconnecting cancels the disconnect command even if the display drops again. Choose **None**, disable the rule or remove the remote to stop the action. Backups keep the selection. Reset clears it.

Check **Recent runs** if a blaster or hub wasn’t ready. A USB acknowledgement or completed Bluetooth write can’t confirm the appliance responded. Toolkit doesn’t repeat an uncertain command.

### When the Pod is hot

On Pods with a fan, Single-window follows the focused app. Multi-window uses the highest-priority visible request, in order **Auto**, **Silent**, **Off**. A manual change takes priority. After the last active rule, Toolkit restores the previous setting or the fallback in **Manage defaults**.

The optional **When the Pod is hot** rule starts off. Open **Manage rules**, choose a trigger and a lower temperature for returning to normal. Select **Auto** or **Full speed (65%)**. A hot-Pod rule can override Silent, Off or a custom curve without changing your saved settings.

| Level | Processor temperature |
| --- | --- |
| Cool (recovery) | 45 °C |
| Warm | 50 °C |
| Hot | 60 °C |
| Very hot | 70 °C |

Toolkit checks the hottest processor core every five seconds while controls run and averages over 30 seconds. This reading can be higher than the [fan graph](#fan-controls). The fan runs only with an external display. AI 3D can generate extra heat. Review the warning before combining it with Silent or Off.

### Run a saved automation

- **Run now** applies the saved layout, position and AI 3D to an open app. If no window is open, **Run automation** launches the app. Switch to the app to check gesture and fan behavior.
- Save edits before running. **Nothing set for Multi-window** or **Single-window** means that mode has no actions.
- **Preview automation** lets you inspect changes without running them. You can also assign a saved automation to a shortcut or say its name using [Voice commands](#voice-commands).

### Check why an automation didn’t run

Open the **clock** beside **Manage defaults** or use **Recent runs** in the editor’s gear menu. Check the event, window mode and reason beside the step.

| Symptom | Check |
| --- | --- |
| Skipped or no result | Is the card on? Are Toolkit’s controls running? Does the active window mode have actions? |
| Waiting for a display | Complete INAIR’s chooser. Check the display and whether a window or Home is in front. |
| AI 3D skipped | Verify 3D output and a supported app. |
| Gesture didn’t switch | Check focus, fullscreen and whether INAIR Home or Window Controls has input. |
| The old result disappeared | Editing a step hides its previous result. Restarting the helper clears run history. |

Toolkit keeps up to 40 runs and 128 results in memory on the Pod. A late reply can update an older run. **Recent runs** is excluded from backups. An IR success confirms transmission only.

<details>
<summary>Filter and sort automation cards</summary>

- **All** shows both layouts. A layout tab shows matching app rules. The display and 3D cards can remain visible but dimmed if only the other layout is configured.
- Select one or more items in **Filter**. The same layout must match every filter. A rule with a Single-window gesture and a Multi-window position doesn’t match a search requiring both actions in one layout.
- Choosing a Multi-window-only filter changes the list tab, not the Pod’s layout. Going back to the Single-window tab pauses those filters. **Clear filters** retains search, tab and sort order.
- **AI 3D** includes rules that turn conversion on or off and 3D rules that enable it after launch. **Fan mode** is available only on a Pod with a fan. **Turned off** locates rules you’ve paused.
- **Sort** offers Name A to Z, Name Z to A or Last triggered. Display cards stay above app cards. Apps that have never run appear last in time order. A trigger counts when the helper applies an action.
- The card switch preserves your choices while pausing the rule. Switch states are backed up. Last-run times, filters and sort order stay local.

</details>

<details>
<summary>Find, rename, copy or clear rules</summary>

- Use **All**, **Single-window** or **Multi-window** to filter. Search by a word in an app name. For example, “stu pho” finds Photo Studio. Use Filter and Sort together to narrow the list.
- Point at a count to preview actions. Tap to keep it open or use **⋮ → Show actions**. In **Manage defaults**, turn on **Show action details on cards** for the full list.
- To see a brief notice on your external display, enable **Show a popup when an automation runs**. Both switches start off. Focus-based gesture and fan changes skip the popup.
- Choose **Name this automation** or **Rename automation** for a name of up to 40 characters. Remove the name to return to the app or trigger title. **Copy to another app** asks before replacing a rule and omits unsupported actions.
- A display card’s switch covers all its tabs. **Clear this tab** edits the draft. **Clear actions** clears the card. **Manage defaults → Clear rules** shows how many rules would change. Confirm **Remove all automations** only if you intend to remove the app, group and display rules. The defaults remain.
- Backups retain saved rules, names and waits. Older backups may clear newer actions such as Closes or Disconnects. **Reset preferences** clears the rules.

</details>

[Back to contents](#in-this-guide)

## Pod Widget Deck

[Organize pages](#organize-widget-pages) · [Startup](#open-pod-widgets-at-startup) · [Utilities](#utilities) · [Sketchpad](#sketchpad) · [Android widgets](#android-widgets-and-qr-cards) · [Camera](#usb-camera) · [Screenshots](#screenshots-wake-and-display-changes)

Turn on **Widget Deck** on the main page. With no external display attached, hold the center of the Pod screen and press **Home**. **Customize Widget Deck** remains available on the external display even when the deck is off.

### Organize widget pages

- **Change page.** Swipe horizontally on an empty area or tap the bottom arrows. A swipe near a slider adjusts it. Use Volume + or − for one page, or hold + for the first and − for the last.
- **Choose a starting page.** Hold its entry in **Widget Navigation** and choose **Make preferred widget**. A star marks your choice.
- **Change what’s visible.** Under **Customize Widget Deck**, tap the eye beside a page. Switch to **All** to reorder. Use **?** for help with any option.
- **Choose which indicators appear.** In **Widget setup**, set **Status row on Pod** and **Page indicator on Pod** separately to **Always**, **On touch** (three seconds) or **Off**.

In **Widget Navigation → Menu**, choose how the directory works.

| Choice | When you rearrange an item | When you hide it |
| --- | --- | --- |
| Shortcuts only | Changes just the directory | **Hide from list** leaves its page available by swiping. |
| Widget page order | Changes the order when you swipe | **Hide widget page…** removes the page and shortcut after confirmation. |

**Hide widget page…** is available in both modes. Hold an item to organize it. Use Volume to move a selected row. Restore items with **Menu → Show hidden…**. If the directory itself is hidden, use **Customize Widget Deck → Hidden** on the external display.

In **Widget Deck** settings or on the Pod under **Widget setup**, choose **Close (X) icon → On touch** or **Always**. On touch shows the X for three seconds after opening a widget or releasing a touch. If the X has faded, tap its corner once to reveal it and again to exit.

Other controls respond to the first tap. On Sketchpad, use the Tools menu to exit.

### Everyday controls

| Page | What to try |
| --- | --- |
| Clock | Check local time and date or open Wi-Fi and INAIR Cast. Cast needs Shizuku or Root. |
| Timer & Stopwatch | Start a countdown or time a task. |
| Pod Media Volume | Drag the dial to change volume. Tap the speaker to mute or unmute. |
| Wallpaper | Fill the screen with a photo. Choose or change it on an external display. |
| Remote Controls | Choose [Bluetooth Input](#bluetooth-input), [Media Controls](#network-media-and-wireless-debugging) or [Remotes](#network-remotes). |
| Pod Settings | Adjust brightness, widget setup, capture styles, Wireless debugging, Shizuku & Root or Low Power Standby. |

The screen stops redrawing while asleep. Active sensors and Sound Meter can continue for alerts. The battery symbol reflects actual charging. When you switch to Media, Toolkit refreshes playback information immediately.

### Open Pod widgets at startup

1. Enable Toolkit’s **Start on boot** and **Widget Deck**.
2. Choose **Pod widget startup** on the main page, in **Settings → Startup & recovery** or in **Customize Widget Deck**.
3. Choose a method. If **Standard** shows a yellow reminder about Shizuku, turn on [Start on boot in Shizuku](#automatic-startup). You can leave Toolkit open beside it. The reminder should disappear within a few seconds.
4. Check the Pod with no external display connected. Startup depends on INAIR OS and your chosen access method.

| Method | What happens |
| --- | --- |
| Off | Skips opening widgets at boot. Service startup is separate. |
| Standard | On Android 14+, shows the connection stage, then opens your preferred widget once Shizuku or Root and input controls are ready. Requires **Display over other apps** and an awake, unlocked Pod. |
| Root startup script | With Root selected, uses the existing Root script to start the service and open configured widgets. Skips the Standard waiting screen. |

<details>
<summary>Overlay permissions, interrupted startup and upgrades</summary>

**Standard** is experimental. Choose **Allow display over other apps**. Toolkit checks the actual permission after requesting it through the connected helper, or opens Android Settings. Changing methods doesn’t revoke this permission. Manage it in Android Settings.

The waiting screen doesn’t request root, start Shizuku or wake the Pod. You can close it at any time. A brief loss of focus can trigger one more attempt if focus returns within ten seconds. Closing widgets, stopping the service, sleep or attaching a display cancels the opening.

Existing installations retain their previous service setup until a method is explicitly chosen. Off/Standard do not stop Toolkit's service or remove an installed root script. They suppress the separate legacy privileged boot-widget request. Standard uses only the readiness-confirmed handoff above.

Manual shortcuts, Preferred Widget on wake and last-page restoration after updates remain separate.

</details>

#### Shizuku and Root on the Pod

The **Shizuku & Root** page opens the selected access method. Viewing the other profile doesn’t switch modes or reveal the key. The preview in the app shows the layout only.

| What you need | On the Pod |
| --- | --- |
| Start Shizuku | Choose **Start Shizuku** if supported. If the build can’t be started by Toolkit, use the manager app. |
| Connect Toolkit | Use **Reconnect** or **Authorize Toolkit**. A running Shizuku server can still be waiting for Toolkit to connect. |
| Restart Shizuku | Open **More controls**. Widgets may close while it reconnects. Stop is available in the main app. |
| Connect Root | An existing grant can reconnect from the Pod. For a new Magisk grant, connect an external display so you can see the prompt. |
| Remove Toolkit’s Root access | Review [Manage root access](#manage-root-access) first. **More controls → Remove root access** asks for a second tap. |

The status tells you whether Shizuku runs without root, as root or through Sui. **Root features on** can therefore appear on the Shizuku page. If you restore a previous Root grant, the page can offer to turn widget startup back on when **Start on boot** is enabled.

If the connection drops, Toolkit keeps your page settings and tries to show recovery guidance. INAIR may block the background launch. Open Toolkit if needed.

### Utilities

Use **Compass**, **Bubble Level**, **Magnetometer** or **Sound Meter**. Tap **Accuracy** for measurement notes or open Utilities settings for more detail. **Keep screen awake in Utilities** starts on and applies only while the menu or a tool is visible.

> [!IMPORTANT]
> Treat these readings as estimates. The Pod is not a certified sound level meter. Use a known reference to check accuracy. Keep magnets away from the compass and magnetometer.

#### Bubble Level and Magnetometer

Choose **Set relative zero** to compare with the current position. Each orientation has its own reference. This doesn’t calibrate the sensor.

| Position | How to read it |
| --- | --- |
| Flat | Wait for both axes to settle. The level checks both within 0.5°. |
| Side | Rest the smooth long side opposite the Volume buttons against the surface. Read Side tilt. The button side gives a placement warning and disables relative zero. |
| Upright | Read Lean and Depth together to check vertical alignment. The four-second reminder is guidance only. |

The bubble shows both directions while the narrow vial shows one. At diagonal angles the gauge uses the nearest orientation and can show a placement hint. Buttons, cables and a curved case affect contact. The sensor measures orientation and can’t tell whether the edge actually touches a wall.

Magnetometer shows total field strength and signed X/Y/Z components in microteslas (µT). The signs indicate direction along each sensor axis, not good/bad readings. Setting a baseline adds a relative change (Δ). It does not calibrate the sensor.

#### Sound Meter

Aim the small microphone hole in the middle of the Pod’s **top edge** at the sound. Turning it away can lower readings, especially at high frequencies.

- **High-pitch correction** defaults to **Auto**. It compensates for part of the microphone’s response between 2 and 6 kHz. Choose **Off** for the uncorrected microphone response. Whistles and tones above 6 kHz may still read low.
- **Meter Settings** offers Fast and Slow, a three-second weighted average (Leq) and calibration from −40 to +40 dB.

<details>
<summary>Measurement limits and comparison results</summary>

In individual tests, compass and level readings agreed with other apps to about 1° and magnetic field readings to about 1 µT. In two separate Sound Meter tone checks the Pod and iPhone differed by 0.6 dB at 1 kHz and 0.8 dB at 4 kHz. The latter used Auto high-pitch correction.

With pink noise the Pod read 2.9–4.6 dB lower than the NIOSH app on an iPhone 7. In a separate run on an iPhone XS Max, the gap reached 16.6 dB. These comparisons show how the readings varied in those tests. Use a known reference for calibration.

The A and C filter curves follow IEC 61672 to about 0.35 dB from 10 Hz to 16 kHz. That describes the filters alone. Z weighting uses a 2 Hz DC blocker. Fast and Slow update per sample and share the three-second Leq.

Auto correction adds about 5 dB at 2–4 kHz, 3.7 dB at 6 kHz and nothing at or below 1 kHz. It fades in as that band rises from about 40 to 55 dB to avoid amplifying quiet-room hiss.

</details>

### Sketchpad

1. Draw with your finger. Tap the outer edge for the tool ring. From **Widget Deck → Sketchpad settings**, choose **Start drawing** and tap once with two fingers to finish.
2. Pick **Brush**, **Highlighter**, **Fill** or **Colors** under **Draw tools**. Pause a stroke to straighten it. Pinch to zoom up to 4× and move around the canvas.
3. Use **Shapes** to create an object or **Select** to edit an existing one. Drag to move, use a handle to resize or drag the dot above to rotate.
4. Choose **Save as image → With background** or **Transparent**. The PNG goes to **Pictures/INAIR Toolkit** at twice the canvas size.

The Pod and editor share one drawing. Finished strokes and edits save automatically. **Save** applies brush and canvas settings. With **Shake to clear sketch** on, shake between strokes and choose **Clear** or **Cancel**. You can undo a clear.

<details>
<summary>Shape controls, layers and snapping</summary>

Choose **Shapes** for a line, arrow, rectangle, rounded box, ellipse, triangle, star, heart, speech bubble or hexagon. Drag corner to corner or from the start to the end of a line. A tap creates a small shape.

- **Position.** Drag to move. A dashed guide marks the canvas center and the centers and edges of other shapes. A box near square snaps to equal sides. Lines, arrows and rotation can snap in 45° steps.
- **Style.** Choose border thickness, Solid, Dashed or Dotted, and a preset or custom color. Use Fill for the interior. Keep at least a border or fill. Supported shapes also let you adjust corner rounding.
- **Layers.** New shapes start under your ink. **Bring to front** moves a shape over the ink. **Send to back** puts it behind everything else. Duplicate makes a copy.
- **Edit.** Choose **Select** to return to an existing shape. Tap **Done** or an empty area to release it. The shape tool can draw another object. After editing with Select you return to the brush or eraser.
- **Erase.** Cuts in a shape move and resize with it. Fully erasing a shape removes it. Undo, Redo and Clear include shapes and cuts.

**Highlighter** doesn’t darken where a single stroke crosses itself. **Fill** colors the region or ink you tap. **Colors** remembers up to four recent custom colors with the drawing.

</details>

### Android widgets and QR cards

#### Add or resize an Android widget

1. Tap **+ Add widget**. If asked, connect an external display to finish setup. Search by the beginning of the app name, expand the app and pick its widget.
2. Complete any setup the provider requires. A preview alone doesn’t guarantee a working widget. INAIR can limit background updates or app launches.
3. Drag a side handle for width, a top or bottom handle for height or a corner for both. Your provider determines which handles are available. If the widget disappears during an edit, your saved size stays in place.

On the Pod's Android Widget page, **Menu** (top left) offers **Resize by value** (width and height − / +), **Resize with handles** (drag the grab bars on the Pod screen. The widget redraws at the new size when you lift your finger) and **Remove widget** (asks first).

Back returns to the Menu, then to the widget. Handles follow the same size limits as the Widget Deck page and are off for trimmed widgets. Page swipes are off while a Menu screen is open.

<details>
<summary>Switching to an external display for setup</summary>

On the Pod, tap **+ Add widget**, **+ Choose photo** or **Change photo** before connecting a display. Connect within three minutes. **Cancel** ends the pending request. For a replacement photo, choose **Keep current photo** to cancel.

Wait through any brief resolution change. If the editor doesn’t open, use the notification or reopen Toolkit. Attaching a display by itself won’t start a new setup request.

When Android Widget setup, wallpaper selection, or Remotes asks you to attach a display, Toolkit skips **When an external display connects** for that attachment. The reason appears in Recent runs. A later ordinary connection runs your saved rule as usual.

</details>

#### Share a QR card

QR Card supports website, text, contact, email, phone/SMS, location and supported Wi-Fi payloads. The default opens the XREAL Unofficial Guide. Enterprise/192-bit Wi-Fi uses an organization-provided HTTPS setup link where a portable quick-join payload is unavailable.

It is not an automatic certificate installer. Certificates and organization-specific enrollment belong on the device scanning the QR code.

**Keep Wi-Fi credentials private.** Previewing a password-bearing card requires a secure display. You can scan it directly on the Pod. Toolkit blocks widget screenshots of these cards and excludes QR content from backups. If you change the network name and keep the old password, confirm before sharing.

### USB Camera

[Controls](#take-a-photo-or-record-video) · [UVC cameras](#standard-usb-cameras) · [DEPSTECH](#depstech-dual-lens-borescope) · [Diagnostics](#read-recent-camera-tests)

With the external display disconnected, plug in a compatible camera and open the **USB Camera** widget. On first use, review the permission request. Android requires Camera permission to open a USB video device. Shizuku or Root can grant Toolkit access when you approve.

#### Take a photo or record video

1. Tap the picture to show controls. Tap **90°** to rotate counterclockwise before recording. The Pod frame stays upright.
2. Tap the zoom level and use the slider or ± for 1×–4× in 0.1× steps. You can also pinch to zoom and drag to pan, including during recording. Digital zoom can soften the result.
3. Choose a capture style in the sliders panel. Tap the shutter for a photo or **Record** for silent MP4 video. Red means recording, amber means paused.
4. Tap the red control to end recording. Tap the white power button to stop the camera. Look in **Pictures/INAIR Toolkit** for saved files.

Leaving the page, closing widgets or unplugging ends and saves the recording. Reconnecting doesn’t resume it. While zoomed, use the page arrows or the strip above the page number. New previews start at 1× with no rotation.

On the Pod, if you tap **Record** while a photo is saving, Toolkit waits up to 1.2 seconds for the save to finish. Tap **Record** again during that wait to cancel. Leaving the preview cancels the request too. If the wait expires, tap **Record** when the photo has finished saving.

| Style | Photo | Video |
| --- | --- | --- |
| Full camera view | Rectangular JPEG | Full rectangular MP4 |
| Round | Circular PNG with transparent corners and a glass rim | Black corners, no rim |
| With Pod frame | Circular picture in the Pod frame on transparent background | Pod frame on black |

Round and framed styles crop the feed. Some players ignore rotation metadata in Full and Round videos. **Screenshot & camera styles** has separate choices for screenshots and camera captures. **Done** saves, **Reset** stages defaults, and Back or a tap outside discards edits. Styles are backed up. Camera controls, zoom and rotation stay local.

#### Standard USB cameras

Toolkit supports compatible UVC cameras with uncompressed YUY2 video. In the sliders panel, select **Input size**. **Next open** means stop and reopen to apply. A single supported size is read-only.

- Use available sliders for brightness, contrast, gamma, gain or backlight compensation. Adjust by dragging or tapping ±. **Reset all** restores camera defaults. Toolkit remembers settings per model on this Pod.
- **Stop before leaving if you want the stream off.** An active UVC camera can stay running for up to a minute after you swipe away. A recording ends immediately. Closing widgets or connecting a display stops the stream.
- Use **Open camera** to resume a manually stopped preview. If an external preview is blank, wait for the automatic attempts to finish before trying again.

#### DEPSTECH dual-lens borescope

Close DEPSTECHCAM first. Toolkit checks the UE130D interface (3301:200A). A standard UVC camera takes priority.

1. Choose **Allow & open** to grant camera and USB access for this model. If setup takes too long, tap **Open camera**.
2. When both lenses are detected, use the circular arrows beside the shutter to switch front and side views. During recording **Pause** replaces the switch.
3. Use **Image brightness** for software adjustment. It affects the preview, photos and video, including new frames during recording. It leaves the tip light alone. New previews start at zero.
4. Choose **Save size** on the Pod or **Save resolution** in **Widget Deck → USB Camera** for Full camera view. Choose 1280 × 720, 1920 × 1080 or 2560 × 1440. Changing the save size doesn’t restart the camera.

> [!NOTE]
> We measured a **1280 × 720** feed on the tested borescope. Choose 720p to match it. Saving at 1080p or 1440p (default) enlarges that picture without adding detail, so photos and videos can look soft.

<details>
<summary>Borescope access, lens confirmation and encoding</summary>

Toolkit remembers permission for this supported model locally. Visiting from another page can renew USB access after reconnection if Camera permission remains granted. Plugging in, waking or restoring the page alone doesn’t start the borescope. **Forget borescope access** stops future renewal without revoking the current grant.

Check the picture if **Lens change unconfirmed** appears. Wait for video to resume after a full request before requesting the other view. Toolkit never automatically retries, and an incomplete command disables switching. The separate 20-second external setup preview confirms a switch only after a matching reply and a new frame. Reset & test has no switch.

Full camera view crops to 16:9. JPEG quality is 100. H.264 targets 15.55 Mbps for 1080p or 27.65 Mbps for 1440p. Encoder and incoming frame rates can limit output. Round and framed captures keep their own shapes. Size preferences stay local to this profile.

</details>

#### Read recent camera tests

On the external display, go to **Widget Deck → USB Camera → Diagnostics → Recent tests**. Viewing the last five borescope summaries doesn’t start video.

| Reading | Meaning |
| --- | --- |
| Camera input | Measured JPEG dimensions and recent complete frames per second. Allow about a second for the rate. The Pod may display fewer frames. |
| Frame counts and activity | Compare incoming data, complete images, decoded and displayed frames. The last sample and average cover different intervals. |
| Stop and **Held** | Video stopped. Toolkit kept USB ready for another preview. |
| Save size, style, zoom or rotation | The preview’s settings. Check Pictures for an actual capture. |

> [!WARNING]
> **Release USB → Confirm release** gives the connection to another app and may require reconnecting the cable. **Reset & test** can interrupt other apps. Neither is needed to read the saved results.

<details>
<summary>Stalls and saved diagnostics</summary>

During a normal Pod preview, if the picture stalls for 2.5 seconds, Toolkit can wait up to 1.25 seconds longer for the same stream to resume. After showing steady video for 10 seconds, Toolkit can allow that extra wait again for a later stall. It never starts a new preview on its own after a stall.

A silent camera may still need to be unplugged and reconnected.

Entries identify the build, local time, Pod or external display and latest lens switch when available. **512 at** and **Tail** describe the prefix and final six bytes of an incomplete model reply. Summaries contain no pictures or device IDs. They survive restarts and settings resets and stay out of backups. Use **Clear history → Confirm clear** to remove them.

</details>

### Screenshots, wake and display changes

**Take a screenshot.** With no external display, hold both Volume buttons together for two seconds. Release both at the prompt. Early release or touching the screen cancels. Look for the flash or saved message and a PNG in **Pictures/INAIR Toolkit**. This works on an open widget or on the Pod screen with widgets closed.

Choose **Round** or **With Pod frame** in **Pod Settings → Screenshot & camera styles**. Content inside the circle stays visible. Check for private information and temporary codes before sharing. Saved images aren’t encrypted.

<details>
<summary>Choose a photo, video or screenshot style</summary>

On an external display, open **Screenshot & camera styles** in Widget Deck or **Button & touch remapping**. Check which row you’re editing. A screenshot style and a USB camera style can be different.

- To keep more of the scene in a USB camera recording, select **Widget Deck → USB Camera → Photo & video style → Full camera view**. Choose the orientation before recording.
- To share the round screen, use **Round**. To show the complete Pod, choose **With Pod frame**. On the Pod camera controls these appear as **Full view**, **Round** and **Pod frame**.
- In the external editor **Reset** stages a default. Select **Done** to save it. Back or a tap outside closes without applying. Each style on the Pod’s own settings page saves separately.
- When widgets are closed, holding both volume buttons captures the Pod’s own display. A brief two-button press doesn’t save anything. The countdown and confirmation flash are excluded from the image.

</details>

#### Open a widget after unplugging a display

1. Leave Widget Deck and Toolkit’s service on.
2. Open **Automations → External display → Disconnects → Show on the Pod**. Choose **Preferred widget**, a specific page or **Nothing**.
3. Disconnect the display with the Pod awake and unlocked. Reconnecting cancels the opening.

For **wake** instead, enable **Widget Deck → Pod wake behavior → Show widgets on wake**. A manual open or dismissal takes priority. An app update may restore the last page.

<details>
<summary>Why opening can take longer</summary>

A verified wired 2D monitor can use the initial 300 ms check. XR glasses, wireless displays and uncertain connections get an extra 2.5 seconds to avoid opening widgets during a 3D switch. A replacement display, timing change or interrupted connection requires a fresh check.

A connected display closes the Pod deck and releases its input and keep-awake access. On supported firmware, the native Power menu temporarily takes over. Dismissing it can restore the same page unless the Pod slept, locked, shut down or switched tasks.

</details>

[Back to contents](#in-this-guide)

## Bluetooth Input

Use your Pod as a mouse, keyboard or remote for a computer, phone or tablet. Bluetooth Input controls the **paired device**. [Custom gestures](#gesture-modes) control the Pod’s own apps.

### Pair a computer, phone or tablet

1. Open **Remote Controls → Bluetooth Input** and tap **Pair**.
2. In the other device’s Bluetooth settings, add the Pod. Compare the pairing prompts and confirm on the devices.
3. If you see **Waiting for mouse input**, select the paired Pod in the other device’s Bluetooth settings.
4. Once connected, tap the mode name at the top to switch controls. **Guide** shows the current gestures. Opening Guide or Settings pauses input but keeps the connection.

**Start in → Last used with each device** remembers up to 32 recent receivers on this Pod. Choose a fixed mode if you want the same one each time. Hold a tile or use **Mode list** to reorder or hide modes. These choices are separate from Custom gestures. Hiding the active mode takes effect when you switch.

### Bluetooth controls

| Mode | Controls |
| --- | --- |
| Trackpad | Slide to point. Tap to click, tap two fingers to right-click or slide two fingers to scroll. Hold for vibration, then drag. |
| Air mouse | Turn or tilt the Pod. Tap to click or use two fingers as on Trackpad. Hold the Pod still with one finger down until vibration, then turn to drag or lift to right-click. |
| D-pad | Swipe to move and hold to repeat. Tap the center for OK, two fingers for Menu or hold, release and hold again for Back. |
| Media | Tap the center to play or pause. Hold, release and hold again for Stop. Swipe down for next or up for previous. Hold a horizontal swipe to seek. |
| Volume | Swipe vertically and hold to repeat. Tap the center to mute. |
| Reader | Swipe left or right to turn pages. Swipe vertically to scroll. Tap the center to click. Use Back as in D-pad. Reader settings can substitute Page Up/Down for arrow keys. |
| Voice | Type dictated words in the selected text field on the paired device. |

<details>
<summary>Mouse settings and vibration</summary>

**Move only while touching** lets you reposition the Pod between Air mouse movements. The gyroscope runs only while Air mouse is open.

| Setting | Effect |
| --- | --- |
| Trackpad → Fast swipe acceleration | Off by default. Turn it on for up to 3× as much travel on fast swipes. The receiver can also apply acceleration. |
| Air mouse → Acceleration | Defaults to up to 2×. Choose Off for direct movement or up to 3× for faster turns. |
| Air mouse → Smoothing | Off by default. Low, Medium and High steady a shaky hand at the cost of a little delay. |
| Air mouse → Hold to drag and Invert | Change dragging or reverse either axis. |
| Scroll speed and Natural scrolling | Set these separately for each mode. At the defaults (1×, Natural scrolling off), swipe down with two fingers to scroll down. Turn Natural scrolling on to move the content with your fingers. |

In the popup, **Reset** loads defaults into the draft. The Pod resets the selected mode. The Android fallback lets you choose the modes. **Done** saves edits across tabs. Back or tapping outside discards them. The embedded Remote Controls page applies changes immediately.

A long press on the center is 500 ms in Bluetooth Input (the Pod's own gesture modes keep 600 ms), and the Pod vibrates the moment it's long enough, while your finger is still down. Like the Pod's own gesture modes, a step, skip, volume change, page turn, key or center action vibrates once, each repeat while you hold ticks, and choosing a mode vibrates.

Scrolling doesn't. All of it follows **Haptic strength** (none at **Off**).

</details>

### Dictate text over Bluetooth

Focus a text field on the receiving device. Tap the microphone and speak until you pause (up to 30 seconds), or hold to dictate until you lift (up to two minutes). **Delete** repeats while held. **Enter** sends the Enter key.

- Text uses a US keyboard layout. Other alphabets can’t be typed. A phone may hide its own keyboard while connected.
- Dictation uses the Pod’s speech recognizer. If the first tap can’t obtain access through Shizuku or Root, allow **Microphone** in Toolkit’s **Permissions**.
- If you see **Re-pair once to type here**, pair again to update the receiver’s keyboard description.

### Bluetooth LE or Classic

**Bluetooth LE** is the default. If a paired receiver often misses reconnects, check its Bluetooth settings first. On the Pod, hold a paired device and choose **Advanced → Pod input** to change the connection for **all devices**.

> [!WARNING]
> Switching ends the current input session. Enabling the Classic profile for the first time requires Root or Shizuku running with root. Toolkit asks first and restarts Bluetooth. Other Bluetooth connections can be interrupted.

- **Classic pairing** needs Shizuku or Root. Choose **Pair** or hold the saved receiver and select **Re-pair**. The Pod is visible for two minutes. A device paired only over LE needs a one-time Classic pairing.
- **Connecting** after setup doesn’t require root. Select **Connect**. Classic attempts to reconnect for up to 30 seconds after a drop. While the Pod acts as a Classic mouse, Android temporarily disables incoming Bluetooth keyboards, mice and controllers.
- **Switch back** to LE to keep the Classic profile available. **Turn off Classic on this Pod** disables it and restarts Bluetooth. Connection choices and last-used modes per device stay local. General mode settings are backed up.

<details>
<summary>If a receiver connects but stops accepting input</summary>

| Message | What to do |
| --- | --- |
| Connecting | Wait for the receiver to finish setting up input. |
| Refreshing the connection | Leave the receiver connected while Toolkit advertises its mouse service again. This can happen after Toolkit restarts with a phone connected. |
| Connected | The receiver is listening for input. Some devices, including iPhones, reuse the setting from pairing. |
| Stopped partway through connecting | Tap **Connect** again. If setup keeps stalling, restart Bluetooth using the Pod’s Bluetooth button. |
| Stopped accepting Pod input | The device is connected but no longer accepts input. Review the selected device and confirm **Re-pair** once. |
| Connection timed out | Check Bluetooth on the other device first, especially with Classic. A timeout alone doesn’t mean you need to pair again. If it persists, hold the device in the list for **Re-pair**. |

With Shizuku or Root connected, Toolkit’s helper keeps mouse and keyboard services available when INAIR closes Toolkit, such as when you close the App Drawer. Toolkit briefly waits for the helper at startup to avoid duplicating those services. The helper can also take over if access becomes available later.

With **Bluetooth LE** selected, Toolkit offers the Pod’s mouse to paired receivers whenever Bluetooth is on, including after Bluetooth restarts. **Connect** advertises for up to two minutes. If the selected paired receiver hasn't joined after eight seconds, Toolkit makes one direct request.

If the request is refused or the connection fails before a link is established, Toolkit can try once more after 12 seconds. It checks that the receiver is still selected, paired and disconnected and that at least 32 seconds remain. This never extends advertising or starts pairing.

If it times out, check that the PC is awake and Bluetooth is on. Try connecting from the PC's Bluetooth settings. For a PC that frequently misses the request, see **Connection → Classic** above. A Windows PC that is already using the Pod’s mouse keeps its setup when you connect again.

If another Bluetooth connection to the same device ends, Toolkit checks the mouse’s own connection before ending it. Hold a device in the picker and choose **Advanced** to restore audio profiles that Toolkit changed for that pairing.

</details>

[Back to contents](#in-this-guide)

## Network remotes

[Pair a device](#pair-a-network-remote) · [Wake a TV](#wake-a-tv) · [Connection help](#network-access-paused) · [Device groups](#device-groups) · [IR remotes](#ir-remotes)

### Pair a network remote

1. Put the Pod and receiver on the same trusted local network. No IR adapter is needed.
2. On the Pod, open **Remote Controls → Remotes → Paired devices**. Use **All → + Pair a device**, **TVs → + Pair a TV** or **Streaming devices → + Pair a streaming device**.
3. If **Network media controls** is off, choose TVs or Streaming devices and tap **Turn on**. This switch works without Shizuku or Root. Notification access is separate.
4. Choose the device type. Select the matching receiver. For manual setup, choose **Enter IP address** where available. Confirm only requests you recognize.

| Receiver | How to pair |
| --- | --- |
| LG webOS TV | Choose **LG webOS TV**, approve on the TV, then confirm on the Pod. For manual setup, the secure port is normally 3001. |
| Samsung TV | Choose **Samsung TV**, select **Allow** on the TV, then **Save this TV** on the Pod. The secure port is normally 8002. |
| Android TV or Google TV | Choose **Android TV / Google TV**. Enter the six characters shown by the TV with **A–F** and **0–9**, then tap **Pair** within two minutes. The usual remote port is 6466. No Android debugging is required. |
| Amazon Fire TV | Choose the device and enter its four-digit code. A stick may pass volume to its TV or speaker. Some receivers don’t accept it. |
| Legacy ADB device | Review [ADB device access](#legacy-adb-receivers) before approving debugging. |

**Untested devices.** Vizio SmartCast, Apple TV and Roku are listed under **Untested devices**. Pairing and buttons haven’t been verified on physical devices.

<details>
<summary>LG controls and separate TV approval</summary>

On first use, select **Set up remote → Request access on this TV**. Approve on the TV and confirm on the Pod. This separate permission covers volume, mute, active app, channel and input. Forgetting the TV removes both grants. If the TV changes address, forget the old entry and pair again.

On a paired LG TV, tap **Source** to cycle through inputs. Toolkit skips ports the TV identifies as disconnected when cycling. Hold **Source** to choose **Live TV** or a specific input. If the TV declines a source, you can choose another from the list. The TV has to approve input switching.

If it hasn’t, Source offers **Request access on this TV**. Approve it once on the TV, then confirm on the Pod. The **Mute** button is available when webOS reports whether the sound is muted.

**Navigate** opens the D-pad. Home can work before the navigation connection is ready. Wait for the arrows, OK and Back to become available. Tap the cyan remote icon or the top-left chevron to return. Leaving the remote or turning the screen off releases the connection.

</details>

<details>
<summary>Samsung TV setup, control limits and manual entry</summary>

To pair a Samsung TV on the Pod, open **Remotes → Paired devices → TVs**, tap **+ Pair a TV**, and choose **Samsung TV**. It searches the local network with YouTube open or closed. You can also enter the TV’s local IPv4 address and secure port (normally 8002). Pair on a trusted home network.

Choose Allow on the TV, then Save this TV on the Pod. If nobody answers the TV’s Allow prompt in time, the Pod says **No answer on the TV · Choose Allow there**. Supported Samsung TVs accept volume, channel, source and navigation keys. Source opens the TV’s source menu.

Hold it to choose Live TV or an HDMI port. Some models only use the source menu. Compatibility depends on the TV model and app. A paired Android TV or Google TV, including SHIELD, opens its remote with the existing pairing, including power, volume and mute.

The two buttons on the right of a streaming device’s Remotes page send D-pad up and down, which change the channel in many live TV apps. Use the header chevron to leave navigation. The Back and Home icons act on the streaming device. For YouTube playback details, add **Samsung YouTube** under **Media Controls → Choose source → + Add a source**.

Pairing credentials stay on the Pod and are excluded from settings backups.

If a Samsung TV search finds nothing, or Android pauses it, you can choose **Search with Shizuku** or **Search with root** when that helper is connected. An empty search says to make sure the TV is fully on, not in standby.

This lets the selected helper send a five-second discovery request on the Pod’s Wi-Fi or Ethernet while Toolkit’s own network access is paused. Select a result to continue pairing through Toolkit and approve the request on your TV. If Toolkit’s network is still paused, continue setup on a display.

**Retry with Shizuku** or **Retry with root** repeats that helper search. The result tells you if Toolkit cannot identify the local network or the helper could not start searching. If Wi-Fi changes during discovery, search again on the new network.

</details>

<details>
<summary>Streaming device settings and Fire TV access</summary>

For Android TV, hold the device in **Paired devices** on the Pod or open **Manage** beside it in the app. Set **Settings button** to **Settings key** for most TVs. Choose **Menu key** if Menu opens Settings, as on a SHIELD with a remapped Menu button. This choice stays with the pairing. Backups omit it and **Forget** removes it.

To use a Fire TV, open **Remotes → Paired devices → Streaming devices**, tap **+ Pair a streaming device**, and choose **Amazon Fire TV**. Choose it from the search or enter its local IPv4 address, then enter the 4-digit code on the TV. Pair on a network you trust.

The remote sends directions, Select, Back, Home and Menu. Its Remotes page adds power, volume and mute. A stick passes volume to the TV or speaker it controls, and some Fire TVs may not accept it. Toolkit saves the Fire TV’s key during pairing and checks it when it connects.

If the key changes, pair again. The pairing stays encrypted on the Pod and out of settings backups. Amazon doesn’t document this connection, and some newer Fire TV sticks may not support it. Pairing and navigation have been used with a real Fire TV. Volume, mute and the two buttons on the right have been tested with a simulated one.

</details>

<details>
<summary>Untested devices — Apple TV, Roku and Vizio</summary>

**Apple TV**

To use an Apple TV, choose **Apple TV** there. Choose it from the search or enter its local IPv4 address, then enter the 4-digit code on the TV. If no code appears, check **Settings → AirPlay and HomeKit** on the Apple TV. The remote sends directions, Select, Back and Home, and can put the Apple TV to sleep and wake it.

Volume is available when the Apple TV controls it. Play, pause and 10 seconds back or forward are in **Media Controls**. The connection is encrypted. Toolkit saves the Apple TV’s key during pairing and checks it when it connects. If the key changes, pair again.

The pairing stays encrypted on the Pod and out of settings backups.

**Roku**

To use a Roku, open **Remotes → Paired devices → Streaming devices**, tap **+ Pair a streaming device**, and choose **Untested devices → Roku**. Choose your Roku from the search or enter its local IPv4 address, then save it. On the Roku, **Settings → System → Advanced system settings → Control by mobile apps** must be **Enabled**.

The remote sends directions, Select, Back, Home and the ✱ options button. TVs that run Roku add volume, channels, inputs and power. Live TV is at the top of the input list. Roku has no pairing code and its commands aren’t encrypted, so use a network you trust. The Pod and Roku must be on the same local subnet.

Toolkit checks the Roku’s ID when it connects and sends only remote buttons. Saved Rokus stay on the Pod and out of settings backups. Roku control has been tested with a simulated Roku, not a real one.

**Vizio SmartCast**

To use a Vizio SmartCast TV, choose **Untested devices → Vizio TV**. Choose your TV from the search or enter its local IPv4 address, then enter the 4-digit code the TV shows. A wrong code asks the TV for a new one.

The remote sends directions, Select, Back, Home and Menu, and adds volume, mute, channel up and down, power and **Source**, which switches to the next input. It has no number keys or input list. The connection is encrypted. Toolkit saves the TV’s key during pairing and checks it when it connects.

If the TV’s key changes, forget the TV and add it again. The pairing stays encrypted on the Pod and out of settings backups. In **Media Controls** it has separate Play and Pause buttons. Vizio control has been tested with a simulated TV, not a real one.

</details>

### Use a paired remote

Choose the saved device and tap **Connect**. The remote shows available buttons for that model and app. Tap an arrow once or hold it to repeat. Tap the center to select. On Samsung and Android TV, holding Select can open an app’s long-press action.

- **Channels.** On supported LG, Samsung and Roku TVs, tap **123**, enter a channel such as 5-1 or 5.1 and tap **Watch**. On LG, select Live TV first. Numeric channel entry was tested with simulated TVs only.
- **Settings** opens LG Quick Settings or sends the Android TV Settings key. **Menu** sends Samsung’s menu key.
- **Media** opens playback controls for that device. Enable **Keep screen awake in Remote Controls** if needed.

On supported network TV remotes and their Media Controls buttons, taps waiting more than 2.5 seconds behind earlier work expire. Returning to the device list cancels pending remote taps. A sent status cannot confirm the TV acted.

### Wake a TV

1. Enable network wake on a compatible LG or Samsung TV. Put the Pod and TV on the same local subnet.
2. Open the paired remote while the TV is awake. Toolkit tries to save the active adapter’s address. Select Wi-Fi or Ethernet if asked.
3. Hold the TV under **Paired devices → Wake-on-LAN setup** to read the address again or enter it manually. If LG refuses access, choose **Request TV approval** and confirm on both devices.
4. Use **Power** or **Connect**. A sent wake request doesn’t confirm the TV received it.

<details>
<summary>If the TV stays asleep</summary>

A Samsung TV using Ethernet can report its Wi-Fi address. Enter the Ethernet MAC from the TV’s network settings. Deleting a saved address disables automatic saving for that pairing. Forgetting the TV also removes its wake address.

For an unanswered connection, Toolkit can send a wake request after about 0.7 seconds, repeating every two seconds for up to 25 seconds. During this period, and for eight seconds after an LG TV switches off, Power only wakes it. A TV that is still shutting down may ignore requests.

</details>

### Network access paused

If you see **Toolkit network access paused**, try **Continue on Pod** with the display disconnected. Otherwise choose **Open setup on display** or **Continue on display**. If setup times out after three minutes, choose **Wait again**.

Android’s **Low Power Standby** can pause network access while the Pod is idle. With Shizuku or Root, you can turn it off in **Pod Settings**, **Widget Deck → Pod Settings** or the Remote Controls settings. If access stays paused, restart the Pod. This is an Android setting. Toolkit backups and resets leave it alone.

<details>
<summary>Discovery still misses a receiver</summary>

On the round Remotes widget, when Android pauses a search or reconnect, every remote (LG and Samsung included) shows **Network access paused** with **Continue on Pod** (setup opens on the Pod’s own screen, even while a Toolkit window is open on the external display) and **Open setup on display**.

With a display connected, only **Open setup on display** is offered. A saved remote’s reconnect offers the one that fits. If the TV doesn’t respond, make sure it’s fully on. If Toolkit reports a changed identity, verify the device before forgetting it and pairing again.

Long TV setup lists and paired-device lists scroll vertically. **Continue on Pod** shows when setup is opening and when Toolkit is checking network access. If Android pauses the Pod widget’s network, choose **Open setup on display** and connect a display within three minutes.

Toolkit resumes the selected setup when INAIR is ready. For a saved Android TV, tap its row on the Pod to connect. If Android pauses network access, use the offered display setup and return to the remote on the Pod. Pod pages that search or wait for a device, Wi-Fi or a display show the time left.

If your device doesn’t appear, try its local IP address. For LG, **Retry this address** tries the same TV and secure port again. **Search again** looks for TVs on the network.

If discovery misses a Google Cast or Samsung YouTube receiver, open **Remote Controls → Media Controls → Media receivers** to search for it or enter its local IP address and port. On the Pod, open **Media Controls → Choose source → + Add a source**. Google Cast verifies the receiver before reading playback.

For Samsung YouTube, open YouTube on the TV and approve its screen in Media Controls. Toolkit can ask the TV directly for its DIAL description or use the description path and HTTP port entered in the main app. Each service remembers one address on this Pod. Use Forget to remove it. Device addresses stay out of settings backups.

</details>

### Device groups

1. In **Paired devices** or **Bluetooth Input settings**, open **Device groups**. Create a group such as Living Room or Phones. Each TV, streamer, IR remote or Bluetooth Input device can belong to one group.
2. Open the device menu and choose **Group**. On the Pod, hold the device. For Bluetooth Input, choose **Advanced → Group**.
3. Tap the list title to see **All groups**, one group or **No group**. Hold a group name to rename or delete it.

Backups include group names and members. Each list’s selected filter stays on the Pod.

When naming a device, group or IR remote, use the keys either side of **Save** to cycle through pages of nine characters. Each key previews the next letters. **Space** is always available.

[Back to contents](#in-this-guide)

## Network media and Wireless debugging

Use **Remote Controls → Media Controls → Choose source** for playback. Use [Wireless debugging](#wireless-debugging-and-shizuku-startup) to manage the Pod’s own debugging connection.

### Choose a media source

On the Pod, **Media Controls → Choose source** lists **Auto (playing)** first. Select a specific source to keep using it when another player appears. If that source disconnects, reopen the list to choose another one. The header has separate Back and Refresh buttons.

On the Pod, **Media** on a TV remote opens Media Controls for the same device. The cyan remote icon in Media Controls opens the remote of the device it is using. The device name and buttons change with the page. If Media Controls already shows something playing on that device, it stays.

Otherwise **Media** makes the device the source, also when **Auto (playing)** was chosen. Opening either page from Remote Controls keeps that page’s own device.

Saved LG, Samsung, Roku, Fire TV, Apple TV and Vizio devices are also listed under **Media Controls → Choose source**. They have play, pause, rewind and fast forward, and no previous or next. Google Cast shows previous and next when the casting app reports them.

Not every app accepts these buttons. They have been tested with simulated devices, not real ones.

Turning off **Network media controls** stops network remote access. Saved entries remain under **All**. IR still works. Optional **Notification access** can detect Cast controls in notifications. A shared Wi-Fi network alone doesn’t make every app controllable.

<details>
<summary>Find Cast or YouTube TV playback</summary>

On the Pod, **Media Controls → Choose source → + Add a source** searches when you choose Google Cast or Samsung YouTube. The back arrow returns to Media Controls. For Samsung YouTube playback, open YouTube on the TV.

If Toolkit reports that Android paused network access, choose **Continue on Pod** with the external display disconnected, or **Continue on display** with it attached. The foreground search retries the selected service. You can also search again or enter a local address.

LG webOS has its own TV search and accepts a manual IP with secure port 3001. On first pairing, choose Allow on the TV and confirm on the Pod. If Android pauses Toolkit’s network access, open Toolkit pairing in the foreground.

Toolkit verifies the Google Cast receiver's signing certificate and a fresh challenge on every direct Cast connection. Controls stay bound to the receiver that reported the playback session. Receivers that cannot prove their identity are unavailable. The receiver must supply a current Google-signed Cast revocation list.

Older receivers that omit it cannot use direct Cast controls. Verification runs locally.

Samsung YouTube TV discovery runs on the local network. Choosing a discovered TV in the widget opens a consent prompt. Allowing it sends that TV’s screen ID to YouTube to connect and may send the playing video ID to look up its title. Declining keeps the current media source.

Auto can check a TV after you allow that receiver. If it reports a different YouTube screen ID on reconnect, Toolkit pauses before sharing the new ID. Choose Allow to use that screen. Turning off Network media or restarting Toolkit clears the permissions. They are excluded from settings backups.

Sharing a Wi-Fi network alone does not make every media app controllable. Titles, seek sliders and transport commands depend on data and actions exposed by the selected connection/app. Pairing is device-specific. A factory reset or removed authorization can require pairing again.

</details>

### Legacy ADB receivers

> [!WARNING]
> Legacy ADB traffic is unencrypted and can’t verify the receiver. Use it only on a trusted network. Prefer [code pairing](#pair-a-network-remote) on Android TV or Google TV.

1. Open **ADB devices → Add ADB device**. Approve the matching debugging request on the receiver.
2. Select the saved device in Remotes for navigation, volume, mute and power or in Media Controls for playback.
3. After a restart or route change, verify the receiver’s address before choosing **Trust this network** or **Trust network**. Older records can also need confirmation once.

**Forget device** removes the local record. Revoke debugging approval on the receiver separately if needed. Settings backup, restore and reset leave these pairings alone. If the list is damaged, **Reset saved ADB devices** removes only legacy ADB records and local keys after confirmation.

[Back to contents](#in-this-guide)

## IR remotes

[Learn a button](#learn-an-ir-button) · [Bluetooth hub](#use-an-anymote-home-hub) · [Online catalog](#find-an-ir-command-online) · [Appliance templates](#appliance-templates)

For infrared control, use a compatible USB-C IR blaster or a paired Bluetooth IR hub. On the Pod, go to **Remote Controls → Remotes → Paired devices → IR**. On an external display, the **IR remotes** card lets you add, rename and delete remotes. **Learn physical buttons on the Pod.**

- **USB-C.** Toolkit was tested with one ELKSMART Smart IR Blaster. Similar models may work. Tap **Needs a compatible USB IR blaster** to check compatibility. USB-A models are untested and need a data adapter.
- **Access.** Shizuku or Root can grant USB access. Otherwise answer Android’s prompt on an external display. Using a wired display and blaster together requires a hub or dock supporting both video and USB data.
- **Output.** Hold a remote and choose **Send through**. Automatic prefers a ready USB blaster and otherwise uses the hub. You can select one explicitly.

### Learn an IR button

1. Tap **+ Add an IR remote**, choose a template and name it.
2. Tap **Learn → Learn from IR remote**. Choose the on-screen button.
3. Point the original remote at the receiver and press the matching physical button within 15 seconds. A green dot marks a learned button. Dashed buttons still need a recording.
4. Repeat for other buttons and tap **Done**. Point the blaster at the appliance to test the saved command.

Point the blaster at the device. Hold the remote in the Pod list or tap it in the app’s IR remotes card to set **Flip page**.

- **Automatic** flips the controls when you point the bottom of the Pod upward.
- **Always** keeps the page upside down. **Never** keeps it upright.

The touch targets and Volume buttons follow the page. This also applies to hub controls, options, tests and confirmation screens. Leaving the remote restores the list’s normal orientation.

<details>
<summary>Test or replace a saved recording</summary>

**Replacing a button.** Record it again, point the emitter at the device and tap the test button. Testing Power can turn the device on or off. **Test again** repeats only when you tap it. Use **Yes · replace button** if the device responded, or return to the options and keep the saved recording.

You can also use **Save for later** without claiming a successful test. Confirm before replacing an existing button. Its original signal will be lost. Tap and hold recordings are stored separately.

**Test saved button** is available by holding the remote in the Pod list. If three similar complete bursts are present, **Test one burst** tries an interior burst from the recording. If it works, you can save the shorter signal. A warning can flag a clipped start.

Absence of a warning does not guarantee a usable recording. An emitter may send even if Toolkit receives no reply.

Remote buttons use the app’s haptic strength. A supported hold gives one extra pulse when its action starts, even if the command repeats. Turning haptics off keeps remote actions silent.

</details>

### Use an AnyMote Home hub

This hub is discontinued. If you have one, choose **+ Add an IR remote → + Pair an IR hub** on the Pod or **Compatible IR blasters → Pair hub** in the app. Allow Nearby devices. Press the hub’s pairing button, then tap **Pair** within one minute.

Green means connected. If the link drops during learning, wait for green and learn the button again. Opening a hub remote connects the hub. Leaving releases it. **Forget hub** removes the local pairing and keeps learned remotes.

<details>
<summary>Verify hub output and troubleshoot missed commands</summary>

A connected hub can queue up to three presses. Identical adjacent queued taps can combine. A tap can wait 2.5 seconds in the queue and up to eight seconds total to start after reconnecting. A successful send can’t confirm the appliance responded. Toolkit avoids repeating uncertain sends.

**Check hub output.** Pair the AnyMote hub and plug in a compatible USB IR learning adapter. Open a saved button for testing, or a command from **Try commands** below. Choose **Check hub output**, point the USB IR receiver at the hub and tap **Send once**. The device may respond, so choose a button you can safely test.

The adapter listens briefly. Matching timings indicate a similar IR pattern reached the receiver. This check cannot verify the carrier or the appliance's response. If no complete signal is detected, check alignment and both connections. The check saves nothing.

For new hub recordings, Toolkit saves the measured signal frequency with each button when supported and uses it on either emitter. A settings backup includes that frequency. Older recordings and buttons learned with USB IR use the original 38 kHz default. To measure an old button, learn it again with the hub.

</details>

### Find an IR command online

**Learn → Search online** optionally downloads a verified 3.61 MB [IRext catalog](https://github.com/irext/database) from GitHub. GitHub sees the request and IP address. Remote names, recordings and choices stay on the Pod. The catalog stays outside settings backups.

1. Confirm **Download** or use **Search saved catalog** offline.
2. Choose a brand and **Try commands**. Test a candidate through the USB blaster or hub with the target appliance in view.
3. Verify the actual response before assigning a button. A working Power command doesn’t guarantee the other commands work.

**Check for updates** checks GitHub manually. A newer release can require a Toolkit update. **Remove saved catalog** frees the download and keeps saved buttons and recordings. Resetting settings clears the catalog and saved remotes.

<details>
<summary>Compare profiles, handle missing buttons and remove matches</summary>

TV, Set-top box, Projector, Soundbar or speaker, AC, Fan and Light use their own categories. With Custom, choose a category first. **Possible matches** compares learned buttons locally. **Browse all brands** lets you try a related model even if yours is missing.

Profile numbers identify IRext records. They are not manufacturer model numbers. A heading such as **LG profiles** groups entries by brand. **#11224** is a profile ID. For a shared volume or channel signal, automatic mapping skips the corresponding D-pad key. A shared command may work inside a menu.

You can still test it manually. If an imported direction duplicates a saved volume, mute or channel key, open the remote’s options and choose **Review D-pad**. Test an alternative and confirm before replacing that direction. You can also learn the button from your original remote.

The catalog’s TV entries have no dedicated playback commands. Learn Previous, Next, Rewind, Fast forward and Stop separately. For one Play/Pause button, learn it once and choose **Skip** at the Pause prompt. With separate buttons, learn Play then Pause. Tap to play and hold to pause. Skip keeps an existing Pause recording.

Choose a brand and **Try commands**. **Previous** and **Next** cycle through distinct signals for the same command. Tap **Test via USB IR** or **Test via IR hub** and check the device. If it responded, **It worked · Save options** lets you save just that button or **Add missing buttons** when the profile offers more.

You can also **Save button** for a single match or **Choose button** to assign a command to a slot. A replacement always requires confirmation and keeps any separate hold.

When multiple profiles share the tested signal, choose a profile yourself or try another button when offered. A working Power command does not guarantee every other button works. Check the number of missing buttons, then confirm. Toolkit fills empty slots from only that profile, including supported TV, D-pad and Media buttons.

It keeps existing taps and holds and returns to the remote page where you started. You can also choose a profile first, test the suggested button and confirm if it works.

Available commands vary by brand and template. Some profiles lack media controls. AC offers individual Power commands only for supported fixed states. Testing Power can change other AC settings. Use the original remote to learn your preferred settings and any missing commands.

Hold a remote and choose **Remove matched buttons** to remove imported commands. This cannot recover a recording you explicitly replaced. Buttons you recorded yourself, including ones you recorded over a match, stay saved. Saved buttons work offline.

</details>

### Appliance templates

- **TV remotes** include the main controls, **Navigate**, **Media** and the **123** keypad. Enter a channel and tap **Watch**.
- **Power** and **Play/Pause** can learn separate tap and hold codes. After the first code, hold the real button to teach the second, or tap **Skip**. Try a separate Off or Pause code.
- Holding those two buttons sends the second code once. Volume, channel and arrow keys repeat.
- **Custom remotes** have 12 buttons you can name.

<details>
<summary>Fan and light remotes</summary>

**Fan remotes.** Adding a fan asks **Which fan?** A **Ceiling fan** gets **Off**, **Low**, **Med** and **High**, a **Light** button with a **Dimmer**, and **Timer** chips (1h, 2h, 4h, 8h). A **Tower or desk fan** gets **Slower**, **Power** and **Faster**, then **Oscillate**, **Mode** and **Timer**.

The speed you sent last is highlighted (fans don't report back). Hold the fan in the list for **Buttons** to choose which buttons its page shows.

**Light remotes.** Adding a light asks **Which light?** A **Color light** gets **Dimmer**, **Power** and **Brighter**, the first 12 colors on its page, **Colors ›** with all 20, **Effects ›** (with **Slower**, **Pause** and **Faster**) and **My colors ›** (red, green and blue up and down, DIY 1 to 6).

A **Mode and Speed light** gets **Mode** and **Speed** up and down and Scenes 1 to 8. The color you sent last has a white ring. Hold the light and choose **Buttons** to separate **On** and **Off**, choose how many colors to show (20, 16, 12, 4 or none) and select visible pages.

Many ceiling-fan kits with a receiver box and color-wheel light remotes use radio instead of infrared, which an IR blaster can't send.

</details>

<details>
<summary>Air conditioner modes, temperatures and recording</summary>

**AC remotes** are laid out like a wall remote with a display, **Temp**, **Power**, **Mode** and **Fan speed**. Additional buttons appear under **More ›**. Teach each button or complete setting with your original remote. In learning mode, tap the display, select the same setting on the original remote and press its button.

For a sequence of temperatures, tap **Start** and follow the prompts. Hold the AC in the list for **Modes** and **Buttons** to choose which controls appear. The display shows your selection. The AC does not report its actual state. Older recordings and settings are retained.

Commands previously calculated from an AC brand or protocol need to be learned before use.

In normal use, missing buttons are grey. Voice commands for the TV go to an IR remote when it was the last remote you opened. Settings backups include learned and accepted matched buttons and their origin. Reset clears them. An AC's last setting, a fan's last speed and a light's last color stay on the Pod.

</details>

[Back to contents](#in-this-guide)

## INAIR settings

### AR Space and Edge Fade

With supported glasses tracking in 3DoF or 6DoF, open **Settings → INAIR settings**.

- **Keep background visible** appears when **AR Space** is on. It defaults to on and holds full immersion with Auto Immersion off. Turning off either option restores your previous immersion settings.
- **Edge Fade Effect** applies directly when Toolkit can verify the change. With Shizuku, or if the firmware blocks the change, open INAIR’s **Display & Sound** when prompted. Turn **Field of View Boundary** off to enable fade.

### Fan controls

**Fan mode** appears only when INAIR reports a fan. The fan runs only with an external display connected. Choose **Auto (INAIR default)**, **Silent**, **Custom** or **Off**. If you choose Silent or Off, Toolkit may suggest [When the Pod is hot](#when-the-pod-is-hot).

1. Open **Custom fan speed**.
2. Choose **Same speed** for a fixed 5–65% (about 10,000–33,000 rpm), or **By temperature** for four speed levels. The coolest level can be **Off**.
3. Adjust the three thresholds and speeds with **−** and **+**. The first row shares the next row’s threshold. **Start from INAIR’s curve** restores the Pod’s starting values.
4. Compare the graph with the live rpm reading, which refreshes every three seconds while the popup is visible.

| Graph | How to read it |
| --- | --- |
| Solid line | Speed increases **above** each threshold. At 55 °C, a step marked “over 55 °C” stays on the lower row until the temperature rises above 55 °C. |
| Dashed line | Speed drops 5 °C (9 °F) below each threshold as the Pod cools. |
| Dot and **PREVIEW** | The warming curve’s prediction. Actual speed can differ during cooldown, under load or while editing. |

<details>
<summary>Read a sample curve</summary>

As an example, suppose you set 10% up to 45 °C and choose 30%, 50% and 65% above 45, 55 and 65 °C. These are example values, not recommended settings.

| Pod temperature while warming | Preview |
| --- | --- |
| 45 °C | 10% |
| 45.1 °C | 30% |
| 55 °C | 30% |
| 55.1 °C | 50% |
| 65.1 °C | 65% |

Now suppose the Pod cools from 56 °C to 53 °C. The live fan can remain at 50% while the preview shows 30%. The live setting waits for the cooling threshold. You can also see a difference if a rule or CPU/GPU load is controlling the fan.

</details>

<details>
<summary>Fan temperature, load and overrides</summary>

INAIR uses an average of built-in sensors in Android’s temperature unit. This can be lower than the processor temperature used by the hot-Pod rule.

**Also speed up under heavy CPU or GPU load** is off by default. Turn it on to let INAIR choose a faster row even when cool. The thresholds shown come from your Pod. For example, the built-in GPU thresholds can be 35%, 45% and 55%, with CPU thresholds at 44%, 56% and 69%. A connected display alone can raise GPU load near the first threshold.

- **Fan starting…** can appear when a display connects. **Fan not spinning** appears after ten seconds if the fan hasn’t started.
- While an app or heat rule controls the fan, Toolkit names the rule and disables manual changes. One-time actions leave the row available. **Auto** honors your custom curve. Silent and Off take precedence while active.
- Your choice survives unplugging and restarting. Select another fan mode to restore INAIR’s original curve. If you uninstall Toolkit with a custom curve active, that curve stays on the Pod.

</details>

### Android dark theme

> [!WARNING]
> Save open work first. Changing the Android theme restarts INAIR Home and closes apps on the external display, including Toolkit.

**Settings → Android dark theme → Use dark theme** affects Android pages and apps that follow the system theme. INAIR’s own screens and Toolkit stay dark. Without Shizuku or Root, the row opens Android’s theme page.

**Display & Sound** and **General** open the matching INAIR pages without elevated access. The Pod keeps its theme and fan settings when you reset or restore Toolkit. They’re outside Toolkit backups.

[Back to contents](#in-this-guide)

## All settings

Use **Settings → All settings** or **Show all settings** below the main search results. Settings are grouped by page. Choose an item to open its original page. Browsing the list doesn’t change a setting.

- Search by setting or app name. A single-value setting shows its current value and whether it has changed.
- Use **Show** to find changes from defaults, items hidden by default or **Resets**. Each reset still asks for confirmation on its own page.
- For an app’s permissions or battery rules, open [Accessibility & restricted apps](#accessibility-and-restricted-apps) or **Battery & background** on the main page.

## Voice search

**Voice search** fills a search field. [Voice commands](#voice-commands) runs an action. [Bluetooth dictation](#dictate-text-over-bluetooth) enters text on a different device.

1. Tap the microphone in an empty search field, then speak. If the field contains text, tap × to clear it first.
2. Pause or tap the microphone again to finish. Toolkit waits up to ten seconds for speech and listens for up to 30 seconds.
3. Select the result. Android chooses the microphone, often a connected headset. If no recognizer is available, you’ll see only the clear control.

## Search keyboard

Use the keyboard menu beside search on the main page or in the App Drawer.

**System keyboard & side keys** opens INAIR's keyboard with letter keys down the right side.

**System keyboard** opens INAIR's keyboard on its own.

**Full built-in keyboard** has see-through keys. A wide window shows a number pad on the right. A narrow window shows a number row across the top.

**Compact built-in keyboard** is the default. It has three rows of letters. Tap **123** for numbers and symbols.

Choose either built-in keyboard to see **Hide when tapping outside the keyboard**. This is on by default. A tap on an app or setting activates it on the first tap. Dismissing the keyboard keeps the search text.

The keyboard stays open while you scroll using the scrollbar, dragging or the mouse wheel. Turn the switch off to keep the keyboard open while interacting with the page. The Hide key and Back also dismiss it.

The app drawer has a separate **Show when the drawer opens** switch, which is off by default.

### App Drawer and folders

- Tap **+** beside **Folders** to create a personal folder. An outline marks personal folders. A star marks a Smart folder.
- In a category Smart folder, tap **⋮ → Choose apps** to add apps yourself. **Recently installed** fills automatically by installation date.
- Open **Smart folder settings** and turn off **Show folder descriptions** to keep just the folder name and app count.

The app drawer menu has **Close drawer on app launch**. Choose **Both modes** (the default), **Single-window only**, **Multi-window only**, or **Never**. The mode follows INAIR’s Window Controls setting. If a mode-specific choice cannot be checked, the drawer stays available.

In Single-window it can sit behind the app you opened. Opening a folder or a failed app launch keeps the drawer available. Use **‹ Back** in the chooser to return to the full drawer menu. Its Appearance section includes **App/folder names** in Grid view and **Show app size** in List view.

<details>
<summary>Select several apps or change a window preference</summary>

**Select apps** starts a group selection from the left of the browsing hint. It is also available under **⋯ → Manage**, including when the window is too narrow for the shortcut. Tap the empty square or its label to start with no apps selected. In selection mode, **All** selects the apps currently shown.

Its box shows a dash for a partial selection and a check when every shown app is selected. Tapping the checked box clears the shown apps from the selection.

The drawer’s **Window** button shows the open window’s shape. The menu checkmark shows your saved launch preference. If INAIR changes the open drawer to a different shape, a gray **Current window** line appears beneath the checked choice. It also shows the shape when **INAIR default** is selected.

The card below **Widescreen** shows how the next drawer opens. Choosing **Portrait**, **Landscape** or **Widescreen** in Toolkit saves that preference and requests the shape immediately. Choosing **INAIR default** lets INAIR choose the shape the next time the drawer opens.

</details>

[Back to contents](#in-this-guide)

## Settings backup and restore

Open **⋮ → Settings → Backup & restore → Manage settings backups**. You can back up settings while the service runs. **Stop the service before restoring.**

### Back up your settings

1. Choose **Password-protect this backup** for an encrypted file. Enter and confirm a password of at least 12 characters. Aim for 15 or more and use a unique password.
2. Select **Back up settings**. Choose a destination and a new filename in Android’s file picker.
3. Keep the password somewhere safe. Toolkit **cannot recover it**.

| File type | What to know |
| --- | --- |
| Protected .inairbackup | Requires the original password, including spaces and accents. |
| Plain .json | Anyone with the file can read your assignments, names and favorites. Older JSON backups still work. |

### Restore a backup

> [!WARNING]
> Save a fresh backup before restoring an older one. Older backups can clear newer automation actions, including **Closes** and **Disconnects**. Review the [settings that transfer](#what-transfers-to-another-pod) before you confirm.

1. Stop Toolkit’s service and choose **Restore settings**.
2. Select the file. For protected files, enter the password.
3. Review the categories and warnings before choosing **Restore**. Canceling leaves your settings unchanged.
4. Check your choices, pairings and permissions before starting the service again. Restore doesn’t start it for you.

A complete backup returns missing values to defaults. Settings outside the imported categories stay unchanged. Backups can reach 2 MB. Older builds may accept only files under 128 KB.

### What transfers to another Pod?

| Included | Stays on this Pod or needs setup again |
| --- | --- |
| Recorded Draw gestures, mode order, visibility, remapping and Trackpad preferences | Selected access method, Shizuku key, passwords and live service state |
| Preferred widget, page order, shortcuts and styles | QR contents, Android widget bindings, sensor calibration and camera-specific controls |
| Window layout assignments, automation rules, waits and names | INAIR display, tracking, fan settings, Android dark theme and battery rules |
| Search keyboard, drawer layout, folders, favorites and custom voice phrases | Permissions, overlay access, startup consent and one-use boot recovery data |
| Saved IR remotes and learned buttons | TV, Bluetooth and streaming pairings, private keys, IR catalog and network device credentials |

<details>
<summary>Backup format and import errors</summary>

Protected files use AES-256-GCM with a fresh random salt and nonce. Toolkit derives the key using PBKDF2-HMAC-SHA256 with 600,000 iterations. Passwords use UTF-8 without normalization. The local strength estimate considers up to the first 48 characters. Both formats exclude the same sensitive fields.

Malformed, oversized, unsupported or unknown-schema files are rejected. If storage fails during import, Toolkit attempts to roll settings back. Check the result before restarting. The picker grants access only to the chosen file. It doesn’t require a new Root grant or Shizuku authorization.

</details>

### Reset or erase data

> [!WARNING]
> Back up anything you want to keep before resetting. **Reset preferences** clears portable settings, saved Draw gestures, learned IR buttons and remotes, folders, favorites and Smart folder changes.

**Erase all Toolkit app data** clears local Toolkit data. Other apps’ Android power settings and INAIR’s current display configuration remain in place.

[Back to contents](#in-this-guide)

## Startup and troubleshooting

[Quick fixes](#find-the-cause) · [After a reboot](#automatic-startup) · [Wireless debugging](#wireless-debugging-and-shizuku-startup) · [Pairing help](#pairing-problems) · [Auth key](#shizuku-start-and-stop-access) · [Shizuku updates](#install-update-or-switch-shizuku) · [Root access](#manage-root-access)

### Automatic startup

Toolkit’s **Start on boot** restores Toolkit controls. Supported Shizuku builds have a separate switch to start Shizuku itself.

1. Enable **Start on boot** in Toolkit. If you want the Pod screen to open a widget, also choose a [widget startup method](#open-pod-widgets-at-startup).
2. If you use Shizuku, open the Shizuku app and check the setting for your build below. Allow it to run without battery optimization if prompted.
3. For wireless startup, give Shizuku a few minutes after the Pod connects to Wi-Fi. If it’s still stopped, tap **Start Shizuku** in Toolkit when available, or open Shizuku and tap **Start**. If the Pod is still paired, you don’t need a new code.
4. Check [Toolkit’s connection](#check-your-connection). Select **Authorize Toolkit** if needed. If the card says **Connected · Service off**, tap **Start service**.

| Access method | Where to check |
| --- | --- |
| Shizuku-Next | Bottom gear → **Startup → Start on boot** |
| Shizuku (thedjchi) | Top-right gear or **⋮ → Settings → Behavior → Start on boot** |
| Original Shizuku (RikkaApps) | [Version 13.6.0](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0) added automatic startup without root on trusted Wi-Fi for Android 13 and later. Check startup in Shizuku itself. Toolkit can’t send Start or Stop to the original build tested. |
| Direct Root or Sui | Check the root manager’s permission for Toolkit or whether the Sui module is active. |

**What the yellow reminder means.** With Shizuku-Next or Shizuku (thedjchi), Toolkit checks the app’s **Start on boot** switch while the relevant page is open. The reminder updates even in Multi-window. Check [connection status](#check-your-connection) separately to see whether Shizuku is running.

**Watchdog** is optional on supported builds. It can restart Shizuku after an unexpected stop. Automatic startup can still fail on INAIR OS. Reinstalling Shizuku can turn its startup option off.

### Find the cause

| What happened | What to check first |
| --- | --- |
| Shizuku is stopped after a restart | If you’ve used Shizuku before, the **Start Shizuku** card can take about four seconds to appear on Toolkit’s main page. [Automatic wireless startup](#automatic-startup) can take a few minutes. |
| Shizuku is running but Toolkit isn’t connected | Open **Manage Shizuku** and check whether Toolkit needs authorization. See [connection messages](#check-your-connection). |
| No field for the pairing code | Check [where to enter the code](#pairing-problems). If Android blocks Toolkit’s permissions, see [restricted access](#if-android-restricts-toolkit). |
| Gestures or button shortcuts stopped | Check **Manage ›**, Toolkit’s service and [the active mode](#choose-when-a-shortcut-applies). An auth key alone can’t run the controls. |
| A drawing runs the wrong action | Use **Test gestures** to compare the shape and finger count. Then check the action assigned to the [current window and display modes](#choose-when-a-shortcut-applies). |
| Shizuku stopped while the Pod slept | Check Wi-Fi and Wireless debugging. Deep sleep on battery can cut Wi-Fi. Charging may help. |
| **Connection keeps dropping** | Check the selected access method and tap to reconnect. Toolkit backs off after three short failures within ten minutes. |
| **Toolkit not connected** on widgets | Navigation can still work. Use **Reconnect Toolkit** for actions that need the app. |
| Automatic widgets didn’t open | Check power, unlock status, overlay permission and [widget startup](#open-pod-widgets-at-startup). A connected display keeps them closed. |
| Android widget is blank | Complete [widget setup](#android-widgets-and-qr-cards) on an external display. Check current status separately from past rejections. |
| Camera says **Held** after Stop | The preview stopped. Toolkit kept the connection ready. [Read the saved result](#read-recent-camera-tests) without restarting the camera. |
| Remotes stopped responding after idle | See [Network access paused](#network-access-paused). |
| An action didn’t run | Check [Recent runs](#check-why-an-automation-didnt-run) for the matching rule and mode. |
| Sensor readings look wrong | Move away from magnetic interference and follow the [calibration guide](#utilities). High magnetic quality alone doesn’t establish accuracy. |
| Wireless debugging disappeared | Check Wi-Fi, network approval and [Wireless debugging](#wireless-debugging-and-shizuku-startup). Sleep can interrupt the connection. |
| Restore is unavailable | Stop Toolkit’s service before choosing [Restore settings](#restore-a-backup). |

<details>
<summary>Reconnecting after a stop, update or lost access</summary>

Closing the main window can leave the helper running. Stopping the service or losing access returns input to INAIR. Reconnection starts in Native Air Mouse. Tap the Pod screen once if the pointer doesn’t move.

An update can restart Toolkit’s helper and briefly open Shizuku. A returning Toolkit window usually reconnects within a second or two. If needed, **Reconnect Toolkit** can open Shizuku up to three times.

If you deliberately stopped Shizuku, Toolkit waits until you start it, reconnect or reboot. If root permission was refused, allow it in your root manager and tap **Root** again. A slow connection can finish later. Restart Toolkit if it never returns.

The optional Root boot script runs on supported rooted Pods. Use Pod widget startup controls to disable widget opening. The script can clean itself up if a later boot confirms Toolkit was uninstalled.

</details>

### Wireless debugging and Shizuku startup

On the Pod open **Pod Settings → Wireless debugging**. Check Wi-Fi, Developer options, network approval and the main IP address and port. The temporary pairing code and port are for pairing only. Turning debugging off can disconnect wireless ADB and affect Shizuku.

**Keep screen awake** applies to this page and its subpages. It starts on. A sleep, lock or display change can end the session.

#### Forget a paired device

1. Under **Devices**, select the intended pairing, tap **Forget device** and confirm. Removing an active pairing can interrupt access.
2. Wait for Android to update its list. Toolkit sends one request and checks twice.
3. **No longer listed** means the target disappeared while the other entries stayed. If you see **Forget not confirmed** or **Still listed**, refresh first. If the entry persists, save your work before considering a restart. You may need to start Shizuku again.

Toolkit never repeats the removal or restarts the Pod for you.

#### Open TCP port

> [!WARNING]
> An open ADB TCP port lets other devices on your network trigger an Android debugging prompt. Reject unexpected requests. Approve only a request you initiated and recognize. Code-based Wireless debugging limits access to paired devices.

The Shizuku-Next and thedjchi builds covered here enable TCP mode by default. Expand **Security risk and how to turn it off** in setup or **Manage Shizuku** to see the open port and instructions.

- **Shizuku-Next** — Open **Settings → Wireless debugging → TCP mode**. With Wireless debugging active, the port can stay open until the Pod restarts.
- **Shizuku (thedjchi)** — Look for **TCP mode** under **Behavior**.
- **Custom build** — Check its own settings.

The warning clears when the port closes. Wireless startup without TCP mode needs Wi-Fi. **TCP mode and its security risks ›** opens the Shizuku wiki.

### Pairing problems

- **Already paired?** Try **Start Shizuku** first. If you reinstalled Shizuku or removed its pairing, use [Pair Shizuku](#pair-shizuku). The **Pair again** choice stays selected for up to 20 minutes or until Shizuku runs.
- **Code field missing?** For notification-based pairing, allow both apps’ notifications and give Toolkit **Notification access**. Open **Manage Shizuku → Reconnect** if the listener is allowed but disconnected after an update.
- **Shizuku shows its own entry box?** Type the current code there. Toolkit’s notification access is optional for this route.
- **Still on Root?** Choose **Shizuku → Pair Shizuku**. Enter the code in Toolkit and choose **Pair & switch**. Toolkit checks for up to one minute and switches only when Shizuku’s helper is ready. **Cancel switch** keeps Root. After a timeout or pairing outside this flow, select Shizuku once it is running.

#### If Android restricts Toolkit

**INAIR OS currently has no Allow restricted settings option in Android’s App info.** Once connected, Toolkit can manage restrictions for [other apps](#accessibility-and-restricted-apps). It can’t remove its own restriction.

- **Only Accessibility is blocked.** With Toolkit’s **Notification access** enabled, keep Settings beside Toolkit in Multi-window and type the six digits in Toolkit. Automatic entry is optional.
- **Notification access is blocked.** If Shizuku opens **Pair with device** in its own window, enter the code there. Shizuku-Next’s manual entry in Toolkit needs Notification access.
- **You need to allow restricted settings for Toolkit itself.** On the **Pair** step, look for the yellow **Installed from a downloaded file?** box. Review the PC command before copying or sharing it. Use it only if you trust both the APK and the computer. Then enable the access you need. If the code dialog closed, request a fresh code.

<details>
<summary>Optional code reader and notification behavior</summary>

Toolkit’s optional Accessibility service can read the code field from Android Settings, including in Single-window. It starts off. Both Toolkit entry methods require Notification access. Manual entry in Multi-window avoids the need for Accessibility. Toolkit accepts pairing requests only from recognized signing keys. It doesn’t save or log pairing codes.

On INAIR OS, tapping **Android version** quickly about 20 times under **About device** can reveal Accessibility. Opening that page closes the code dialog. Request a new code afterward.

Toolkit’s short notification can appear around six seconds after Shizuku’s and last up to a minute. It can return twice while waiting. If Toolkit cannot deliver the code, open Toolkit to reconnect the listener, restart the search and request a fresh code.

When Toolkit submits a code, it checks for a Start action. If the success notification remains after four seconds, use **Start Shizuku**. If prompted to close the setup windows, copy the auth token first if you need it. To keep the windows open, leave the prompt alone. Automatic window cleanup hasn’t been verified on the Pod.

</details>

### Shizuku Start and Stop access

If you’d like Toolkit to request Start or Stop, use **Manage Shizuku → Authentication key**. This is optional for using an already running and authorized Shizuku.

1. In **Shizuku-Next**, open **Settings → Tools → Intents → Auth token**. In **Shizuku (thedjchi)**, open **Automation → View intents**.
2. Copy only the token. Paste it into Toolkit and tap **Save key**. It’s separate from the six-digit pairing code.
3. With Shizuku running, use **Check saved key**. If Shizuku rejects the key, you’ll see **Rejected**. Copy the current token and choose **Replace key**. A check needs Notification access because Shizuku reports errors by notification. If there’s no error, the key looks right. Shizuku doesn’t confirm a successful check.

> [!IMPORTANT]
> Keep **Require the auth token** on in Shizuku-Next. With it off, other apps can start and stop Shizuku. **No Auth Key** applies only if you disabled this protection on a compatible Shizuku-Next build. Thedjchi’s build requires a token.

The key stays encrypted on the Pod. Updates retain it. Replacing or reinstalling the manager removes the saved copy. Save a fresh token after regenerating it. **Clear key** asks before removing it. **Skip for now** dismisses the setup offer for this installation.

#### Why does the Shizuku app open?

Start can open Shizuku immediately when you use Toolkit’s main controls. Elsewhere Toolkit first tries a background request, then opens the manager after about five seconds if needed, or immediately if the app was force-stopped. Leave the window open. Closing it on INAIR can stop the launch.

If Start hasn’t finished about ten seconds after opening, tap **Start** inside Shizuku. Stop can wait 30 seconds before bringing the app forward. Check the status card for the last observed stop time and cause. That history stays on the Pod.

<details>
<summary>Intents for other automation apps</summary>

Open **Manage Shizuku → Intents for automation apps**. This row appears when the installed manager exposes supported actions. Tap **Copy** to copy an action’s name. The page never displays or copies your auth token.

- **START** and **STOP** use the `auth` extra. You can also use the buttons in **Manage Shizuku**.
- **WATCHDOG_ON**, **WATCHDOG_OFF**, **WATCHDOG_TOGGLE** and **WATCHDOG_STATUS** control or check the watchdog. On Shizuku-Next these require no token, so other apps can send them too.
- **SHIZUKU_CHANGED** is a broadcast from Shizuku. Custom builds may have other actions that Toolkit doesn’t list.

Toolkit can check the watchdog and turn it on or off through its helper when connected. INAIR OS can force-stop the manager when its window closes. The server may keep running, but Shizuku-Next’s watchdog may stop and fail to restart the server later.

Emulator checks covered Shizuku-Next 14.0.36 and thedjchi 13.7.0.

</details>

### Install, update or switch Shizuku

Open **Manage Shizuku** or the Install step in setup. Choose [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next), Shizuku (thedjchi), Shizuku (RikkaApps) or a compatible custom source. Check the installed version, release notes and supported actions. A recent GitHub check can be reused for 30 minutes.

> [!WARNING]
> Switching builds with different signing keys requires uninstalling the previous manager. You lose its pairing, token, startup settings and authorized apps. A previous server may continue running until stopped or rebooted.

1. Review **Details** and **View on GitHub**. Select Install, Update or Switch. Closing the popup can leave a download running. Use **Cancel** while available to stop it.
2. Confirm the Android prompts. Built-in updates can use a connected helper. Android may ask for permission to install apps.
3. After a switch, pair again if needed, authorize Toolkit and set up the new manager’s startup preference and token.

<details>
<summary>Download checks, cached APKs and switching limitations</summary>

- **Check progress.** Reopen setup or **Manage Shizuku** for the download size, percentage and estimated time. Closing the popup leaves the download running. Use **Cancel** while available.
- **Use a saved APK.** Toolkit keeps one verified APK per built-in build and one shared by custom sources. Matching built-in releases can work offline. Custom sources may need an online release check after Toolkit restarts.
- **Free up storage.** Choose **Click here to delete the locally saved APK** below **Release notes**. Confirm the build and size. This preserves the installed manager and its settings.
- **Check an update.** Toolkit verifies the package, signing key and published GitHub checksum when available. It offers newer release APKs for the installed build. The connected helper can install updates directly. Otherwise, Android may ask for permission to install apps.
- **Change manager.** Android confirms custom installs. Toolkit can use Root for a switch between signing keys. If the final install fails after removal, retry **Install** using the saved APK. The Root-assisted switch hasn’t been verified on the Pod.
- **Uninstall.** Use the red **Uninstall** button for the installed build and confirm Android’s prompt. Toolkit can’t use a manager with a different package name.

</details>

<details>
<summary>Add a custom GitHub source</summary>

1. Choose **Custom GitHub source** in the build list. Enter the public repository or its Releases URL. Refresh and release notes now use that repository.
2. Enter the publisher’s SHA-256 signing certificate fingerprint from a source you trust. If you leave it blank, **Install** or **Switch to this build** downloads the APK and asks **Trust this publisher?**
3. Check the repository, release, Shizuku version and certificate against the publisher’s information. Letter case and separators don’t affect the fingerprint. If you can’t verify it, cancel. Closing the prompt discards the download and saves nothing.
4. **Trust and continue** saves the fingerprint and sends that same APK to Android’s installer. Follow the manager’s pairing instructions, then confirm pairing in Toolkit.

Toolkit requires the Shizuku package and exactly one signing certificate. Later installs from this source must match the saved certificate. A matching certificate also allows Toolkit to use supported Start and Stop intents with your saved key. **No Auth Key** remains specific to Shizuku-Next.

Use **Edit source** to change the repository or remove it. Removing it clears trust. Custom source trust stays on the Pod and is excluded from portable backup, restore and settings reset.

</details>

### Manage root access

Open **Manage root access** to check or request a Root connection. A first-time grant may require an external display. Use [Choose your connection](#choose-your-connection) to distinguish direct Root from Shizuku with root.

**Remove root access** appears when the Direct Root helper is selected and connected. After confirmation Toolkit removes its widget startup script, attempts to remove its own Magisk grant, stops its Root helper and switches to Shizuku. Other users or root managers may require manual removal in the manager’s Superuser list. This removal flow hasn’t been verified on a physical Pod.

To reconnect later, choose **Check / Request access**. See [Switching between access methods](#check-your-connection) if you need to end a Shizuku session running with root.

[Back to contents](#in-this-guide)

## Permissions and privacy

Grant access for the features you use. Open **Settings → Resources → Security & privacy**, **Permissions → Core controls** or search for the setting to see the in-app explanation.

| Access | Purpose |
| --- | --- |
| Shizuku/Sui or Root | Protected input, Pod widget hosting and INAIR/system controls. |
| Display over other apps, where needed | Standard Pod widget startup and app feedback/touch hosting paths. |
| Foreground-service notifications | Keep the user-controlled service visible. Notification permission applies on supported Android versions. |
| Microphone | Sound Meter, voice search, Voice typing and Voice commands while in use. |
| Camera (turned on after Allow) | Android's requirement for opening a USB video camera on the USB Camera page. |
| Network/Wi-Fi status and Internet | Status, user-selected local network features and update checks. |
| Optional notification access | Compatible media sessions exposed through Pod notifications, Shizuku’s pairing request, and its message about a wrong auth key. |
| Wake lock, vibration, audio controls | Scoped awake behavior, feedback and requested volume changes. |
| Boot receiver | Optional startup. Firmware restrictions still apply. |
| Android widget binding approval | Host a provider's widget with Android's approval. |

### Accessibility and restricted apps

Use this page for **other apps**, such as Shizuku-Next. If Android restricts Toolkit itself, see [If Android restricts Toolkit](#if-android-restricts-toolkit).

Only allow apps you trust. Accessibility can let an app see and interact with your screen. Notification access can expose private messages.

1. Connect Toolkit to **Shizuku** or **Root**.
2. On Toolkit’s main page, open **Accessibility & restricted apps** below **Battery & background**. Find the app under **Restricted** or **Not restricted**. Each card shows how the app was installed.
3. If restricted, choose **Allow restricted settings** on that app’s card and confirm **Allow**. This makes the switches available. Turn on only the service you want.
4. To restore the restriction, use **Restrict again**. While restricted, services can be turned off and **Keep running** won’t turn them back on.

Shizuku-Next’s **Pairing service** is optional. You can leave it off for manual pairing.

### Wi-Fi and local data

Sound Meter checks microphone permission before starting or retrying an input path. If Wi-Fi access is denied, restore access and tap **Rescan** on the Pod’s Wi-Fi page. On the Pod’s Wi-Fi page the switch at the top right turns Wi-Fi on or off (with a network connected, the first tap asks **Tap again to turn off Wi-Fi**).

Wireless debugging and the network remotes need Wi-Fi. **Rescan** sits on the line under the title, beside the status. While a scan runs it reads **Stop**, which ends the wait and shows what was found.

Tapping the connected network shows its signal, band, speed, IP address and security, read again every 2 seconds while that page is open (only then), with **Forget network** under them. While the Pod connects to a network, tap **Cancel** to stop waiting. Android may still finish connecting.

If Connect or Forget times out, scan again. Toolkit won’t repeat the request automatically.

Toolkit keeps saved Shizuku auth keys, Wi-Fi QR passwords, and LG, Samsung, Fire TV, Apple TV and Vizio pairing credentials encrypted on the Pod. It asks Android Keystore to generate 256-bit keys for AES-GCM encryption. That is not a guarantee against Root access or a compromised device.

Android's automatic app backup is disabled. The explicit portable backup excludes credentials rather than copying entire preference files.

Use network media on trusted networks. Review screenshots and exported settings before sharing. Keep credentials, private diagnostics and signing files out of bug reports.

[Back to contents](#in-this-guide)

## Community resources

Open **Settings → Resources**.

- Choose **View details** to see how Toolkit handles permissions and private data. **How Toolkit was built** explains how Codex and Claude helped write and review the code.
- Choose **View licenses** to read Toolkit’s MIT license and third-party notices.
- An arrow pointing out of a square marks an external link. Read the label to see where it goes, such as **GitHub**, **Play Store**, **F-Droid** or **Kodi.tv**.

You can also open these links directly from this guide.

- [XREAL Unofficial Guide](https://xrealguide.wixsite.com/unofficial)
- [Easy Drawer](https://play.google.com/store/apps/details?id=com.appthrob.android.launchboard)
- [Pod setup guide](https://www.reddit.com/r/INAIR/comments/1sokg1i/quick_access_to_app_drawer_apps_using_inair_main/)

Check instructions against your device and firmware before making changes. These community resources are independent of INAIR.

[Back to contents](#in-this-guide)
