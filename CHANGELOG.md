2.1.2: news about new versions, and two fixes for a user's report
===

Tested on emulators with Android 7.0, 8.0, 13 and 16, with the first set-up of a new phone, and with the complete update inside the app. Not tested on a real phone yet.

New versions
- Shelter tells you when a new version is out: a notification with the first lines of what is new, once for each version, and a card on the Plus tab with an Install button. "Not now" puts the card away until the next version. If Shelter may not show notifications, a window says it when you open Shelter.
- For this it asks GitHub about four times a day (after a failed try again an hour later) and when you open Shelter. It does not wake a sleeping phone for it. GitHub cannot send a message to the phone, so a new version can be some hours old when you hear of it.
- Shelter goes online for this, so it asks first: the first time you open 2.1.2 a window says what it does, with a button to leave it off. If you had switched the daily check on or off before, your choice stays and the window does not come. The switch is on the Updates page, now called "Tell me about new versions".
- The Updates page shows a version Shelter has already heard of at once, without "Check now".
- The question before an update says that Shelter closes and has to be opened again. It said that Shelter comes back by itself, which it did not.

Fixed
- The notification "Automatic freezing is on" came whenever a setting needed Shelter to keep running in the work profile, also when no app freezes by itself (issue 1). It now names the settings it is needed for, for example "Strict start for new apps". Two goals of the set-up guide, "An app I do not trust" and "Privacy", switch strict start on; the guide now shows that at once instead of in a folded section. For the settings of the Emergencies page the old text stays, so nobody who picks up the phone can tell that one of them is set.
- That notification goes away when the last app a setting was for is uninstalled, and when the mode used "During meetings" is deleted. On Android 13 and later, once swiped away, it no longer comes back each time Shelter is closed.
- "During meetings": switching it off, or deleting its mode, while a meeting runs no longer switches modes the next time you choose one there.
- What Shelter watches for in the work profile (apps left, new apps, limits) goes on without a gap when Shelter is closed. Before, Android had to start it again each time.
- Set-up guide: a step only counted as done when Shelter could see its setting, so a step you did not want held up the guide (issue 1). "Mark this step as done" ticks or skips it; under "Done" you can put it back. New: "No guide" (on my own, without steps and reminders) next to the goals.
- Health check: it no longer counts it as an error when Android closes one half of Shelter while the other is telling it something, or when the phone was offline while Shelter looked for a new version.
- With Shizuku running, one swipe to the left on the Personal tab could switch off Android's settings, Shizuku, or your phone, messages or home screen app. Shelter now leaves these on, also when a mode lists them among its personal apps.
- Battery limits, "Stop all work apps" and "Updates in Download" let Shizuku (and a computer with adb) into the work profile and left it open, also with "Copy apps with Shizuku" off. It is now closed again when they are done, and once when you first open 2.1.2. Macros that use `main.background`, `main.stopWorkApps` and the like need "Copy apps with Shizuku" switched on.
- "Auto Freeze when the screen locks" leaves the apps under "Keep alive" alone, and those set to "Never", as every other automatic freeze does.
- Working calculator: the secret code has at most 15 digits, as many as the calculator takes. A longer one could be set, but never be typed.
- Clean-up suggestions leave out keyboards: they are used every day without ever being opened, and were ticked for freezing.
- The two clocks for a time span ("Freeze at", "Unfreeze at") say which time they set. On the page Two accounts, the row about the missing notification access comes and goes at once.

Plus tab
- Three small round buttons in the corner of the top card: "Shelter Plus by Essam" (the version and where the code is), "Support Shelter Plus", and "Report a problem" (GitHub's form with the phone's model filled in, or the health check first). A long press says what a button is.

For automation apps
- `update_available` comes once for each new version, not on every check until you looked at it.
- `main.updateCheck` also answers `news`, the first lines of the release text.
- New command `plus.guide.goalStep`; `plus.guide.goalSet` knows the goal `none`, and `plus.guide.goal` answers `ticked`.

2.1.1: fixes from testing on Android 7 to 16
===

Tested on emulators with Android 7.0, 8.0, 10, 11, 12, 13, 14, 15 and 16, also as an update from 2.1.0 through the app's own update check, from 2.0.0 with many settings, and from 1.9.1-honor7. Not tested on a real phone yet.

