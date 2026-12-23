<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/hero-dark.webp">
    <img src="images/hero-light.webp" width="640" alt="Shelter Plus by Essam: a teal egg-shaped house on a snowy hill">
  </picture>
</p>

Shelter Plus in detail
===

This is the long version of the [front page](../README.md): every feature in one list, what was fixed for Honor phones, what goes online, installing step by step, known limits, and building from source. For how to use a feature, see the guide on the [website](https://essammubashir474.github.io/Shelter-Plus/). What changed in each version is in the [changelog](../CHANGELOG.md).

**Contents:** [What Shelter Plus adds](#what-shelter-plus-adds) · [Internet access](#internet-access) · [What was broken and what changed](#what-was-broken-and-what-changed) · [Pictures](#pictures) · [Download and install](#download-and-install) · [First-time setup on MagicOS](#first-time-setup-on-magicos) · [Copying apps](#copying-apps) · [Copy and paste, and screenshots](#copy-and-paste-and-screenshots-between-the-two-profiles) · [A copied keyboard](#using-a-copied-keyboard-inside-the-work-profile) · [Known limitations](#known-limitations) · [What does not work](#what-was-tried-and-does-not-work) · [Debug log](#debug-log) · [Building](#building-from-source) · [Uninstalling](#uninstalling)

A fork of [Shelter](https://gitea.angry.im/PeterCxy/Shelter) by Peter Cai. Shelter uses Android's Work Profile to give you an isolated space to install or clone apps into. Shelter Plus makes it work on Honor phones running MagicOS 11 (Android 17) and adds a large set of features on top (see [What Shelter Plus adds](#what-shelter-plus-adds)).

On MagicOS the original app could not show the apps in the work profile, could not clone sideloaded apps, and often failed or closed right after creating the profile. Shelter Plus fixes those problems.

Tested on: Honor Win2 (BRM-AN00), MagicOS 11.0 / Android 17, not rooted, and on emulators with Android 7.0, 8.0, 10, 11, 12, 13, 14, 15 and 16 (2.1.1). A user reports that 2.1.0 runs well on One UI 9 ([issue 1](https://github.com/essammubashir474/Shelter-Plus/issues/1)). It has not been tested on other real devices.

Up to 1.9.1-honor4 this fork was called "Shelter — Honor / MagicOS fix", and this repository was `Shelter-Honor-Fix` (old links redirect here). The app is still the package `net.typeblog.shelter`, so Shelter Plus installs over those builds and keeps your work profile.

The README of the original Shelter is kept as [README.upstream.md](../README.upstream.md).

What Shelter Plus adds
===

All features in short. More about them is in the [changelog](../CHANGELOG.md) (sections 1.9.1-honor1 to 2.1.2) and in the [guide](https://essammubashir474.github.io/Shelter-Plus/guide/).

- **Work profile settings** (Settings → Work profile): sharing between profiles (clipboard, share menu, web and map links, caller ID, Bluetooth, which personal apps may read work notifications), privacy and restrictions (screenshots, camera, location, printing, accounts, installing apps), lock and security (own lock for the profile, lock now, wipe after wrong attempts, rename, delete), internet and ads (always-on VPN, a helper that brings your VPN app into the profile, cutting work apps off the internet, VPN status, data usage per app).
- **Apps**: Unfreeze all, selecting several apps at once, groups, pausing apps as an alternative to freezing, sort and filter, a Manage page per work app (storage, permissions, restart, reset, uninstall protection).
- **Automation**: unfreeze for a set time; freeze at a time of day, after a restart, when the screen has been off, or a set time after you leave an app (with a rule per app); Quick Settings tiles; a home screen widget; a plugin for MacroDroid and Tasker, with ready-made recipes.
- **Files**: "Send to work / personal profile" in share menus, sync of work screenshots, screen recordings and chosen folders to the personal profile and of chosen personal folders into the work profile, copying a personal folder (for example an app's backup folder) into the work profile, letting personal apps pick work files, copying all work files out before deleting the profile, a File Shuttle that sets itself up.
- **With Shizuku**: cloning sideloaded apps, installing APK files and split APK bundles straight into the work profile, granting Shelter the special accesses it needs inside the profile, switching the work keyboard, letting the Samsung Keyboard port keep its clipboard lists of the two profiles in step.
- **Shelter itself**: an optional lock, a disguised icon, protection against uninstalling, export and import of its settings, home screen shortcuts that are checked and put back when the launcher loses them.
- **The Plus tab** (2.0.0, see the section "2.0.0: the Plus tab" in [CHANGELOG.md](../CHANGELOG.md)):
  - **Modes**: sets of work apps (and, with Shizuku, personal apps) that switch together, by hand, from a tile or widget, on a schedule, by a rule, by link or NFC tag. A kids mode only the owner can leave.
  - **Focus and screen time**: focus sessions, daily limits per app, bedtime, a calendar mode, a weekly report, a countdown before unfreezing tempting apps.
  - **Untrusted apps**: for apps you have to install but don't trust. Profile-wide and per-app permission switches, "strict start" for new apps, internet only while the app is open, incognito apps that are wiped after use, disposable apps that remove themselves, a tracker scan, removing photo location when sending.
  - **Two accounts**: a second WhatsApp, Telegram or game account, nicknames, a Copy button for verification codes that arrive on the personal side, so you can paste them into the work app.
  - **Notifications**: work notifications on your watch, muting apps, a history, counts on the widget.
  - **Internet and ads**: a filter for ads and trackers in work apps (the [StevenBlack hosts list](https://github.com/StevenBlack/hosts), built in) with a log of what it saw, internet only at certain hours per app, a VPN check.
  - **Apps, files and automation**: rebuilding the work profile from a list, default apps, file helpers, rules (charging, Wi-Fi, Bluetooth, headphones, time), links and NFC tags, a condition for MacroDroid and Tasker.
  - **Look and feel**: light and dark themes (wallpaper colours on Android 12+), grid and compact lists, swipe actions, a simple view, the hatching egg, a calculator disguise, seasonal greetings, statistics and achievements.
  - **Help**: a health check, help pages and recipes, search across every setting, in-app updates from GitHub.
  - **Automation for everything**: every command of Shelter and Shelter Plus can be sent by MacroDroid, Tasker, Automate or adb, with the answer and events (mode changed, apps frozen, limit reached...) sent back. See [AUTOMATION.md](AUTOMATION.md) and the ready-made MacroDroid macros in [macros](macros).
  - Translated into Arabic, Bengali, Chinese (simplified and traditional), Hindi, Indonesian, Portuguese (Brazil), Russian, Spanish, Turkish, Ukrainian and Urdu (the Plus features; machine-assisted, corrections welcome).
- **New in 2.1.2** (see the top of [CHANGELOG.md](../CHANGELOG.md)): Shelter tells you when a new version is out and what is new in it; the notification of the work profile names the setting that keeps Shelter running; steps of the set-up guide can be marked as done or skipped, and there is a goal without a guide.
- **Fixed in 2.1.1** (from testing on emulators with Android 7.0 to 16; see the section 2.1.1 in [CHANGELOG.md](../CHANGELOG.md)): Shelter's lock asks again after Shelter was away for a minute or the screen went off; emergency events go only to the apps you choose; a locked work profile after a restart offers Unlock; set-up without the Play Store on Android 13+; built-in apps copied into the work profile count as work apps; fixes for Android 7, 8, 10, 11 and 12.
- **New in 2.1.0** (tested on Android 16 emulators, not yet on the Honor phone; see the section 2.1.0 in [CHANGELOG.md](../CHANGELOG.md)). A simpler Plus tab and simpler pages, new cards on the Plus tab, and new parts of the pages it already had:
  - **Lock and pause**: lock the work profile now, after a time without use, or when you leave the work apps; a stronger work lock (no fingerprint, a stronger PIN, the PIN again every few hours); deep lock; pausing the whole work profile with Shizuku, also every day at set times; a recovery code to set a new work PIN if you forget it.
  - **Emergencies**: border and protest mode, a panic button (and panic apps such as Ripple), theft and seizure triggers (SIM taken out, airplane mode, USB, wrong unlocks), an intruder alert, an emergency code for the calculator disguise, repair-shop mode, hiding Shelter's icon and opening it with a dial code, travel mode, "If I don't unlock for days" and a cover name.
  - **Who can see in**: a scam shield, a check of which apps can see into the work profile, a spyware and remote-access alert with a check against the public list of known spy apps, keyboard and AI shields, password and passkey choices, keeping work apps off the home network (Android 17), a leak check and a safety plan.
  - **Notifications and calls** (Notifications page): replies from the watch and the car, people and words that get through muted apps, a notification digest, an after-hours answer, a check of why a work app's calls may not ring, a work notification sound, work music in personal players.
  - **More network controls** (Internet and ads page): Wi-Fi-only work apps, more filter lists (HaGeZi, OISD) downloaded when you choose them, encrypted DNS, SafeSearch and YouTube restricted mode, apps allowed around a VPN's kill switch, Android's own network log (Android 12+), and what work apps see of the network.
  - **App care** (Apps page): an update window that wakes frozen apps so the store can update them, hiding preinstalled extras, moving preinstalled apps into the work profile (Shizuku), keeping messengers alive, battery limits (Shizuku), a template for new apps, fix-ups for the phone's own apps, and "Do you need a copy?".
  - **Life helpers**: chosen contacts and busy times copied into the work profile, Quick Share from work apps, help for bank and UPI apps that check the SIM, driver set-up, a small-team kit, limits on how often an app opens, "Ask for more time", limits and bedtime for personal apps (Shizuku), a kids set-up and an assisted space for older relatives.
  - **Power tools**: rules on apps opening or closing, roaming, the country and the SIM, with conditions; modes that change the ringer, Do Not Disturb and brightness, also when a schedule, a rule or a tile switches the mode; settings for work apps that offer them; powers for other apps; work folders and coloured shortcuts on the home screen; NFC tags for work apps; sharing a mode, rule or folder as a code or QR code.
  - **Set-up guide**: set up by goal, country and trip packs, an inspection tile, the work profile's own settings screens, an Android 17 check, an overnight test of whether the phone stops Shelter, a sharing keeper, a prefilled report about how an app behaves, and a page that shows what Shelter itself does online.
  - All of it can be controlled from MacroDroid, Tasker, Automate or adb: [AUTOMATION.md](AUTOMATION.md) and one page per card in [automation](automation). A new setting chooses who may receive the answers and events: every app, or only the automation apps you pick.
  - Prettier settings and pop-up windows (rounded cards, switches, short descriptions), and a Support entry under Settings → About (see the end of the [front page](../README.md)).

Verified on the Honor phone (1.9.1-honor7): freezing after leaving an app and the rule per app, timed unfreeze, the plugin inside a real MacroDroid, File Shuttle setup and browsing, the Work tab in a personal app's file picker, copying a folder into the work profile, folder sync into the work profile, copying work files out, the "Delete work profile" and "Unfreeze all" tiles, storage and data usage, the VPN status, notification readers, restrictions, pausing, the shortcut check, installing an APK file into the work profile through Shizuku without any Honor prompt, and uninstalling a work app. Everything else was tested on the Android 16 emulator only. Not tested anywhere yet: the work profile lock settings on the phone, the VPN helper's "make always-on" step with a real VPN app, and the home screen widget on Honor's launcher.

The Plus tab (2.0.0) and everything new in 2.1.0 have been tested on Android 16 emulators, debug and release build, including an update from 2.0.0 to 2.1.0 that kept the work profile and the settings. On the Honor phone, 2.0.0 was checked only for installing over 1.9.1-honor7 (the work profile stayed), the Plus tab, the work app list, the health check and the update check. What came with 2.1.0 or later has not been tested on the Honor phone yet. NFC tags could not be tested (the emulator has no NFC).

2.1.1 was tested on emulators with Android 7.0, 8.0, 10, 11, 12, 13, 14, 15 and 16, also as an update from 2.1.0, from 2.0.0 and from 1.9.1-honor7. No crash of Shelter was seen on any of them. Shelter's lock needs Android 9 or later and a screen lock. Notification access for work apps cannot be allowed by hand in Android's settings on any version tested; Shizuku can allow it.

Internet access
===

Up to 1.9.1-honor7 Shelter Plus had no internet permission. From 2.0.0 it has one. It started with two features:

- **Updates**: Shelter Plus asks GitHub's API for the latest release of this repository when you tap "Check now" on the Updates page. From 2.1.2 it also asks by itself, about four times a day and when you open it, so it can tell you about a new version. It says so in a window the first time you open 2.1.2 (on a new install: the next time you open it after the set-up), with a button to leave this off, and does not ask by itself before you have answered. (If you had switched the old daily check on or off, that choice stays and the window does not come: with it on, Shelter now asks about four times a day and when you open it.) You can change it at any time: Plus tab, Updates, "Tell me about new versions". GitHub sees your internet address, as every website does; nothing about you, your phone or your apps is sent. If you tap Install, it downloads the APK from this repository. It installs only an APK with the same package name, signed with the same key, and a higher version.
- **The ad and tracker filter**, off until you switch it on: work apps' name lookups pass through Shelter Plus, which asks the network's own DNS server (or, on Android 10 and later, the system resolver, which respects Private DNS) for the names that are not blocked. If the network names no DNS server, Quad9 (9.9.9.9) is asked instead.

2.1.0 adds four features that go online, each only when you use it:

- **Filter lists**: when you choose extra lists for the ad filter (or switch on their weekly update), Shelter Plus downloads them from their publishers (GitHub for HaGeZi, oisd.nl for OISD).
- **Encrypted DNS**: when you choose a provider (Quad9, Mullvad, Cloudflare, Google, AdGuard, CleanBrowsing, your NextDNS configuration or your own address), the work apps' lookups that the filter lets through are sent to that provider, encrypted. If the provider cannot be reached they go to the network's own DNS instead, unless you switch on "Never use unencrypted DNS".
- **Spy app list**: "Check for known spy apps" downloads the public list of spy apps (stalkerware) of the Echap association from GitHub. Nothing about the phone is sent.
- **Public address**: "See your internet address" asks ifconfig.co (or, if that fails, am.i.mullvad.net), once from the work profile and once from the personal side, which address, place and provider each is seen with.

An automation app can start these too, but only if you switched on "Let other apps control Shelter".

"Report how an app behaves" sends nothing itself. It opens GitHub's issue form in your browser, either empty (the report is copied for you to paste) or filled in. The filled-in link carries the report (the app, its version and where it was installed from, whether it works, your note, Shelter's version, the Android version and the phone's maker and model) to GitHub as soon as the page opens; it is published only if you submit it there.

"Report a problem" on the Plus tab and "Report a problem on GitHub" in the health check open the same form with Shelter's version, the Android version, the phone's maker and model and the build of its software filled in. GitHub gets these as soon as the page opens; nothing is published until you submit it.

Nothing else goes online, there is no analytics or crash upload, and crash reports are only shared if you choose to.

What was broken and what changed
===

| Problem on MagicOS | Cause | What this fork does |
| --- | --- | --- |
| The work profile tab ("Shelter" in the original app, "Work" in Shelter Plus) is empty although the profile has apps | MagicOS hides the list of installed apps behind its own runtime permission, `com.android.permission.GET_INSTALLED_APPS`. Shelter's half inside the work profile runs without any screen, so nobody can answer the prompt and it gets an empty list | Shelter grants that permission to itself inside the profile (it is the profile owner there) and asks for it up front in the main profile |
| Cloning a sideloaded app never finishes: Install, enter PIN, back to Install, forever | For apps its App Market does not know, Honor's installer asks for the lock screen PIN. Inside the work profile it never accepts the answer | New optional setting **Copy apps with Shizuku**: the installed app is made available to the other profile directly, with no installer screen involved |
| Setup ends with "work mode disabled" or Shelter closes right after the profile is created | Two instances of the main screen raced each other during the first key exchange with the new profile, and a signed request could expire while a permission dialog was open | The request is verified before anything can delay it, dead instances no longer talk to the profile, and failed requests are retried. If the profile never got the key it says so and the key is sent again |
| Both lists are blank after Shelter was killed in the background | Android restored the list screens with dead connections to the profile, and the error was swallowed | Nothing is restored from saved state; the connections are rebuilt on every start |
| Shelter disappears while the installer is on screen, and the install is lost | Shelter treated "another screen covers me" as "the user left" and shut down both halves mid-install | Shelter stays alive while an install or uninstall is running and shortly after |
| Old install attempts pile up as pending sessions | Sessions were never abandoned after a failure | Stale sessions are abandoned before a new install, on errors and on cancel |
| A failed install just returns to the list | The reason was thrown away | The system's message is shown; the progress dialog can be cancelled |
| No way to see what went wrong | MagicOS silences logcat for third-party apps | Shelter writes its own log file (see [Debug log](#debug-log)) |

Smaller fixes: the app list sent between profiles is now a compact description instead of full `ApplicationInfo` objects (which can exceed the Binder size limit), the progress dialog tracks the right install session, and a Windows build problem with generated AIDL files is worked around.

Pictures
===

| Copying an app | A frozen app | What Shizuku is | Who makes it |
| --- | --- | --- | --- |
| ![Menu of an app: Copy to the work profile](images/detail-apps-basics.webp) | ![Menu of a frozen app: Unfreeze, Unfreeze for, Unfreeze and open](images/detail-freeze.webp) | ![The help text about Shizuku](images/detail-shizuku.webp) | ![Shelter Plus by Essam, built on Shelter by Peter Cai](images/detail-about.webp) |

This is the screen of Honor's installer that comes up again and again inside the work profile for an app its App Market does not know:

<img src="screenshots/honor-installer-unlisted-app.jpg" width="260" alt="Honor installer showing &quot;Not verified by Honor&quot;">

Download and install
===

Get the APK from the [Releases](https://github.com/essammubashir474/Shelter-Plus/releases) page.

**This build is signed with a different key than the official Shelter (F-Droid or PeterCxy builds).** Android will not let it replace an official install, and Shelter cannot be uninstalled while it owns a work profile. If you already use Shelter:

1. Remove the existing work profile: Settings → Users & accounts → Remove work profile. **This deletes everything inside the work profile.** Back up what you need first.
2. Uninstall Shelter.
3. Install the APK from this repository.

To make this easier, there is a small helper app, **Shelter Plus Switcher** ([download](https://github.com/essammubashir474/Shelter-Plus/releases/download/2.0.0/Shelter-Plus-Switcher-1.0.apk)). It is attached to release 2.0.0; its source is in `switcher/`. Before you remove the original Shelter it saves the list of your work apps to a file and walks you through the steps; after setting up Shelter Plus, **Plus tab → Apps → Rebuild the work profile from a list** copies back the apps that you also have on your personal side. Apps you had only in the work profile you install again. Data inside the work apps is not carried over: back it up with the apps' own backup first. Only unfrozen work apps can be seen by the helper.

For the same reason, later updates have to come from this repository, not from F-Droid. Shelter Plus can check for them itself (Plus tab → Updates), or use [Obtainium](https://github.com/ImranR98/Obtainium): tap "Add app" there and paste this repository's address, `https://github.com/essammubashir474/Shelter-Plus`.

Updating from an earlier build of this fork (1.9.1-honor1 to honor4) works in place and keeps the work profile. Restart the phone once afterwards: until then Android refuses the lock-related settings.

On MagicOS the installer will warn that the app is "Not verified by Honor" and ask for your lock screen PIN. In the main profile that works normally.

First-time setup on MagicOS
===

1. Open Shelter and go through the setup wizard. Accept Android's "Let's set up your work profile" screen and tap Next on the screen that follows.
2. When asked "Allow Shelter to access the list of installed apps?", choose Allow. Without it the Personal tab stays empty.
3. Shelter opens with three tabs: **Personal** (your normal apps), **Work** (the work profile) and **Plus** (the Shelter Plus features).

Copying apps
===

Tap an app in the Personal tab and choose **Copy to the work profile**.

- Apps that Honor's App Market recognises go through the system installer and work without anything else.
- Sideloaded apps hit the PIN loop described above. For those, turn on **Settings → Copy apps with Shizuku**. It needs [Shizuku](https://github.com/RikkaApps/Shizuku) installed and running, and it will ask once for permission to use it. Cloning then takes well under a second and shows no installer screen.

If Shelter says it cannot reach Shizuku although Shizuku is running, Shizuku was started after Shelter. Use the **Restart Shelter** button in that dialog.

The Shizuku setting is off by default. Turning it on does two things you should know about:

- To copy an app, Shelter asks Shizuku to run `pm install-existing` for the app and the target profile. Other features that use Shizuku run their own fixed commands, each only when you use that feature: `pm install` sessions (app files), `pm enable` / `pm disable-user`, `ime enable` / `ime set` (work keyboard), `appops set` and `cmd notification allow_listener` (accesses for Shelter itself, fixes for single apps), pausing the work profile, `pm suspend` / `pm unsuspend` (personal apps), `am force-stop`, `am set-standby-bucket` and `cmd deviceidle whitelist` (battery limits), `pm grant` / `pm revoke` of `android.permission.INTERACT_ACROSS_USERS` for the Samsung Keyboard port only (its clipboard switch).
- It lifts the `DISALLOW_DEBUGGING_FEATURES` restriction that Android puts on a work profile, because the shell cannot address the profile otherwise. While the setting is on, ADB and Shizuku can reach into the work profile. Turning the setting off restores the restriction.

The original Shelter deliberately stays away from ADB-level privileges. This fork keeps that as the default and only departs from it when you switch the setting on.

Copy and paste, and screenshots, between the two profiles
===

**Text** copied in one profile can be pasted in the other without any setting. Android shares the clipboard between a work profile and the main profile unless the profile owner forbids it, and Shelter does not.

**Samsung Keyboard's own clipboard list.** The Samsung Keyboard port ([KeyboardPort](https://github.com/essammubashir474/keyboardport-android17)) keeps a list of clips in each profile. If that port is installed, Settings → Work profile → Sharing between profiles shows the switch "Samsung Keyboard: sync clipboard between profiles". It gives the keyboard Android's permission to reach the other profile (`android.permission.INTERACT_ACROSS_USERS`) in both profiles, through Shizuku, so that keyboard builds made for it (the port's release v5 and later) can delete a clip in both profiles at once. (Android shows the same version number, 5.9.40.48, for every release of the port so far; the switch tells you when the installed one is too old.) Shelter only gives or takes away that permission: it does not read or change the keyboard's clips. This is a strong permission. With it the keyboard can reach apps and data in your other profile, not only its clips, and the apps that share its identity (the Keys Cafe and Theme Park ports) get it too, so Shelter asks before giving it; switch it on only if you trust the keyboard build. The switch shows what Android says at that moment, and tells you what is missing (Shizuku not running, the keyboard missing or frozen in a profile, a release of the port older than v5, "Copy apps with Shizuku" off). Switching it off takes the permission away again; the personal profile's goes even while "Copy apps with Shizuku" is off. A Samsung phone's own keyboard has the same package name: it is part of the system, and Shelter shows no switch for it and leaves it alone.

**Screenshots** of apps in the work profile are saved in the work profile only. Turn on **Settings → Copy work screenshots** to also get each one in the gallery of the main profile (Pictures/Screenshots) and on its clipboard, a second or two after it is taken.

- The first time, Shelter asks for the **Display over other apps** permission for its instance inside the work profile and opens that screen for you. Android requires it for an app that has to start something while you are in another app. Allow it, go back and switch the setting on again. On MagicOS the screen is one list of personal and work apps together: search for "Shelter" and pick the entry with the work badge on its icon.
- While the setting is on, Shelter keeps a small service running in both profiles, each with a notification. They come back by themselves after a reboot or an update.
- Screenshots are passed over a direct connection between the two halves of Shelter, which shows nothing on screen. Setting that connection up uses Android's cross-profile forwarding, and Android then shows "You're using this app outside of your work profile" once. Expect that message once after a reboot or an update, or if the system killed Shelter in the main profile, not for every screenshot.
- Only screenshots taken after you switch it on are copied, never older ones.
- Screenshots go from the work profile to the main profile. Chosen personal folders can be synced the other way (Settings → Work profile → Sharing between profiles → Into the work profile).
- It comes back by itself after a reboot (seen on the phone). How MagicOS's own battery management treats the service over days is not known yet.

Using a copied keyboard inside the work profile
===

A work profile has its own list of keyboards, and a freshly cloned keyboard is switched off there. To use it:

1. Settings → System & updates → Language & input.
2. Scroll to the **Work profile** section at the bottom and open **Work keyboard**.
3. Turn the cloned keyboard on.
4. Open an app in the work profile, tap a text field and pick the keyboard from the keyboard switcher.

With the Shizuku setting on, the same can be done from a computer (replace `10` with the id of the work profile shown by `adb shell pm list users`, and the last part with the keyboard's service):

```
adb shell ime enable --user 10 com.example.keyboard/.ImeService
adb shell ime set --user 10 com.example.keyboard/.ImeService
```

Known limitations
===

- **Shizuku needs Wi-Fi to start after a reboot.** Without root, Shizuku is started through Wireless debugging, and Android only enables Wireless debugging while the phone is connected to a Wi-Fi network. Once Shizuku is running it keeps working without Wi-Fi until the next reboot. This is a rule of Android, not of Shizuku or Shelter. After a reboot away from home, connecting to any Wi-Fi for a few seconds (another phone's hotspot counts) is enough to start it.
- **Without Shizuku, "Install app file in work profile" and the system installer fallback still loop on MagicOS for sideloaded apps.** That is Honor's installer. With **Copy apps with Shizuku** on, "Install app file in work profile" installs through Shizuku instead and shows no Honor screen at all.
- Some things Android does not allow a profile owner on an unrooted phone, so Shelter Plus does not offer them: SD cards and USB sticks inside the work profile, pausing the whole profile the way the system's own work switch does without Shizuku (freezing everything is offered instead; with Shizuku the Lock and pause page can pause it), and reconnecting a reinstalled Shelter to a profile created by an earlier installation.
- The MacroDroid / Tasker plugin can only act while Shelter is in the background if Shelter has **Display over other apps**; its setup screen asks for it.
- **Cloning from the work profile to the main profile through Shizuku** uses the same command and should work, but was only exercised in the other direction.
- Shelter still closes itself shortly after you leave it. That is the original design; it reopens in under a second.
- The **Restart Shelter** button has been seen in its dialog but pressing it is untested.

What was tried and does not work
===

Recorded here so nobody has to repeat it.

- `DevicePolicyManager.installExistingPackage()` from the profile owner: refused with `SecurityException: Admin ... is neither the device owner or affiliated user's profile owner`. It needs a device owner, which a personal phone does not have.
- `PackageInstaller.SessionParams.setRequireUserAction(USER_ACTION_NOT_REQUIRED)` from the profile owner: ignored for a first install; the confirmation screen is still shown.
- Starting Shizuku with the phone's own hotspot in place of a Wi-Fi connection: Shizuku finds the debugging port but the connection is refused. The same Start works at once when Wi-Fi is connected.
- An app that pretends a Wi-Fi network is connected: only the system or a rooted process can set that state.

Debug log
===

Shelter writes what it does to

```
/sdcard/Android/data/net.typeblog.shelter/files/shelter-debug.log
```

Lines from the half that runs inside the work profile are forwarded into the same file and marked `[work]`. The file is capped at about 512 KB and holds timestamps, the actions Shelter performed, package names and error messages. It is the first place to look when something does not work:

```
adb shell cat /sdcard/Android/data/net.typeblog.shelter/files/shelter-debug.log
```

Building from source
===

```
git clone --recurse-submodules https://github.com/essammubashir474/Shelter-Plus.git
cd Shelter-Plus
./gradlew assembleRelease
```

- Use JDK 17 or 21 (the JDK bundled with Android Studio works). Gradle 8.7 does not run on JDK 22.
- The Android SDK location goes in `local.properties` (`sdk.dir=...`).
- For a signed release build, create `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release build is unsigned.
- The version name comes from `git describe --tags`, so build from a clone with tags.
- The Switcher helper is built without Gradle: `bash switcher/build.sh` (needs the Android SDK build tools 35 and platform 35).
- The ad and tracker list is `app/src/main/assets/blocklist.txt` (StevenBlack hosts, MIT, see `blocklist-NOTICE.txt`). The settings search index (`SettingsIndex.java`) is generated by `python tools/gen_settings_index.py`; rerun it after adding settings. `python tools/check_strings.py <English file> <translated file>` checks a translation (placeholders, escaping, plurals).

Uninstalling
===

Delete the work profile first (Settings → Users & accounts → Remove work profile), then uninstall Shelter normally. **Removing the work profile deletes every app in it with its data, photos and files. This cannot be undone.** To keep photos and files, copy them out first. In Shelter: Settings → Work profile → Lock and security → "Copy all work files to my personal storage" (needs Android 10; before Android 11 it copies only pictures and videos). Chats and logins inside the apps are not copied.
