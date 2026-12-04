1.9.1-honor5 (fork, not published yet)
===

Tested on an Android 16 emulator. The parts that depend on a phone maker's own software (Honor's installer and battery manager) are noted as such.

Work profile settings (Settings > Work profile)
- Sharing between profiles: clipboard out of the profile, share menu per direction, web links, map / mail / phone links per direction, caller ID, Bluetooth sharing, notification access of personal apps.
- Privacy and restrictions: screenshots, camera, location, printing, lock screen notification content, accounts, installing and uninstalling, unknown sources, a profile-wide rule for permission requests, Android backup.
- Lock and security: shortcut to the work lock, lock now, wipe after wrong attempts, rename and delete the profile.
- Network: always-on VPN, CA certificates, cutting the whole profile or chosen apps off from the internet, VPN status of both profiles, data usage per work app.

Apps
- Unfreeze All; selecting several apps to freeze, unfreeze, pause, group, clone or uninstall; groups; pausing (suspending) as an alternative to freezing; sort and filter; "Turn On System Apps"; "Move to Work Profile"; next steps after cloning; an explanation of freezing.
- A Manage page per work app: version and update behaviour, system App info and notifications of the work copy, pause, restart, reset data, uninstall protection, calendar sharing, permission rules, keyboard and password manager helpers.
- Apps that are not actually in the work profile are no longer listed there.

Automation
- Unfreeze for a set time; freeze after a restart, at a time of day, or when the screen has been off; unfreeze at a time of day.
- Quick Settings tiles, shortcuts on the launcher icon, a home screen widget with the work apps.
- Actions other apps (MacroDroid, Tasker) can send; off unless switched on.

Security of Shelter itself
- Optional lock on Shelter and on opening work apps (fingerprint, face or screen lock), optional disguise of the launcher icon, optional protection against uninstalling.

Moving things between profiles
- "Send to work profile" / "Send to personal profile" in share menus (files, text, optional move), "Open in work / personal profile" for links.
- The screenshot sync can also carry screen recordings and chosen folders and can keep a single copy.

Shizuku
- Install APK files and split APK bundles (.apks, .xapk, .apkm) into the work profile, freeze personal apps, switch the work keyboard in one tap.

Other
- Overview page, export and import of Shelter's settings, export of the work app list, help for late notifications and smartwatches, sharing the debug log.
- The setup failure page explains the usual causes and how to create the profile from a computer; Shelter connects to a profile made that way.
- Fixed: the app list jumped when the selection bar appeared.

Notes
- After updating from an older version, restart the phone once. Until then Android refuses lock now, the wipe threshold and hiding lock screen notification content.
- Not possible on an unrooted phone and therefore not included: pausing the whole profile the way the system does (freezing everything is offered instead), granting camera / microphone / location to an app on the user's behalf, cloning without any confirmation and without Shizuku, reconnecting a reinstalled Shelter to a profile that was set up by a previous installation.

1.9.1-honor4 (fork)
===

- Screenshot sync is now silent. The two halves of Shelter keep a direct connection and pass screenshots through it, so the system's "You're using this app outside of your work profile" message no longer appears for every screenshot, and Shelter's own "copied" message is gone. The cross-profile activity is only used to (re-)establish that connection, e.g. once after a reboot.
- While screenshot sync is on, Shelter also keeps a small service running in the main profile.

1.9.1-honor3 (fork)
===

- New optional setting "Sync Work Screenshots": every screenshot taken inside the work profile is copied to the gallery of the main profile and placed on its clipboard. While it is on, Shelter keeps a small service running inside the work profile (with a notification) and restarts it after a reboot or an update. Needs the "Display over other apps" permission for the Shelter inside the work profile; the setting takes you there.

1.9.1-honor2 (fork)
===

- The About section of the settings now credits the fork ("Honor / MagicOS fix by Essam", linking to its repository) next to the original project, and bug reports point to the fork's issue tracker instead of the upstream mailing list.

1.9.1-honor1 (fork)
===

Changes of the Honor / MagicOS fork (https://github.com/essammubashir474/Shelter-Honor-Fix), based on upstream master after 1.9.1. Fixes by Essam.

- Fixed the empty work profile list on ROMs that put the list of installed apps behind `com.android.permission.GET_INSTALLED_APPS` (MagicOS, MIUI and others): Shelter grants it to itself inside the profile and requests it in the main profile.
- New optional setting "Clone Apps Using Shizuku" that clones without the system installer, for ROMs whose installer loops inside the work profile.
- Fixed setup failing with "work mode disabled" right after the profile is created: requests are verified before they can be delayed, retried when they fail, and the key exchange restarts if the profile never received the key.
- Fixed blank app lists after the process was killed in the background.
- Shelter no longer shuts itself down while an installation is in progress, and restarts properly when its services are gone.
- Stale install sessions are abandoned; install errors are shown; the progress dialog can be cancelled.
- The app list is transferred between profiles in a compact form to stay below the Binder transaction limit.
- Added a debug log file for ROMs that silence logcat.
- Build: workaround for generated AIDL sources failing to compile on Windows; optional release signing through keystore.properties.

1.9.1 (445)
===

- Hotfix crashes below Android 11.

1.9
===

- Updated targetSDK to 34 (Android 14) with compatibility fixes.
- More reliable delayed freezing using AlarmManager (thanks parmaster84).
- Support for cross-profile interactions allowlisting (e.g. for Gboard).
- Removed "Fake Camera" feature as it has not been supported since R.
- Version displayed within the app has now been changed to also reflect the exact Git commit when the app is built.
- File Shuttle no longer appends ".null" or ".bin" suffixes unnecessarily. This should make it work much better with file managers such as Material Files.
- File Shuttle now triggers media scanning much more robustly. Media files (pictures, videos, etc.) copied into the work profile should now show up much quicker in gallery apps.
- Added a fake NFC payment service to workaround a bug in Android that prevents payment apps inside the work profile from being used if none is present in the main profile.
- Fixed unintuitive colors of navigation icons under dark mode.

1.8
===

- Updated targetSDK to 33 (Android 13) with compatibility fixes.
- UI style revamp with Material You support on Android 12+.

1.7
===

- Revamped the initial setup process to include a full setup guide for better clarity and less confusion.
- Upgraded targetSDK to 31 (Android 12) with compatibility fixes.
- Upgraded dependencies.
- Translation updates thanks to our wonderful community.

1.6
===

- Start of in-repo changelogs
- Add support for Android 11 (c147377, 3852bd, and more) (__Note__: For now, File Shuttle is not available in the version on Google Play due to policy reasons, as they will not be allowing apps with All Files permission before 2021.)
- Shelter can no longer be installed to external storage (removable SD cards) (9a6777 by Camilio Alejo)
- Allow more browsable intents to be passed across work / main profile boundary (43444b by Camilio Alejo)
- A new shortcut to Documents UI is available in the three-dot menu of Shelter, because on Pixels the Google Files app may not be able to open File Shuttle correctly (a121ee)
- You can now choose to block or allow cross-profile contact access via a settings option (749ad1)
- Thanks to translators participating in our Weblate instance (https://weblate.typeblog.net), Shelter is now available in more languages. You can now contribute translations easier than ever by using the Weblate interface.
