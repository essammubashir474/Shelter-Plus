# Shelter Plus automation guide

Control Shelter Plus from **MacroDroid**, **Tasker**, **Automate**, **adb** or any app that can send an Android intent.
Every command, argument and result key in this guide is taken from the code (`plus/Api.java`, `ui/CommandActivity.java`, `services/ServiceCommands.java`, `plus/PlusCommands.java`). This guide describes **API version 1**.

## Contents

1. [What you can do](#what-you-can-do)
2. [Setup and safety](#setup-and-safety)
3. [Sending a command](#sending-a-command)
   - [MacroDroid](#macrodroid) · [Tasker](#tasker) · [Automate](#automate) · [adb](#adb) · [Argument types](#argument-types)
4. [Getting the answer](#getting-the-answer)
5. [Events](#events)
6. [Command reference](#command-reference)
   - [All commands at a glance](#all-commands-at-a-glance)
   - [Apps and freezing](#apps-and-freezing)
   - [Profile, policies and lock](#profile-policies-and-lock)
   - [Network and VPN](#network-and-vpn)
   - [Files and sync](#files-and-sync)
   - [Automation and schedules (original Shelter)](#automation-and-schedules-original-shelter)
   - [Modes](#modes)
   - [Focus and screen time](#focus-and-screen-time)
   - [Quarantine and privacy](#quarantine-and-privacy)
   - [Trackers](#trackers)
   - [Notifications](#notifications)
   - [Default apps](#default-apps)
   - [Network filter and internet hours](#network-filter-and-internet-hours)
   - [Rules](#rules)
   - [Stats and misc](#stats-and-misc)
   - [Updates and look (main.\*)](#updates-and-look-main)
7. [Not yet available as a command](#not-yet-available-as-a-command)
8. [Older entry points](#older-entry-points)
9. [Recipes](#recipes)
10. [Troubleshooting](#troubleshooting)

---

## What you can do

Almost everything Shelter Plus does on its screens can be done by another app: freeze and unfreeze work apps, switch modes, start focus sessions, set daily limits, quarantine apps, switch the ad filter, change work-profile policies, read statistics, and more.

There are three building blocks:

| Block | Direction | What it is |
|---|---|---|
| **Command** | your app → Shelter | An activity intent with the action `net.typeblog.shelter.api.COMMAND`. It names one command and its arguments. |
| **Result** | Shelter → your app | A broadcast `net.typeblog.shelter.api.RESULT`, sent once for every command, saying whether it worked and what it returned. |
| **Event** | Shelter → your app | A broadcast `net.typeblog.shelter.api.EVENT`, sent when something happens by itself: a mode changed, a limit was reached, apps were frozen, an update is out. |

Commands are received by Shelter in your **personal** profile. Most of them are passed on to the Shelter inside the **work** profile, which does the work and answers; a few (`main.*`) are answered by the personal side itself.

---

## Setup and safety

### The switches

All three are in Shelter Plus, **Automation** (the Automation card on the Plus tab; you can also search the settings for "Let other apps control Shelter"), section **Other apps**:

| Switch | Default | What it does |
|---|---|---|
| **Let other apps control Shelter** | off | The master switch. While it is off, every command is refused, no events are sent, and the older actions, links and plugin do nothing. |
| **Tell automation apps what happens** | on | Sends the [events](#events). Only matters while the master switch is on. |
| **Allow commands that can delete or expose data** | off | Unlocks the commands marked *delete/expose* below. Turning it on asks for a confirmation. |

Events from the work profile, and the mode/focus state that `main.status` reports, also need **Settings → Sync Work Screenshots** to be on. That setting keeps the direct connection between the two profiles open (Shelter calls it "the link"); without it, the work profile has no way to tell the personal side what happened.

### What is refused, and when Shelter asks first

| Access | Meaning |
|---|---|
| **normal** | Runs as soon as "Let other apps control Shelter" is on. |
| **delete/expose** | Also needs "Allow commands that can delete or expose data". Otherwise the answer is `ok=false` with the error *This command can delete or expose data. Turn on "Allow commands that can delete or expose data" in Shelter (Automation) first.* |
| **never** | `setPref`, `storeFile`, `getSyncLink`: internal plumbing, always refused (*… is not available to other apps*). |
| **app lock** | If **Lock work apps opened through Shelter** is on, commands that wake work apps (unfreeze, open, unpause, switch mode, end a focus session) first show the phone's own unlock prompt ("Unlock to open work apps"), unless the phone was unlocked for Shelter in the last minute. If the prompt is dismissed, the answer is `ok=false` with *Shelter's lock was not answered*. Phones without a screen lock skip the prompt. |
| **kids mode** | While a kids mode is on, **every** `plus.modeApply` asks for the phone's unlock prompt ("Leave kids mode"), every time. Only the owner can leave a kids mode. On a phone without a screen lock, a kids mode cannot be left from another app at all; open Shelter. |
| **not usable** | The command exists but needs something an automation app cannot send (a file's raw bytes, or an object living inside Shelter). Listed for completeness. |

The commands that wake apps (and may show the app-lock prompt) are: `unfreezeAll`, `timedUnfreeze`, `plus.modeApply`, `plus.focusEnd`, `enableSystemApps`, `main.launch`, `setFrozen` / `freezeScope` / `main.group` with `frozen=false`, `setSuspended` with `suspended=false`.

**Missing arguments.** These commands refuse to run without their key arguments and answer `ok=false` with *Missing argument: X* instead of guessing: `setFrozen`, `setSuspended`, `freezeScope`, `setPolicy`, `setPermission`, `setQuietMode`, `main.setQuietMode`, `plus.dnsFilter`, `plus.netSchedule`, `plus.modePut`, `plus.setBool`, `main.setBool`, `main.group`, `main.launch`. `wipeProfile` needs the extra `confirm` = `WIPE`. In other commands a missing argument takes its default (`false`, `0` or the default named in the table), so always send every argument marked "yes" under *Required*.

The arguments `owner` and `fromUi` are reserved for Shelter's own screens and are removed from every request.

### Privacy

- While "Let other apps control Shelter" is on, **any app on the phone** can send commands. Shelter does not check who is asking. Leave *delete/expose* off unless you trust every app on the phone.
- Results and events are **broadcasts any app can receive**. A result can contain your list of work apps, screen time per app, notification counts and so on. If you do not use events, switch off "Tell automation apps what happens".

---

## Sending a command

Every command is the same intent:

| Field | Value |
|---|---|
| Target | **Activity** |
| Action | `net.typeblog.shelter.api.COMMAND` |
| Package | `net.typeblog.shelter` |
| Class | `net.typeblog.shelter.ui.CommandActivity` |
| Extra `command` | The command name, for example `setFrozen`. Text. Case-sensitive. |
| Extra `request_id` | Optional. Any text; it is copied into the result so you can tell answers apart. Use text with a letter in it (`freeze1`, not `1`): a value sent as a number is ignored. |
| Other extras | The command's arguments, each as an extra of its own. |
| Extra `args` | Optional. A JSON object with arguments, as text. Values in it win over extras with the same name. |

You can mix the two styles: `command` and `request_id` as extras, the arguments as extras or inside `args`.

**How arguments are built:**

1. Shelter takes every extra except `command`, `args` and `request_id`, then adds everything from the `args` JSON on top (a JSON `null` removes an argument).
2. **Text is converted.** A text value `true` or `false` (any upper/lower case) becomes a boolean, a plain whole number of up to 9 digits (`25`, `-1`) becomes a whole number, and a whole number of 10 to 18 digits (a time in milliseconds) becomes a long number. So automation apps that send everything as text work. Arguments that are names or ids always stay text: `name`, `id`, `package`, `packages`, `key`, `domain`, `group`, `label`, `activity`, `list`, `permission`, `confirm`, `title`, `text`, `previous`, `mode_name`, `mode`.
3. **Switches are strict.** The switch arguments `frozen`, `suspended`, `enabled`, `on`, `soft`, `all` and `value` also accept `1`/`0`, `yes`/`no` and `on`/`off`. Where such a switch is required, anything else is refused with *"frozen must be true or false"* (instead of being read as false).
4. For arguments whose name ends in `packages`, a text value is split on commas and spaces into a list, so `com.whatsapp,com.example.mail` works.

> **What text cannot do.** Decimal values (`2.5`) are not converted. An optional argument of the wrong type is read as its default (`false`, `0`, or the default named in the table); required switches are checked (see point 3). The `args` JSON always has unambiguous types.

### MacroDroid

Add the action **Send Intent**:

| Field | Value |
|---|---|
| Target | Activity |
| Action | `net.typeblog.shelter.api.COMMAND` |
| Package | `net.typeblog.shelter` |
| Class | `net.typeblog.shelter.ui.CommandActivity` |
| Data, MIME type, category | leave empty / default |

Then the extras. "Auto-detect" and *String* both work for booleans and whole numbers, because Shelter converts the text `true` / `25`. Picking the real type does no harm:

| Extra name | Value | Type |
|---|---|---|
| `command` | `setFrozen` | String |
| `request_id` | `freeze1` | String |
| `packages` | `com.whatsapp,com.instagram.android` | String |
| `frozen` | `true` | Boolean |

MacroDroid types for Shelter's argument types: text → **String**; boolean → **Boolean** or String; whole number → **Integer** or String; long number → **Long** (must be Long); `setAppRule`'s `rule` → **Integer** (must be Integer); package list → **String** with commas (or String Array); text list and objects → use `args`.

The same command with one `args` extra instead:

| Extra name | Value | Type |
|---|---|---|
| `command` | `setFrozen` | String |
| `args` | `{"packages":["com.whatsapp","com.instagram.android"],"frozen":true}` | String |

Magic text works inside `args`, for example `{"minutes":{lv=minutes}}`.

### Tasker

Action **System → Send Intent**:

| Field | Value |
|---|---|
| Action | `net.typeblog.shelter.api.COMMAND` |
| Cat | Default |
| Package | `net.typeblog.shelter` |
| Class | `net.typeblog.shelter.ui.CommandActivity` |
| Target | Activity |
| Extra | `command:setFrozen` |
| Extra | `request_id:freeze1` |
| Extra | `args:{"packages":"com.whatsapp,com.instagram.android","frozen":true}` |

Extras are written `key:value`. Values such as `frozen:true` or `minutes:25` work whether Tasker sends them as text or as typed values, because Shelter converts the text. Tasker's Send Intent has three extra slots, so for anything beyond one argument put the arguments in `args`. Tasker variables work inside the JSON: `args:{"minutes":%minutes}`.

### Automate

Use the block **App start** (the door is an activity, so **Broadcast send** is not needed for commands):

| Field | Value |
|---|---|
| Package | `net.typeblog.shelter` |
| Activity class | `net.typeblog.shelter.ui.CommandActivity` |
| Action | `net.typeblog.shelter.api.COMMAND` |
| Extras (expression) | `{"command": "setFrozen", "request_id": "freeze1", "args": "{\"packages\":\"com.whatsapp\",\"frozen\":true}"}` |

Automate may pass its numbers as decimal values (which Shelter does not read as whole numbers) and has no separate true/false type, so put numbers and booleans inside the `args` JSON text as shown, or write them as text (`"25"`, `"true"`), which Shelter converts. Answers and events are read with the block **Broadcast receive** (see [Getting the answer](#getting-the-answer)).

### adb

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setFrozen --es packages com.example.app --ez frozen true
```

| Type | adb option |
|---|---|
| text | `--es name value` |
| boolean | `--ez name true` |
| whole number | `--ei name 25` |
| long number | `--el name 1767225600000` |
| package list / text list | `--es packages a,b` (package lists only) or `--esa name a,b` |
| JSON | `--es args '...'` (see below) |

JSON needs two levels of quoting (your computer's shell, then the phone's). This form works in bash, zsh and Git Bash:

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.focusStart --es args "{\"minutes\":25}"'
```

On Windows PowerShell or cmd, run `adb shell` first and type everything that follows `adb shell` (without the outer single quotes) at the phone's prompt.

adb cannot receive the result broadcast. To see whether a command worked, watch the log: `adb logcat -s Shelter` prints a line such as `API: setFrozen -> ok` or the error.

### Argument types

The reference uses these types:

| Type | What to send |
|---|---|
| **text** | A string. |
| **boolean** | `true` / `false`: a real boolean (MacroDroid *Boolean*, adb `--ez`, JSON `true`) or the text `true` / `false`. |
| **whole number** | An integer (MacroDroid *Integer*, adb `--ei`, JSON `25`) or a text of up to 9 digits. |
| **long number** | A 64-bit integer, used for times in milliseconds. Must be a real long number (MacroDroid *Long*, adb `--el`, JSON number; large JSON numbers become long numbers by themselves); text is not converted. |
| **package list** | Package names. Either one text with commas or spaces (`com.a,com.b`), or a string array (MacroDroid *String Array*, adb `--esa`, JSON array). Only arguments named `…packages` accept the comma text. |
| **text list** | A string array (adb `--esa`, JSON array `["a","b"]`). No comma splitting. |
| **object** | A JSON object. Only possible inside `args`. |
| **minute of day** | A whole number: hours × 60 + minutes. 9:00 = `540`, 17:00 = `1020`, 22:30 = `1350`, midnight = `0`. |
| **days** | A whole number with one bit per weekday: Monday 1, Tuesday 2, Wednesday 4, Thursday 8, Friday 16, Saturday 32, Sunday 64. Weekdays = `31`, weekend = `96`, every day = `127`. |
| **time** | Milliseconds since 1 January 1970 (Android's `System.currentTimeMillis()`), as a long number. |

---

## Getting the answer

After every command Shelter sends one broadcast with the action **`net.typeblog.shelter.api.RESULT`**. It is sent even when the command was refused.

| Extra | Type | Meaning |
|---|---|---|
| `command` | text | The command you sent (`""` if none). |
| `request_id` | text | Your `request_id`, or `""`. |
| `ok` | boolean | `true` if the command worked. |
| `error` | text | Why it failed; `""` when `ok` is `true`. |
| `json` | text | The **whole result** as a JSON object, including `ok` and `error`. Everything is in here, also lists of numbers and nested objects. |
| `api_version` | whole number | `1`. |
| *each result key* | as listed | Every simple value of the result is also an extra of its own: text, boolean, whole number, long number. Lists of text become **one text, joined with commas** (`com.a,com.b`). |

Lists of numbers or booleans, nested objects and lists of objects are **only in `json`**; the reference marks them *(json only)*. Labels and names can themselves contain commas, so for those prefer `json` too. An empty list may be missing as an extra; `json` always has it.

### MacroDroid

1. Make a second macro with the trigger **Intent Received**, action `net.typeblog.shelter.api.RESULT`.
2. Add the extra `request_id` with the value you sent (for example `freeze1`), so the macro only reacts to its own answer.
3. Add the extras you want and give each a variable: `ok` → `shelter_ok`, `error` → `shelter_error`, `json` → `shelter_json`. Or tick **Save extras to dictionary** and use `{v=shelter[ok]}`.
4. For values that are only in `json`, add the action **JSON Parse**: source `shelter_json`, target a dictionary variable such as `shelter_result`. Then use `{v=shelter_result[focusUntil]}`, `{v=shelter_result[counts][com.whatsapp]}` and so on.

(If you prefer one macro, MacroDroid's **Wait Until Trigger** action can wait for the Intent Received trigger right after Send Intent.)

### Tasker

Profile → **Event → System → Intent Received**, Action `net.typeblog.shelter.api.RESULT`. In the task the extras are local variables: `%ok`, `%error`, `%json`, `%command`, `%request_id`, `%api_version`. Check `%request_id` with an If. Read fields of the result from the JSON with Tasker's JSON reading, for example `%json.focusUntil`; this also works for camelCase keys.

### Automate

Block **Broadcast receive**, Action `net.typeblog.shelter.api.RESULT`, store the extras in a variable `extras`. Then `jsonDecode(extras["json"])` gives a dictionary with everything.

### Example answers

`setFrozen` that worked: `ok=true`, `error=""`, `failed=""`, `json={"ok":true,"failed":[]}`.

A refused command: `ok=false`, `error="Shelter: control by other apps is switched off (Settings, Automation)."`.

---

## Events

Events are broadcasts with the action **`net.typeblog.shelter.api.EVENT`**. They are sent while both "Let other apps control Shelter" and "Tell automation apps what happens" are on.

Every event has:

| Extra | Type | Meaning |
|---|---|---|
| `event` | text | The event name (below). |
| `time` | long number | When it was sent (time). |
| `json` | text | All of the event's data as JSON. |
| `api_version` | whole number | `1`. |

| `event` | When | Extras | Needs the link |
|---|---|---|---|
| `mode_changed` | The current mode changed, for any reason (Shelter's screens, a schedule, a rule, the calendar, a tile, a command). | `mode` (text: the new mode's **name**, `""` = no mode), `previous` (text: the old name), `kids` (boolean: the new mode is a kids mode) | yes |
| `focus_started` | A focus session started. | `until` (long number: when it ends, time) | yes |
| `focus_ended` | A focus session ended (time up or ended early). | `until` (always `0`) | yes |
| `apps_frozen` | Work apps were frozen by Shelter: commands, the Shelter tab, Auto Freeze, modes, focus sessions, rules, shake… | `packages` (text, comma-joined), `count` (whole number) | yes |
| `apps_unfrozen` | Work apps were unfrozen by Shelter. | `packages`, `count` | yes |
| `limit_reached` | A work app used up its daily limit and was paused for the rest of the day. | `package` (text), `label` (text: the app's name) | yes |
| `app_installed` | An app was newly installed in the work profile (not an update, not an unfreeze). | `package` (text) | yes |
| `update_available` | The daily update check found a newer Shelter Plus. | `version` (text: the release tag) | no |

**"Needs the link"** means the event starts in the work profile and only reaches the personal side while **Settings → Sync Work Screenshots** is on. `mode_changed`, `focus_started` and `focus_ended` come from the state report the work profile sends over that link. Without it these events are silently dropped.

More conditions:

- `app_installed` is only noticed while Shelter's watcher runs in the work profile. It runs while any of these is in use: freeze after leaving an app, freeze when the screen is off, per-app freeze delays, quarantine "internet only while open" or incognito apps, daily limits, the calendar mode, shake to freeze, a rule with a trigger other than "time", strict start, or a profile-wide permission switch.
- `apps_frozen` / `apps_unfrozen` are not sent by a few older paths: the original "freeze when the screen locks" that follows an unfreeze-and-launch shortcut, extra apps unfrozen together with a shortcut's app, and turning system apps on or off on the Shelter tab.
- `limit_reached` needs daily limits and usage access for Shelter inside the work profile.
- `update_available` needs **Check once a day** on the Updates page (or `main.setBool` with `plus_update_auto`). It is sent on each daily check while there is a newer version you have not yet looked at on the Updates page.

### Listening

- **MacroDroid:** trigger **Intent Received**, action `net.typeblog.shelter.api.EVENT`, extra `event` with the value you want (for example `limit_reached`), and the other extras saved to variables.
- **Tasker:** Event → System → **Intent Received**, Action `net.typeblog.shelter.api.EVENT`; in the task, `If %event eq limit_reached`.
- **Automate:** **Broadcast receive** with Action `net.typeblog.shelter.api.EVENT`, then check `extras["event"]`.

---

## Command reference

How to read each entry:

- **Arguments**: name, [type](#argument-types), whether it is required, meaning.
- **Returns**: the keys of the result besides `ok` and `error`. *(json only)* = not a separate extra, read it from `json`.
- **Access**: see [Setup and safety](#what-is-refused-and-when-shelter-asks-first).
- Commands without a `main.` prefix run inside the work profile. If the work profile is paused or unreachable, they fail with *Shelter cannot reach the work profile right now. Close Shelter and open it again.* `main.` commands are answered by the personal side (`main.launch` and `main.group` then pass the work on to the work profile).
- Errors from Android itself come back as text, for example `android.content.pm.PackageManager$NameNotFoundException: com.example.app` for an app that is not installed.

### All commands at a glance

| Command | What it does | Access |
|---|---|---|
| **Apps and freezing** | | |
| [`setFrozen`](#setfrozen) | Freeze or unfreeze apps | normal, app lock when unfreezing |
| [`unfreezeAll`](#unfreezeall) | Unfreeze every frozen app | normal, app lock |
| [`freezeScope`](#freezescope) | Freeze/unfreeze the automation's scope or every app | normal, app lock when unfreezing |
| [`freezeAndLock`](#freezeandlock) | Freeze, then lock | normal |
| [`timedUnfreeze`](#timedunfreeze) | Unfreeze an app for some minutes | normal, app lock |
| [`setSuspended`](#setsuspended) | Pause or resume apps | normal, app lock when resuming |
| [`restartApp`](#restartapp) | Stop an app completely | normal |
| [`clearData`](#cleardata) | Delete an app's data | delete/expose |
| [`setUninstallBlocked`](#setuninstallblocked) | Stop an app from being uninstalled | delete/expose |
| [`enableSystemApps`](#enablesystemapps) | Turn on system apps in the work profile | normal, app lock |
| [`getAppDetails`](#getappdetails) | Everything about one app | normal |
| [`getInstallStates`](#getinstallstates) | Installed / frozen / missing, per app | normal |
| [`getStorage`](#getstorage) | Storage used | normal |
| [`plus.listApps`](#pluslistapps) | List work apps | normal |
| [`plus.installed`](#plusinstalled) | Which of these apps are in the work profile | normal |
| [`setPermission`](#setpermission) | Grant, deny or reset one permission | normal; granting: delete/expose |
| [`setCalendarAllowed`](#setcalendarallowed) | Show an app's work calendar in the personal profile | normal |
| [`main.launch`](#mainlaunch) | Unfreeze and open a work app | normal, app lock |
| [`main.groups`](#maingroups) | List app groups and their apps | normal |
| [`main.group`](#maingroup) | Freeze or unfreeze a group | normal, app lock when unfreezing |
| **Profile, policies and lock** | | |
| [`getStatus`](#getstatus) | Work profile status | normal |
| [`getPolicies`](#getpolicies) | All policy switches | normal |
| [`setPolicy`](#setpolicy) | Set one policy switch | delete/expose |
| [`setProfileName`](#setprofilename) | Rename the work profile | normal |
| [`lockNow`](#locknow) | Lock the work profile (or phone) | normal |
| [`setMaxFailedForWipe`](#setmaxfailedforwipe) | Delete the profile after N wrong unlocks | delete/expose |
| [`wipeProfile`](#wipeprofile) | Delete the work profile | delete/expose, needs `confirm=WIPE` |
| [`setPermissionPolicy`](#setpermissionpolicy) | Ask / auto-grant / auto-deny new permissions | delete/expose |
| [`listCaCerts`](#listcacerts) | List installed CA certificates | normal |
| [`installCaCert`](#installcacert) | Install a CA certificate | not usable |
| [`removeCaCerts`](#removecacerts) | Remove all user CA certificates | delete/expose |
| [`getNotificationListeners`](#getnotificationlisteners) | Who may read work notifications | normal |
| [`setNotificationListeners`](#setnotificationlisteners) | Set who may read work notifications | delete/expose |
| [`setQuietMode`](#setquietmode) | Pause the work profile, from inside it | normal |
| [`main.setQuietMode`](#mainsetquietmode) | Pause or resume the work profile | normal |
| [`setTransferEntries`](#settransferentries) | Share-menu entries inside the work profile | normal |
| **Network and VPN** | | |
| [`listVpnApps`](#listvpnapps) | VPN apps and the always-on VPN | normal |
| [`setAlwaysOnVpn`](#setalwaysonvpn) | Set or remove the always-on VPN | normal |
| [`getNetBlock`](#getnetblock) | Internet block settings | normal |
| [`setNetBlock`](#setnetblock) | Block the internet for apps | normal |
| [`getDataUsage`](#getdatausage) | Data used per app | normal |
| [`plus.vpnCheck`](#plusvpncheck) | Always-on VPN and lockdown state | normal |
| [`plus.vpnLockdown`](#plusvpnlockdown) | Lockdown on/off for the always-on VPN | normal |
| **Files and sync** | | |
| [`setScreenshotSync`](#setscreenshotsync) | Screenshot sync, work side only | normal |
| [`getSyncOptions`](#getsyncoptions) | Sync options | normal |
| [`setSyncOptions`](#setsyncoptions) | Recordings, extra folders, delete originals | delete/expose |
| [`rescueFiles`](#rescuefiles) | Copy files out of the work profile | not usable |
| [`rescueCancel`](#rescuecancel) | Stop a running file rescue | delete/expose |
| **Automation and schedules** | | |
| [`getAutomation`](#getautomation) | Auto Freeze settings | normal |
| [`setAutomation`](#setautomation) | Change Auto Freeze settings | normal |
| [`setAppRule`](#setapprule) | Per-app Auto Freeze rule | normal |
| [`main.autoFreezeList`](#mainautofreezelist) | Read or replace the Auto Freeze list | normal |
| **Modes** | | |
| [`plus.modes`](#plusmodes) | List modes | normal |
| [`plus.modePut`](#plusmodeput) | Create or replace a mode | normal |
| [`plus.modeDelete`](#plusmodedelete) | Delete a mode | normal |
| [`plus.modeApply`](#plusmodeapply) | Switch mode | normal, app lock, kids mode |
| **Focus and screen time** | | |
| [`plus.focus`](#plusfocus) | Limits, focus session, usage today | normal |
| [`plus.limit`](#pluslimit) | Set a daily limit | normal |
| [`plus.focusStart`](#plusfocusstart) | Start a focus session | normal |
| [`plus.focusEnd`](#plusfocusend) | End the focus session | normal, app lock |
| [`plus.bedtimeSkip`](#plusbedtimeskip) | Skip tonight's scheduled freeze | normal |
| [`plus.unused`](#plusunused) | Apps not used for N days | normal |
| [`plus.usage`](#plususage) | Screen time per app | normal |
| [`plus.calendarMode`](#pluscalendarmode) | Mode during calendar events | normal |
| **Quarantine and privacy** | | |
| [`plus.quarantine`](#plusquarantine) | Quarantine and privacy state | normal |
| [`plus.quarantineSet`](#plusquarantineset) | Put an app in or out of quarantine | normal |
| [`plus.quarantineSetIn`](#plusquarantinesetin) | Online-only-while-open, incognito, friction | normal; incognito on: delete/expose |
| [`plus.deniedGroup`](#plusdeniedgroup) | Refuse a permission group for all apps | normal |
| [`plus.appGroup`](#plusappgroup) | Refuse a permission group for one app | normal |
| [`plus.permissionOverview`](#pluspermissionoverview) | Permissions of every app | normal |
| [`plus.disposable`](#plusdisposable) | Uninstall an app at a set time | delete/expose |
| **Trackers** | | |
| [`plus.trackers`](#plustrackers) | Scan all apps for trackers | normal |
| [`plus.trackersOne`](#plustrackersone) | Scan one app | normal |
| **Notifications** | | |
| [`plus.notifications`](#plusnotifications) | Settings and history | delete/expose |
| [`plus.notificationsSet`](#plusnotificationsset) | Relay / history on or off | normal |
| [`plus.mute`](#plusmute) | Mute an app's notifications | normal |
| [`plus.notificationsClear`](#plusnotificationsclear) | Delete the history | delete/expose |
| [`plus.notificationCounts`](#plusnotificationcounts) | Notifications shown now, per app | normal |
| **Default apps** | | |
| [`plus.handlers`](#plushandlers) | Browsers / mail / maps apps | normal |
| [`plus.setDefault`](#plussetdefault) | Pin a default app | delete/expose |
| **Network filter and internet hours** | | |
| [`plus.dnsFilter`](#plusdnsfilter) | Ad and tracker filter on/off | normal |
| [`plus.dnsLog`](#plusdnslog) | Filter log and rules | delete/expose |
| [`plus.dnsRule`](#plusdnsrule) | Always allow / block a domain | normal |
| [`plus.netSchedule`](#plusnetschedule) | Internet hours for apps | normal |
| **Rules** | | |
| [`plus.rules`](#plusrules) | List rules | normal |
| [`plus.rulePut`](#plusruleput) | Create or replace a rule | normal |
| [`plus.ruleDelete`](#plusruledelete) | Delete a rule | normal |
| **Stats and misc** | | |
| [`plus.summary`](#plussummary) | The Plus tab's status | normal |
| [`plus.stats`](#plusstats) | Statistics counters | normal |
| [`plus.setBool`](#plussetbool) | Work-side switches | normal |
| [`plus.export`](#plusexport) | Export Plus settings | normal |
| [`plus.import`](#plusimport) | Import Plus settings | delete/expose |
| **Updates and look (personal side)** | | |
| [`main.status`](#mainstatus) | State, version, switches | normal |
| [`main.setBool`](#mainsetbool) | Personal-side switches | normal |
| [`main.setTheme`](#mainsettheme) | Light / dark theme | normal |
| [`main.updateCheck`](#mainupdatecheck) | Check for a new version | normal |

---

### Apps and freezing

#### `setFrozen`

Freeze or unfreeze work apps. A frozen app disappears from the launcher and cannot run until it is unfrozen.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps. Shelter itself is skipped. |
| `frozen` | boolean | yes | `true` freezes, `false` unfreezes. |

**Returns:** `failed` (text list): apps that could not be changed. Refused with *Missing argument: packages* / *frozen* if one is left out.
**Access:** normal; unfreezing asks for the app lock. Freezing an app cancels its "unfreeze for N minutes" timer. Sends `apps_frozen` / `apps_unfrozen` for the apps that changed.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setFrozen --es packages com.example.app --ez frozen true
```

#### `unfreezeAll`

Unfreeze every frozen app in the work profile.

**Arguments:** none.
**Returns:** `count` (whole number): apps unfrozen.
**Access:** normal, app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command unfreezeAll
```

#### `freezeScope`

Freeze or unfreeze what Shelter's own automation acts on: the Auto Freeze list, or every app you installed, depending on the `auto_scope` setting (see [`setAutomation`](#setautomation)).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `all` | boolean | no | `true`: act on every app you installed in the work profile (except the keyboard in use) instead of the scope. Default `false`. |
| `frozen` | boolean | yes | `true` freezes, `false` unfreezes. |

**Returns:** `count` (whole number): apps that changed.
**Access:** normal; unfreezing asks for the app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command freezeScope --ez all true --ez frozen true
```

#### `freezeAndLock`

Freeze apps, then lock. With a separate work-profile lock this locks the work profile; otherwise it locks the whole phone.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | What to freeze. Default: the automation's scope (as in `freezeScope`). |

**Returns:** `count` (whole number): apps frozen.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command freezeAndLock
```

#### `timedUnfreeze`

Unfreeze an app now and freeze it again after some minutes. The timer survives a restart (an app whose time ran out while the phone was off is frozen at the next start).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `minutes` | whole number | yes | More than 0. |

**Returns:** nothing extra. Error *Invalid arguments* if `package` is missing or `minutes` ≤ 0.
**Access:** normal, app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command timedUnfreeze --es package com.example.bank --ei minutes 15
```

#### `setSuspended`

Pause or resume apps (Android's "paused app": greyed out, cannot be opened, stays installed). This is what daily limits use.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps. |
| `suspended` | boolean | yes | `true` pauses, `false` resumes. |

**Returns:** `failed` (text list): apps Android would not change.
**Access:** normal; resuming asks for the app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setSuspended --es packages com.example.game --ez suspended true
```

#### `restartApp`

Stop everything an app is running (it is frozen and unfrozen at once), like "force stop".

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. Must not be frozen. |

**Returns:** nothing extra. Errors: *Invalid package*, *The app is frozen*.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command restartApp --es package com.example.app
```

#### `clearData`

Delete all data of a work app (Android 9 or later). The answer comes at once; the clearing finishes in the background.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** nothing extra. Errors: *Invalid package*, *Needs Android 9 or later*.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command clearData --es package com.example.app
```

#### `setUninstallBlocked`

Stop an app from being uninstalled, or allow it again.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `blocked` | boolean | yes | `true` blocks uninstalling. |

**Returns:** nothing extra.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setUninstallBlocked --es package com.example.app --ez blocked true
```

#### `enableSystemApps`

Turn on system apps that exist on the phone but are not enabled in the work profile (a preinstalled browser, camera, gallery…), and unfreeze them. Only works for system apps.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The system apps. |

**Returns:** `failed` (text list).
**Access:** normal, app lock (it unfreezes).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command enableSystemApps --es packages com.android.chrome
```

#### `getAppDetails`

Everything Shelter knows about one work app.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `versionName` | text | |
| `versionCode` | long number | |
| `firstInstall`, `lastUpdate` | long number | time |
| `hidden` | boolean | frozen |
| `suspended` | boolean | paused |
| `system` | boolean | a system app |
| `uninstallBlocked` | boolean | |
| `calendarAllowed` | boolean | Android 10+; see `setCalendarAllowed` |
| `autoRule` | whole number | its Auto Freeze rule (see `setAppRule`) |
| `usageAccess` | boolean | Shelter has usage access in the work profile |
| `storageApp`, `storageData`, `storageCache` | long number | bytes; only with usage access |
| `permissions` | text list | the "dangerous" permissions it asks for |
| `permissionLabels` | text list | their names, same order |
| `permissionStates` | number list *(json only)* | per permission: 0 the app may ask, 1 granted by Shelter, 2 denied by Shelter |
| `permissionGranted` | number list *(json only)* | per permission: 1 currently granted, 0 not |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getAppDetails --es package com.example.app
```

#### `getInstallStates`

Whether each app is installed, frozen or missing in the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps. |

**Returns:** `states` (number list, *json only*), one per package in the same order: `0` unknown to the phone, `1` not installed in the work profile, `2` installed, `3` frozen.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getInstallStates --es packages com.whatsapp,com.example.app
```

#### `getStorage`

Storage used in the work profile, by one app or by all of them. Needs Android 8 and usage access for Shelter inside the work profile (otherwise `ok=false` with `needsUsageAccess=true`).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no | One app. Leave out for all apps. |

**Returns** with `package`: `app`, `data`, `cache` (long numbers, bytes).
**Returns** without: `labels` (text list, largest first), `app`, `data`, `cache` (number lists, *json only*, same order), `total` (long: data + cache of all), `files` (long: bytes in the profile's shared storage).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getStorage --es package com.example.app
```

#### `plus.listApps`

The work apps you installed (and updated system apps), sorted by name.

**Arguments:** none.
**Returns:** `packages` (text list), `labels` (text list), `frozen` (boolean list, *json only*), `paused` (boolean list, *json only*), all in the same order.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.listApps
```

#### `plus.installed`

Which of the given apps exist in the work profile (system apps included).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps to look for. |

**Returns:** `packages` (text list): the ones that are there.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.installed --es packages com.whatsapp,com.example.mail
```

#### `setPermission`

Grant, deny or reset one permission of a work app. Since Android 12 Shelter may deny, but not grant, camera, microphone, location and body sensors.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `permission` | text | yes | Full name, e.g. `android.permission.CAMERA`. |
| `state` | whole number | yes | `0` the app may ask again, `1` granted, `2` denied. |

**Returns:** nothing extra. Errors: *Invalid state*, *The system does not let Shelter set this permission*.
**Access:** normal for `state` 0 and 2; granting (`state` = 1) needs delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setPermission --es package com.example.app --es permission android.permission.CAMERA --ei state 2
```

#### `setCalendarAllowed`

For calendar apps (Android 10+): let the same app in your personal profile show this work app's events.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The calendar app. |
| `allowed` | boolean | yes | |

**Returns:** nothing extra.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setCalendarAllowed --es package com.example.calendar --ez allowed true
```

#### `main.launch`

Unfreeze a work app and open it, like its home-screen shortcut. Answered by the personal side, which hands the request on: `ok=true` means the request was handed over, not that the app is already on screen.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** nothing extra. Refused with *Missing argument: package*.
**Access:** normal, app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.launch --es package com.example.app
```

#### `main.groups`

The app groups (kept by Shelter in the personal profile) and their apps.

**Arguments:** none.
**Returns:** `names` (text list: the group names; they never contain commas), `members` (object, *json only*: `{ "<group>": ["<package>", …] }`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.groups
```

#### `main.group`

Freeze or unfreeze every app of a group. Shelter runs `setFrozen` in the work profile with the group's apps; the result's `command` stays `main.group`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | yes | The group's name, exactly as shown in Shelter (upper/lower case matters). |
| `frozen` | boolean | yes | `true` freezes, `false` unfreezes. |

**Returns:** `failed` (text list), as for `setFrozen`. Error *Shelter: there is no group with that name.*
**Access:** normal; unfreezing asks for the app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.group --es name Social --ez frozen true
```

---

### Profile, policies and lock

#### `getStatus`

The work profile's status.

**Arguments:** none.
**Returns:** `profileOwner` (boolean, `true`), `userId` (whole number), `installed`, `frozen`, `suspended` (whole numbers: app counts, system apps included), `maxFailedForWipe` (whole number, 0 = off), `unifiedLock` (boolean, Android 9+: the work profile uses the phone's lock), `alwaysOnVpn` (text, missing if none), `alwaysOnVpnLockdown` (boolean, Android 10+), `permissionPolicy` (whole number, see `setPermissionPolicy`), `policies` (object, *json only*, as in `getPolicies`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getStatus
```

#### `getPolicies`

All policy switches and their current values.

**Arguments:** none.
**Returns:** `policies` (object, *json only*): `{ "<key>": true/false, … }` for every key in the table below.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getPolicies
```

#### `setPolicy`

Set one policy switch of the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `key` | text | yes | One of the keys below. |
| `value` | boolean | yes | |

| Key | Default | On means |
|---|---|---|
| `block_clipboard_out` | off | Block pasting work content outside |
| `share_work_to_personal` | **on** | Work apps can share to personal apps |
| `share_personal_to_work` | **on** | Personal apps can share to work apps |
| `links_work_to_personal_web` | **on** | Web links: work to personal |
| `links_work_to_personal_other` | off | Maps, mail and phone links: work to personal |
| `links_personal_to_work_other` | off | Maps, mail and phone links: personal to work |
| `pick_work_from_personal` | off | Personal apps may pick work files |
| `block_caller_id` | off | Hide work contacts from caller ID |
| `allow_bluetooth_sharing` | off | Allow Bluetooth sharing from work apps |
| `block_notification_listeners` | off | Keep work notifications from personal apps (see `setNotificationListeners`) |
| `block_screenshots` | off | Block screenshots |
| `block_camera` | off | Switch off the camera |
| `block_location` | off | Switch off location |
| `block_add_accounts` | off | Block adding accounts |
| `block_install_apps` | off | Block installing apps |
| `block_uninstall_apps` | off | Block uninstalling apps |
| `block_unknown_sources` | off | Block installs from outside an app store |
| `block_printing` | off | Block printing (Android 9+) |
| `hide_lockscreen_notifications` | off | Hide work notification content on the lock screen |
| `backup_service` | off | Android backup for the work profile (Android 8+) |
| `block_outgoing_calls` | off | Block outgoing calls from work apps |

**Returns:** nothing extra. Errors: *Unknown policy …*, or Android's reason (the old value is kept).
**Access:** delete/expose (it can switch protections off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setPolicy --es key block_camera --ez value true
```

#### `setProfileName`

Rename the work profile (the name Android shows).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | yes | Not empty. |

**Returns:** nothing extra.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setProfileName --es name Office
```

#### `lockNow`

Lock now: the work profile if it has its own lock, otherwise the whole phone.

**Arguments:** none. **Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command lockNow
```

#### `setMaxFailedForWipe`

Delete the work profile after this many wrong attempts at its lock.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `count` | whole number | yes | `0` = off. |

**Returns:** nothing extra.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setMaxFailedForWipe --ei count 10
```

#### `wipeProfile`

**Deletes the work profile and everything in it, immediately.** There is no prompt on the phone; the only safeguard is the extra below, which must be spelled out. The personal profile is not touched.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `confirm` | text | yes | Exactly `WIPE`. Otherwise the answer is *wipeProfile deletes the work profile: add the extra confirm=WIPE*. |

**Returns:** nothing extra (the profile is gone).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command wipeProfile --es confirm WIPE
```

#### `setPermissionPolicy`

What happens when a work app asks for a permission.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `policy` | whole number | yes | `0` ask the user, `1` grant automatically, `2` deny automatically. |

**Returns:** nothing extra. Error *Invalid policy*.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setPermissionPolicy --ei policy 0
```

#### `listCaCerts`

The CA certificates installed in the work profile.

**Arguments:** none.
**Returns:** `subjects` (text list): each certificate's subject. Subjects contain commas themselves, so read them from `json`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command listCaCerts
```

#### `installCaCert`

Install a CA certificate. **Not usable from automation apps:** it needs the certificate file as raw bytes (`data`), which neither extras from automation apps nor JSON can carry. Use Shelter's Work profile settings screen.

**Access:** delete/expose.

#### `removeCaCerts`

Remove every CA certificate the user installed in the work profile.

**Arguments:** none. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command removeCaCerts
```

#### `getNotificationListeners`

Which personal apps may read the notifications of work apps.

**Arguments:** none.
**Returns:** `restricted` (boolean: only the listed apps may), `packages` (text list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getNotificationListeners
```

#### `setNotificationListeners`

Set which personal apps may read work notifications: all of them, or only the listed ones.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `restricted` | boolean | yes | `true`: only `packages` (and Android's own listeners) may; `false`: every personal app may. |
| `packages` | package list | no | The allowed personal apps. Empty = none. |

**Returns:** nothing extra.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setNotificationListeners --ez restricted true --es packages com.example.watch
```

#### `setQuietMode`

Ask Android to pause the work profile, from inside the work profile (Android 9+). A paused work profile cannot receive commands, so this one cannot resume it; [`main.setQuietMode`](#mainsetquietmode) can do both and is the one to use.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `enabled` | boolean | yes | `true` pauses. |

**Returns:** `done` (boolean): whether Android accepted. Error *The system does not let Shelter pause the profile: …*.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setQuietMode --ez enabled true
```

#### `main.setQuietMode`

Pause or resume the work profile ("Work apps" off / on), from the personal side, so it also works while the work profile is paused (Android 9+). Android reserves this for the default launcher and privileged apps and decides at run time whether Shelter may do it. When resuming a work profile that has its own lock, Android may ask for it first.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `enabled` | boolean | yes | `true` pauses, `false` resumes. |

**Returns:** `done` (boolean): whether Android accepted the request. Errors: *Needs Android 9 or later*, *No such profile*, *The system does not let Shelter pause the profile: …*.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setQuietMode --ez enabled false
```

#### `setTransferEntries`

Shelter's own entries **inside the work profile**: "Send to personal profile" in share menus and "Open in personal profile" for links. The matching entries of the personal profile are not changed by this command (see [Not yet available](#not-yet-available-as-a-command)).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `share` | boolean | no | Share-menu entry. |
| `links` | boolean | no | Link entry. |

**Returns:** nothing extra.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setTransferEntries --ez share true --ez links false
```

---

### Network and VPN

The work profile has **one VPN slot**. Shelter's internet block, ad filter, "internet only while open" and internet hours all use it, so they cannot run while another app is the work profile's always-on VPN (you get an error naming that app).

#### `listVpnApps`

VPN apps in the work profile and the current always-on VPN.

**Arguments:** none.
**Returns:** `packages`, `labels` (text lists), `current` (text: the always-on VPN app; missing if none or if it is Shelter's own block), `blockActive` (boolean: Shelter's own block holds the slot), `lockdown` (boolean, Android 10+).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command listVpnApps
```

#### `setAlwaysOnVpn`

Make a VPN app the work profile's always-on VPN, or remove it. Shelter's internet block is switched off first.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no | The VPN app. Leave out to remove the always-on VPN. |
| `lockdown` | boolean | no | Block all traffic while the VPN is not connected. |

**Returns:** nothing extra. Errors: *That app is not installed in the work profile*, *That app does not support always-on VPN*.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setAlwaysOnVpn --es package com.example.vpn --ez lockdown true
```

#### `getNetBlock`

Shelter's internet block settings.

**Arguments:** none.
**Returns:** `mode` (whole number: `0` off, `1` only the listed apps, `2` every app), `packages` (text list), `vpnActive` (boolean: a VPN is active right now).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getNetBlock
```

#### `setNetBlock`

Cut work apps off the internet.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | whole number | no | `0` off, `1` only the apps in `packages`, `2` every work app. |
| `packages` | package list | no | The list used by mode `1`. |

**Returns:** nothing extra. On error the old settings are kept.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setNetBlock --ei mode 1 --es packages com.example.game
```

#### `getDataUsage`

Mobile and Wi-Fi data used per work app, largest first.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | whole number | no | How far back. Default `30`. |

**Returns:** `labels`, `packages` (text lists), `wifi`, `mobile` (number lists, *json only*, bytes, same order).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getDataUsage --ei days 7
```

#### `plus.vpnCheck`

Is the work profile's VPN set up to come back by itself?

**Arguments:** none.
**Returns:** `alwaysOn` (text: the always-on VPN app, `""` if none), `lockdown` (boolean, Android 10+), `vpnActive` (boolean).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnCheck
```

#### `plus.vpnLockdown`

Switch lockdown (no traffic without the VPN) on or off for the current always-on VPN.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** nothing extra. Error if no always-on VPN is set.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnLockdown --ez on true
```

---

### Files and sync

#### `setScreenshotSync`

Switch screenshot sync **on the work side only**. The personal side keeps its own copy of the setting (which decides whether pictures are accepted and whether the link is offered), and this command does not change it. **To switch screenshot sync from an automation app, use the older actions `SCREENSHOT_SYNC_ON`, `SCREENSHOT_SYNC_OFF` or `SCREENSHOT_SYNC_TOGGLE`** ([Older entry points](#older-entry-points)), which change both sides.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `enabled` | boolean | yes | |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setScreenshotSync --ez enabled true
```

#### `getSyncOptions`

What screenshot sync copies.

**Arguments:** none.
**Returns:** `recordings` (boolean: screen recordings too), `delete` (boolean: delete the work copy after copying), `folders` (text list: extra folders), `allFiles` (boolean: Shelter has "all files" access in the work profile), `available` (text list: folders of the work profile that hold pictures or videos, e.g. `DCIM/Camera/`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getSyncOptions
```

#### `setSyncOptions`

Change what screenshot sync copies. Only the arguments you send are changed.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `recordings` | boolean | no | Copy screen recordings too. |
| `delete` | boolean | no | Delete the work copy after copying (keep only one copy). |
| `folders` | text list | no | More folders to copy new photos and videos from, written like `available` in `getSyncOptions` (e.g. `DCIM/Camera/`). |

**Returns:** nothing extra. **Access:** delete/expose (it can delete work files or copy more of them out).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setSyncOptions --ez recordings true --esa folders DCIM/Camera/
```

#### `rescueFiles`

Copy files out of the work profile. **Not usable from automation apps:** it needs a receiver object inside Shelter. Use Files → rescue on the Plus tab.

**Access:** delete/expose.

#### `rescueCancel`

Stop a file rescue that is running.

**Arguments:** none. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command rescueCancel
```

---

### Automation and schedules (original Shelter)

Shelter's own Auto Freeze runs inside the work profile without any other app: daily freeze and unfreeze times (also the "bedtime" on the Focus page), freezing after a restart, after the screen was off, or after you leave an app.

#### `getAutomation`

The Auto Freeze settings.

**Arguments:** none.
**Returns:** `settings` (object, *json only*, keys as in `setAutomation`), `usageAccess` (boolean: needed for "after leaving an app").
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getAutomation
```

#### `setAutomation`

Change Auto Freeze settings. Only the keys you send are changed; alarms and the watcher are updated at once.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `auto_scope` | whole number | no | What the automation freezes: `0` the Auto Freeze list, `1` every app you installed in the work profile. |
| `auto_freeze_on_boot` | boolean | no | Freeze after the phone restarts. |
| `auto_schedule_freeze` | minute of day | no | Freeze every day at this time; `-1` off. |
| `auto_schedule_unfreeze` | minute of day | no | Unfreeze every day at this time; `-1` off. |
| `auto_screen_off_minutes` | whole number | no | Freeze after the screen has been off this long; `-1` off. |
| `auto_close_minutes` | whole number | no | Freeze an app this long after you leave it; `0` = right away (after about 10 seconds); `-1` off. |
| `auto_freeze_list` | text list | no | The work profile's copy of the Auto Freeze list. Shelter overwrites this copy with the personal side's list whenever you open the Automation page or edit the list, so **use [`main.autoFreezeList`](#mainautofreezelist) to change the list**. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setAutomation --ei auto_schedule_freeze 1350 --ei auto_schedule_unfreeze 420
```

#### `setAppRule`

The Auto Freeze rule of one app.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `rule` | whole number | no | `-1` follow the general settings (default), `-2` never freeze by itself, `0` or more: freeze this many minutes after the app was left, whatever the general settings say. A number as text (`5`) is converted. |

**Returns:** `usageAccess` (boolean). Error *Invalid arguments* for `rule` below `-2`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setAppRule --es package com.example.app --ei rule 5
```

#### `main.autoFreezeList`

Read the Auto Freeze list, or replace it. The list is kept by Shelter in the personal profile; a new list is also handed to the work profile at once (if it cannot be reached, it gets the list the next time you open the Automation page).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The new list. Leave out to only read it; an empty text empties the list. |

**Returns:** `packages` (text list): the list (after the change).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.autoFreezeList --es packages com.example.game,com.example.chat
```

---

### Modes

A mode is a named set of work apps that switch together (Work, Weekend, Kids…). Switching to a mode unfreezes its apps and freezes the apps of the other modes; apps in no mode are never touched. A mode can also list personal apps (switched through Shizuku, which must be running and allowed) and can switch itself on at a time of day.

#### `plus.modes`

List the modes.

**Arguments:** none.
**Returns:** `modes` (list of objects, *json only*), `current` (text: the **id** of the current mode, `""` = none). Each mode:

| Field | Type | Meaning |
|---|---|---|
| `id` | text | Unique id. |
| `name` | text | |
| `color` | whole number | Not used by the app at the moment. |
| `apps` | text list | Work apps of the mode. |
| `personal` | text list | Personal apps of the mode. |
| `kids` | boolean | A kids mode: only the owner can leave it. |
| `minute` | minute of day | Switch on by itself at this time; `-1` = no schedule. |
| `days` | days | On which weekdays (default `127`). |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modes
```

#### `plus.modePut`

Create a mode, or replace one with the same `id`. **The whole mode is replaced:** fields you leave out are reset (empty app lists, no schedule). To change one field, read the mode with `plus.modes` first and send it back complete.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | object | yes | The mode, with the fields shown under `plus.modes`. Leave out `id` (or send `""`) to create a new mode. `apps` and `personal` must be JSON arrays. Defaults: `name` `"?"`, `kids` `false`, `minute` `-1`, `days` `127`. |

**Returns:** `id` (text): the mode's id. Refused with *Missing argument: mode (a JSON object in args)* without `mode`.
**Access:** normal. Needs the `args` JSON.

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modePut --es args "{\"mode\":{\"name\":\"Work\",\"apps\":[\"com.example.mail\",\"com.example.chat\"],\"minute\":540,\"days\":31}}"'
```

#### `plus.modeDelete`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The mode's id. If it is the current mode, there is no current mode afterwards. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modeDelete --es id lq3k2x9a
```

#### `plus.modeApply`

Switch to a mode, by name or by id. `name` wins if both are given. **With neither, or with `name` = `""`, Shelter switches to "no mode", which unfreezes the apps of every mode.** A notification offers to undo the switch for a minute (if "Offer to undo" is on). The mode's personal apps are switched through the link and Shizuku.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | no | The mode's name, any upper/lower case. |
| `id` | text | no | The mode's id. |

**Returns:** `name` (text: the new mode's name, `""` = none), `kids` (boolean), `personalOn`, `personalOff` (text lists: personal apps to be turned on/off).
Errors: *No mode called …*, *Unknown mode*, and, while a kids mode is on and the owner did not unlock, *Kids mode is on. Only the owner can switch modes: open Shelter and unlock it.* with `kidsLocked=true`.
**Access:** normal, app lock, kids mode (see [Setup and safety](#what-is-refused-and-when-shelter-asks-first)).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modeApply --es name Work
```

---

### Focus and screen time

Screen time is measured inside the work profile, from local midnight, and needs **usage access for Shelter inside the work profile** (Focus page → give access). Without it, `plus.unused` and `plus.usage` answer `noAccess=true`.

#### `plus.focus`

Limits, the focus session and today's usage.

**Arguments:** none.
**Returns:** `limits` (object, *json only*: `{ "<package>": minutes }`), `limitedToday` (text list: apps paused by their limit today), `focusUntil` (long: end of the running session, time; `0` = none), `friction` (text list), `bedtimeSkipped` (boolean: tonight's scheduled freeze is skipped), `weekly` (boolean: weekly report on), `calendarMode` (text: mode id, `""` = off), `usageAccess` (boolean), `usageToday` (object, *json only*: `{ "<package>": milliseconds }`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.focus
```

#### `plus.limit`

Set a daily limit for one app. When the app has been on screen that long today, it is paused until midnight and `limit_reached` is sent.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `minutes` | whole number | yes | Minutes per day. `0` removes the limit (and gives the app back at once if it was paused by it). |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.limit --es package com.example.game --ei minutes 60
```

#### `plus.focusStart`

Start a focus session: freeze apps for some minutes, then give them back. A session already running ends first.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `minutes` | whole number | yes | More than 0. |
| `packages` | package list | no | What to freeze. Default: the apps Auto Freeze acts on (minus those set to "never"). |

**Returns:** `frozen` (whole number: apps frozen), `until` (long: end, time).
Errors: *Invalid time*; *Nothing to freeze: add apps to the Auto Freeze list first…*.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.focusStart --ei minutes 25
```

#### `plus.focusEnd`

End the focus session now and unfreeze its apps.

**Arguments:** none. **Returns:** nothing extra. **Access:** normal, app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.focusEnd
```

#### `plus.bedtimeSkip`

Skip today's scheduled daily freeze (`auto_schedule_freeze`, the "bedtime" on the Focus page), or undo the skip.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `skip` | boolean | yes | `true` skips today, `false` cancels the skip. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.bedtimeSkip --ez skip true
```

#### `plus.unused`

Work apps not used for a number of days.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | whole number | no | Default `30`. |

**Returns:** `packages`, `labels` (text lists), `lastUsed` (number list, *json only*: time last used, `0` = not in the last year). Or `noAccess=true`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.unused --ei days 60
```

#### `plus.usage`

Screen time per work app, most used first. Only apps with at least one minute are listed.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | whole number | no | `1` (default) = today since midnight; more = the last N days. |

**Returns:** `packages`, `labels` (text lists), `millis` (number list, *json only*: milliseconds on screen). Or `noAccess=true`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.usage --ei days 7
```

#### `plus.calendarMode`

Switch to a mode while an event in the work profile's calendar is running (not all-day events, not events marked "free"), and back to the previous mode afterwards.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | text | yes | The mode's **id** (from `plus.modes`); `""` switches the calendar rule off. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.calendarMode --es mode lq3k2x9a
```

---

### Quarantine and privacy

Permission groups used below: `camera`, `microphone`, `location`, `contacts`, `phone`, `sms`, `nearby`, `sensors`, `activity`, `calendar`, `media`, `notifications`.

#### `plus.quarantine`

The quarantine and privacy state.

**Arguments:** none.
**Returns:** `quarantine`, `fgNet`, `incognito`, `deniedGroups` (text lists), `strict` (boolean: strict start for new apps), `shake` (boolean: shake to freeze), `undo` (boolean: offer to undo), `usageAccess` (boolean), `disposable` (object, *json only*: `{ "<package>": time }`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.quarantine
```

#### `plus.quarantineSet`

Put an app in quarantine, or let it out. A quarantined app is refused camera, microphone, location, contacts, phone, sms, nearby, sensors, activity and calendar; it only has internet while it is open; and it is frozen right after you leave it (if it had no Auto Freeze rule of its own). Letting it out undoes all of that.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.quarantineSet --es package com.example.app --ez on true
```

#### `plus.quarantineSetIn`

Add an app to, or remove it from, one of three lists.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `list` | text | yes | `fgNet`: internet only while the app is open. `incognito`: its data is wiped when you leave it for 2 minutes (Android 9+). `friction`: unfreezing it in Shelter makes you wait ten seconds. |
| `package` | text | yes | The app. |
| `on` | boolean | yes | |

**Returns:** nothing extra. Error *Unknown list …*.
**Access:** normal; `list=incognito` with `on=true` needs delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.quarantineSetIn --es list fgNet --es package com.example.app --ez on true
```

#### `plus.deniedGroup`

Refuse a permission group to every work app, now and for apps installed later (a profile-wide switch).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `group` | text | yes | A group name (list above). |
| `denied` | boolean | yes | |

**Returns:** nothing extra. Error *Unknown group …*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.deniedGroup --es group location --ez denied true
```

#### `plus.appGroup`

Refuse one permission group to one app, or give it back to the app's own asking.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `group` | text | yes | A group name. |
| `deny` | boolean | yes | `true` refuses; `false` lets the app ask again. |

**Returns:** nothing extra. Error *Invalid arguments*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.appGroup --es package com.example.app --es group camera --ez deny true
```

#### `plus.permissionOverview`

Every work app with the permission groups it asked for.

**Arguments:** none.
**Returns:** `apps` (list of objects, *json only*): `package`, `label`, `granted`, `refused`, `ask` (lists of group names).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.permissionOverview
```

#### `plus.disposable`

Make an app disposable: at the given time Shelter uninstalls it (or, where Android insists on asking, freezes it and tells you).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `expiry` | long number | yes | When (time, milliseconds). `0` or less: no longer disposable. Send it as a real long number (MacroDroid *Long*, adb `--el`, JSON number): a 13-digit text is not converted and counts as `0`, which removes the date. |

**Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.disposable --es package com.example.app --el expiry 1767225600000
```

---

### Trackers

#### `plus.trackers`

Look inside every work app for known tracker libraries. Results are kept per app version, so the first run can take a while and later runs are quick.

**Arguments:** none.
**Returns:** `apps` (list of objects, *json only*, most trackers first): `package`, `label`, `trackers` (text list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.trackers
```

#### `plus.trackersOne`

The trackers in one app.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `trackers` (text list; empty if none or the app is not installed).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.trackersOne --es package com.example.app
```

---

### Notifications

Muting, the history and the counts need **notification access for Shelter inside the work profile** (Notifications page). Showing work notifications in the personal profile ("relay", for watches) also needs the link.

#### `plus.notifications`

The notification settings and the history.

**Arguments:** none.
**Returns:** `relay` (boolean), `history` (boolean), `muted` (text list), `access` (boolean: Shelter has notification access), `link` (boolean: the link to the personal side is up right now), `items` (text: a JSON array of the history, newest first, up to 200 entries, each `{"p": package, "l": app name, "t": title, "b": text (up to 300 characters), "w": time}`).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.notifications
```

#### `plus.notificationsSet`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `key` | text | yes | `relay`: show work notifications in the personal profile. `history`: keep a history. |
| `value` | boolean | yes | |

**Returns:** nothing extra. Error *Unknown switch*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.notificationsSet --es key relay --ez value true
```

#### `plus.mute`

Mute a work app: its notifications are removed the moment they appear.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.mute --es package com.example.chat --ez on true
```

#### `plus.notificationsClear`

Delete the notification history.

**Arguments:** none. **Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.notificationsClear
```

#### `plus.notificationCounts`

How many notifications each work app shows right now (group summaries not counted). Empty without notification access.

**Arguments:** none.
**Returns:** `counts` (object, *json only*): `{ "<package>": number }`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.notificationCounts
```

---

### Default apps

Which browser, mail or maps app work apps open links with.

#### `plus.handlers`

The apps that can handle a kind of link, and the pinned one.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `kind` | text | no | `browser` (default), `mail` or `maps`. |

**Returns:** `packages`, `labels`, `activities` (text lists, same order), `current` (text: pinned app, `""` = none).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.handlers --es kind browser
```

#### `plus.setDefault`

Pin a default app for a kind of link, or unpin.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `kind` | text | no | `browser` (default), `mail` or `maps`. |
| `package` | text | no | The app. Leave out or `""` to unpin. |
| `activity` | text | with `package` | The entry from `activities` at the same position as the app in `plus.handlers`. |

**Returns:** nothing extra. **Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setDefault --es kind browser --es package com.example.browser --es activity com.example.browser.MainActivity
```

---

### Network filter and internet hours

#### `plus.dnsFilter`

Switch the ad and tracker filter for work apps on or off, or choose how cut-off apps are blocked. Uses the VPN slot.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes, unless `soft` is sent | `true` on, `false` off. Without `on` and `soft` the command is refused (*Missing argument: on*). |
| `soft` | boolean | no | If sent, **only** this is changed: `true` keeps the filter running while apps are cut off and blocks those apps by refusing their lookups; `false` gives cut-off apps a full block and pauses the filter. |

**Returns:** `on` (boolean). On error the filter stays off.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.dnsFilter --ez on true
```

#### `plus.dnsLog`

The filter's log (the last 400 lookups since the work profile's Shelter started) and your domain rules.

**Arguments:** none.
**Returns:** `apps` (text list: app names), `domains` (text list), `times` (number list, *json only*), `blocked` (boolean list, *json only*), `blockedCount`, `allowedCount` (long numbers), `running` (boolean), `on`, `soft` (booleans), `allow`, `block` (text lists: your rules).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.dnsLog
```

#### `plus.dnsRule`

Always allow or always block a domain (and its subdomains), or go back to the built-in list.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `domain` | text | yes | e.g. `ads.example.com`. |
| `rule` | text | no | `allow`, `block`, or `clear` (default). |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.dnsRule --es domain ads.example.com --es rule block
```

#### `plus.netSchedule`

Internet hours: the chosen work apps have no internet between `from` and `to` every day (the window can cross midnight). Uses the VPN slot. Without `packages` this only reads the settings.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | to change | The apps. Empty text = none. |
| `from` | minute of day | with a non-empty `packages` | Start of the blocked time (`-1` = off). |
| `to` | minute of day | with a non-empty `packages` | End of the blocked time (`-1` = off). |

**Returns:** `packages` (text list), `from`, `to` (whole numbers), `now` (boolean: the window is active right now). With apps in `packages` but no `from` or `to`, the command is refused (*Missing argument: from*). An empty `packages` clears the apps.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netSchedule --es packages com.example.game --ei from 1320 --ei to 420
```

---

### Rules

Rules are "when this happens, do that", run by Shelter inside the work profile without another app.

| Trigger | When |
|---|---|
| `charging_on`, `charging_off` | The phone starts / stops charging |
| `wifi_on`, `wifi_off` | Wi-Fi connects / disconnects |
| `bt_on`, `bt_off` | A Bluetooth device connects / disconnects |
| `headset_on`, `headset_off` | Headphones are plugged in / unplugged |
| `screen_on` | The screen turns on |
| `time` | A time of day (`minute`) |

| Action | Does |
|---|---|
| `freeze_auto` | Freeze the Auto Freeze list |
| `freeze_all` | Freeze every work app |
| `unfreeze_all` | Unfreeze every work app |
| `mode:<id>` | Switch to the mode with that **id** (from `plus.modes`) |
| `focus:<minutes>` | Start a focus session, e.g. `focus:25` |

#### `plus.rules`

**Arguments:** none.
**Returns:** `rules` (list of objects, *json only*): `id`, `trigger`, `action` (text), `minute` (whole number), `enabled` (boolean).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rules
```

#### `plus.rulePut`

Create a rule, or replace the rule with the same `id`. Shelter does not check the trigger and action names, so copy them exactly.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | no | Leave out to create a new rule. |
| `trigger` | text | yes | From the table above. |
| `action` | text | yes | From the table above. |
| `minute` | minute of day | for `time` | Default `-1`. |
| `enabled` | boolean | no | Default `true`; `false` pauses the rule. |

**Returns:** `id` (text): the rule's id.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rulePut --es trigger charging_off --es action freeze_auto
```

#### `plus.ruleDelete`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The rule's id. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.ruleDelete --es id lq3m0b7c
```

---

### Stats and misc

#### `plus.summary`

The status shown at the top of the Plus tab.

**Arguments:** none.
**Returns:** `apps`, `frozen`, `paused` (whole numbers), `mode` (text: current mode's **name**, `""` = none), `focusUntil` (long, `0` = no session), `quarantined`, `limits`, `autoFreeze` (whole numbers: apps quarantined, apps with a limit, apps Auto Freeze acts on).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.summary
```

#### `plus.stats`

The statistics counters **of the work profile** (the Statistics page adds the personal side's own counters).

**Arguments:** none.
**Returns:** `stats` (object, *json only*) with long numbers: `stat_freezes`, `stat_unfreezes`, `stat_focus_minutes`, `stat_focus_sessions`, `stat_mode_switches`, `stat_clones`, `stat_limits_reached`, `stat_quarantined`, `stat_files_sent`, `stat_blocked_lookups`, `stat_shakes`, `stat_first_use` (time).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.stats
```

#### `plus.setBool`

Switches kept in the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `key` | text | yes | See below. |
| `value` | boolean | yes | |

| Key | Switch |
|---|---|
| `plus_shake` | Shake to freeze (freezes the Auto Freeze list) |
| `plus_undo` | Offer to undo after a rule, mode switch or shake changed apps |
| `plus_weekly_report` | Weekly report (Sundays 18:00) |
| `plus_strict_new` | Strict start: new apps start with camera, microphone, location and contacts refused |
| `plus_strip_location` | Remove the location from photos sent out of the work profile (work copy only; prefer `main.setBool`, which sets both) |

**Returns:** nothing extra. Error *Unknown switch …*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setBool --es key plus_shake --ez value true
```

#### `plus.export`

Export the Shelter Plus settings kept in the work profile (modes, limits, rules, quarantine lists, filter rules…). Private and momentary entries (notification history, running sessions, caches) are left out.

**Arguments:** none.
**Returns:** `json` (text): `{ "plus_…": {"t": "b"|"i"|"l"|"s", "v": value}, … }`. Because this key is also called `json`, the `json` extra of the result holds the whole result: parse it, then read its `json` field.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.export
```

#### `plus.import`

Import what `plus.export` produced. Only `plus_…` entries are taken; alarms, the watcher and the VPN are brought in line afterwards.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `json` | text | yes | The exported text. |

**Returns:** `count` (whole number: settings taken over).
**Access:** delete/expose.

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.import --es json "{\"plus_shake\":{\"t\":\"b\",\"v\":true}}"'
```

---

### Updates and look (main.\*)

These four are answered by Shelter in the personal profile and work even when the work profile is paused. The other personal-side commands are listed with their feature: [`main.launch`](#mainlaunch), [`main.groups`](#maingroups) and [`main.group`](#maingroup) under Apps and freezing, [`main.setQuietMode`](#mainsetquietmode) under Profile, policies and lock, [`main.autoFreezeList`](#mainautofreezelist) under Automation and schedules.

#### `main.status`

Shelter's state as the personal side knows it.

**Arguments:** none.
**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `mode` | text | Current mode's name (`""` = none) |
| `kids` | boolean | It is a kids mode |
| `focus` | boolean | A focus session is running |
| `focusUntil` | long number | Last reported end of a session (time) |
| `minutesToday` | long number | Minutes in work apps today; `-1` = unknown |
| `notificationCounts` | text | JSON object `{ "<package>": number }` of work notifications shown |
| `version` | text | Shelter Plus version |
| `apiVersion` | whole number | `1` |
| `dangerousAllowed` | boolean | "Allow commands that can delete or expose data" is on |
| `eventsOn` | boolean | "Tell automation apps what happens" is on |
| `link` | boolean | "Sync Work Screenshots" is switched on (the setting, not whether the link is up right now) |

`mode`, `kids`, `focus`, `focusUntil`, `minutesToday` and `notificationCounts` are the **last state the work profile reported over the link**. Without "Sync Work Screenshots" they can be out of date.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.status
```

#### `main.setBool`

Switches kept in the personal profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `key` | text | yes | See below. |
| `value` | boolean | yes | |

| Key | Switch (Look and feel unless noted) |
|---|---|
| `plus_list_grid` | Grid of icons |
| `plus_list_compact` | Compact rows |
| `plus_list_swipe` | Swipe actions |
| `plus_list_grey` | Grey icons for frozen apps |
| `plus_haptics` | Vibration |
| `plus_sounds` | Clicks |
| `plus_egg` | Hatching egg |
| `plus_simple_view` | Simple view of the Plus tab |
| `plus_seasonal` | Festival greetings |
| `plus_update_auto` | Updates page: check once a day (needed for `update_available`) |
| `plus_strip_location` | Quarantine page: remove the location from photos (sets the work profile's copy too) |
| `api_events` | Automation: "Tell automation apps what happens" |

**Returns:** nothing extra. Error *Unknown switch …*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setBool --es key plus_update_auto --ez value true
```

#### `main.setTheme`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `theme` | whole number | yes | `0` follow the system, `1` light, `2` dark. |

**Returns:** nothing extra. Error if out of range. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setTheme --ei theme 2
```

#### `main.updateCheck`

Ask the project's GitHub releases for the newest version (needs internet). It only checks; downloading and installing are done on the Updates page.

**Arguments:** none.
**Returns:** `latest` (text: newest release tag), `installed` (text: your version), `newer` (boolean). On a network problem `ok=false` with the reason.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.updateCheck
```

---

## Not yet available as a command

These can be done on Shelter's screens but have no command (or only a partial one). Where an older entry point covers it, it is named.

| Feature | Workaround |
|---|---|
| Create, rename or edit app groups (`main.groups` lists them, `main.group` freezes them) | Shelter tab only |
| Screenshot sync on/off for **both** sides | Actions `SCREENSHOT_SYNC_ON` / `_OFF` / `_TOGGLE` |
| Share-menu and link entries of the **personal** profile ("Send to work profile", "Open in work profile") | Settings screen only |
| Install / clone apps into the work profile, install an APK, uninstall a work app, "Two accounts" | Shelter tab / Plus tab |
| Install a CA certificate | Work profile settings (the command needs raw bytes) |
| Cross-profile widgets, connected apps | Shelter screens |
| File Shuttle, sending or moving files and folders, folder sync from personal to work, file rescue | Files page |
| Verification-code copy ("Two accounts" page) | Plus tab |
| Shelter's own lock, "Lock work apps opened through Shelter", calculator disguise, decoy | Deliberately screen-only |
| Leaving a kids mode without the owner | Deliberately impossible |
| Backing up and restoring all of Shelter's settings | Settings screen (`plus.export` / `plus.import` cover only the Plus settings of the work profile) |
| Downloading and installing an update | Updates page (`main.updateCheck` only checks) |

---

## Older entry points

These still work and obey "Let other apps control Shelter", but they send **no result**, and they cover only a few actions. The COMMAND door above is the complete one.

### Actions (ApiActivity)

Send an activity intent to package `net.typeblog.shelter`, class `net.typeblog.shelter.ui.ApiActivity`, with one of these actions:

| Action | Extras | Does |
|---|---|---|
| `net.typeblog.shelter.api.FREEZE_ALL` | | Freeze the Auto Freeze list |
| `net.typeblog.shelter.api.UNFREEZE_ALL` | | Unfreeze everything (app lock) |
| `net.typeblog.shelter.api.FREEZE_EVERYTHING` | | Freeze every app you installed (except the keyboard in use) |
| `net.typeblog.shelter.api.FREEZE_ALL_AND_LOCK` | | Freeze the Auto Freeze list and lock |
| `net.typeblog.shelter.api.LOCK` | | Lock |
| `net.typeblog.shelter.api.FREEZE_APP` | `package` (text) | Freeze one app |
| `net.typeblog.shelter.api.UNFREEZE_APP` | `package` (text), `minutes` (whole number, optional) | Unfreeze one app, for some minutes if given (app lock) |
| `net.typeblog.shelter.api.LAUNCH_APP` | `package` (text) | Unfreeze and open an app |
| `net.typeblog.shelter.api.FREEZE_GROUP` | `group` (text: group name) | Freeze a group |
| `net.typeblog.shelter.api.UNFREEZE_GROUP` | `group` (text) | Unfreeze a group (app lock) |
| `net.typeblog.shelter.api.SCREENSHOT_SYNC_ON` / `_OFF` / `_TOGGLE` | | Screenshot sync, both sides |
| `net.typeblog.shelter.api.SWITCH_MODE` | `mode` (text: name, `""` = no mode) | Switch mode (app lock, kids mode) |
| `net.typeblog.shelter.api.FOCUS` | `minutes` (whole number, default 25) | Start a focus session |
| `net.typeblog.shelter.api.FOCUS_END` | | End the focus session (app lock) |

```sh
adb shell am start -a net.typeblog.shelter.api.LAUNCH_APP -n net.typeblog.shelter/.ui.ApiActivity --es package com.example.app
```

### Links and NFC tags

`shelterplus://` links run the same actions (useful for launcher shortcuts and NFC tags; Shelter can write tags itself). Web pages cannot trigger them.

`shelterplus://freeze-all`, `shelterplus://unfreeze-all`, `shelterplus://freeze-everything`, `shelterplus://lock`, `shelterplus://freeze/PACKAGE`, `shelterplus://unfreeze/PACKAGE`, `shelterplus://launch/PACKAGE`, `shelterplus://mode/NAME` (empty name: no mode; write spaces as `%20`), `shelterplus://focus/MINUTES` (25 without a number), `shelterplus://focus-end`.

```sh
adb shell am start -a android.intent.action.VIEW -d shelterplus://focus/25
```

### Plugin (Locale / Tasker plugin)

- **Action plugin "Shelter Plus"** (MacroDroid: *Tasker / Locale plugin*; Tasker: *Plugin*): pick one of Freeze the Auto Freeze list, Unfreeze everything, Freeze every work app, Freeze the Auto Freeze list and lock, Lock, Freeze an app, Unfreeze an app (for good or for 5/15/30/60/120 minutes), Unfreeze and open an app, Freeze a group, Unfreeze a group, Screenshot sync on, Screenshot sync off. For the plugin to act while Shelter is not on screen, Shelter needs **Display over other apps**.
- **Condition plugin "Shelter Plus condition"** (MacroDroid constraint / Tasker state): true while *a focus session is running*, *no mode is on*, or *the mode "…" is on*. It uses the last state the work profile reported, so changes made outside Shelter's screens arrive only with "Sync Work Screenshots" on.

---

## Recipes

In every recipe, **Send Intent** means MacroDroid's Send Intent with the door values (Target *Activity*, Action `net.typeblog.shelter.api.COMMAND`, Package `net.typeblog.shelter`, Class `net.typeblog.shelter.ui.CommandActivity`); only the extras are listed. In Tasker, put the same values in `args` JSON.

### 1. Work mode at 9:00 on weekdays

Create a mode called "Work" on the Modes page first. Trigger: **Day/Time**, 09:00, Monday to Friday.

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.modeApply` | String |
| `name` | `Work` | String |

No automation app needed: Shelter can do this by itself with the mode's own schedule (Modes page, or `plus.modePut` with `"minute":540,"days":31`).

### 2. Freeze social apps when I connect to the office Wi-Fi

Trigger: **Wi-Fi SSID Transition**, connected to your office network.

| Extra | Value | Type |
|---|---|---|
| `command` | `setFrozen` | String |
| `packages` | `com.whatsapp,com.instagram.android,com.facebook.katana` | String |
| `frozen` | `true` | Boolean |

A second macro with "disconnected" and `frozen` = `false` gives them back (with the app lock, if it is on). If these apps are a group in Shelter (say "Social"), send `command` = `main.group`, `name` = `Social`, `frozen` = `true` instead of listing them.

### 3. Start a 25-minute focus session from a home-screen shortcut

Trigger: **Shortcut Launched** (MacroDroid puts the shortcut on your home screen).

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.focusStart` | String |
| `minutes` | `25` | Integer |

Without `packages`, the Auto Freeze list is frozen. Without any automation app: a launcher shortcut to `shelterplus://focus/25`, if your launcher can make one.

### 4. Ad filter on when on mobile data

Trigger: **Network Transport Change**, the active network becomes cellular. A second macro (the network becomes Wi-Fi) sends `on` = `false`.

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.dnsFilter` | String |
| `on` | `true` | Boolean |

The filter uses the work profile's VPN slot, so it cannot run while another VPN app is the work profile's always-on VPN.

### 5. Notify me when a work app reaches its limit

Set a limit (Focus page, or `plus.limit` with `package` and `minutes`). Switch on "Tell automation apps what happens" and Settings → "Sync Work Screenshots".

Trigger: **Intent Received**, action `net.typeblog.shelter.api.EVENT`, extra `event` = `limit_reached`, extra `label` saved to the variable `shelter_label`.
Action: **Notification**, title `Time's up`, text `{v=shelter_label} is paused until midnight`.

### 6. Unfreeze the banking app only while charging at home

Macro A. Trigger: **Power Connected/Disconnected**, connected. Constraint: **Wi-Fi State**, connected to your home network.

| Extra | Value | Type |
|---|---|---|
| `command` | `setFrozen` | String |
| `packages` | `com.example.bank` | String |
| `frozen` | `false` | Boolean |

Macro B. Trigger: **Power Connected/Disconnected**, disconnected. The same extras with `frozen` = `true`.
If "Lock work apps opened through Shelter" is on, macro A shows the unlock prompt; that is intended.

### 7. Lock the work profile when I leave

Trigger: **Wi-Fi SSID Transition**, disconnected from your home network (or **Geofence**, exit).

| Extra | Value | Type |
|---|---|---|
| `command` | `freezeAndLock` | String |

This freezes what Auto Freeze acts on and locks. If the work profile has no lock of its own, the whole phone locks; use `setFrozen` instead if you only want the freezing.

### 8. Kids mode on the tablet at 17:00

On the Modes page, create the kids preset named "Kids" and pick its apps (or `plus.modePut` with `{"mode":{"name":"Kids","kids":true,"apps":["com.example.game"]}}`). Trigger: **Day/Time**, 17:00, every day.

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.modeApply` | String |
| `name` | `Kids` | String |

Switching away from a kids mode always asks for the phone's unlock prompt, also from a macro, so a child cannot switch back. Shelter can also do this alone: `"minute":1020` in the mode.

### 9. Get the number of unread work notifications into a variable

Shelter needs notification access inside the work profile (Notifications page).

Macro A, any trigger:

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.notificationCounts` | String |
| `request_id` | `unread` | String |

Macro B. Trigger: **Intent Received**, action `net.typeblog.shelter.api.RESULT`, extra `request_id` = `unread`, extra `json` → variable `shelter_json`.
Actions: **JSON Parse** `shelter_json` → dictionary `shelter_result`; **Set Variable** integer `unread` = 0; **Iterate Dictionary/Array** over `shelter_result` → `counts`, and inside it **Set Variable** `unread` = `{lv=unread}+{iterator_value}`. One app only: `{v=shelter_result[counts][com.whatsapp]}`.

(With "Sync Work Screenshots" on, `main.status` gives the same numbers as the text `notificationCounts` without asking the work profile.)

### 10. Check for a Shelter Plus update weekly

Macro A. Trigger: **Day/Time**, Sunday 10:00.

| Extra | Value | Type |
|---|---|---|
| `command` | `main.updateCheck` | String |
| `request_id` | `upd` | String |

Macro B. Trigger: **Intent Received**, action `net.typeblog.shelter.api.RESULT`, extra `request_id` = `upd`, extra `newer` → text variable `shelter_newer`, extra `latest` → `shelter_latest`.
Action: **If** `shelter_newer` equals `true` → **Notification** `Shelter Plus {v=shelter_latest} is out`.

Or let Shelter check daily (`main.setBool`, `key` = `plus_update_auto`, `value` = `true`) and listen for the event `update_available`.

---

## Troubleshooting

**The result says "Shelter: control by other apps is switched off (Settings, Automation)."**
Switch on Automation → Other apps → "Let other apps control Shelter".

**"This command can delete or expose data. Turn on …"**
The command is marked *delete/expose*. Switch on "Allow commands that can delete or expose data", or do it on Shelter's screens.

**"… is not available to other apps"**
`setPref`, `storeFile` and `getSyncLink` are internal and always refused.

**"No command given (extra "command")" / "Unknown command …"**
The `command` extra is missing, is not text, or is misspelled. Names are case-sensitive (`setFrozen`, not `setfrozen`).

**"args is not a JSON object: …"**
The `args` text is not valid JSON. Keys and text values need double quotes; `true`, `false` and numbers do not.

**"Missing argument: X"**
A required argument was not sent, or its name is misspelled. Argument names are case-sensitive.

**"wipeProfile deletes the work profile: add the extra confirm=WIPE"**
`wipeProfile` only runs with the text extra `confirm` = `WIPE`.

**An argument seems to be ignored, or the opposite happens**
It was sent with a type Shelter could not use, so its default applied ([How arguments are built](#sending-a-command)). Text `true`/`false`, whole numbers and millisecond times are converted, and required switches accept `1`/`0` and `yes`/`no`; decimal numbers are not converted. The `args` JSON avoids all of this.

**"Shelter cannot reach the work profile right now. Close Shelter and open it again."**
The work profile is paused ("Work apps" off), still starting, or the request was cancelled. Turn work apps on, or send [`main.setQuietMode`](#mainsetquietmode) with `enabled` = `false` (if Android lets Shelter do it). If the work profile has its own lock, Android may ask for it first.

**"Work profile not found. …"**
Shelter has not finished setting up the work profile on this phone.

**"Shelter's lock was not answered"**
The app-lock or kids-mode prompt was dismissed. Commands that wake apps show the phone's unlock prompt when "Lock work apps opened through Shelter" is on (not again within a minute of unlocking). A macro running while you are away from the phone will wait for that prompt; plan for it.

**"Kids mode is on. Only the owner can switch modes …" (`kidsLocked=true`)**
Unlock when asked. If the phone has no screen lock, open Shelter to leave the kids mode. If Shelter did not ask at all, the personal side did not know a kids mode was on (state reports need "Sync Work Screenshots").

**"Restart your phone once, then try again. …"**
After an update Android sometimes keeps Shelter's old rights until the next restart.

**Nothing happens and no result arrives**
- Android only lets apps open screens from the background if they have **Display over other apps**. Give it to MacroDroid or Tasker (the COMMAND door is an activity they start). The plugin and the older actions need it for Shelter itself.
- Android 14 and later hold back broadcasts to apps that are not running. MacroDroid and Tasker keep a notification (a foreground service) so they keep receiving results and events; do not switch that notification off, and exclude them from battery optimisation.
- Check the log: `adb logcat -s Shelter` shows `API: <command> -> ok` or the error. Shelter also writes `Android/data/net.typeblog.shelter/files/shelter-debug.log` in the personal profile.

**Events do not arrive**
- "Let other apps control Shelter" and "Tell automation apps what happens" must both be on.
- Every event except `update_available` needs **Settings → Sync Work Screenshots** on: it keeps the link between the profiles open and keeps Shelter running in both profiles (with a notification).
- The work profile's Shelter must be running to notice things: `app_installed` only while its watcher runs, `limit_reached` only with limits and usage access in the work profile.
- `main.status`, the condition plugin and the kids-mode check all use the last reported state; without the link they can be out of date.

**Versioning**
Every result and event carries `api_version`, and `main.status` returns `apiVersion`. This guide describes version `1`. A macro you share with others can check it before relying on a command.
