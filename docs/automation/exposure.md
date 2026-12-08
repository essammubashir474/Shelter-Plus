# Who can see in: automation commands

Commands of the **Who can see in** page (`plus/FeatExposure.java`). They work like every other Shelter Plus command (see [../AUTOMATION.md](../AUTOMATION.md)): send the activity intent `net.typeblog.shelter.api.COMMAND` to `net.typeblog.shelter/.ui.CommandActivity` with the extra `command`, and read the answer from the `net.typeblog.shelter.api.RESULT` broadcast.

- `plus.*` commands run in the **work profile**; `main.*` commands are answered by the **personal side** itself.
- **Access** says what has to be allowed in Shelter (Automation, section Other apps):
  - **normal**: "Let other apps control Shelter" is enough.
  - **delete/expose**: also needs "Allow commands that can delete or expose data".
  - Shelter looks at the arguments, not only at the command. Reading, and switching a protection **on**, is normal access. Switching a protection off, letting more apps see work data, changing a list, or anything Shelter cannot tell apart from that (a missing or unclear `on`, for example) needs delete/expose. Each command below says which values count. Send switches as `true` / `false` (`--ez`, or the text `true` / `false`): other spellings such as `1` or `yes` still work, but may count as delete/expose.
  - [`main.exposureCheckNow`](#mainexposurechecknow) is normal access, but it cannot silence the alert: a check from another app that posts no notification only looks and marks nothing as known.
- With **Who may receive answers and events** set to **Everyone** (the default; see [the guide](../AUTOMATION.md#who-receives-answers-and-events)), answers (`net.typeblog.shelter.api.RESULT`) and events (`net.typeblog.shelter.api.EVENT`) are broadcasts that other apps on the phone can receive as well, not only the app that asked. So nothing here names what the alert or the check for known spy apps found unless you allow that with [`main.exposureEvents`](#mainexposureevents): not the events, and not the answer of [`main.exposure`](#mainexposure). The other lists of `main.exposure` (accessibility services, keyboards…) are in every answer.
- Switches (`on`, `done`, `autofill`, the AI keys…) take `true` / `false` (also `1`/`0`, `yes`/`no`, `on`/`off`). A missing required switch is refused with *Missing argument: on (true or false)*; nothing is ever read as "false" by accident.
- Package lists may be a JSON array in `args`, a string array extra (`--esa`) or one text with commas.
- Lists of objects (for example the apps in `main.exposure`) are only in the result's `json` extra.

## At a glance

| Command | Side | What it does | Access |
|---|---|---|---|
| [`plus.exposure`](#plusexposure) | work | Everything the work profile lets through, and the state of every switch on the page | normal |
| [`plus.scamShield`](#plusscamshield) | work | Scam shield on or off | normal with `on=true`, else delete/expose |
| [`plus.bankingApps`](#plusbankingapps) | work | Read or set the list of banking apps | normal to read, delete/expose to change |
| [`plus.freezeBanking`](#plusfreezebanking) | work | Freeze the banking apps now | normal |
| [`plus.keyboards`](#pluskeyboards) | work | The keyboards of the work profile | normal |
| [`plus.keyboardGuard`](#pluskeyboardguard) | work | Only allowed keyboards in the work profile | normal with `on=true` and no `packages`, else delete/expose |
| [`plus.accessibilityLock`](#plusaccessibilitylock) | work | No new accessibility services on the whole phone | normal with `on=true` and no `packages`, else delete/expose |
| [`plus.aiShield`](#plusaishield) | work | Assistants, smart features, streaming and AI agents | normal when every key given is `true`, else delete/expose |
| [`plus.passwords`](#pluspasswords) | work | Password managers and passkey providers of the work profile | normal |
| [`plus.passwordPolicy`](#pluspasswordpolicy) | work | Autofill on or off, which passkey providers | normal with only `autofill=false`, else delete/expose |
| [`plus.localNetwork`](#pluslocalnetwork) | work | Keep work apps off the home network (Android 17) | normal with `on=true`, else delete/expose |
| [`plus.bluetoothContacts`](#plusbluetoothcontacts) | work | Work contacts for the car | normal with `on=false`, else delete/expose |
| [`plus.calendarHide`](#pluscalendarhide) | work | Hide the work calendar from personal apps | normal |
| [`plus.contactsApps`](#pluscontactsapps) | work | Android 14+: personal apps that may still see work contacts | normal to read or empty, delete/expose to name apps |
| [`plus.disguise`](#plusdisguise) | work | Work apps whose notifications only say "New message" | normal to read, delete/expose to change |
| [`main.exposure`](#mainexposure) | personal | Apps on the personal side that can see in | normal |
| [`main.exposureWatch`](#mainexposurewatch) | personal | Spyware and remote-access alert on or off | normal with `on=true`, else delete/expose |
| [`main.exposureCheckNow`](#mainexposurechecknow) | personal | Look for anything new now | normal |
| [`main.exposureEvents`](#mainexposureevents) | personal | Events and answers may name what was found, or not | normal with `on=false`, else delete/expose |
| [`main.stalkerwareCheck`](#mainstalkerwarecheck) | personal | "Check for known spy apps": fetch the public list and check every app | normal |
| [`main.leakCheck`](#mainleakcheck) | personal | Where Shelter gives itself away on the personal side | normal |
| [`main.safetyPlan`](#mainsafetyplan) | personal | The safety plan's state | normal |
| [`main.safetyStep`](#mainsafetystep) | personal | Tick a safety plan step off (or back) | normal |
| [`main.workContactsSearch`](#mainworkcontactssearch) | personal | Personal apps may search work contacts, or not | normal with `on=false`, else delete/expose |

None of these commands wakes (unfreezes) apps, so none asks for the app lock.

---

## Work profile

### `plus.exposure`

One report for the whole page: what the work profile lets through to the personal side, and the state of every switch.

**Arguments:** none.

**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `sdk` | whole number | Android API level. |
| `screenCaptureBlocked` | boolean | Screen sharing, recording and screenshots see black over work apps. |
| `listenersAll` | boolean | Every personal app with notification access may read work notifications. |
| `listenersAllowed` | text list | When `listenersAll` is false: the personal apps that still may. |
| `listenersBlocked` | boolean | Shelter's "Keep work notifications from personal apps" switch. |
| `widgets` | text list | Work apps whose widgets may be placed on the personal home screen. |
| `calendar` | text | `all`, `some` or `none`: personal apps that may show the work calendar. |
| `calendarPackages` | text list | When `some`: which. |
| `contactsSearch` | text | `all`, `some` or `none`: personal apps that may search work contacts (`some`: Android 14+, only the [exceptions](#pluscontactsapps)). |
| `contactsSearchBlocked` | boolean | Shelter's "Hide work contacts from personal apps" switch, as the work profile has it. |
| `contactsSearchApps` | text list | Android 14+: personal apps that may search work contacts anyway while the switch blocks. |
| `callerId` | text | `all`, `some` or `none`: personal apps that show names of work contacts on incoming calls. |
| `callerIdBlocked` | boolean | The "Show work names on incoming calls" switch is off. |
| `callerIdApps` | text list | Android 14+: personal apps that show work names on calls anyway while the switch is off. |
| `contactsAppsAvailable` | boolean | The two lists above can be used (Android 14+). |
| `disguiseApps` | text list | Work apps whose notifications are [disguised](#plusdisguise). |
| `notificationAccess` | boolean | Shelter has notification access in the work profile (needed for the disguise). |
| `disguiseCanPost` | boolean | Shelter may show notifications in the work profile (needed for the disguise). |
| `bluetoothContactsBlocked` | boolean | Car kits and other Bluetooth devices cannot read work contacts. |
| `connectedApps` | text list | Android 11+: apps the work profile allows to connect across profiles. |
| `keyboard`, `keyboardLabel` | text | The work profile's current keyboard (`""` if none). |
| `keyboardInternet`, `keyboardSystem` | boolean | It can reach the internet / it is part of the system. |
| `keyboardGuard` | boolean | The keyboard guard is on. |
| `accessibilityLock`, `accessibilityAllowed` | boolean, text list | The accessibility lock and the services it lets through. |
| `assistContentAvailable` / `assistContentBlocked` | boolean | See [`plus.aiShield`](#plusaishield); the same pair exists for `contentCapture`, `contentSuggestions`, `notificationStreaming`, `appStreaming` and `appFunctions`. |
| `autofillAvailable`, `autofillBlocked` | boolean | Autofill in the work profile. |
| `passkeysAvailable`, `passkeyMode`, `passkeyPackages` | boolean, text, text list | See [`plus.passwords`](#pluspasswords). |
| `scamShield` | boolean | The scam shield is on. |
| `bankingApps` | text list | The banking apps. |
| `unknownSourcesBlocked` | boolean | Installs from outside an app store are blocked in the work profile. |
| `contentProtection` | whole number | Android 15's scan for deceptive apps in the work profile: `-1` unknown, `0` left to the user, `1` off (Android's default for work profiles), `2` on. |
| `localNetworkAvailable`, `localNetwork`, `localNetworkDenied` | boolean, boolean, whole number | The local network switch: available (Android 17), on, apps refused so far. |
| `lockscreenHidden` | boolean | Work notification content is hidden on the lock screen. |
| `relay` | boolean | Shelter copies work notifications into the personal side. |
| `backup` | boolean | Android's backup of the work profile is on. |
| `clipboardBlocked` | boolean | Copying from work apps to personal apps is blocked. |
| `visibleApps`, `visiblePackages` | whole number, text list | The work apps that have an icon in the app drawer and are not frozen (they show in the app drawer and search): how many, and their package names. The work profile's own Play Store is one of them. An app without an icon is left out, as it shows nowhere. The keyboard in use is left out too, as freezing it would leave work apps without a keyboard. |
| `unifiedLock` | boolean | Android 9+: the work profile uses the phone's lock instead of its own. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.exposure
```

### `plus.scamShield`

Switch the scam shield on or off. On: work apps show black to screen sharing and recording (and screenshots of them are blocked), installs from outside an app store are blocked in the work profile, and, if asked, the accessibility lock is set and Android 15's scan for deceptive apps is allowed in the work profile. Off: undoes only what the shield itself switched on; switches you had set yourself stay.

The alarm for screen-sharing apps runs on the personal side: switch it on with [`main.exposureWatch`](#mainexposurewatch) `on=true shield=true`, and off again together with the shield with `on=false shield=true` (that switches the alert off only if the shield had switched it on). Shelter's page does both for you.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` on, `false` off. |
| `unknownSources` | boolean | no | Also block installs from outside an app store. Default `true`. |
| `accessibility` | boolean | no | Also set the [accessibility lock](#plusaccessibilitylock). Default `false`. |
| `keep` | package list | no | With `accessibility=true`: accessibility services to keep allowed besides the ones that are on now. |
| `contentProtection` | boolean | no | Android 15+: allow Android's scan for deceptive apps in the work profile (only does something where the phone offers it). Default `true`. |

**Returns:** `on`, `screenCaptureBlocked`, `unknownSourcesBlocked`, `accessibilityLock` (booleans), `contentProtection` (whole number, as in `plus.exposure`), `problems` (text list: parts that did not work; the shield is on anyway).
**Access:** normal with `on=true` (it only adds protection; `keep` only matters for an accessibility lock the shield sets where there was none). Anything else, `on=false` included, is delete/expose: it switches screen-capture protection off.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.scamShield --ez on true --ez accessibility false
```

### `plus.bankingApps`

Read or replace the list of banking apps (work apps that [`plus.freezeBanking`](#plusfreezebanking) freezes).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The new list (replaces the old one; an empty list clears it). Without it, the list is only read. |

**Returns:** `packages` (text list).
**Access:** normal without `packages` (only reading). With `packages` (any list, an empty one too) delete/expose: a new list could leave your bank out of `plus.freezeBanking`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.bankingApps --es packages com.example.bank,com.example.pay
```

### `plus.freezeBanking`

Freeze every banking app now, for example when a call from an unknown number starts.

**Arguments:** none.
**Returns:** `count` (whole number) and `packages` (text list): the apps that were frozen now. Refused with *No banking apps chosen yet.* if the list is empty. Sends `apps_frozen` (see the main guide).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.freezeBanking
```

### `plus.keyboards`

The keyboards installed in the work profile.

**Arguments:** none.
**Returns:** `packages`, `labels` (text lists, sorted by name) with, at the same positions, `system`, `enabled`, `internet` (boolean lists: part of the system, switched on in the work profile, can reach the internet); `guard` (boolean) and `allowed` (text list) for the keyboard guard; `keyboard`, `keyboardLabel`, `keyboardInternet`, `keyboardSystem` for the current keyboard.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keyboards
```

### `plus.keyboardGuard`

Only the keyboards you allow can be used inside the work profile. The phone's own (system) keyboards always can; Android does not let anyone block those. Android refuses the list while a keyboard that is switched on in the work profile is missing from it.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` sets the guard, `false` lifts it. |
| `packages` | package list | no | With `on=true`: the keyboards (besides the system's) that stay allowed. Without it: exactly the ones switched on now. An empty list allows only the system's keyboards. |

**Returns:** the same keys as [`plus.keyboards`](#pluskeyboards). When Android refuses: `ok=false`, an `error` naming the keyboards, and `mustAllow` (text list): the switched-on keyboards that were left out.
**Access:** normal with `on=true` and no `packages` (or an empty list): that allows only what is switched on now, or less. With keyboards named, or `on=false`, delete/expose: that may let other keyboards in.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keyboardGuard --ez on true --es packages org.example.offlinekeyboard
```

### `plus.accessibilityLock`

No new accessibility service can be switched on anywhere on the phone (the system's own still can). Set by the owner of a work profile, Android applies this to the personal side too. Services that are on now stay allowed: Android refuses the lock otherwise.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` sets the lock, `false` lifts it. |
| `packages` | package list | no | With `on=true`: apps that may still get accessibility later, besides the ones that are on now. |

**Returns:** `on` (boolean), `allowed` (text list). Refused with *Android refused the lock…* if a service that is on could not be named.
**Access:** normal with `on=true` and no `packages` (or an empty list). With apps named, or `on=false`, delete/expose: that lets more services in.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.accessibilityLock --ez on true
```

### `plus.aiShield`

Keep assistants, the system's smart features, streaming to nearby devices and AI agents away from work apps. Give at least one key; keys you leave out are not changed. `true` blocks, `false` hands the choice back to Android and the user. For the two streaming keys, `false` puts back Android's own default for a work profile: streaming only to a device signed in to the same work account.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `assistContent` | boolean | no | Android 15+: Circle to Search and assistants cannot read work screens (screenshots still work). |
| `contentCapture` | boolean | no | Android 10+: the system's on-device intelligence receives no content from work apps (this also stops Android's scam scan there). |
| `contentSuggestions` | boolean | no | Android 10+: no suggestions built from work screens. |
| `notificationStreaming` | boolean | no | Android 12+: work notifications are not streamed to a linked laptop or Chromebook. |
| `appStreaming` | boolean | no | Android 12+: work apps are not streamed to a linked laptop or Chromebook. |
| `appFunctions` | boolean | no | Android 16+: agents on the personal side cannot use the actions work apps offer to AI agents. |

**Returns:** `unavailable` (text list: keys this phone's Android does not have; they are skipped), and for each key `<key>Available` / `<key>Blocked` (booleans). If a change failed, `ok=false` with the failures in `error` (the state keys are still there).
**Access:** normal when every key you give is `true` (blocking only). One key that is `false` (or anything but `true`) makes it delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.aiShield --ez assistContent true --ez notificationStreaming true
```

### `plus.passwords`

Password managers and passkey providers installed in the work profile, and what is allowed.

**Arguments:** none.
**Returns:** `autofillPackages`, `autofillLabels` (text lists) and `autofillSystem` (boolean list): autofill services; Android 14+: `providerPackages`, `providerLabels`, `providerSystem`: credential (passkey) providers; `autofillAvailable`, `autofillBlocked`, `passkeysAvailable` (booleans); `passkeyMode` (text: `any`, `only` or `block`); `passkeyPackages` (text list: the providers named by the policy).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.passwords
```

### `plus.passwordPolicy`

Switch autofill in the work profile on or off, and choose which passkey and password providers may be used there. Give `autofill`, `mode` or both.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `autofill` | boolean | one of the two | Android 8+: `false` keeps every autofill service out of the work profile. |
| `mode` | text | one of the two | Android 14+: `any` (no limit), `only` (the listed providers and the phone's own), `block` (every provider except the listed ones). |
| `packages` | package list | with `mode=block` | The providers to allow (`only`) or block (`block`). `only` with no packages allows only the phone's own provider. |

**Returns:** the same keys as [`plus.passwords`](#pluspasswords). Refused with *Needs Android 14 or later* (or 8) when the phone is older.
**Access:** normal with only `autofill=false` (keeping autofill out). `autofill=true`, or any `mode`, is delete/expose: a mode can let more providers in than before.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.passwordPolicy --es mode only --es packages com.example.passwords
```

### `plus.localNetwork`

Android 17: refuse work apps the permission to find and talk to devices on the home network (cameras, TVs, printers). Applies to every app you put in the work profile that asks for Android 17's local network permission, and to apps installed or updated later. While this is on, Shelter's watcher runs in the work profile and hears of each install or update as it happens. Apps installed while the watcher was not running are caught up when Shelter starts in the work profile, and about every half hour while the screen is on (after a reboot every app is looked at once). The system's own apps, Google Play services and WebView are left alone: other apps need them to cast and to find nearby devices. Off gives back only what this switch took.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` refuses, `false` gives back. |

**Returns:** `on` (boolean), `denied` (whole number: apps refused). Refused with *Needs Android 17 or later* on older phones.
**Access:** normal with `on=true`; anything else, `on=false` included, is delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.localNetwork --ez on true
```

### `plus.bluetoothContacts`

Whether car kits and other Bluetooth devices may read work contacts.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: they may. `false`: they may not (Android's default for a work profile). |

**Returns:** `on` (boolean).
**Access:** normal with `on=false`; anything else, `on=true` included, is delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.bluetoothContacts --ez on false
```

### `plus.calendarHide`

Android 10+: no personal app may show events of the work calendar any more. (To allow single apps again, use `setCalendarAllowed` from the main guide.) If the sharing keeper of the Set-up guide page is on, it keeps this as your new choice instead of putting the old calendar sharing back.

**Arguments:** none.
**Returns:** nothing besides `ok`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.calendarHide
```

### `plus.contactsApps`

Android 14+: exceptions for single personal apps. Shelter's own switches for work contacts are all or nothing: "Hide work contacts from personal apps" ([`main.workContactsSearch`](#mainworkcontactssearch)) and "Show work names on incoming calls" (the policy `block_caller_id` of `setPolicy` in the main guide). While a switch blocks, the apps on its list here may still search work contacts, or still show work names on incoming calls. While a switch allows, its list does nothing. Pick the phone app for names on calls; the phone or messages app for searching.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `searchPackages` | package list | no | Personal apps that may search work contacts anyway. Replaces the list; an empty list clears it. |
| `callerIdPackages` | package list | no | Personal apps that may show work names on calls anyway. Replaces the list; an empty list clears it. |

Without arguments the lists are only read (and put back in place, should something have overwritten them).

How it stays in place: Shelter's core writes its all-or-nothing value again each time it opens in the work profile, and Shelter puts the lists back right after. When the names-on-calls switch is set anywhere (Shelter's pages, `setPolicy`, a team kit), also to the value it already has, Shelter puts the list back at once, in the same step. While a list is missing, the switch's own value applies, so the listed apps are blocked too: fewer apps see work contacts, never more.

Both lists, like the banking apps and the disguised apps, are part of the work side's backup ([`plus.export`](../AUTOMATION.md#plusexport) and [`plus.import`](../AUTOMATION.md#plusimport)). After an import they are put in place at once.

**Returns:** `contactsAppsAvailable`, `contactsSearch`, `contactsSearchBlocked`, `contactsSearchApps`, `callerId`, `callerIdBlocked`, `callerIdApps` (as in [`plus.exposure`](#plusexposure)). A list on Android 13 or older is refused with *Needs Android 14 or later*.
**Access:** normal without apps (reading, or emptying a list). With apps named, delete/expose: each of them may see work contacts.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.contactsApps --es callerIdPackages com.google.android.dialer
```

### `plus.disguise`

Work apps whose notifications only say "New message". For each notification of these apps, Shelter (in the work profile) posts a neutral copy, "New message" with no text, and then takes the original away. Tapping the copy opens the same place the original would have opened (or the app, if it had none). Each original has its own copy; when the app updates its notification, the copy is updated.

Nothing is lost. The copy is posted first, and the original is only taken away once Android shows the copy. Shelter looks for the copy for about two seconds; if it is not there by then, the original stays (if the copy comes later, you see both). The notification also stays as it came:

- without notification access for Shelter in the work profile (`notificationAccess`), or while Shelter may not show notifications there (`canPost`, also when you switched off one of its two channels "Disguised notifications");
- for notifications that cannot be swiped away (ongoing ones, music, apps running in the background), calls, alarms, maps, downloads, bubbles and full-screen alerts;
- for apps you muted, or put in the digest (Notifications page): those features handle them, and a message that breaks through or comes back from the digest shows as it came;
- while Shelter already shows 40 notifications in the work profile (Android drops new ones from an app that shows 50);
- for a group's summary while one of its messages could not be copied.

What changes for these apps:

- The copy has no reply or other buttons. The after-hours answer (Notifications page) still answers their chats.
- They are not copied to the personal side or the watch, not kept in the notification history, and not counted for the app on the widget.
- Android tells the app its notification was dismissed. A few apps take that as "read".
- The copy stays until you tap it or swipe it away, also if the app takes its own notification back (for example after you read the message in the app).
- Quiet notifications get a quiet copy (channel "Disguised notifications, quiet"); the others make a sound and may pop up. Do Not Disturb treats the copy as a notification from Shelter.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The work apps to disguise. Replaces the list; an empty list stops the disguise. Without it, the list is only read. |

**Returns:** `packages` (text list), `notificationAccess` (boolean), `canPost` (boolean).
**Access:** normal without `packages` (reading). With `packages` (any list) delete/expose: a new list can put the full text of an app's notifications back on the screen.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.disguise --es packages com.example.chat
```

---

## Personal side

### `main.exposure`

The apps on the personal side that can see into work apps.

**Arguments:** none.

**Returns:** lists of objects (in `json`): `accessibility` (accessibility services that are on), `listeners` (apps with notification access), `admins` (device admin apps), `keyboards` (keyboards that are switched on), `remote` (screen-sharing and remote-access apps that are installed: AnyDesk, TeamViewer QuickSupport and Host, RustDesk, AirDroid, Zoho Assist) and, only while [`main.exposureEvents`](#mainexposureevents) is on, `stalkerware` (installed apps found on the public spy app list by the last check). With **Who may receive answers and events** set to **Everyone**, the answer is a broadcast other apps can read too, and an app on that list must not learn that it was found. `stalkerwareCount` (whole number) is always there. Shelter's own page shows the list either way. Each object has:

| Key | Type | Meaning |
|---|---|---|
| `kind` | text | `accessibility`, `listener`, `admin`, `keyboard`, `remote` or `stalkerware`. |
| `package`, `label` | text | The app. |
| `system` | boolean | Part of the phone's system. |
| `visible` | boolean | Shelter may see the app at all (an app without any screen is hidden from other apps). |
| `noIcon` | boolean | It has no icon on the home screen. |
| `suspicious` | boolean | Not a system app, and no icon or hidden: how spyware hides. |
| `note` | text | Known spy apps only: the name on the list and how it matched (`package` or `certificate`). |

Also: `keyboard`, `keyboardLabel` (text), `keyboardInternet` (boolean): the personal keyboard; `watch` (boolean): the alert is on; `events` (boolean): events may name what was found (see [`main.exposureEvents`](#mainexposureevents)); `lastCheck`, `listUpdated` (times in ms, `0` = never); `listSize` (whole number: packages on the fetched list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposure
```

### `main.exposureWatch`

Switch the spyware and remote-access alert on or off. While it is on, Shelter looks within seconds of a change to accessibility services, notification access or keyboards, and every half hour for device admins and new apps, and posts a notification (channel "Safety alerts") for anything new that is not part of the system, a screen-sharing app, or an app on the spy app list (once the list was fetched). Tapping the notification opens the right settings screen; its "Open Shelter" button opens the Who can see in page. What is there when you switch it on counts as known. Sending `on=true` while the alert is already on loses nothing: anything new that was not reported yet is reported right away.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` on, `false` off. |
| `shield` | boolean | no | `true`: the call is the [scam shield](#plusscamshield)'s alarm. With `on=true` Shelter remembers that the shield switched the alert on (only if it was off). With `on=false` the alert is switched off only if the shield had switched it on; otherwise it stays on. Default `false`. |

**Returns:** `on` (boolean: whether the alert is on now).
**Access:** normal with `on=true`. Anything else, `on=false` included, is delete/expose: switching it off stops the alarms. On Android 13+ the notifications also need Shelter's notification permission on the personal side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureWatch --ez on true
```

### `main.exposureCheckNow`

Look now for anything new since the last time the alert (or Shelter's page) looked. From an automation app this answers at once with `started=true` and sends the event `exposure_checked` when done.

With a notification (`alert=true`, the default while the alert is on), the finds count as known afterwards, as with the alert's own checks. Without one (`alert=false`), the check only looks: nothing is marked as known, so the alert still reports the finds later. This way no other app can silence the alert.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `alert` | boolean | no | Post a notification for each new find. Default: only while the alert is on. |

**Returns:** `started` (boolean). The event `exposure_checked` carries `ok`, `error` (if the check failed) and `newCount` (whole number). Only while [`main.exposureEvents`](#mainexposureevents) is on does it also carry `labels` (text: the new apps, comma-joined) and `new` (list of objects as in `main.exposure`, in `json`). Without that, [`main.exposure`](#mainexposure) still lists the accessibility services, notification readers, admins, keyboards and remote-access apps, but not the stalkerware finds.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureCheckNow --ez alert true
```

### `main.exposureEvents`

Whether the events of this page, and the answer of [`main.exposure`](#mainexposure), may name what was found. With **Who may receive answers and events** set to **Everyone** (the default), events and answers are broadcasts that every app on the phone can receive, spyware included: an app the alert finds could learn that Shelter found it and warn whoever installed it. So this is off unless you switch it on.

- Off (the default): no `exposure_alert` events; `exposure_checked` and `stalkerware_checked` carry only counts; `main.exposure` has no `stalkerware` list (only `stalkerwareCount`).
- On: `exposure_alert` for each new find, the names and lists in `exposure_checked` and `stalkerware_checked` (see [Events](#events)), and the `stalkerware` list in `main.exposure`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: events and answers name the finds. `false`: they do not. |

**Returns:** `on` (boolean).
**Access:** normal with `on=false`. Anything else, `on=true` included, is delete/expose: it exposes what the alert finds to every app.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureEvents --ez on false
```

### `main.stalkerwareCheck`

"Check for known spy apps" on the page (the command keeps the list's own word, stalkerware). Download the public list of spy apps of the Echap association from github.com (`AssoEchap/stalkerware-indicators`, file `ioc.yaml`) and compare it with every app on the personal side, by package name and by signing certificate. Nothing about the phone is sent. The list is kept, so the alert can use it later offline. This is the only command of the group that uses the internet, and only when called.

**Arguments:** none.
**Returns:** `started=true` at once. The event `stalkerware_checked` follows with `ok`, `error` (if the list could not be fetched), `listSize` (whole number) and `count` (whole number: matches). Only while [`main.exposureEvents`](#mainexposureevents) is on does it also carry `labels` (text: the matching apps, comma-joined) and `matches` (list of objects as in `main.exposure`, in `json`); the same switch puts them in the `stalkerware` list of [`main.exposure`](#mainexposure). Without it, Shelter's page shows them.

This command answers at once and reports through the event on purpose: an answer is a broadcast like an event, and so carries no names either.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.stalkerwareCheck
```

### `main.leakCheck`

Where Shelter gives itself away on the personal side. (The work half is in [`plus.exposure`](#plusexposure): `lockscreenHidden`, `relay`, `visibleApps`, `calendar`, `callerIdBlocked`, `contactsSearch`.)

**Arguments:** none.
**Returns:** `disguised` (boolean: Shelter's icon is disguised), `shelterLocked` (boolean: Shelter asks for the unlock), `widgets` (whole number: Shelter widgets on the home screen), `shortcuts` (whole number: Shelter's pinned shortcuts), `screenshotSync` (boolean: work screenshots are copied to the personal gallery), `notifications` (boolean: Shelter may post notifications), `contactsSearchBlocked` (boolean: the "Hide work contacts from personal apps" setting).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.leakCheck
```

### `main.safetyPlan`

The safety plan's state on the personal side.

**Arguments:** none.
**Returns:** everything [`main.leakCheck`](#mainleakcheck) returns, and `steps` (text list: the steps only you can tick off: `accounts`, `cloud`, `location`, `support`, `hide`), `done` (text list: the ones ticked off), `watching` (whole number: apps outside the system that can see in from the personal side), `watch` (boolean: the alert is on). The steps Shelter checks itself come from [`plus.exposure`](#plusexposure) (`unifiedLock`, `lockscreenHidden`, `listenersBlocked`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.safetyPlan
```

### `main.safetyStep`

Tick a step of the safety plan off, or back.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `step` | text | yes | `accounts`, `cloud`, `location`, `support` or `hide`. |
| `done` | boolean | yes | `true` done, `false` not yet. |

**Returns:** `done` (text list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.safetyStep --es step accounts --ez done true
```

### `main.workContactsSearch`

Whether personal apps (the dialer, messages) may search contacts stored in the work profile. This is Shelter's "Hide work contacts from personal apps" setting. It is applied in the work profile right away, by Shelter's screens and by this command alike: Shelter opens itself in the work profile for a moment to do it. If the work profile is paused, Android may first ask whether to switch work apps on.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: they may. `false`: they may not (except the apps on the list of [`plus.contactsApps`](#pluscontactsapps), Android 14+). |

**Returns:** `on` (boolean).
**Access:** normal with `on=false`. Anything else, `on=true` included, is delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.workContactsSearch --ez on false
```

---

## Events

Sent as `net.typeblog.shelter.api.EVENT` broadcasts while "Let other apps control Shelter" and "Tell automation apps what happens" are on. All three start on the personal side, so they do **not** need the link (Copy work screenshots).

With **Who may receive answers and events** set to **Everyone** (the default), these broadcasts reach every app on the phone that listens for them, not only your automation app. That is why the names of finds are only sent while [`main.exposureEvents`](#mainexposureevents) is on (it is off by default; Shelter's page has the same switch, "Tell automation apps what was found").

Since 2.1.1 `exposure_alert` is **never sent to everyone**, whatever `main.exposureEvents` says: it goes only to the apps chosen under **Only the apps I choose**, and with **Everyone** it is not sent (the app it names could be listening). `exposure_checked` and `stalkerware_checked` answer a check an automation app asked for, and follow the usual rules.

The work-profile parts of this page ([`plus.disguise`](#plusdisguise), the [contacts exceptions](#pluscontactsapps), the [local network switch](#pluslocalnetwork)) send no events.

| `event` | When | Extras |
|---|---|---|
| `exposure_alert` | Only while `main.exposureEvents` is on: the alert ([`main.exposureWatch`](#mainexposurewatch)) found something new; one event per find, together with its notification. Also sent by `main.exposureCheckNow` with `alert=true`. | `kind` (text: `accessibility`, `listener`, `admin`, `keyboard`, `remote` or `stalkerware`), `package`, `label` (text), `suspicious` (boolean) |
| `exposure_checked` | A `main.exposureCheckNow` sent by an automation app finished. | `ok`, `error`, `newCount`; while `main.exposureEvents` is on also `labels`, and `new` in `json` |
| `stalkerware_checked` | A `main.stalkerwareCheck` sent by an automation app finished. | `ok`, `error`, `listSize`, `count`; while `main.exposureEvents` is on also `labels`, and `matches` in `json` |

## Recipe: a scam call

MacroDroid: trigger **Incoming call** from a number not in your contacts → action **Send intent** (activity) `net.typeblog.shelter.api.COMMAND`, package `net.typeblog.shelter`, class `net.typeblog.shelter.ui.CommandActivity`, extra `command` = `plus.freezeBanking`. Your banking apps stay frozen until you open them through Shelter.