Safety
- Shelter's lock asks again. While "Lock Shelter" is on, Shelter closes its screens when none was in front for a minute or when the screen goes off, so the next opening asks. Before, a Shelter left open showed everything again from the recent apps, even an hour later. While the lock is on, Shelter also stays out of screenshots and of the pictures in the recent apps.
- Opened from the recent apps with the lock on, Shelter asks instead of closing at once: Android took the question away while the switch to Shelter was still running. The question now waits until Shelter is in front, and comes back if Android takes it away.
- The lock also asks when Android tells Shelter late that the screen went off (Android 14 and later hold that news back while Shelter waits in the background). With usage access, Shelter reads it from Android's usage records and asks before anything shows. A file or certificate picked in a system screen Shelter opened is not used when the lock asks again.
- The minute without questions after you pass the lock holds on Android 14 and later only while Shelter kept running in the background, or, with usage access, while the screen stayed on. Otherwise the next opening, shortcut or tile asks again.
- Changing the theme or language, or split screen, with Shelter in front no longer asks again, and settings come back on the page that was open. On Android 9 and 10, time spent on Android's own PIN screen for one of Shelter's questions no longer closes Shelter; a question left unanswered and refused asks again before anything shows.
- The "Delete work profile" tile: its confirmation closes when you leave it, so the next tap asks again; it asks only once its screen is in front (Android 12 and 13 took a question put up earlier away, as if you had cancelled it); on Android 10 it no longer crashes Shelter after the PIN.
- Requests from other apps while "Let other apps control Shelter" is off are refused before any question. An automation command that needs the lock asks once and runs once, also when the phone is turned or the theme changes during the question; when Android takes the question away (the screen going off, for example), it asks again once the command is back in front, within a minute; and the app that sent it also gets an answer when you refuse or the question is lost. A command for the work profile no longer runs twice when the phone is turned just as it arrives.
- Android 10 and later: a lock question that vanishes without an answer (the system's own screens restarted under it) counts as taken away once Shelter's screen has been back in front for about 15 seconds. Shelter asks again, or closes the small screen that asked (a work-app shortcut, "More time"), instead of leaving an empty Shelter screen or an invisible one over the app below. On Android 10, a question asked right after Android's PIN screen closed is no longer cancelled by that PIN screen as it goes, which left a second PIN screen behind that answered nothing.
- Kids mode: a parent approving more time on the child's phone no longer opens Shelter for a minute after, also when the phone is turned or the theme changes during the approval, and no longer shows the intruder alerts meant for the owner: they wait for the owner's own unlock.
- Android 9: when no fingerprint is set up, the sensor cannot be used or after too many tries, Shelter's lock asks for the phone's PIN, pattern or password (Android 9's own prompt for apps takes only a fingerprint). Before, the lock, also switched on by a kids mode, kept you out of Shelter for good.
- Emergency events (the emergency code, the panic app, wrong unlocks, border and repair-shop mode, emergency reactions and wipes, the spyware alert), and the freezing they cause, go only to the apps you choose under "Who may receive answers and events", never to every app. The answers of plus.safety and main.safety too: every other app gets only "ok" and "hidden". If a macro of yours reacts to these events, choose its app there once after the update: with "Everyone", the default, they are not sent at all.
- "Hide apps and lock" hides every work app with an icon: also a built-in app copied into the work profile (before Android 13 it stayed visible) and the profile's own Contacts or Files.

Work profile
- After a restart with its own work PIN, Shelter says the work profile is locked and offers Unlock, which brings up Android's work PIN screen. Before, it said work mode was switched off and closed.
- When the work profile was removed in Android's settings, the set-up wizard opens at once instead of on the second try.
- Setting up the work profile no longer fails with "Can't set up device" on phones without the Play Store (Android 13 and later).
- Built-in apps you copy into the work profile (Clock, Calculator, the phone's own camera) count as work apps on Android 13 and later: on the Plus tab, in the app pickers, the widget and the work folders. Strict start and the template for new apps leave the ones copied before this version alone.
- Android Device Policy is back in the app pickers, as in 2.0.0: settings made for it then stay visible, and pressing OK no longer drops them unseen.
- Sharing between profiles, Clipboard: a new switch, "Samsung Keyboard: sync clipboard between profiles", shown where the Samsung Keyboard port is installed (not for a Samsung phone's own keyboard). That keyboard keeps a clipboard list in each profile; the switch gives it Android's permission to reach the other profile (`android.permission.INTERACT_ACROSS_USERS`) in both profiles, through Shizuku, so that builds made for it (the port's release v5 and later) delete a clip in both at once. Shelter only gives or takes away the permission and never touches the keyboard's clips. It is a strong permission, so Shelter says what it allows and asks first. The switch shows what Android says each time the page opens, and says what is missing: Shizuku not running, the keyboard not installed or frozen in one profile, a release of the port older than v5 (it would get the permission and do nothing with it), or "Copy apps with Shizuku" off. For automation apps: `main.keyboardClipSync` and `main.keyboardClipSyncSet`.

Older Android versions
- Android 12: timers and daily times run on the minute (exact alarms). Opening the Auto Freeze page just after a daily time no longer moves that day's run to the next day.
- Android 7 to 9: sending work notifications to the watch, copying work screenshots and its tile say they need Android 10 instead of switching on. Shelter's lock says it needs Android 9.
- Untrusted apps: switches for permissions newer than the phone say which Android they need.
- Notification access for work apps: Android's settings do not let you allow it by hand (on no version tested, 7 to 16), so Shelter says so and points to Shizuku, which can allow it.
- The Android 7 set-up notification uses the app's name.

Pages
- Shelter Plus is listed in Android's own "App languages" screen (Android 13 and later), to choose a language for it alone.
- Bedtime shows its times (it always said "Off"); "Skip tonight" also works for a bedtime after midnight.
- The set-up checklist ticks verification codes and notifications only when they can work, and "Second account" without WhatsApp leads to copying any app.
- Health check and Lock and pause show what changed when you come back to them; the "Notifications are off" card opens Android's notification settings.
- Search names pages the way the Plus tab does ("Apps", not "Apps and installing").
- The work apps widget shows a built-in app on the Auto Freeze list, and a change to the list at once.
- Turning the phone no longer empties the main screen for seconds or drops an open sub-page; the lists keep their place.
- Release notes in the update dialog show without their Markdown marks.

2.1.0: a simpler Plus tab, and much more on it
===

Tested on Android 16 emulators (debug and release build), also as an update from 2.0.0, which kept the work profile and the settings. Not tested on a real phone yet. Four new features can go online, each only when you use it: filter list downloads, encrypted DNS, the stalkerware list and the public-address lookup (see "Internet access" in the README). 2.1.0 declares five more permissions, each used only by the feature named: reading and writing contacts (chosen contacts copied into the work profile), writing the calendar (busy times), Do Not Disturb access and "Modify system settings" (modes that change the ringer, Do Not Disturb and brightness; the work notification sound).

What's new: a simpler Plus tab and simpler pages
- A tidier Plus tab. Six big cards hold what you use every day. The other features are small coloured rows in four groups that fold. Simple view now folds these groups instead of hiding cards, so every feature is at most one tap away, and shows the app lists with names only (no package names). A new install starts with it on. Once you choose a goal, the big cards become "For you". People who had Shelter before get a short note about the new look.
- Clearer names. Network is now "Internet and ads", Quarantine and privacy is "Untrusted apps", Automation is "Auto Freeze and rules", Apps and installing is "Apps" and Statistics and achievements is "Your stats". Clone is now copy ("Copy to the work profile", "Copy apps with Shizuku"), and Sync Work Screenshots is "Copy work screenshots". The tabs are now Personal, Work and Plus.
- Pages show the main settings first. A card on top says what the page is for and how things stand, with one main button. A missing permission shows as a row right under it. The rest of the page is listed under "More on this page" with its current state: tap a row to open that part. To see whole pages again, switch off "Fold long pages" in Look and feel.
- Long explanations are still there. "Learn more" on the top card and the (i) next to a section's title show them. Holding a row still shows its whole text.
- Choices show as big tiles with the current one marked. Anything that deletes or wipes asks in red first.
- Some pages have "Automate this page" in the menu: the page's commands for MacroDroid and Tasker, copied with a tap. Command names are no longer in the descriptions.
- First-run guide. After the work profile is set up, Shelter asks what it is for: a second account, an untrusted app, kids, work, privacy, or just looking. You then get a short checklist, and each step opens the one setting it needs. The Plus tab shows how far you are.
- Help has "Words Shelter uses": what words like freeze, pause and mode mean.
- Search finds the new texts too. A result inside a folded part of a page opens that part.
- Nothing was taken away: every setting, command and automation works as before.

New cards on the Plus tab
- Lock and pause: lock the work profile now, after some minutes without use, or when you leave the work apps (right away or after a while); a stronger work lock (no fingerprint or face, a minimum PIN strength on Android 12+, the PIN again every few hours); deep lock, which also locks the profile's storage; pausing the whole work profile with Shizuku, also every day at set times; a recovery code that sets a new work PIN if you forget it, with a "Forgot work PIN" shortcut; a fingerprint check; your own text for "blocked by your admin" messages.
- Emergencies: border and protest mode, a panic button and panic apps (Ripple), theft and seizure triggers (SIM taken out, airplane mode, USB data, wrong unlocks), an intruder alert, an emergency code for the calculator disguise, repair-shop mode, "hide again" for apps you just left, hiding Shelter's icon and opening it with a dial code, Shelter kept out of the recent apps, travel mode (pack the app list, rebuild after the trip), "If I don't unlock for days" and a cover name.
- Who can see in: a scam shield (screen sharing sees black, no installs from unknown sources, banking apps frozen on request), a check of which apps can see in from the personal side, a spyware and remote-access alert, a check against the public stalkerware list, a keyboard guard, a lock on new accessibility services, an AI shield, password and passkey choices, keeping work apps off the home network (Android 17), work contacts for search, caller ID and the car, a leak check and a safety plan.
- Life helpers: chosen personal contacts and busy times copied into the work profile, Quick Share from work apps through the personal side, help for bank and UPI apps that check the SIM, a driver set-up checklist, games that are in both profiles, a small-team kit to set up and to leave, a kids set-up, an assisted space for older relatives with a "Call my helper" button, and steps to make room when an employer's app needs the work profile.
- Power tools: rules that react to apps opening or closing, roaming, the country and the SIM, with conditions ("only if"); modes that change the ringer, Do Not Disturb, brightness and media volume, also when a schedule, a rule, a tile or another app switches the mode (with "Copy work screenshots" on); settings for work apps that offer them, also per mode; powers for other apps (delegation); work folders and shortcuts with their own name and colour on the home screen; NFC tags for work apps (a tag that a work app can open offers that app too, if it is not frozen; some phones never look into the work profile); sharing a mode, rule or folder as a code or QR code.
- Set-up guide: set up by goal, country and trip packs, an inspection tile, the work profile's own settings screens in one list, an Android 17 check on the Health page, an overnight test of whether the phone stops Shelter (Battery guide), a sharing keeper, a prefilled report about how an app behaves, and a page that shows what Shelter itself does online.

New on existing pages
- Notifications: replies from the watch and the car, people and words that get through muted apps, a notification digest at set times, an after-hours answer, a check of why a work app's calls may not ring (with fixes), a work notification sound and ringtone, work music controls in personal players.
- Internet and ads: More network controls with Wi-Fi-only work apps, extra filter lists (HaGeZi, OISD) with a weekly update, encrypted DNS, SafeSearch and YouTube restricted mode, apps allowed around a VPN's kill switch, Android's own network log (Android 12+, fetched as soon as Android has a new batch), and what work apps see of the network.
- Apps: App care, with an update window that wakes frozen apps for a while at a time you choose so the store can update them, hiding preinstalled extras, moving preinstalled apps into the work profile (Shizuku), keeping messengers alive, background and wake-lock limits (Shizuku), a template for new apps, fix-ups for the phone's own camera, gallery, browser and dialer apps, and "Do you need a copy?" before copying (also from the main app list).
- Focus and screen time: limits on how often an app opens per day, "Ask for more time" with your fingerprint or PIN, and limits and bedtime for personal apps (Shizuku).
- Two accounts: help for a second number, and for bank and UPI apps that check the SIM.
- Manage app: "Report how this app behaves".
- Prettier settings and pop-up windows: settings rows on rounded cards with switches, coloured icons, short descriptions (hold a row for the whole text) and titles that wrap; rounded pop-up windows with roomier lists; big tiles for starting a focus session and setting a daily limit.
- Settings search finds the settings of the new pages.
- Automation: every new feature has commands and events for MacroDroid, Tasker, Automate and adb, with one reference page per card in docs/automation.
- Automation: a new setting, "Who may receive answers and events": everyone (as before), or only the apps you choose. Answers to commands that can delete or expose data never go to everyone: only to the app that sent the command, or to the apps you chose.
- About: "Support Shelter Plus" lets you choose Ko-fi or Liberapay.

Fixes and safer defaults
- More automation commands ask for the app lock when they can wake apps later: lifting a daily limit (`plus.limit` with no minutes), giving a mode apps or a time of day (`plus.modePut`), setting the calendar mode, making or changing a switched-on rule that unfreezes apps or switches modes, and bringing back saved settings (`plus.import`, always: they can bring such rules and scheduled modes).
- More commands need "Allow commands that can delete or expose data": switching the ad filter off, switching the VPN's lockdown off (`on` is now required), setting the always-on VPN, letting a domain through the filter or taking a domain rule away (`plus.dnsRule` with anything but `block`), and exporting the Plus settings. An export sent by another app also leaves out the break-through list, a custom DNS address, the home country and each mode's app settings.
- Kids mode: changing or deleting modes, rules and the calendar mode, imports, app settings (also a mode's own) and adding a mode or rule from a code now need the owner, like leaving the kids mode; Shelter asks for the phone's lock and then makes the change, also when an automation app sends the command. Switching the ad filter off, loosening it, or changing the always-on VPN while it is on is refused to other apps during a kids mode; in Shelter (Internet and ads page, VPN chooser, filter log) the owner unlocks and makes the change. The filter no longer pauses in a kids mode while apps are cut off from the internet.
- Calendar mode: no switch while a kids mode is on; at the end of an event it only switches back if the event's mode is still on, and with no earlier mode it puts back only what the event changed instead of unfreezing the apps of every mode.
- Setting the always-on VPN again, or another VPN app, no longer forgets the apps allowed around its lockdown while lockdown stays on.
- "Send to work / personal profile" passes on only files the sharing app handed over itself, and the confirmation names them.
- "Hide work notification content on the lock screen" no longer clears the work profile's other lock-screen settings (such as "no fingerprint for work").
- Automation: PINs, codes, phone numbers, addresses and similar arguments stay text, so a leading 0 is kept. `setNetBlock` reads a mode sent as text and refuses values other than 0, 1 or 2 instead of switching the block off. Slow commands no longer swallow taps, and their answer arrives even if Android recreates Shelter's screen meanwhile.
- Settings backup: the work profile's team kit and the app lists of "Who can see in" (banking apps, disguised apps, apps that may still see work contacts) are kept, and put in place at once after a restore; recovery code check values, notification and chat logs, the public address, logs, caches and other momentary state are never exported or imported.
- With a language chosen for Shelter Plus alone (Android 13 and later), the names on the Work tab, the work profile's notification and the texts the work profile makes stay in that language after Shelter Plus is closed and opened again. Not tested on a phone yet.
- A new install starts with app lists that show names only, the set-up wizard no longer tells every phone about Android 7, and the Health check says "Not needed" for features that are off.
- The language chosen for Shelter Plus also reaches its other notifications (automatic freezing, screenshot sync, alarms, after a restart) and its home screen widgets, also while no Shelter screen is open.
- Leak check: "Freeze all" under "Work apps in the app drawer" freezes the apps that row counts, so the row clears. Both look only at apps that have an icon in the work profile, so a part of the system without an icon is never frozen this way. The work profile's own Play Store has an icon, so it is counted and frozen too.
- Your stats counts every freeze, unfreeze and copy: also from the Work and Personal tabs, shortcuts and the work apps widget, "Freeze my list", "Unfreeze all", the leak check, and the apps Auto Freeze freezes by itself.
- Work folders and the work apps widget also show copied apps that came with the phone, such as Chrome, Gmail or YouTube.
- The work apps widget keeps every name under its own icon when you freeze, unfreeze, copy or remove an app. Before, the names moved and the icons stayed where they were.
- After an update from 2.0.0, the Plus tab card "Auto Freeze and rules" and the page behind it say the same: with "Auto Freeze when the screen locks" on and apps on the list, both show how many apps freeze by themselves. The card shows no number while nothing sets the freezing off.
- Indonesian shows at last. Its texts were in a folder Android never reads (`values-id` instead of `values-in`), in the original Shelter and in 2.0.0 too, so Indonesian phones saw English.

2.0.0: the Plus tab
===

Tested on an Android 16 emulator (debug and release build). Not tested on a real phone yet. Shelter Plus now has an internet permission, used only by the update check and the ad filter, both off until you use them (see "Internet access" in the README).

A third tab, **Plus**, groups everything new by what you want to do. Search (the magnifier on the Plus tab, or in Settings) finds every setting.

Every day
- Modes: sets of work apps that switch together (work, weekend, kids...). By hand, from a Quick Settings tile or the widget, on a schedule, by a rule, by a `shelterplus://` link or an NFC tag. With Shizuku a mode can also switch personal apps. A kids mode locks Shelter, and only the owner can leave it.
- Focus and screen time: focus sessions, daily limits per app (apps pause when the limit is reached and come back the next day), bedtime, a calendar mode, a weekly report, a 10-second countdown before unfreezing chosen apps.
- Two accounts: a second copy of an app with a nickname, a "Copy" button for verification codes that arrive on the personal side (to paste into the second copy), a guide per app.
- Notifications: work notifications mirrored for your watch, muting work apps, a history, unread counts on the widget.

Protect
- Quarantine and privacy: profile-wide and per-app switches for camera, microphone, location, contacts and more; "strict start" for newly installed apps (handled as they are installed); internet only while the app is open; incognito apps whose data is wiped two minutes after you leave them; disposable apps that uninstall themselves; a tracker scan of the app's code; location removed from photos sent between the profiles.
- Network: a filter for ads and trackers in work apps (StevenBlack hosts list, about 80,000 domains, built in), a log of what work apps looked up with "always allow / always block", internet only at certain hours per app, and a VPN check. While apps are cut off from the internet they get a full block and the filter pauses (an option keeps filtering with a weaker, lookup-only block).

Apps, files and automation
- Rebuild the work profile from a list (Shelter's export or the Shelter Plus Switcher's list), offer new personal apps for the work profile, default apps for the work profile, updates of work apps found in Downloads, app details with install dates and trackers.
- File helpers: downloads of the work profile, a .nomedia switch, sharing straight to a chosen app in the other profile.
- Rules: when charging, on Wi-Fi, a Bluetooth device, headphones, a time or the screen turns on, switch a mode, freeze or unfreeze, start a focus session. Undo for automatic changes.
- A condition for MacroDroid and Tasker ("mode is Work", "a focus session is running").

You
- Light and dark themes (dark uses soft greys), wallpaper colours on Android 12+, grid or compact lists, swipe to freeze or open, greyed frozen apps, a simple view.
- The hatching egg when an app is unfrozen, seasonal greetings, sounds and haptics, a calculator disguise with a code, a decoy screen.
- Statistics and achievements.

Automation for every feature
- Every command of Shelter and Shelter Plus can be run by MacroDroid, Tasker, Automate or adb through one documented door (`net.typeblog.shelter.api.COMMAND`), and the answer comes back as a broadcast that automation apps can put into variables. Events tell them when the mode changes, a focus session starts or ends, apps are frozen or unfrozen, a limit is reached, an app is installed or an update is out.
- Safety: nothing works unless "Let other apps control Shelter" is on; commands that can delete or expose data need their own switch; waking apps asks for the app lock; leaving a kids mode needs the owner.
- Full reference with examples: docs/AUTOMATION.md; ready-made MacroDroid macros in docs/macros.

Help and settings
- Health check, help pages with recipes, a crash report you can choose to share.
- Updates: checks GitHub when you ask (or once a day if you switch it on) and installs the new version after Android's confirmation. Only an APK with the same package, the same signing key and a higher version is accepted.
- Settings export and import now include the Shelter Plus settings of both profiles.
- New artwork: app icon, disguise icon, Quick Settings and notification icons, hub cards, Pip the chick, medals and page pictures.
- Plus features translated into 12 languages.

Moving from the original Shelter
- New helper app, Shelter Plus Switcher: saves the list of your work apps, guides you through backing up and removing the original Shelter, and links to the release. Shelter Plus then rebuilds the work profile from the list.

Fixed along the way
- Large system font sizes no longer cut off the names in the app lists.
- Schedules keep their time of day across summer-time changes and are set again after a clock or time-zone change.

1.9.1-honor7: Shelter Plus
===

The fork is now called **Shelter Plus** (app name, About, plugin name). The package name stays `net.typeblog.shelter`, so it updates over earlier builds of this fork without touching the work profile.

First round of tests on the real phone (Honor Win2, MagicOS 11 / Android 17). Fixed:
- Network > "Data used by work apps" showed nothing: the system's data statistics also hold apps of the personal profile, and asking about those from inside the work profile failed.
- Network > "VPN right now" always said "no VPN": Shelter was not allowed to read the network state. It now declares ACCESS_NETWORK_STATE (reading the state only, Shelter still has no internet access).
- File Shuttle: deleting a folder that has anything in it did nothing (an upstream bug). Folders are now deleted with their contents.

1.9.1-honor6 (fork, first published with honor7)
===

Tested on an Android 16 emulator, debug and release build. Not tested on a real phone yet.

Freezing
- Freeze an app a set time after it was left (Automation), and a rule per app on its Manage page: follow the general settings, never freeze automatically, or its own delay. Needs "usage access" inside the work profile.
- "Keep only one copy" of synced screenshots is confirmed working.

Files between the profiles
- Sharing > "Personal apps may pick work files": the system file picker of a personal app shows the work profile's files under its Work tab.
- "Copy a personal folder into the work profile": once, with everything in it, to the same place in the work profile. Meant for an app's backup folder, so that its copy in the work profile can restore from it.
- "Personal folders synced into the work profile": new pictures and videos, the same way the existing sync works in the other direction. A folder can be synced both ways; files Shelter stored itself are not sent back.
- "Copy all work files to my personal storage" (Lock and security), also offered before the profile is deleted. They land in Download/Shelter rescue.
- File Shuttle sets itself up: in one tap with Shizuku, otherwise step by step, opening the exact settings screen and carrying on when you are back.

Automation
- Plugin for apps that speak the Locale plugin protocol (MacroDroid, Tasker): Shelter shows up among their plugin actions with pickers for the action, the app, the group and the time. Acting from the background needs "Display over other apps" for Shelter.
- Ready-made recipes.
- "Delete work profile" tile: one confirmation, and Shelter's own lock first if it is on. The phone has to be unlocked.

Other
- Choose which personal apps may read work notifications: all, none, or a list.
- "Set up my VPN in the work profile": clones the VPN app of the personal profile and makes it the always-on VPN.
- Storage used by the work profile, in total and per app.
- Shortcuts: "One shortcut per app" for a selection; Tools > "Home screen shortcuts" finds the ones the home screen lost and puts them back.
- With Shizuku, Shelter gives itself the special accesses it needs inside the work profile (usage access, all files, display over other apps) instead of sending you to Settings.
- The setup failure page says what it found on the phone (no work profile support, another profile in the way, an additional user).
- The "Installing" box steps aside while Android's own install prompt is on top.
- Fixed: after coming back from a system screen opened from a settings page (file picker, permission screen), the page had lost its connection to the work profile.

Notes
- Still not built: access to SD cards and USB sticks from the work profile (Android gives a profile owner no way), a fix for work app widgets on the home screen and for clones that refuse to uninstall (neither could be reproduced on the emulator), a tap-to-pay helper beyond the existing payment stub.

1.9.1-honor5 (fork, first published with honor7)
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

Changes of the Honor / MagicOS fork (https://github.com/essammubashir474/Shelter-Plus), based on upstream master after 1.9.1. Fixes by Essam.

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
