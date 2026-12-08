# Emergencies commands (FeatSafety)

Shelter Plus, **Emergencies** (formerly "Safety", hence the command names `plus.safety…`): for the moments the phone is in someone else's hands. Border and protest mode, the panic button, theft and seizure triggers, the intruder alert, the emergency code, repair-shop mode, hiding again, the dial code, travel mode, "If I don't unlock for days" and the cover name.

Everything here is reached the same way as the rest of the automation API (see [../AUTOMATION.md](../AUTOMATION.md)): an activity intent `net.typeblog.shelter.api.COMMAND` to `net.typeblog.shelter/.ui.CommandActivity` with the extra `command`, answered by the broadcast `net.typeblog.shelter.api.RESULT`. Commands without a `main.` prefix run in the work profile; `main.` commands are answered by the personal side.

Access levels, as in the main guide:

- **normal**: needs "Let other apps control Shelter".
- **delete/expose**: also needs "Allow commands that can delete or expose data". In this group that covers every request that can switch a protection off or narrow it (which apps an emergency hides, the triggers, the intruder alert, "hide again"), end a protective mode (border mode, repair-shop mode, an emergency's hiding), make a hidden Shelter visible again, delete or replace data, or hand out what a passphrase protects (`main.travelOpen`). Shelter looks at the arguments too: switching something on stays normal, switching it off needs this. So `plus.intruder`, `main.intruder`, `main.dialCode`, `main.hideIcon` and `main.recents` are normal with `on=true` and delete/expose otherwise; `plus.theft` is normal when it only switches triggers on; `plus.safetyApps` is normal with an empty list (every app); `main.travelPack` is normal unless `replace=true`. A missing or unclear value counts as the delete/expose case. Starting a protection (`plus.panic`, `plus.borderStart`, `plus.repairStart`) and the cover name stay normal.
- **app lock**: wakes work apps, so it shows the phone's unlock prompt first if "Lock work apps opened through Shelter" is on.

Notes on arguments:

- Codes, passphrases and packed files (`code`, `passphrase`, `pack`) are taken exactly as the automation app sent them, as text: `--es code 0911` or `--es args '{"code":"0911"}'` both keep the leading zero. Sent as a number (`--ei`, or a JSON number) they are refused, because a number cannot keep leading zeros. `level`, `reason`, `response`, `plus` and `policies` also always stay text.
- Switches (`on`, and the others marked boolean) accept `true`/`false`, `1`/`0`, `yes`/`no`.

## At a glance

| Command | What it does | Access |
|---|---|---|
| [`plus.safety`](#plussafety) | Everything about Emergencies in the work profile | normal |
| [`plus.safetyApps`](#plussafetyapps) | Which apps an emergency hides | normal with an empty list (every app), else delete/expose |
| [`plus.safetyRestore`](#plussafetyrestore) | Unfreeze what an emergency hid | delete/expose, app lock |
| [`plus.panic`](#pluspanic) | Hide the apps and lock now | normal |
| [`plus.borderStart`](#plusborderstart) | Start border and protest mode | normal |
| [`plus.borderEnd`](#plusborderend) | End border mode, put everything back | delete/expose, app lock |
| [`plus.repairStart`](#plusrepairstart) | Start repair-shop mode | normal |
| [`plus.repairEnd`](#plusrepairend) | End repair-shop mode | delete/expose, app lock |
| [`plus.theft`](#plustheft) | Theft and seizure triggers | normal when it only switches triggers on, else delete/expose |
| [`plus.deadman`](#plusdeadman) | "If I don't unlock for days" | delete/expose |
| [`plus.intruder`](#plusintruder) | Note wrong unlocks of the work lock / phone | normal with `on=true`, else delete/expose |
| [`plus.intruderClear`](#plusintruderclear) | Forget the noted wrong unlocks | delete/expose |
| [`plus.coverName`](#pluscovername) | The organisation name Android shows | normal |
| [`plus.hideAgain`](#plushideagain) | Apps frozen right after they are left | delete/expose |
| [`main.safety`](#mainsafety) | Everything about Emergencies on the personal side | normal |
| [`main.intruder`](#mainintruder) | Note failed attempts at Shelter's lock and calculator | normal with `on=true`, else delete/expose |
| [`main.intruderClear`](#mainintruderclear) | Forget them | delete/expose |
| [`main.duress`](#mainduress) | Emergency code of the calculator | delete/expose |
| [`main.dialCode`](#maindialcode) | Open Shelter by dialling `*#*#7435837#*#*` | normal with `on=true`, else delete/expose |
| [`main.hideIcon`](#mainhideicon) | Hide Shelter's icon | normal with `on=true`, else delete/expose |
| [`main.recents`](#mainrecents) | Keep Shelter out of the recent apps | normal with `on=true`, else delete/expose |
| [`main.panicResponse`](#mainpanicresponse) | What a connected panic app's signal does | delete/expose |
| [`main.travelPack`](#maintravelpack) | Travel mode: pack the app list and settings | normal; delete/expose with `replace=true` |
| [`main.travelOpen`](#maintravelopen) | Travel mode: open the packed file | delete/expose |
| [`main.travelDelete`](#maintraveldelete) | Travel mode: delete the packed file | delete/expose |

---

## Work profile

#### `plus.safety`

Everything the Emergencies page knows in the work profile.

No arguments.

**Returns:**
`protectedApps` (package list: the apps an emergency hides; empty = all), `allApps` (boolean),
`border` (boolean), `borderSince` (time),
`repair` (boolean), `repairSince` (time),
`frozenBySafety` (package list: apps hidden by an emergency and not yet brought back), `reaction` (text: what triggered the last emergency: `panic`, `duress`, `panicapp`, `sim`, `airplane`, `usb`, `unlocks`, `deadman`, or the reason given to `plus.panic`), `reactionTime` (time),
`theftSim`, `theftAirplane`, `theftUsb` (boolean), `theftUnlocks` (whole number, 0 = off),
`deadmanDays` (whole number, 0 = off), `deadmanWipe` (boolean), `lastSeen` (time of the last unlock Shelter noticed),
`intruder` (boolean), `intruders` (text: a JSON array of `{"t": time, "src": "unlock", "n": count}`),
`coverName` (text), `hideAgain` (package list), `usageAccess` (boolean: Shelter has usage access in the work profile),
`separateLock` (boolean: the work profile has its own lock; Android 9+ only), `coldLock` (boolean: Android 8+, the lock can drop the storage key: a deep lock).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.safety
```

#### `plus.safetyApps`

Choose which apps the emergency responses (panic, emergency code, theft triggers, border mode, repair-shop mode, "If I don't unlock for days") freeze.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps. An empty list means every app you put into the work profile (except the keyboard in use). |

**Returns:** nothing extra.
**Access:** normal with an empty list (every app, the most an emergency can hide); delete/expose with any other list (a list of unrelated apps would make every emergency response hide nothing).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.safetyApps --es packages com.example.bank,org.thoughtcrime.securesms
```

#### `plus.safetyRestore`

Unfreeze the apps an emergency response froze (panic, emergency code, a theft trigger, "If I don't unlock for days"), and forget the emergency. Apps that were already frozen before are left frozen.

No arguments.

**Returns:** `count` (whole number): apps unfrozen.
**Access:** delete/expose (undoes an emergency's hiding), app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.safetyRestore
```

#### `plus.panic`

The panic button: freeze the apps chosen with `plus.safetyApps` and lock the work profile. On Android 8 and later the lock also drops the key to the profile's storage (a deep lock): its data stays encrypted until the PIN is typed, a fingerprint is not enough. With one lock for the phone and the work profile, this locks the whole phone. Never deletes anything (use `wipeProfile` for that).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `level` | text | no | `freeze` (default): hide the apps and lock. `lock`: only lock. |
| `reason` | text | no | Shown in the notice after the next unlock and in the `safety_reaction` event. Default `panic`. With `duress`, and one lock for the phone and the work profile (or before Android 9, where Shelter cannot tell), the lock waits until the screen next goes off, so that the screen does not go dark in front of anyone; the apps are hidden at once. |

**Returns:** `count` (whole number): apps frozen.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.panic --es level freeze
```

#### `plus.borderStart`

Border and protest mode. In one step: fingerprint, face, iris and Smart Lock off for the phone's lock screen and for the work profile's own lock; the PIN is needed again after one minute without use and at least every hour; work notifications on the lock screen without their content (Shelter's "Hide work notification content on the lock screen" switch); the chosen apps frozen; the work profile deep-locked. Everything it changes is put back by `plus.borderEnd`. Doing nothing if border mode is already on.

The work profile's own two lock times (one minute, one hour) are handed to the [Lock and pause](lock.md) settings, which keep them on top of their own until border mode ends, so the two never undo each other's changes. They apply while the work profile has a lock of its own, and on Android 7 and 8 (where Shelter cannot tell) whenever a PIN, pattern or password guards the work profile. The phone's own lock times are set by border mode itself and put back when it ends. Setting them makes Android switch off the developer option "Stay awake" (screen on while charging); Shelter cannot switch it back on, so turn it on again yourself after border mode if you use it. While border mode is on, Shelter puts its fingerprint block back whenever another switch has taken it away (each time Shelter's work side applies its policies, when the screen goes off, and every few hours).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `freeze` | boolean | no | Freeze the chosen apps. Default `true`. |
| `lock` | boolean | no | Lock the work profile (or the phone) a moment later. Default `true`. |

**Returns:** `count` (whole number): apps frozen; `failed` (text list, as an extra joined with commas: parts this phone refused, of `phoneBiometrics`, `notifications`, `workBiometrics`, `timeToLock` (the work profile's or the phone's), `strongAuth` (the phone's)); `already` (boolean) if it was on.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.borderStart
```

#### `plus.borderEnd`

End border mode: biometrics, Smart Lock, the phone's lock times and the notification switch go back to how they were, the work profile's lock times follow the [Lock and pause](lock.md) settings again, and the apps border mode froze are unfrozen. If the Lock and pause page's "No fingerprint or face for work" is on (also when it was switched on during border mode), it is back at once.

No arguments.

**Returns:** `count` (whole number): apps unfrozen; `wasOff` (boolean) if border mode was not on.
**Access:** delete/expose (switches protections off), app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.borderEnd
```

#### `plus.repairStart`

Repair-shop mode: freeze the chosen apps and deep-lock the work profile. (Hiding Shelter's icon as well is `main.hideIcon`, which Shelter's page does together with this one.)

No arguments.

**Returns:** `count` (whole number): apps frozen; `already` (boolean) if it was on.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.repairStart
```

#### `plus.repairEnd`

End repair-shop mode: unfreeze the apps it froze.

No arguments.

**Returns:** `count` (whole number): apps unfrozen.
**Access:** delete/expose (ends a protective mode), app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.repairEnd
```

#### `plus.theft`

Theft and seizure triggers. Each one, when it fires, freezes the chosen apps and deep-locks the work profile, once until the next unlock, and tells you after the next unlock. SIM, airplane mode and computer only count while the phone's lock screen is up. They need Shelter's background helper in the work profile, which Shelter starts by itself while any of them is on (for wrong unlocks it notices unlocks by fingerprint or face, which start the count again, and a right work PIN, which Android does not report to Shelter: the helper sees the work profile open again within about a minute while the screen is on).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `sim` | boolean | one of these | A SIM card is removed, or replaced by one of another network. |
| `airplane` | boolean | one of these | Airplane mode is switched on. |
| `usb` | boolean | one of these | A computer (a USB host) is connected. A wall charger does not count. |
| `unlocks` | whole number | one of these | After this many wrong PINs, patterns or passwords in a row (work lock, or the phone's lock when both share one). Any unlock in between, or an hour without wrong tries, starts the count again. 0 = off, at most 50. |

**Returns:** nothing extra.
**Access:** normal when every trigger it names is switched on (`sim`, `airplane`, `usb` = `true`) and `unlocks` is left out; delete/expose otherwise (switching a trigger off, or any number of wrong unlocks, which may be higher than the one before).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.theft --ez sim true --ez airplane true --ei unlocks 5
```

#### `plus.deadman`

"If I don't unlock for days" (formerly the dead-man's switch): if the phone is not unlocked for this many days, hide the apps and lock, or delete the work profile. Shelter warns with a notification a day before and acts only once that warning has been up for at least 12 hours. Unlocking the phone or opening Shelter's Emergencies page resets the count; so does this command.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | whole number | yes | 0 = off, or 2 to 365 (the warning comes a day ahead). |
| `wipe` | boolean | no | `true`: delete the work profile. `false`: hide the apps and lock. Unchanged if left out (default `false`). |

**Returns:** nothing extra.
**Access:** delete/expose, whatever the arguments (it can delete the profile, and every call starts the count again).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.deadman --ei days 7 --ez wipe false
```

#### `plus.intruder`

Note wrong PINs, patterns and passwords entered for the work profile's lock (or for the phone's lock, when both share one). You are told after the next unlock; the event `intruder` is sent at once.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** nothing extra.
**Access:** normal with `on=true`; delete/expose otherwise (switches it off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.intruder --ez on true
```

#### `plus.intruderClear`

Forget the wrong unlocks noted in the work profile.

No arguments. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.intruderClear
```

#### `plus.coverName`

The organisation Android names as the manager of the work profile ("managed by …" in its settings), so the profile reads as an ordinary work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | yes | At most 60 characters. Empty removes it. |

**Returns:** nothing extra.
**Access:** normal.

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.coverName --es name "Northwind Logistics"'
```

#### `plus.hideAgain`

These apps are frozen a few seconds after you leave them or switch the screen off. Uses Auto Freeze's own per-app rule "freeze right after leaving"; apps taken off the list go back to the default rule (if their rule was still "right after leaving"). Needs usage access for Shelter in the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The whole list (replaces the previous one). Empty = none. |

**Returns:** `usageAccess` (boolean): if `false`, give Shelter usage access in the work profile, or nothing happens.
**Access:** delete/expose (a shorter list switches "hide again" off for the apps left out).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.hideAgain --es packages com.example.bank
```

---

## Personal side

#### `main.safety`

Everything the Emergencies page keeps on the personal side.

No arguments.

**Returns:** `intruder` (boolean), `intruders` (text: JSON array of `{"t": time, "src": "lock" | "calc", "n": count}`), `calculatorCode` (boolean: the calculator disguise has a code), `duressSet` (boolean), `duressWipe` (boolean), `dialCode` (boolean), `dialNumber` (text: `*#*#7435837#*#*`), `dialTested` (boolean: the code has opened Shelter on this phone at least once), `iconHidden` (boolean), `recents` (boolean), `panicApp` (text: package of the connected panic app, or empty), `panicResponse` (text: `lock`, `freeze` or `wipe`), `travel` (boolean: a packed file exists), `travelTime` (time), `travelApps` (whole number).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.safety
```

#### `main.intruder`

Note failed attempts at Shelter's own lock (fingerprints or faces it did not know, then giving up, or a lockout) and guesses at the calculator's code (a number of 3 or more digits typed and "=" with nothing to calculate). The owner is told the next time Shelter is opened with the right lock or code. Shelter takes no photos.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** nothing extra.
**Access:** normal with `on=true`; delete/expose otherwise (switches it off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.intruder --ez on true
```

#### `main.intruderClear`

Forget the failed attempts noted on the personal side.

No arguments. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.intruderClear
```

#### `main.duress`

The emergency code of the calculator disguise (called the duress code in older versions, hence the command's name and the `duress…` fields). Typed (digit by digit, not worked out by a calculation) with "=" instead of the real code, the calculator simply shows the number, while the work profile hides the chosen apps and locks (or is deleted). With one lock for the phone and the work profile, locking would turn the whole screen off at once, so the work profile is deep-locked the next time the screen goes off instead (see `plus.panic`). Needs the calculator's own code to be set.

It works while the work profile is running and its storage unlocked (after the first unlock since a restart); a paused or storage-locked profile is left alone. A closed work lock is fine: Shelter answers through an activity that Android starts without asking for the work PIN first (on the Android versions that allow this for activities shown over the lock screen), so no PIN screen appears. If that way into the work profile is not open at the moment (Shelter opens it again right after its work side applies its policies, and when its work side starts), the response goes Shelter's usual way only if the work profile has no lock of its own; otherwise nothing is done, so that nothing shows.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `code` | text | yes, unless `wipe` is given | 3 to 15 digits, different from the calculator's code. Empty removes it. Must be sent as text (`--es`, or a JSON string in `args`); leading zeros are kept. |
| `wipe` | boolean | no | `true`: delete the work profile instead of hiding the apps. |

**Returns:** nothing extra. Errors if the calculator has no code, the code is not 3 to 15 digits, it equals the calculator's code, or it was sent as a number.
**Access:** delete/expose, whatever the arguments (a new code replaces the one the owner knows; `wipe=true` deletes the profile).

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.duress --es code 0911 --ez wipe false'
```

#### `main.dialCode`

Dialling `*#*#7435837#*#*` ("SHELTER" on the keypad) in the phone app opens Shelter. Switching it off also brings back a hidden icon. Some phone makers' dialers do not pass such codes on; on Android 10 and later Shelter may show a notification to tap instead of opening straight away (unless it may appear on top of other apps).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** nothing extra.
**Access:** normal with `on=true`; delete/expose otherwise (`on=false` shows a hidden Shelter again).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.dialCode --ez on true
```

#### `main.hideIcon`

Hide Shelter's icon and its disguise from the app drawer. Refused until the dial code is on and has opened Shelter once on this phone, because it is the way back. Installing the same version of Shelter over itself also brings the icon back; a newer version keeps it hidden.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `false` shows the icon (or the disguise in use before) again. |

**Returns:** nothing extra.
**Access:** normal with `on=true`; delete/expose otherwise (`on=false` shows a hidden Shelter again).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.hideIcon --ez on false
```

#### `main.recents`

Keep Shelter's screens (and the calculator disguise) out of the list of recent apps.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** nothing extra.
**Access:** normal with `on=true`; delete/expose otherwise (`on=false` puts Shelter back into the recent apps).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.recents --ez on true
```

#### `main.panicResponse`

What happens when the connected panic app (PanicKit: Ripple, PanicButton and others) sends its signal. Connecting itself is done by the panic app, which asks the user on screen; only the connected app is obeyed.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `response` | text | yes, unless `disconnect` is given | `lock`, `freeze` (hide the apps and lock; the default) or `wipe` (delete the work profile). |
| `disconnect` | boolean | no | `true`: forget the connected panic app. |

**Returns:** nothing extra.
**Access:** delete/expose, whatever the arguments (it can disconnect the panic app, or make its signal delete the profile).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.panicResponse --es response freeze
```

#### `main.travelPack`

Travel mode, step 1: pack the list of work apps and Shelter's settings for the work profile into a file protected by a passphrase (AES-256-GCM, key from PBKDF2), kept inside Shelter on the personal side. App data, accounts and files are not packed. Shelter's page fills the arguments from `plus.listApps`, `plus.export` and `getPolicies`; an automation app can do the same. Deriving the key takes a moment (a few seconds on slow phones): Shelter does it in the background and sends the answer when it is done; the screen stays usable meanwhile.

An earlier packed file is only replaced with `replace=true`: it may be the only record of a work profile that has already been deleted.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `passphrase` | text | yes | At least 8 characters. Must be sent as text. |
| `packages` | package list | yes | The work apps (`packages` of `plus.listApps`). |
| `labels` | text list | no | Their names, in the same order (`labels` of `plus.listApps`). |
| `plus` | text | no | The `json` of `plus.export`. Shelter's own page packs every setting, the private ones included. Sent by an automation app, `plus.export` needs "delete or expose data" and leaves out a few private settings (the break-through list, a custom DNS address, the home country, each mode's app settings), so a file packed this way does not bring those back. |
| `policies` | text | no | A JSON object of policy switches (`policies` of `getPolicies`). |
| `replace` | boolean | no | `true`: replace a packed file that exists already. Without it that is an error. |

**Returns:** `count` (whole number): apps packed; `pack` (text: the packed file in Base64, for a copy elsewhere). Error if a packed file exists and `replace` is not `true`.
**Access:** normal; delete/expose with `replace=true` (it replaces the packed file).

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.travelPack --es args "{\"passphrase\":\"correct horse battery\",\"packages\":[\"org.example.chat\"]}"'
```

#### `main.travelOpen`

Travel mode, step 3: open the packed file. Shelter's page then restores the settings (`plus.import`, `setPolicy`), copies the apps it can from the personal profile, lists the rest and shows which apps to sign in to again. While a kids mode is on in the new work profile, `plus.import` needs the owner: the page asks for the phone's lock first, and stops before changing anything if it is not given. Like `main.travelPack`, the key is derived in the background.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `passphrase` | text | yes | Must be sent as text. |
| `pack` | text | no | A packed file in Base64 (a saved copy). Default: the one kept inside Shelter. |

**Returns:** `time` (time packed), `packages` (package list), `labels` (text list), `plus` (text: JSON for `plus.import`, or empty), `policies` (text: JSON object, or empty). Error *Wrong passphrase.* or *This is not a travel file of Shelter, or it is damaged.*
Sent by an automation app, `plus` leaves out the private settings that `plus.export` also leaves out (the break-through list, a custom DNS address, the home country, each mode's app settings), even when Shelter's own page packed them. Only Shelter's page gets them back.
**Access:** delete/expose: the answer holds what the passphrase protects (the work apps, the settings and the policies), so it never goes to every app (see "Who receives answers and events" in [../AUTOMATION.md](../AUTOMATION.md)).

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.travelOpen --es args "{\"passphrase\":\"correct horse battery\"}"'
```

#### `main.travelDelete`

Delete the packed file kept inside Shelter (copies saved elsewhere are not touched).

No arguments. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.travelDelete
```

---

## Events

Broadcast `net.typeblog.shelter.api.EVENT` with the extra `event`. Events from the work profile need the link (**Settings → Copy work screenshots**), as described in the main guide.

These events are **never sent to everyone** (since 2.1.1). They go only to the apps chosen under Plus tab → Auto Freeze and rules → Other apps → **Who may receive answers and events** → **Only the apps I choose**. With **Everyone** they are not sent, and nothing shows that they were held back: a notice could give away the emergency. See [Emergency events go only to chosen apps](../AUTOMATION.md#emergency-events-go-only-to-chosen-apps). The answers of `plus.safety` and `main.safety` likewise carry only `ok` and `hidden` (true) with **Everyone**; the apps chosen there get every field listed below.

| Event | When | Extras | From the work profile (needs the link) |
|---|---|---|---|
| `safety_reaction` | An emergency response ran: panic, emergency code, a panic app, a theft trigger, too many wrong unlocks, "If I don't unlock for days". Sent just before the lock. | `reason` (text), `count` (whole number: apps frozen), `frozen` (boolean) | yes |
| `border_mode` | Border mode was switched on or off. | `on` (boolean) | yes |
| `repair_mode` | Repair-shop mode was switched on or off. | `on` (boolean) | yes |
| `intruder` | A wrong unlock of the work lock (or the phone's shared lock), with the intruder alert on. | `source` (`unlock`), `count` (wrong tries in a row) | yes |
| `intruder` | A failed attempt at Shelter's lock or a guess at the calculator's code, with the intruder alert on. | `source` (`lock` or `calc`), `count` | no |
| `deadman_warning` | "If I don't unlock for days" will act within a day. | `days` (whole number) | yes |
| `safety_wipe` | The work profile is about to be deleted: by "If I don't unlock for days", the emergency code or a panic app. | `reason` (`deadman`, `duress` or `panicapp`) | yes |
| `duress_code` | The emergency code was typed into the calculator. | `wipe` (boolean) | no |
| `panic` | The connected panic app sent its signal. | `app` (text: its package), `response` (text) | no |

A photo of whoever tries: Shelter never uses the camera. An automation app that has camera access can take one when it receives `intruder` (for example MacroDroid's *Take Picture* action on the trigger *Intent Received*, action `net.typeblog.shelter.api.EVENT`, extra `event` = `intruder`).

## Panic apps (PanicKit)

Shelter answers the PanicKit protocol with the activity `net.typeblog.shelter/.ui.SafetyPanicActivity`:

- `info.guardianproject.panic.action.CONNECT`: the panic app asks to be connected; Shelter asks the user.
- `info.guardianproject.panic.action.DISCONNECT`: the connected app lets go.
- `info.guardianproject.panic.action.TRIGGER`: the panic signal. Only obeyed when sent with `startActivityForResult` by the connected app, so that Android tells Shelter who sent it.

The response is what `main.panicResponse` set. Like the emergency code, it needs the work profile to be running with its storage unlocked, and reaches it the same quiet way (no work PIN screen).

The quiet way is the activity `net.typeblog.shelter/.ui.SafetyRespondActivity` in the work profile (action `net.typeblog.shelter.action.SAFETY_RESPOND`). It is not part of the automation API: it only obeys requests signed by Shelter of the personal side.
