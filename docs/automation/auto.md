# Power tools: automation commands (FeatAuto)

Commands of the feature group **FeatAuto** (Shelter Plus 2.1): more rule triggers and conditions, modes that change the phone, app settings and mode filters, powers for other apps, work folders, work shortcuts with their own name and colour, NFC tags for work apps, and sharing a set-up.
They are sent exactly like every other command (see [the automation guide](../AUTOMATION.md)): an activity intent `net.typeblog.shelter.api.COMMAND` to `net.typeblog.shelter/.ui.CommandActivity`, with the extra `command` and the arguments as extras (or as a JSON object in the extra `args`). The answer is the usual `net.typeblog.shelter.api.RESULT` broadcast.

- `plus.*` commands run in the **work profile**, `main.*` commands on the **personal side**.
- **Access** says what must be switched on besides "Let other apps control Shelter":
  - *normal*: nothing else;
  - *needs "delete or expose data"*: also "Allow commands that can delete or expose data";
  - *main side*: answered by the personal side itself (the work profile does not need to be running).
  - *app lock*: asks for Shelter's app lock first (when "Lock work apps opened through Shelter" is on and Shelter was not unlocked a moment ago), like the commands that unfreeze apps.
  - *kids mode*: while a kids mode is on, only the owner may send it (see [Kids mode](#kids-mode)).
- Access looks at the arguments, not only at the command's name:
  - `plus.rulePut` asks for the app lock only for a switched-on rule whose action can wake (unfreeze) apps later: `unfreeze:<apps>`, `unfreeze_all`, `mode:<id>`, or an action Shelter does not know. A paused rule (`enabled=false`), and the actions `freeze:<apps>`, `freeze_auto`, `freeze_all` and `focus:<minutes>`, need no app lock.
  - `plus.setupImport` asks for the app lock when the code is a mode with apps (like `plus.modePut` with `apps`: "No mode", a rule or the calendar can wake a mode's apps later), and when `withSchedule=true` and the code is a mode with a schedule (the mode then switches on by itself and wakes its apps). It needs "delete or expose data" only when `withFilters` is sent and is not `false`.
  - `plus.nfcTags` needs "delete or expose data" only to switch the tags on (`on` anything but `false`); reading the switch or switching it off is normal.
  - The other commands here do not wake (unfreeze) apps.

## Contents

1. [Rules: new triggers, conditions and actions](#rules-new-triggers-conditions-and-actions)
2. [Modes: phone settings and app settings](#modes-phone-settings-and-app-settings)
3. [Kids mode](#kids-mode)
4. [App settings (managed configurations)](#app-settings-managed-configurations)
5. [Powers for other apps (delegation)](#powers-for-other-apps-delegation)
6. [Work folders and shortcuts](#work-folders-and-shortcuts)
7. [NFC tags for work apps](#nfc-tags-for-work-apps)
8. [Sharing a set-up](#sharing-a-set-up)
9. [Status](#status)
10. [Events](#events)

---

## Rules: new triggers, conditions and actions

Rules keep using the core commands `plus.rules`, `plus.rulePut` and `plus.ruleDelete` (see the guide). FeatAuto adds triggers, actions and conditions, and `plus.rulePut` now checks what it is given.

### New triggers

| Trigger | Fires when | Argument |
|---|---|---|
| `app_open` | A work app comes on screen | `package` (or `arg`): the app |
| `app_close` | A work app leaves the screen (another app opens, or the screen goes off) | `package` (or `arg`) |
| `roaming_on`, `roaming_off` | Roaming starts / ends | none |
| `country_in` | The mobile network's country becomes this one | `country` (or `arg`): two letters, e.g. `de` |
| `country_out` | The mobile network's country stops being this one | `country` (or `arg`) |
| `country_changed` | The mobile network's country changes, to any country | none |
| `sim_changed` | A SIM of another operator is put in (the SIM's operator and country changed) | none |
| `conditions` | All of the rule's conditions **become** true together | none (needs `conditions`) |

App triggers need **usage access for Shelter inside the work profile**. While a switched-on rule uses an app trigger or an `app:` condition, Shelter's watcher in the work profile looks at which work apps are on screen every 4 seconds while the screen is on; turning the screen off counts as leaving every app. Network triggers need no permission; the country is unknown without signal (airplane mode), which is not counted as a change.
On phones with two SIMs, switching the SIM used for mobile data also counts as `sim_changed`.

### New actions

| Action | Does |
|---|---|
| `freeze:<packages>` | Freeze these work apps (comma separated), e.g. `freeze:com.example.recorder` |
| `unfreeze:<packages>` | Unfreeze these work apps |

### Conditions ("only if")

`conditions` is a list (a JSON array in `args`, or one text with commas). A rule with conditions only runs when all of them are true at the moment its trigger fires; a rule with the trigger `conditions` runs when they all become true. Put `!` in front of a condition to mean "not".

| Condition | True when |
|---|---|
| `charging` | The phone is plugged in |
| `wifi` | A Wi-Fi network is connected |
| `headset` | Wired or USB headphones are plugged in |
| `bt_audio` | A Bluetooth audio device is connected |
| `power_saver` | Battery saver is on |
| `roaming` | The phone is roaming |
| `battery_below:<percent>` | The battery is below this level, e.g. `battery_below:20` |
| `between:<from>-<to>` | The time of day is in this window, in minutes of the day; may run past midnight, e.g. `between:1320-420` (22:00 to 07:00) |
| `days:<mask>` | Today is one of these days: bit 0 = Monday … bit 6 = Sunday, e.g. `days:31` (Monday to Friday) |
| `country:<iso>` | The mobile network's country is this one, e.g. `country:cn` |
| `mode:<id>` | This mode is on (`mode:` with nothing after it: no mode is on) |
| `app:<package>` | This work app is on screen (needs usage access) |

### `plus.rulePut` (new arguments)

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `trigger` | text | yes | From the guide's table or the one above. |
| `action` | text | yes | From the guide's table or the one above. |
| `package` / `country` / `arg` | text | for `app_*`, `country_in`, `country_out` | The trigger's app or country. |
| `conditions` | list of text | for `conditions` | See above. |
| `minute`, `enabled`, `id` | | | As in the guide. |

**Returns:** `id`. Unknown triggers or conditions, and missing arguments, are refused with an error.
**Access:** normal. **App lock** when the rule is switched on (`enabled` missing or `true`) and its action is `unfreeze:<apps>`, `unfreeze_all`, `mode:<id>` or anything Shelter does not know: such a rule can wake apps later without asking. No app lock for a paused rule (`enabled=false`) or for `freeze:<apps>`, `freeze_auto`, `freeze_all` and `focus:<minutes>`. While a **kids mode** is on, only the owner may add or change a rule (a rule could switch modes later): Shelter asks for the phone's unlock prompt, as for leaving the kids mode, and without it the answer is `ok=false`, `kidsLocked=true`. See [Kids mode](#kids-mode) for what a rule may do once it is made.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rulePut --es trigger app_open --es package com.example.bank --es action freeze:com.example.recorder
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rulePut --es trigger conditions --es conditions "wifi,between:1080-1380,!charging" --es action freeze_all
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rulePut --es trigger country_in --es country cn --es action mode:lq3m0b7c
```

`plus.rules` now also returns `arg` (text) and `conditions` (list of text) for each rule.

---

## Modes: phone settings and app settings

`plus.modes` now also returns, for each mode, `phone` (text: JSON of its phone settings, `""` = none) and `filterPackages` (list of text: the apps whose settings the mode changes). The settings themselves can hold accounts or server addresses, so they are not in `plus.modes`: read them with `plus.appConfigGet` and its `mode` argument, which needs "delete or expose data". `plus.modeApply` also returns `phone`.
A `plus.modePut` without `phone` keeps the phone settings the mode had. `plus.modePut` never changes a mode's app settings (a `filters` argument is ignored): use `plus.modeFilter`.
`plus.modePut` asks for the app lock when the mode has `apps` or a time of day (`minute`): a rule, the calendar or the schedule can switch to it later and wake its apps. While a kids mode is on, `plus.modePut`, `plus.modeDelete`, `plus.calendarMode`, `plus.rulePut`, `plus.ruleDelete`, `plus.import`, `plus.modeFilter`, `plus.appConfigSet`, `plus.appConfigClear` and `plus.setupImport` need the owner, like `plus.modeApply` (unlock prompt, else `kidsLocked=true`; see [Kids mode](#kids-mode)). `plus.export` sent by another app leaves out each mode's app settings, and `plus.import` then keeps the ones the mode already has.

### `plus.modePhoneSet`

Sets what a mode changes on the phone. Each setting may be `keep` to stop changing it.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` or `name` | text | yes | The mode. |
| `ringer` | text | no | `normal`, `vibrate`, `silent` or `keep`. |
| `dnd` | text | no | Do Not Disturb: `off`, `priority`, `alarms`, `none` (total silence) or `keep`. |
| `brightness` | whole number | no | 0 to 100 (percent), `-1` for automatic, or `keep`. |
| `media` | whole number | no | Media volume, 0 to 100 (percent), or `keep`. |
| `phone` | text (JSON) | no | All of the above at once, replacing what was set. |
| `clear` | boolean | no | `true` removes every phone setting of the mode. |

**Returns:** `id`, `phone` (text: the mode's phone settings now, JSON).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modePhoneSet --es name Work --es ringer vibrate --es dnd priority
```

The phone settings are changed by the personal side. Shelter's screens (Modes page, Plus tab) change them as you switch. When a mode is switched inside the work profile by anything else (its schedule, a rule, a tile or widget, a link, or `plus.modeApply`), the work profile sends them to the personal side, which changes the phone a moment later. That message travels over the link between the profiles, so it needs **Sync Work Screenshots** to be on; without it, send `main.modePhone` after `plus.modeApply`.
Do Not Disturb and the silent ringer need **Do Not Disturb access** for Shelter; the brightness needs **Modify system settings**. Both are given on the Power tools page. A part Shelter may not change is left as it is (see the debug log).

### `main.modePhone`

Applies a mode's phone settings now (as last seen on Shelter's Modes page).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` or `id` | text | yes | The mode. |

**Returns:** nothing extra; on a partial failure `ok` is false, `error` says why and `failed` lists what could not be changed (`dnd`, `ringer`, `brightness`, `media`).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.modePhone --es name Work
```

### `main.phone`

Changes the phone's ringer, Do Not Disturb, brightness or media volume directly.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `ringer` | text | one of these | `normal`, `vibrate`, `silent`. |
| `dnd` | text | one of these | `off`, `priority`, `alarms`, `none`. |
| `brightness` | whole number | one of these | 0 to 100, `-1` = automatic. |
| `media` | whole number | one of these | 0 to 100. |

**Returns:** as `main.modePhone`. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.phone --es ringer vibrate --ei media 30
```

### `plus.modeFilter`

Sets (or removes) the app settings a mode gives one app while it is on ("mode filters"). When the mode ends, the app gets back the settings it had before.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` or `name` | text | yes | The mode. |
| `package` | text | yes | The work app. |
| `config` | text (JSON object) or object in `args` | no | The settings, e.g. `{"IncognitoModeAvailability":1}`. Empty or missing: the mode stops changing this app. |

**Returns:** `id` (the mode's id).
**Access:** needs "delete or expose data" (app settings can switch protections off); kids mode: while a kids mode is on, only the owner may change the app settings of any mode (a kids mode's app settings, such as SafeSearch, are part of what keeps it safe). Shelter shows the unlock prompt "Kids mode is on: unlock to make this change" and then sends the command for the owner; without the unlock the answer is `ok=false`, `kidsLocked=true`. Shelter's own app settings page asks for the unlock too.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modeFilter --es name Kids --es package com.android.chrome --es config '{"IncognitoModeAvailability":1,"ForceGoogleSafeSearch":true}'
```

---

## Kids mode

While a kids mode is on, only the owner (the person who knows the phone's screen lock) can leave it, or change what could end it later.

- **Making, changing or deleting** what can switch modes or keep the kids mode safe needs the owner: `plus.modePut`, `plus.modeDelete`, `plus.calendarMode`, `plus.rulePut`, `plus.ruleDelete`, `plus.import`, `plus.modeFilter`, `plus.appConfigSet`, `plus.appConfigClear` and `plus.setupImport`. When another app sends one, Shelter shows the unlock prompt "Kids mode is on: unlock to make this change", then sends the command for the owner. On a phone without a screen lock the answer is `ok=false`, `kidsLocked=true`, with *Kids mode is on. Only the owner can change modes, rules, app settings or the calendar mode, or bring back saved settings: unlock when Shelter asks.* When the unlock prompt is closed without unlocking, the answer is `ok=false`, `kidsLocked=true`, with *Shelter's lock was not answered*. Shelter's own Modes, Rules, Power tools and app settings pages ask for the unlock too.
- **Schedules and rules the owner made may switch modes, and that includes ending a kids mode.** For example, a "School" kids mode that a schedule switches on at 8:00, and a rule or another mode's schedule that ends it at 16:00. This is on purpose: the owner set them up, and nobody can add or change them while the kids mode is on without the owner. A schedule or rule made earlier keeps working while the kids mode is on.
- The calendar mode is different: it does not switch modes while a kids mode is on.
- `plus.modeApply` from a tile, a widget, a link or another app cannot leave a kids mode without the owner's unlock.

---

## App settings (managed configurations)

The settings an app publishes for whoever manages it. Shelter owns the work profile, so it may set them for work apps; each app decides which it honours and when it reads them again.

### `plus.appConfigApps`

**Arguments:** none.
**Returns:** `packages`, `labels` (lists of text: the work apps that declare settings, by name), `configured` (list of booleans: some are set).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigApps
```

### `plus.appConfigSchema`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |

**Returns:** `label` (text), `schema` (text: a JSON list of the settings, each `{key, type, title, description, choices: [{value, label}], default, children}`; `type` is `bool`, `int`, `string`, `choice`, `multi`, `bundle`, `bundle_array` or `hidden`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigSchema --es package com.android.chrome
```

### `plus.appConfigGet`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |
| `mode` | text | no | A mode (id or name): returns the settings this mode gives the app while it is on, instead of the app's settings now. |

**Returns:** `config` (text: JSON object of the settings set now), `modeFilterActive` (boolean: a mode is changing some of them). With `mode`: `config` (text: JSON object of the settings that mode sets, `{}` = none) and `mode` (the mode's id).
**Access:** needs "delete or expose data" (settings can hold accounts or server addresses).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigGet --es package com.android.chrome
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigGet --es package com.android.chrome --es mode Kids
```

### `plus.appConfigSet`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |
| `config` | text (JSON object) or object in `args` | yes | The settings. Values are converted to the types the app declares (lists of objects, such as a list of accounts, work in both forms). With `merge`, a `null` value removes a setting. |
| `merge` | boolean | no | `true`: change only the settings given. Default `false`: replace all of them. |

**Returns:** nothing extra. While a mode that changes some of these settings is on, those stay as the mode sets them, and the app keeps the other new values when the mode ends; the same goes for `plus.appConfigClear`.
**Access:** needs "delete or expose data"; kids mode: while a kids mode is on, only the owner may change app settings (they can switch protections off, such as SafeSearch or incognito). Shelter shows the unlock prompt and then sends the command for the owner; without the unlock the answer is `ok=false`, `kidsLocked=true` (see [Kids mode](#kids-mode)).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigSet --es package com.android.chrome --es config '{"URLBlocklist":"example.com"}' --ez merge true
```

### `plus.appConfigClear`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |

**Returns:** nothing extra. **Access:** needs "delete or expose data"; kids mode (as for `plus.appConfigSet`).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appConfigClear --es package com.android.chrome
```

---

## Powers for other apps (delegation)

Android 8 and later. An app given a power can use it in the work profile by itself, without asking.

| Scope | Power |
|---|---|
| `delegation-package-access` | Freeze, unfreeze and pause apps |
| `delegation-permission-grant` | Allow and deny app permissions |
| `delegation-app-restrictions` | Change app settings |
| `delegation-cert-install` | Install and remove certificates |
| `delegation-block-uninstall` | Stop apps from being uninstalled |
| `delegation-enable-system-app` | Turn on built-in apps |
| `delegation-install-existing-package` | Add apps already on the phone (Android 9+) |
| `delegation-keep-uninstalled-packages` | Keep uninstalled apps for later (Android 9+) |
| `delegation-cert-selection` | Choose certificates for apps (Android 10+) |

### `plus.delegations`

**Arguments:** none.
**Returns:** `scopes` (list of text: the scopes this phone has), `delegations` (object: package → list of the scopes it holds).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.delegations
```

### `plus.delegate`

Sets the powers of one app (replacing what it had).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |
| `scopes` | list of text | yes | The scopes; empty (or `none`) takes every power back. |

**Returns:** `scopes` (list of text: what the app holds now).
**Access:** needs "delete or expose data".

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.delegate --es package com.aistra.hail --es scopes delegation-package-access
```

---

## Work folders and shortcuts

A work folder is a home-screen shortcut that opens a small folder of work apps over the home screen, for launchers that have no work tab. The folder `all` holds every work app Shelter saw the last time its app list was open. Folders live on the personal side; names and icons come from what Shelter's screens saved.

### `main.folders`

**Arguments:** none.
**Returns:** `folders` (list of objects, *json only*): `id`, `name`, `packages` (list of text).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.folders
```

### `main.folderPut`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | no | Leave out to create a folder. `all` cannot be changed. |
| `name` | text | yes | The folder's name. |
| `packages` | list of text | yes | The work apps in it. |

**Returns:** `id`. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.folderPut --es name Banking --es packages "com.example.bank,com.example.wallet"
```

### `main.folderDelete`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The folder. |

**Returns:** nothing extra. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.folderDelete --es id lq3m0b7c
```

### `main.folderOpen`

Opens the folder over whatever is on screen. Opening an app from it goes through Shelter's app lock, if one is set.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | no | The folder; default `all`. |

**Returns:** nothing extra. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.folderOpen --es id all
```

### `main.folderPin`

Asks the home screen app to add the folder's shortcut (it may ask the user).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | no | The folder; default `all`. |

**Returns:** nothing extra; an error if the home screen app cannot add shortcuts. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.folderPin --es id all
```

### `main.shortcut`

Asks the home screen app for a shortcut that unfreezes and opens a work app, with its own name and colour (the icon sits on a disc of that colour, with the work badge).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |
| `label` | text | no | The name on the home screen; default: the app's name. |
| `color` | text | no | `orange`, `red`, `pink`, `purple`, `blue`, `teal`, `green`, `grey`, `#RRGGBB` (the `#` may be left out), or `none` (default: the app's own icon). Always read as text, so `012345` stays a colour. |

**Returns:** nothing extra; an error if the home screen app cannot add shortcuts. `ok` means the home screen app was asked; it may still ask the user, who can cancel. Shelter remembers the shortcut (to offer it back if the home screen loses it) only once the home screen app has really added it. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.shortcut --es package com.whatsapp --es label "WhatsApp Shop" --es color orange
```

---

## NFC tags for work apps

NFC tags are read by the phone's NFC service, which hands them to the apps of the personal side. With this switch on, Shelter lets the work profile's apps answer as well: when a tag is read that a work app can open (a Home Assistant tag, the badge of a door app, a transit card app), Android offers that work app too, or opens it if it is the only one. Personal apps still get their tags. Off by default; also on the Power tools page.

- Only work apps that are **not frozen** can be offered.
- Tags with a type (text, a contact card, an app's own type), tags with a web address (`http`, `https`) or an app's own record type (`vnd.android.nfc`), and tags that apps read themselves (`TECH_DISCOVERED`, `TAG_DISCOVERED`) are passed on. Tags with other kinds of addresses are not.
- Some phones' NFC service never looks into the work profile: then nothing changes.
- Shelter clears and puts back its cross-profile rules often (each time it opens in the work profile); this one is put back with them while the switch is on.

### `plus.nfcTags`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | `true` lets tags reach work apps, `false` stops it. Leave out to only read the switch. |

**Returns:** `on` (boolean: the switch now). Error *on must be true or false* for anything else. On a phone without NFC, `on=true` is refused with *This phone has no NFC.* (`ok=false`; `on` still tells the switch as it is); `on=false` and reading still work.
**Access:** normal to read or to switch off; switching on (`on` anything but `false`) needs "delete or expose data", because it lets something from outside into the work profile.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.nfcTags
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.nfcTags --ez on true
```

---

## Sharing a set-up

A mode, a rule or a work folder as a code `SHELTER-SETUP:1:…` (Shelter's screens also show it as a QR code). Rules name their modes, so a rule that switches to or looks at a mode needs a mode of that name on the importing phone. Imported modes keep only the apps the work profile has, and add their schedule, kids mode and app settings only when asked to; imported rules start paused.

### `plus.setupExport`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `kind` | text | yes | `mode` or `rule`. |
| `id` | text | yes | The mode or rule (a mode may also be given by `name`). |

**Returns:** `code` (text), `title` (text: for a mode its name; for a rule the line the Rules page shows, in the phone's language, for example `When the phone starts charging: switch to the mode "Work"`); for a mode also `filtersLeftOut` (boolean: the mode changes app settings, and they are not in the code). **Access:** normal.
A mode's code holds its apps, schedule, kids mode and phone settings. Its app settings can hold accounts or server addresses, so codes made for automation apps never contain them; only Shelter's own screen can put them in, after asking the user.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setupExport --es kind mode --es name Work
```

### `plus.setupImport`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `code` | text | yes | A mode or rule code. |
| `withSchedule` | boolean | no | Mode codes: also add the mode's schedule. Default `false` (the mode never switches on by itself). |
| `withKids` | boolean | no | Mode codes: also make it a kids mode, if the code's mode is one. Default `false`. |
| `withPhone` | boolean | no | Mode codes: also add its phone settings (ringer, Do Not Disturb, brightness, media volume). Default `true`. |
| `withFilters` | boolean | no | Mode codes: also add the app settings it sets while it is on. Default `false`. |

**Returns:** `kind` (`mode` or `rule`), `id`; for a mode also `name`, `apps` (how many of its apps were found here), `appsInCode` and `leftOut` (list of text: what the code holds but was not added: `schedule`, `kids`, `phone`, `filters`).
**Access:** normal. Needs "delete or expose data" when `withFilters` is sent and is not `false` (app settings can switch protections off). **App lock** when the code is a mode with apps: its apps are added to the new mode (frozen ones too), and picking "No mode" unfreezes the apps of every mode, so this is the same rule as `plus.modePut` with `apps`. Also when `withSchedule=true` and the code is a mode with a schedule (the mode switches on by itself later and wakes its apps). A rule's code needs no app lock (imported rules start paused), nor does a mode's code without apps whose schedule is not added. **Kids mode:** while a kids mode is on, only the owner may import (a new mode or rule could end the kids mode later). Shelter shows the unlock prompt and then sends the command for the owner; without the unlock the answer is `ok=false`, `kidsLocked=true`. Shelter's Power tools page asks for the unlock too. `withSchedule`, `withKids`, `withPhone` and `withFilters` must be `true` or `false` (`--ez`, or `true`/`false` as text). Anything else is taken as if the argument were left out (so `withPhone` stays `true`), but counts as `true` for the access checks above.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setupImport --es code "SHELTER-SETUP:1:eyJraW5kIjoi..."
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setupImport --es code "SHELTER-SETUP:1:eyJraW5kIjoi..." --ez withSchedule true
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setupImport --es code "SHELTER-SETUP:1:eyJraW5kIjoi..." --ez withFilters true
```

The last one needs "delete or expose data".

### `main.setupExport`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The work folder (not `all`). |

**Returns:** `code`, `title`. **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setupExport --es id lq3m0b7c
```

### `main.setupImport`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `code` | text | yes | A folder code. |

**Returns:** `kind` (`folder`), `id`, `name` (the new folder's name: when a folder of that name is already there, ` 2`, ` 3`... is added, as for an imported mode). **Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setupImport --es code "SHELTER-SETUP:1:eyJraW5kIjoi..."
```

---

## Status

### `plus.autoStatus`

What the work profile sees right now, for rules.

**Arguments:** none.
**Returns:** `country` (text: the mobile network's country, `""` when unknown), `roaming` (boolean), `sim` (boolean: a SIM is readable), `usageAccess` (boolean: app triggers can work).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.autoStatus
```

---

## Events

| `event` | When | Extras | Needs the link |
|---|---|---|---|
| `rule_ran` | A rule ran its action (any trigger). | `id` (text: the rule), `trigger` (text), `action` (text) | yes |

Like the other work-profile events, `rule_ran` only reaches the personal side while **Sync Work Screenshots** is on.
