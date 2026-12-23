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
   - [Untrusted apps](#untrusted-apps)
   - [Trackers](#trackers)
   - [Notifications](#notifications)
   - [Default apps](#default-apps)
   - [Network filter and internet hours](#network-filter-and-internet-hours)
   - [Rules](#rules)
   - [Stats and misc](#stats-and-misc)
   - [Updates and look (main.\*)](#updates-and-look-main)
   - [Feature pages (Shelter Plus 2.1)](#feature-pages-shelter-plus-21): [Lock and pause](#lock-and-pause) · [Emergencies](#emergencies) · [Who can see in](#who-can-see-in) · [Notifications and calls](#notifications-and-calls) · [More network controls](#more-network-controls) · [App care](#app-care) · [Life helpers](#life-helpers) · [Power tools](#power-tools) · [Set-up guide](#set-up-guide)
7. [Not yet available as a command](#not-yet-available-as-a-command)
8. [Older entry points](#older-entry-points)
9. [Recipes](#recipes)
10. [Troubleshooting](#troubleshooting)

---

## What you can do

Almost everything Shelter Plus does on its screens can be done by another app: freeze and unfreeze work apps, switch modes, start focus sessions, set daily limits, wall off untrusted apps, switch the ad filter, change work-profile policies, read statistics, and more.

The pages added in Shelter Plus 2.1 (Lock and pause, Emergencies, Who can see in, the new parts of Notifications, More network controls, App care, Life helpers, Power tools, Set-up guide) have commands too. They are all in the [overview](#all-commands-at-a-glance) below, and each page has a reference of its own in [`docs/automation/`](automation/) (see [Feature pages](#feature-pages-shelter-plus-21)).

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

All of these are in Shelter Plus, **Automation** (the Automation card on the Plus tab; you can also search the settings for "Let other apps control Shelter"), section **Other apps**:

| Switch | Default | What it does |
|---|---|---|
| **Let other apps control Shelter** | off | The master switch. While it is off, every command is refused, no events are sent, and the older actions, links and plugin do nothing. |
| **Tell automation apps what happens** | on | Sends the [events](#events). Only matters while the master switch is on. |
| **Who may receive answers and events** | Everyone | **Everyone**: any app on the phone can read answers and events (as in earlier versions). **Only the apps I choose**: they go only to the apps you pick. Answers to *delete/expose* commands never go to everyone, and neither do the [emergency events](#emergency-events-go-only-to-chosen-apps). See [Who receives answers and events](#who-receives-answers-and-events). |
| **Allow commands that can delete or expose data** | off | Unlocks the commands marked *delete/expose* below. Turning it on asks for a confirmation. |

Events from the work profile, and the mode/focus state that `main.status` reports, also need **Settings → Copy work screenshots** to be on. That setting keeps the direct connection between the two profiles open (Shelter calls it "the link"); without it, the work profile has no way to tell the personal side what happened.

### What is refused, and when Shelter asks first

| Access | Meaning |
|---|---|
| **normal** | Runs as soon as "Let other apps control Shelter" is on. |
| **delete/expose** | Also needs "Allow commands that can delete or expose data". Otherwise the answer is `ok=false` with the error *This command can delete or expose data. Turn on "Allow commands that can delete or expose data" in Shelter (Automation) first.* A few commands need it only for some arguments: `plus.dnsFilter` and `plus.vpnLockdown` when they switch something off (`on` anything but `true`), `plus.dnsRule` with any `rule` but `block`, `plus.quarantineSetIn` when it makes an app incognito, `setPermission` when it grants a permission. Many commands of the [feature pages](#feature-pages-shelter-plus-21) also look at their arguments: reading, and switching a protection on, is normal; switching it off, or changing a list that could let more in, needs delete/expose. A missing or unclear value counts as the delete/expose case. The [overview](#all-commands-at-a-glance) and each page say which values count. Answers to delete/expose requests never go to everyone (see [Who receives answers and events](#who-receives-answers-and-events)). |
| **never** | `setPref`, `storeFile`, `getSyncLink`: internal plumbing, always refused (*… is not available to other apps*). |
| **app lock** | If **Lock work apps opened through Shelter** is on, commands that wake work apps first show the phone's own unlock prompt ("Unlock to open work apps"), unless the phone was unlocked for Shelter in the last minute and the screen stayed on since. (On Android 14 and later Shelter can tell that only while it kept running in the background, or when it has usage access; otherwise it asks.) That covers commands that unfreeze, open or unpause apps, switch mode or end a focus session, and also commands that could wake apps later without asking: lifting a daily limit, giving a mode apps or a time of day, setting the calendar mode, making or changing a switched-on rule whose action can wake apps, bringing back saved settings (`plus.import`). If the prompt is dismissed, the answer is `ok=false` with *Shelter's lock was not answered*. Phones without a screen lock skip the prompt. |
| **kids mode** | While a kids mode is on, only the owner can leave it or change what could end it. `plus.modeApply` asks for the phone's unlock prompt ("Leave kids mode"), and `plus.modePut`, `plus.modeDelete`, `plus.calendarMode`, `plus.rulePut`, `plus.ruleDelete`, `plus.import`, a mode's app settings (`plus.modeFilter`), app settings (`plus.appConfigSet`, `plus.appConfigClear`) and adding a mode or rule from a code (`plus.setupImport`) ask for it too ("Kids mode is on: unlock to make this change"), every time; after the unlock Shelter sends the command on the owner's behalf. If the personal side did not know that a kids mode was on, it asks when the work profile refuses, and sends the command once more. Without the unlock the answer is `ok=false` with `kidsLocked=true`. On a phone without a screen lock these commands cannot get past a kids mode from another app at all; open Shelter. Schedules and rules the owner made earlier keep working, and may end a kids mode (see [auto.md](automation/auto.md#kids-mode)). |
| **kids mode, owner only** | While a kids mode is on, changes that loosen the network's child protections are refused to other apps whatever they send (`ok=false`, `kidsLocked=true`): switching the ad and tracker filter off or changing `soft` while it is on (`plus.dnsFilter`), allowing a domain or removing a blocked one (`plus.dnsRule`), setting or removing the always-on VPN while the filter is on (`setAlwaysOnVpn`), and the SafeSearch, filter list and DNS changes listed in [net.md](automation/net.md). Only the owner can make these changes, in Shelter itself: its pages ask for the screen lock and then make the change (the Network page also for its VPN chooser and VPN helper). |
| **not usable** | The command exists but needs something an automation app cannot send (a file's raw bytes, or an object living inside Shelter). Listed for completeness. |

The core commands that wake apps (and may show the app-lock prompt) are: `unfreezeAll`, `timedUnfreeze`, `plus.modeApply`, `plus.focusEnd`, `enableSystemApps`, `main.launch`, `setFrozen` / `freezeScope` / `main.group` with `frozen=false`, `setSuspended` with `suspended=false`, `plus.limit` with `minutes` `0` or missing (it gives a paused app back), `plus.modePut` when the mode has `apps` or a time of day (`minute` `0` or more), `plus.calendarMode` with a mode, `plus.import` (always: saved settings can bring switched-on rules that wake apps, and modes with a time of day), and `plus.rulePut` for a rule that is switched on (`enabled` not `false`) and whose action can wake apps (`unfreeze:<packages>`, `unfreeze_all`, `mode:<id>`, or an action Shelter does not know; not `freeze…` or `focus:<minutes>`). The commands of the [feature pages](#feature-pages-shelter-plus-21) marked *app lock* in the overview are behind it as well, some only with certain arguments.

**Missing arguments.** These commands refuse to run without their key arguments and answer `ok=false` with *Missing argument: X* instead of guessing: `setFrozen`, `setSuspended`, `freezeScope`, `setPolicy`, `setPermission`, `setQuietMode`, `main.setQuietMode`, `plus.dnsFilter`, `plus.vpnLockdown`, `plus.netSchedule`, `plus.modePut`, `plus.setBool`, `main.setBool`, `main.group`, `main.launch`, `main.keyboardClipSyncSet`. `wipeProfile` needs the extra `confirm` = `WIPE`. In other commands a missing argument takes its default (`false`, `0` or the default named in the table), so always send every argument marked "yes" under *Required*. The feature pages check their own required arguments the same way (see their pages).

The arguments `owner` and `fromUi` are reserved for Shelter's own screens and are removed from every request.

### Who receives answers and events

Choose it under Plus tab → Auto Freeze and rules → Other apps → **Who may receive answers and events**, or with [`main.setApiReceivers`](#mainsetapireceivers).

| Choice | Answers | Events |
|---|---|---|
| **Everyone** (default) | One broadcast that **any app** on the phone can receive. Except answers to *delete/expose* commands: see below. | One broadcast any app can receive (except `net_public_ip`, see below). |
| **Only the apps I choose** | Sent once to each chosen app, addressed to it (an explicit broadcast with its package name). No other app can receive it. | The same. |

- The picker lists your personal apps that have an icon. Installed automation apps Shelter knows by name (MacroDroid, Tasker, Automate, Locale, Automagic, Llama, Easer) are at the top and marked *automation app*; when nothing is chosen yet, they are ticked for you. Other apps that say in their manifest that they run Locale or Tasker plug-ins come next, marked *says it runs Tasker plug-ins*, and are never ticked for you: any app can say so, and a chosen app gets every answer and event.
- Your macros do not change. MacroDroid's and Tasker's **Intent Received** trigger and Automate's **Broadcast receive** block get the addressed broadcasts just like the others. Only the app that reacts must be chosen.
- With **Only the apps I choose** and no app chosen, no app gets answers or events at all.
- **Answers to *delete/expose* commands never go to everyone.** With **Everyone**, such an answer goes only to the app that sent the command, as Android names it: the calling app when the command screen was started for a result, otherwise the app that started it. An intent that names a referrer of its own (the extra `android.intent.extra.REFERRER` or `android.intent.extra.REFERRER_NAME`) is not trusted for this. If Shelter cannot tell which app sent the command, the answer is not sent, and a notification asks you to choose your apps. With **Only the apps I choose**, such an answer goes to the chosen apps, like any other. This also covers refusals of those commands.
- The event `net_public_ip` carries the answer of `plus.netPublicIp` (*delete/expose*), so it follows the same rule (`main.netPublicIp` sends no event: it answers with the address itself): with **Everyone** it goes only to the app that last sent a *delete/expose* command (Shelter notes it as soon as the command passes its checks, so an event that comes back before the answer still finds it) or got such an answer, if that was in the last 5 minutes; otherwise it is not sent (with the same notification).
- `main.apiReceivers` answers `caller`: the package name Shelter saw sending that command. Use it to find which app to choose.
- adb cannot receive answers or events in any case.

### Privacy

- While "Let other apps control Shelter" is on, **any app on the phone** can send commands. Shelter does not check who is asking. Leave *delete/expose* off unless you trust every app on the phone.
- With **Who may receive answers and events** set to **Everyone** (the default), results and events are **broadcasts any app can receive**. A result can contain your list of work apps, screen time per app, notification counts, the apps that can see into the work profile (`main.exposure`; it names the spy apps it found only while `main.exposureEvents` is on) and so on. Choose **Only the apps I choose** to keep them to your automation apps. If you do not use events, switch off "Tell automation apps what happens".
- Some answers are private or secret: the recovery code from `plus.lockRecoverySetup`, Android's network log (`plus.netActivity`), your public address (`plus.netPublicIp`). Those commands need delete/expose, and their answers never go to everyone (see [above](#who-receives-answers-and-events)).

#### Emergency events go only to chosen apps

Since 2.1.1 the events of the Emergencies page and of the spyware alert are never sent to everyone: `duress_code`, `panic`, `intruder`, `safety_reaction`, `safety_wipe`, `deadman_warning`, `border_mode`, `repair_mode` and `exposure_alert`. A broadcast to everyone reaches any app on the phone, also the spyware or the person these events are about. They go only to the apps chosen under **Who may receive answers and events** (**Only the apps I choose**). With **Everyone** they are not sent at all, and no notification says so, because a notice could give the emergency away. To react to them in MacroDroid or Tasker, choose that app there. The status answers [`plus.safety`](automation/safety.md#plussafety) and [`main.safety`](automation/safety.md#mainsafety) follow the same rule: with **Everyone** they carry only `ok` and `hidden` (true); the chosen apps get the whole answer.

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

You do not have to wait for one answer before you send the next command: each request is handled
on its own and gets its own answer. Answers can come back in another order than the commands went
out (work-profile commands take longer), so give each a `request_id` when the order matters.
No request is dropped: if Android hands a new request to a Shelter screen that is still busy with
an earlier one (this can happen when the sending app does not start a new task), it waits there
and runs once the earlier one is answered, in the order the requests came. A request that reaches
the work profile while Shelter is busy there (for example while the main screen is starting) runs
at once and is answered all the same (so when the work profile cannot be reached at all, Shelter
waits up to about 6 seconds for such an answer before it says so). In the rare case that Shelter
closes before a waiting request could run, that request is answered with `ok=false` and *Send it
again*.

**How arguments are built:**

1. Shelter takes every extra except `command`, `args` and `request_id`, then adds everything from the `args` JSON on top (a JSON `null` removes an argument).
2. **Text is converted.** A text value `true` or `false` (any upper/lower case) becomes a boolean, a plain whole number of up to 9 digits (`25`, `-1`) becomes a whole number, and a whole number of 10 to 18 digits (a time in milliseconds) becomes a long number. So automation apps that send everything as text work. Arguments that are names, ids, codes or addresses always stay text: `name`, `id`, `package`, `packages`, `key`, `domain`, `group`, `label`, `activity`, `list`, `permission`, `confirm`, `title`, `text`, `previous`, `mode_name`, `mode`, `pin`, `code`, `passphrase`, `number`, `url`, `provider`, `country`, `home`, `note`, `reason`, `response`, `keys`, `contacts`. So `--es pin 01234` or `--es number 07700900123` keeps its leading zero. The feature pages add their own names that stay text, and like the ones above they count for every command: `longText` ([Lock and pause](automation/lock.md)); `level`, `plus`, `policies`, `pack` ([Emergencies](automation/safety.md)); `words`, `uri` ([Notifications and calls](automation/notify.md)); `lists`, `youtube` ([More network controls](automation/net.md)); `appGroup` ([App care](automation/appcare.md)); `blocks`, `kit` ([Life helpers](automation/life.md)); `color` ([Power tools](automation/auto.md)); `goal`, `step`, `screen`, `result` (and `pack`, [Set-up guide](automation/guide.md)). Send these as text: a value sent as a real number (`--ei`, or a JSON number) has already lost its leading zeros, and some commands refuse it for that reason.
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

After every command Shelter sends one broadcast with the action **`net.typeblog.shelter.api.RESULT`**. It is sent even when the command was refused. It goes to every app, or only to the apps you chose; the answer to a *delete/expose* command goes only to the app that sent it or to the chosen apps (see [Who receives answers and events](#who-receives-answers-and-events)).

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

**A locked or paused work profile.** If the work profile has a lock of its own and it is locked, Android shows the work PIN screen before a work command can run (a paused work profile shows "Turn on work apps?" instead). Shelter's command screen lets taps through while it waits.
- Type the PIN (or turn the work profile on) within **30 seconds** of sending the command: the command then runs and answers as usual.
- If it takes longer, the command does not run. The answer is `ok=false` with *The work profile was locked too long, so the command did not run. …* Shelter only accepts a request from its personal side for 30 seconds; this check stays.
- If the PIN screen is closed, or the work profile stays paused, no answer comes from the work profile. Shelter then answers about 45 seconds after the command with `ok=false` and *The work profile did not answer in time, so the command may not have run. …* The same answer comes if the command screen is closed (Back) before the work profile answered.

To avoid the PIN screen, unlock the work profile first, for example by opening a work app, then send the command.

**Slow commands.** A few personal-side commands wait for something slow: Shizuku (`main.callFix`, `main.driverBattery`, `main.keyboardClipSyncSet`), a server on the internet (`main.updateCheck`, `main.netPublicIp`), deriving a key (`main.travelPack`, `main.travelOpen`) or reading every personal app (`main.personalPreinstalled`). They run in the background and answer once they are done, up to about a minute later. Meanwhile Shelter's command screen lets taps through, and the answer still arrives if Android recreates that screen.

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

A refused command: `ok=false`, `error="Shelter: control by other apps is off (Auto Freeze and rules)."`.

---

## Events

Events are broadcasts with the action **`net.typeblog.shelter.api.EVENT`**. They are sent while both "Let other apps control Shelter" and "Tell automation apps what happens" are on, to every app or only to the apps you chose (see [Who receives answers and events](#who-receives-answers-and-events)).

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
| `apps_frozen` | Work apps were frozen by Shelter: commands, the Work tab, Auto Freeze, modes, focus sessions, rules, shake… | `packages` (text, comma-joined), `count` (whole number) | yes |
| `apps_unfrozen` | Work apps were unfrozen by Shelter. | `packages`, `count` | yes |
| `limit_reached` | A work app used up its daily limit (minutes or opens) and was paused for the rest of the day. | `package` (text), `label` (text: the app's name), `kind` (text: `minutes` or `opens`) | yes |
| `app_installed` | An app was newly installed in the work profile (not an update, not an unfreeze). | `package` (text) | yes |
| `update_available` | Shelter found a newer version of itself. | `version` (text: the release tag) | no |

The feature pages send these events too. Each is described on its page (linked in the first column).

| `event` | When | Extras | Needs the link |
|---|---|---|---|
| [`work_locked`](automation/lock.md#events) | Shelter locked the work profile (a command, the Lock and pause page, or leaving the work apps). | `reason` (`command` or `leave`), `cold` (boolean: a deep lock) | yes |
| [`work_pin_recovered`](automation/lock.md#events) | A new work PIN was set with the recovery code. | none | yes |
| [`work_paused`](automation/lock.md#events), `work_resumed`, `work_resume_asked` | The work profile was paused, turned back on, or Android asks for the work PIN before turning it on. | none | no |
| [`work_pause_failed`](automation/lock.md#events) | Pausing or resuming did not work. | `pause` (boolean), `error` (text) | no |
| [`safety_reaction`](automation/safety.md#events) | An emergency response ran (panic, emergency code, panic app, theft trigger, wrong unlocks, "If I don't unlock for days"). | `reason` (text), `count` (whole number), `frozen` (boolean) | yes |
| [`border_mode`](automation/safety.md#events), `repair_mode` | Border mode or repair-shop mode was switched on or off. | `on` (boolean) | yes |
| [`intruder`](automation/safety.md#events) | A wrong unlock, with the intruder alert on: of the work lock (`source` = `unlock`), or of Shelter's lock or the calculator (`lock`, `calc`). | `source` (text), `count` (whole number) | yes for `unlock`, no for the others |
| [`deadman_warning`](automation/safety.md#events) | "If I don't unlock for days" will act within a day. | `days` (whole number) | yes |
| [`safety_wipe`](automation/safety.md#events) | The work profile is about to be deleted ("If I don't unlock for days", emergency code or panic app). | `reason` (text) | yes |
| [`duress_code`](automation/safety.md#events) | The emergency code was typed into the calculator. | `wipe` (boolean) | no |
| [`panic`](automation/safety.md#events) | The connected panic app sent its signal. | `app` (text), `response` (text) | no |
| [`exposure_alert`](automation/exposure.md#events) | The spyware alert found something new. Only while `main.exposureEvents` is on. | `kind`, `package`, `label` (text), `suspicious` (boolean) | no |
| [`exposure_checked`](automation/exposure.md#events), `stalkerware_checked` | A `main.exposureCheckNow` or `main.stalkerwareCheck` sent by an automation app finished. | `ok`, `error` and counts; names only while `main.exposureEvents` is on | no |
| [`notify_digest`](automation/notify.md#events) | A digest time came and the held notifications came back. | `count` (whole number), `apps` (text) | yes |
| [`notify_auto_replied`](automation/notify.md#events) | The after-hours answer was sent to a chat. | `package`, `label` (text) | yes |
| [`notify_break_through`](automation/notify.md#events) | A notification came through because of the break-through list. | `package`, `label` (text) | yes |
| [`net_lists_updated`](automation/net.md#events) | A download of filter lists finished. | `downloaded`, `domains` (whole numbers), `failed` (text) | yes |
| [`net_public_ip`](automation/net.md#events) | A public-address lookup that an automation app started with `plus.netPublicIp` finished (`main.netPublicIp` answers directly instead). Never sent to everyone: see [Who receives answers and events](#who-receives-answers-and-events). | `side` (`work`), `ok`, `error`, `ip`, `country`, `city`, `org`, `server` | yes |
| [`update_window_opened`](automation/appcare.md#events), `update_window_closed` | The update window woke the frozen apps, or froze them again. | `count`, and `until`, `manual` or `stillAwake` | yes |
| [`template_applied`](automation/appcare.md#events) | The template for new apps was applied to an app. | `package` (text), `applied` (text list: `permissions`, `quarantine`, `fgNet`, `freezeAfter`, `mute`, `appGroup`) | yes |
| [`appcare_done`](automation/appcare.md#events) | A Shizuku command of App care that answered `pending=true` finished (for example `main.background`, `main.standbyBucket`, `main.stopWorkApps`). | `command`, `ok`, `error`, `package` | no |
| [`more_time`](automation/life.md#events) | "Ask for more time" gave a work app extra minutes or opens. | `package` (text), `minutes`, `opens` (whole numbers) | yes |
| [`personal_limit_reached`](automation/life.md#events) | A personal app used up its daily limit (Shizuku). | `package`, `label` (text) | no |
| [`rule_ran`](automation/auto.md#events) | A rule ran its action. | `id`, `trigger`, `action` (text) | yes |
| [`guide_pack_applied`](automation/guide.md#events) | A country or trip pack was set up. | `pack`, `packages` | yes |
| [`guide_inspect`](automation/guide.md#events) | An app was unfrozen for inspection. | `package`, `minutes` | yes |
| [`guide_trip`](automation/guide.md#events) | A trip started or ended. | `pack`, `state` (`started` / `ended`), `packages` | yes |
| [`guide_sharing_restored`](automation/guide.md#events) | The sharing keeper put sharing settings back. | `restored` (text list), `count` | yes |
| [`guide_killtest_done`](automation/guide.md#events) | The last check of the personal side's overnight test ran. | `missed`, `late` (whole numbers) | no |

**"Needs the link"** means the event starts in the work profile and only reaches the personal side while **Settings → Copy work screenshots** is on. `mode_changed`, `focus_started` and `focus_ended` come from the state report the work profile sends over that link. Without it these events are silently dropped.

More conditions:

- `app_installed` is only noticed while Shelter's watcher runs in the work profile. It runs while any of these is in use: freeze after leaving an app, freeze when the screen is off, per-app freeze delays, untrusted apps, "internet only while open" or incognito apps, daily limits, the calendar mode, shake to freeze, a rule with a trigger other than "time", strict start, a profile-wide permission switch, or a feature of the newer pages that watches the work profile (for example lock when I leave, opens per day, the template for new apps).
- `apps_frozen` / `apps_unfrozen` are not sent by a few older paths: "Auto Freeze when the screen locks" after an app was opened with "Unfreeze and open" or its home screen shortcut, extra apps unfrozen together with a shortcut's app, and turning system apps on or off on the Work tab.
- `limit_reached` needs daily limits and usage access for Shelter inside the work profile.
- `update_available` needs **Tell me about new versions** on the Updates page (or `main.setBool` with `plus_update_auto`). Shelter then looks about four times a day and when it is opened. The event is sent once for each new version, and not at all if you saw the version on the Updates page first. (Up to 2.1.1: on each daily check until you looked at it.)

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
- Commands without a `main.` prefix run inside the work profile. If the work profile is locked or paused, Android asks for the work PIN or to turn it on first (see [A locked or paused work profile](#getting-the-answer)). If the work profile cannot be reached at all, they fail with *Shelter cannot reach the work profile right now. Close Shelter and open it again.* `main.` commands are answered by the personal side (`main.launch` and `main.group` then pass the work on to the work profile).
- Errors from Android itself come back as text, for example `android.content.pm.PackageManager$NameNotFoundException: com.example.app` for an app that is not installed.
- Settings for single apps are forgotten when the app is uninstalled from its profile, so they do not come back if it is installed again. In the work profile: the untrusted list (`quarantine`), `fgNet`, incognito, disposable, the muted list, Auto Freeze rules (`setAppRule`) and pending freezes, daily limits, opens per day, `friction`, internet hours apps, the digest and after-hours apps, the update window's skipped apps, and the permission groups the untrusted-apps rules refused (an app installed again also counts as new for strict start and the template). On the personal side: limits and bedtime of personal apps. Frozen or paused apps are still installed and keep them. So do apps whose data Android kept: archived apps (Android 15 and later, archived from Settings or by the Play Store) and apps uninstalled with "keep app data". They get their settings back with their data when you restore or install them again. Lists the personal side keeps about work apps (the Auto Freeze list, app groups, modes, rules) are not changed. The first time this version starts, Shelter also clears, once, the settings of apps it finds no longer installed, left over from older versions.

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
| [`main.keyboardClipSync`](#mainkeyboardclipsync) | Samsung Keyboard clipboard sync: is it on, and what is missing | normal |
| [`main.keyboardClipSyncSet`](#mainkeyboardclipsyncset) | Samsung Keyboard clipboard sync on or off (Shizuku) | normal with `on=false`; delete/expose otherwise |
| **Network and VPN** | | |
| [`listVpnApps`](#listvpnapps) | VPN apps and the always-on VPN | normal |
| [`setAlwaysOnVpn`](#setalwaysonvpn) | Set or remove the always-on VPN | delete/expose; kids mode, owner only (while the filter is on) |
| [`getNetBlock`](#getnetblock) | Internet block settings | normal |
| [`setNetBlock`](#setnetblock) | Block the internet for apps | normal |
| [`getDataUsage`](#getdatausage) | Data used per app | normal |
| [`plus.vpnCheck`](#plusvpncheck) | Always-on VPN and lockdown state | normal |
| [`plus.vpnLockdown`](#plusvpnlockdown) | Lockdown on/off for the always-on VPN | normal to switch on; switching off: delete/expose |
| **Files and sync** | | |
| [`setScreenshotSync`](#setscreenshotsync) | Screenshot sync on or off (both sides) | normal |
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
| [`plus.modePut`](#plusmodeput) | Create or replace a mode | normal; app lock when the mode has apps or a time of day (`minute` 0 or more); kids mode |
| [`plus.modeDelete`](#plusmodedelete) | Delete a mode | normal; kids mode |
| [`plus.modeApply`](#plusmodeapply) | Switch mode | normal, app lock, kids mode |
| **Focus and screen time** | | |
| [`plus.focus`](#plusfocus) | Limits, focus session, usage today | normal |
| [`plus.limit`](#pluslimit) | Set a daily limit | normal; app lock when `minutes` is 0 or missing (it gives a paused app back) |
| [`plus.focusStart`](#plusfocusstart) | Start a focus session | normal |
| [`plus.focusEnd`](#plusfocusend) | End the focus session | normal, app lock |
| [`plus.bedtimeSkip`](#plusbedtimeskip) | Skip tonight's scheduled freeze | normal |
| [`plus.unused`](#plusunused) | Apps not used for N days | normal |
| [`plus.usage`](#plususage) | Screen time per app | normal |
| [`plus.calendarMode`](#pluscalendarmode) | Mode during calendar events | normal; app lock when a mode is set; kids mode |
| **Untrusted apps** | | |
| [`plus.quarantine`](#plusquarantine) | Untrusted apps: the state | normal |
| [`plus.quarantineSet`](#plusquarantineset) | Treat an app as untrusted, or stop | normal |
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
| [`plus.notificationCounts`](#plusnotificationcounts) | Notifications shown now, per work app (not Shelter's own) | normal |
| **Default apps** | | |
| [`plus.handlers`](#plushandlers) | Browsers / mail / maps apps | normal |
| [`plus.setDefault`](#plussetdefault) | Pin a default app | delete/expose |
| **Network filter and internet hours** | | |
| [`plus.dnsFilter`](#plusdnsfilter) | Ad and tracker filter on/off | normal to switch on or to set `soft`; switching off (`on` anything but `true`): delete/expose; kids mode, owner only |
| [`plus.dnsLog`](#plusdnslog) | Filter log and rules | delete/expose |
| [`plus.dnsRule`](#plusdnsrule) | Always allow / block a domain | normal with `rule=block`; delete/expose otherwise (`allow`, `clear` or no rule); kids mode, owner only (allowing, or removing a block) |
| [`plus.netSchedule`](#plusnetschedule) | Internet hours for apps | normal |
| **Rules** | | |
| [`plus.rules`](#plusrules) | List rules | normal |
| [`plus.rulePut`](#plusruleput) | Create or replace a rule | normal; app lock for a switched-on rule whose action can wake apps; kids mode |
| [`plus.ruleDelete`](#plusruledelete) | Delete a rule | normal, kids mode |
| **Stats and misc** | | |
| [`plus.summary`](#plussummary) | The Plus tab's status | normal |
| [`plus.stats`](#plusstats) | Statistics counters | normal |
| [`plus.setBool`](#plussetbool) | Work-side switches | normal |
| [`plus.export`](#plusexport) | Export Plus settings | delete/expose |
| [`plus.import`](#plusimport) | Import Plus settings | delete/expose, app lock, kids mode |
| **Updates and look (personal side)** | | |
| [`main.status`](#mainstatus) | State, version, switches | normal |
| [`main.setBool`](#mainsetbool) | Personal-side switches | normal |
| [`main.setTheme`](#mainsettheme) | Light / dark theme | normal |
| [`main.updateCheck`](#mainupdatecheck) | Check for a new version | normal |
| [`main.apiReceivers`](#mainapireceivers) | Who may receive answers and events | normal |
| [`main.setApiReceivers`](#mainsetapireceivers) | Choose who may receive answers and events | delete/expose |
| **[Lock and pause](automation/lock.md)** | | |
| [`plus.lockStatus`](automation/lock.md#pluslockstatus) | Everything the Lock and pause page shows | normal |
| [`plus.lockPrepare`](automation/lock.md#pluslockprepare) | Make Shelter's lock screens reachable from the personal side | normal |
| [`plus.lockNow`](automation/lock.md#pluslocknow) | Lock the work profile now, optionally a deep lock | normal |
| [`plus.lockIdle`](automation/lock.md#pluslockidle) | Lock after N minutes without use (on or sooner only) | normal |
| [`plus.lockOnLeave`](automation/lock.md#pluslockonleave) | Lock when you leave the work apps (on, sooner or deep lock only) | normal |
| [`plus.lockHarden`](automation/lock.md#pluslockharden) | Make the work lock stronger (never weaker) | normal |
| [`plus.lockStrong`](automation/lock.md#pluslockstrong) | Change any work-lock setting either way | delete/expose |
| [`plus.lockRecoverySetup`](automation/lock.md#pluslockrecoverysetup) | Make a new recovery code | delete/expose |
| [`plus.lockRecoveryCheck`](automation/lock.md#pluslockrecoverycheck) | Is this the right recovery code? | normal |
| [`plus.lockRecover`](automation/lock.md#pluslockrecover) | Set a new work PIN with the recovery code | delete/expose |
| [`plus.lockRecoveryRemove`](automation/lock.md#pluslockrecoveryremove) | Remove the recovery code | delete/expose |
| [`plus.lockBiometricCheck`](automation/lock.md#pluslockbiometriccheck) | Why work apps do (not) offer fingerprint unlock | normal |
| [`plus.lockSupport`](automation/lock.md#pluslocksupport) | Shelter's texts for "blocked by your admin" on or off | normal |
| [`plus.lockSupportText`](automation/lock.md#pluslocksupporttext) | Your own words for those texts | delete/expose |
| [`main.lockPause`](automation/lock.md#mainlockpause) | Pause the whole work profile (Shizuku) | normal |
| [`main.lockResume`](automation/lock.md#mainlockresume) | Turn the work profile back on | normal, app lock |
| [`main.lockPauseStatus`](automation/lock.md#mainlockpausestatus) | Is it paused; is Shizuku ready; the daily times | normal |
| [`main.lockPauseSchedule`](automation/lock.md#mainlockpauseschedule) | Pause / turn on every day at a time | normal; app lock when it sets a resume time (`resumeAt` other than `-1`) |
| [`main.lockOpen`](automation/lock.md#mainlockopen) | Open a lock or settings screen | normal |
| **[Emergencies](automation/safety.md)** | | |
| [`plus.safety`](automation/safety.md#plussafety) | Everything about Emergencies in the work profile | normal |
| [`plus.safetyApps`](automation/safety.md#plussafetyapps) | Which apps an emergency hides | normal with an empty list (every app), else delete/expose |
| [`plus.safetyRestore`](automation/safety.md#plussafetyrestore) | Unfreeze what an emergency hid | delete/expose, app lock |
| [`plus.panic`](automation/safety.md#pluspanic) | Hide the apps and lock now | normal |
| [`plus.borderStart`](automation/safety.md#plusborderstart) | Start border and protest mode | normal |
| [`plus.borderEnd`](automation/safety.md#plusborderend) | End border mode, put everything back | delete/expose, app lock |
| [`plus.repairStart`](automation/safety.md#plusrepairstart) | Start repair-shop mode | normal |
| [`plus.repairEnd`](automation/safety.md#plusrepairend) | End repair-shop mode | delete/expose, app lock |
| [`plus.theft`](automation/safety.md#plustheft) | Theft and seizure triggers | normal when it only switches triggers on, else delete/expose |
| [`plus.deadman`](automation/safety.md#plusdeadman) | "If I don't unlock for days" | delete/expose |
| [`plus.intruder`](automation/safety.md#plusintruder) | Note wrong unlocks of the work lock or phone | normal with `on=true`, else delete/expose |
| [`plus.intruderClear`](automation/safety.md#plusintruderclear) | Forget the noted wrong unlocks | delete/expose |
| [`plus.coverName`](automation/safety.md#pluscovername) | The organisation name Android shows | normal |
| [`plus.hideAgain`](automation/safety.md#plushideagain) | Apps frozen right after they are left | delete/expose |
| [`main.safety`](automation/safety.md#mainsafety) | Everything about Emergencies on the personal side | normal |
| [`main.intruder`](automation/safety.md#mainintruder) | Note failed attempts at Shelter's lock and calculator | normal with `on=true`, else delete/expose |
| [`main.intruderClear`](automation/safety.md#mainintruderclear) | Forget them | delete/expose |
| [`main.duress`](automation/safety.md#mainduress) | Emergency code of the calculator | delete/expose |
| [`main.dialCode`](automation/safety.md#maindialcode) | Open Shelter by dialling a code | normal with `on=true`, else delete/expose |
| [`main.hideIcon`](automation/safety.md#mainhideicon) | Hide Shelter's icon | normal with `on=true`, else delete/expose |
| [`main.recents`](automation/safety.md#mainrecents) | Keep Shelter out of the recent apps | normal with `on=true`, else delete/expose |
| [`main.panicResponse`](automation/safety.md#mainpanicresponse) | What a connected panic app's signal does | delete/expose |
| [`main.travelPack`](automation/safety.md#maintravelpack) | Travel mode: pack the app list and settings | normal; delete/expose with `replace=true` |
| [`main.travelOpen`](automation/safety.md#maintravelopen) | Travel mode: open the packed file | delete/expose |
| [`main.travelDelete`](automation/safety.md#maintraveldelete) | Travel mode: delete the packed file | delete/expose |
| **[Who can see in](automation/exposure.md)** | | |
| [`plus.exposure`](automation/exposure.md#plusexposure) | What the work profile lets through, and every switch of the page | normal |
| [`plus.scamShield`](automation/exposure.md#plusscamshield) | Scam shield on or off | normal with `on=true`, else delete/expose |
| [`plus.bankingApps`](automation/exposure.md#plusbankingapps) | Read or set the list of banking apps | normal to read, delete/expose to change |
| [`plus.freezeBanking`](automation/exposure.md#plusfreezebanking) | Freeze the banking apps now | normal |
| [`plus.keyboards`](automation/exposure.md#pluskeyboards) | The keyboards of the work profile | normal |
| [`plus.keyboardGuard`](automation/exposure.md#pluskeyboardguard) | Only allowed keyboards in the work profile | normal with `on=true` and no `packages`, else delete/expose |
| [`plus.accessibilityLock`](automation/exposure.md#plusaccessibilitylock) | No new accessibility services on the whole phone | normal with `on=true` and no `packages`, else delete/expose |
| [`plus.aiShield`](automation/exposure.md#plusaishield) | Assistants, smart features, streaming and AI agents | normal when every key given is `true`, else delete/expose |
| [`plus.passwords`](automation/exposure.md#pluspasswords) | Password managers and passkey providers of the work profile | normal |
| [`plus.passwordPolicy`](automation/exposure.md#pluspasswordpolicy) | Autofill on or off, which passkey providers | normal to read or with only `autofill=false`, else delete/expose |
| [`plus.localNetwork`](automation/exposure.md#pluslocalnetwork) | Keep work apps off the home network (Android 17) | normal with `on=true`, else delete/expose |
| [`plus.bluetoothContacts`](automation/exposure.md#plusbluetoothcontacts) | Work contacts for the car | normal with `on=false`, else delete/expose |
| [`plus.calendarHide`](automation/exposure.md#pluscalendarhide) | Hide the work calendar from personal apps | normal |
| [`plus.contactsApps`](automation/exposure.md#pluscontactsapps) | Android 14+: personal apps that may still search work contacts or show their names | normal to read or empty a list, delete/expose to name apps |
| [`plus.disguise`](automation/exposure.md#plusdisguise) | Work apps whose notifications only say "New message" | normal to read, delete/expose to change |
| [`main.exposure`](automation/exposure.md#mainexposure) | Apps on the personal side that can see in | normal |
| [`main.exposureWatch`](automation/exposure.md#mainexposurewatch) | Spyware and remote-access alert on or off | normal with `on=true`, else delete/expose |
| [`main.exposureCheckNow`](automation/exposure.md#mainexposurechecknow) | Look for anything new now | normal |
| [`main.exposureEvents`](automation/exposure.md#mainexposureevents) | Events and answers may name what was found, or not | normal with `on=false`, else delete/expose |
| [`main.stalkerwareCheck`](automation/exposure.md#mainstalkerwarecheck) | "Check for known spy apps": fetch the public list and check every app | normal |
| [`main.leakCheck`](automation/exposure.md#mainleakcheck) | Where Shelter gives itself away on the personal side | normal |
| [`main.safetyPlan`](automation/exposure.md#mainsafetyplan) | The safety plan's state | normal |
| [`main.safetyStep`](automation/exposure.md#mainsafetystep) | Tick a safety plan step off (or back) | normal |
| [`main.workContactsSearch`](automation/exposure.md#mainworkcontactssearch) | Personal apps may search work contacts, or not | normal with `on=false`, else delete/expose |
| **[Notifications and calls](automation/notify.md)** | | |
| [`plus.notifyStatus`](automation/notify.md#plusnotifystatus) | All settings of this group and what the digest holds | normal |
| [`plus.watchReplies`](automation/notify.md#pluswatchreplies) | Reply button on the copies for watches and Android Auto | normal |
| [`plus.breakThrough`](automation/notify.md#plusbreakthrough) | Set the break-through list (answers only how many) | normal |
| [`plus.breakThroughList`](automation/notify.md#plusbreakthroughlist) | Read the break-through list | delete/expose |
| [`plus.digest`](automation/notify.md#plusdigest) | Switch and set up the notification digest | normal |
| [`plus.digestApp`](automation/notify.md#plusdigestapp) | Add or remove one app from the digest | normal |
| [`plus.away`](automation/notify.md#plusaway) | Switch and set up the after-hours answer | normal to read or only switch it off (`on=false`), else delete/expose |
| [`plus.awayApp`](automation/notify.md#plusawayapp) | Add or remove one app from the after-hours answer | normal to remove (`on=false`), delete/expose to add |
| [`plus.awayOff`](automation/notify.md#plusawayoff) | Switch the after-hours answer off | normal |
| [`plus.workHours`](automation/notify.md#plusworkhours) | Set the work hours | normal |
| [`plus.awayLog`](automation/notify.md#plusawaylog) | The last chats that were answered | delete/expose |
| [`plus.callCheck`](automation/notify.md#pluscallcheck) | Check why a work app's calls may not ring | normal |
| [`plus.callFix`](automation/notify.md#pluscallfix) | Fix one problem the call check found | depends on `fix`: normal, app lock (`unfreeze`, `unpause`); normal (`unmute`); delete/expose (`notifications`); anything else delete/expose, app lock |
| [`main.callFix`](automation/notify.md#maincallfix) | Fix background, overlay or full-screen notifications (Shizuku) | delete/expose |
| [`plus.workSound`](automation/notify.md#plusworksound) | The work profile's notification sound and ringtone | normal |
| [`plus.workSounds`](automation/notify.md#plusworksounds) | The sounds on offer | normal |
| [`plus.setWorkSound`](automation/notify.md#plussetworksound) | Set the work notification sound or ringtone | normal |
| [`plus.playWorkSound`](automation/notify.md#plusplayworksound) | Play a sound for 4 seconds | normal |
| [`plus.workMedia`](automation/notify.md#plusworkmedia) | Show work media in the personal profile's players | normal |
| **[More network controls](automation/net.md)** | | |
| [`plus.wifiOnly`](automation/net.md#pluswifionly) | Read or set the apps that may use only Wi-Fi | normal |
| [`plus.wifiOnlyApp`](automation/net.md#pluswifionlyapp) | One app Wi-Fi only, or not | normal |
| [`plus.netLists`](automation/net.md#plusnetlists) | Read or choose the filter lists, weekly updates | normal to read or add; delete/expose to take away; kids mode, owner only (taking a child-protection list away) |
| [`plus.netListsUpdate`](automation/net.md#plusnetlistsupdate) | Download the chosen filter lists | normal |
| [`plus.netDns`](automation/net.md#plusnetdns) | Encrypted DNS: choose a known provider, or off | normal to read or send `strict=true`; delete/expose with any `provider`; kids mode, owner only (leaving a family DNS or a custom address) |
| [`plus.netDnsCustom`](automation/net.md#plusnetdnscustom) | Encrypted DNS: any DNS-over-HTTPS address | delete/expose; kids mode, owner only (leaving a family DNS or a custom address) |
| [`plus.netSafeSearch`](automation/net.md#plusnetsafesearch) | SafeSearch and YouTube restricted mode | normal to read or set the strongest; delete/expose otherwise; kids mode, owner only (loosening) |
| [`plus.vpnExceptions`](automation/net.md#plusvpnexceptions) | Apps allowed around the VPN's kill switch | normal to read or clear; delete/expose to allow apps or with `lockdown` anything but `true` |
| [`plus.netActivityOn`](automation/net.md#plusnetactivityon) | Android's network log on or off | normal |
| [`plus.netActivity`](automation/net.md#plusnetactivity) | Read Android's network log | delete/expose |
| [`plus.netActivityClear`](automation/net.md#plusnetactivityclear) | Delete the saved network log | delete/expose |
| [`plus.netSee`](automation/net.md#plusnetsee) | The network as work apps see it | normal |
| [`plus.netPublicIp`](automation/net.md#plusnetpublicip) | Work profile's public address (asks a server; the result comes as the event `net_public_ip`) | delete/expose |
| [`main.netSee`](automation/net.md#mainnetsee) | The network as personal apps see it | normal |
| [`main.netPublicIp`](automation/net.md#mainnetpublicip) | Personal side's public address (asks a server; answers when done) | delete/expose |
| **[App care](automation/appcare.md)** | | |
| [`plus.updateWindow`](automation/appcare.md#plusupdatewindow) | The update window's settings and state | normal |
| [`plus.updateWindowSet`](automation/appcare.md#plusupdatewindowset) | Change the update window | normal; app lock unless it only reads or makes the window stricter (`on=false`, `wifi=true`, `charging=true`, `quiet=true`) |
| [`plus.updateWindowOpen`](automation/appcare.md#plusupdatewindowopen) | Wake the frozen apps now so they can update | normal, app lock |
| [`plus.updateWindowClose`](automation/appcare.md#plusupdatewindowclose) | Freeze again what the window woke | normal |
| [`plus.preinstalled`](automation/appcare.md#pluspreinstalled) | Preinstalled work apps worth a look | normal |
| [`plus.preinstalledHide`](automation/appcare.md#pluspreinstalledhide) | Hide preinstalled work apps | normal |
| [`plus.preinstalledShow`](automation/appcare.md#pluspreinstalledshow) | Show hidden preinstalled apps again | normal, app lock |
| [`main.personalPreinstalled`](automation/appcare.md#mainpersonalpreinstalled) | Personal preinstalled apps that could live only in the work profile | normal |
| [`main.moveIntoProfile`](automation/appcare.md#mainmoveintoprofile) | Move a preinstalled app into the work profile (Shizuku) | delete/expose |
| [`main.moveBack`](automation/appcare.md#mainmoveback) | Switch a moved app on again on the personal side (Shizuku) | normal |
| [`main.googleOnlyInProfile`](automation/appcare.md#maingoogleonlyinprofile) | Google apps only in the work profile (Shizuku) | delete/expose |
| [`main.googleBack`](automation/appcare.md#maingoogleback) | Google apps back on the personal side (Shizuku) | normal |
| [`plus.keepAlive`](automation/appcare.md#pluskeepalive) | The keep-alive list | normal |
| [`plus.keepAliveSet`](automation/appcare.md#pluskeepaliveset) | Work apps that must never be stopped | normal |
| [`main.background`](automation/appcare.md#mainbackground) | Battery setting of a work app: optimized, restricted or unrestricted (Shizuku) | normal with `mode=default` or `mode=restricted`; delete/expose otherwise (`unrestricted`) |
| [`main.backgroundList`](automation/appcare.md#mainbackgroundlist) | What Shelter set for background use, wake locks and standby groups | normal |
| [`main.standbyBucket`](automation/appcare.md#mainstandbybucket) | Put work apps into one of Android's standby groups (Shizuku) | normal |
| [`main.stopWorkApps`](automation/appcare.md#mainstopworkapps) | Stop every work app at once, or the ones named (Shizuku) | normal |
| [`main.wakeLocks`](automation/appcare.md#mainwakelocks) | Allow or block a work app's wake locks (Shizuku) | normal |
| [`plus.template`](automation/appcare.md#plustemplate) | The template for new apps | normal |
| [`plus.templateSet`](automation/appcare.md#plustemplateset) | Change the template | normal |
| [`plus.templateApply`](automation/appcare.md#plustemplateapply) | Apply the template to an app already there | normal |
| [`plus.fixups`](automation/appcare.md#plusfixups) | What the fix-ups would do on this phone | normal |
| [`plus.fixSystemApps`](automation/appcare.md#plusfixsystemapps) | Turn on the phone's own camera, gallery, browser, dialer or Play apps in the work profile | normal, app lock |
| [`plus.fixTextSelection`](automation/appcare.md#plusfixtextselection) | Fix text selection crashes on Xiaomi phones | normal |
| [`main.personalCopy`](automation/appcare.md#mainpersonalcopy) | A switched-off personal copy that some bank apps need (Shizuku) | normal |
| [`main.paymentStub`](automation/appcare.md#mainpaymentstub) | Read or set the payment stub | normal |
| [`main.cloneAdvice`](automation/appcare.md#maincloneadvice) | Does an app need a copy in the work profile at all? | normal |
| [`main.cloneAdviceSet`](automation/appcare.md#maincloneadviceset) | The "Do you need a copy?" question on or off | normal |
| **[Life helpers](automation/life.md)** | | |
| [`main.contactsChoice`](automation/life.md#maincontactschoice) | Read or choose the personal contacts copied for work apps | normal to read; delete/expose with `keys` or `groups` |
| [`main.contactsSync`](automation/life.md#maincontactssync) | Copy the chosen contacts into the work profile now | normal |
| [`plus.contactsWrite`](automation/life.md#pluscontactswrite) | Write contacts into the work profile's address book | delete/expose |
| [`plus.contactsInfo`](automation/life.md#pluscontactsinfo) | How many copies, and when they were made | normal |
| [`plus.contactsClear`](automation/life.md#pluscontactsclear) | Delete every contact copy Shelter made | delete/expose |
| [`main.busySync`](automation/life.md#mainbusysync) | Copy busy times from the personal calendars | normal |
| [`plus.busyWrite`](automation/life.md#plusbusywrite) | Write busy times into the work calendar | delete/expose |
| [`plus.busyInfo`](automation/life.md#plusbusyinfo) | The busy calendar's state | normal |
| [`plus.busyClear`](automation/life.md#plusbusyclear) | Remove the busy calendar | delete/expose |
| [`plus.quickShare`](automation/life.md#plusquickshare) | "Quick Share (via personal)" in work share menus | normal to read or hide (`on=false`), delete/expose to show |
| [`plus.simCheck`](automation/life.md#plussimcheck) | Work apps that need the SIM or SMS (bank and UPI apps) | normal |
| [`plus.simAllowSms`](automation/life.md#plussimallowsms) | Give one work app its SMS and phone-state permissions | delete/expose |
| [`plus.driverCheck`](automation/life.md#plusdrivercheck) | Checklist for a driver app | normal |
| [`plus.driverSetup`](automation/life.md#plusdriversetup) | Set up a driver app | delete/expose, app lock |
| [`main.driverBattery`](automation/life.md#maindriverbattery) | No battery limits for a work driver app, or back to optimized (Shizuku) | delete/expose |
| [`plus.games`](automation/life.md#plusgames) | Games in the work profile | normal |
| [`plus.kitApply`](automation/life.md#pluskitapply) | Set up a small-team kit | delete/expose |
| [`plus.kitInfo`](automation/life.md#pluskitinfo) | The kit in use | normal |
| [`plus.kitLeave`](automation/life.md#pluskitleave) | Leaving the job: remove the kit's apps | delete/expose |
| [`plus.openLimit`](automation/life.md#plusopenlimit) | Limit how often a work app opens per day | normal |
| [`plus.openLimitRemove`](automation/life.md#plusopenlimitremove) | Lift an opens-per-day limit | normal, app lock |
| [`plus.moreTime`](automation/life.md#plusmoretime) | Extra minutes or opens for today | normal, app lock |
| [`main.personalLimits`](automation/life.md#mainpersonallimits) | Limits and bedtime of personal apps | normal |
| [`main.personalLimit`](automation/life.md#mainpersonallimit) | Daily limit for a personal app (Shizuku) | normal |
| [`main.personalLimitRemove`](automation/life.md#mainpersonallimitremove) | Lift a personal app's limit | normal, app lock |
| [`main.personalBedtime`](automation/life.md#mainpersonalbedtime) | Bedtime for personal apps | normal, app lock |
| [`main.personalMoreTime`](automation/life.md#mainpersonalmoretime) | Extra minutes for a personal app | normal, app lock |
| [`main.personalReleaseAll`](automation/life.md#mainpersonalreleaseall) | Give back every personal app Shelter paused | normal, app lock |
| [`main.personalCheck`](automation/life.md#mainpersonalcheck) | Check the personal apps' time now | normal |
| [`plus.assisted`](automation/life.md#plusassisted) | The assisted space's state | normal |
| [`plus.assistedOn`](automation/life.md#plusassistedon) | Switch the assisted space on | normal |
| [`plus.assistedOff`](automation/life.md#plusassistedoff) | Switch the assisted space off | delete/expose |
| [`main.helperShortcut`](automation/life.md#mainhelpershortcut) | A "Call <name>" button on the home screen | normal |
| **[Power tools](automation/auto.md)** | | |
| [`plus.autoStatus`](automation/auto.md#plusautostatus) | Country, roaming, SIM and usage access, as the work profile sees them | normal |
| [`plus.modePhoneSet`](automation/auto.md#plusmodephoneset) | What a mode changes on the phone (ringer, Do Not Disturb, brightness) | normal |
| [`main.modePhone`](automation/auto.md#mainmodephone) | Apply a mode's phone settings now | normal |
| [`main.phone`](automation/auto.md#mainphone) | Change the ringer, Do Not Disturb, brightness or media volume | normal |
| [`plus.modeFilter`](automation/auto.md#plusmodefilter) | App settings a mode sets while it is on | delete/expose, kids mode |
| [`plus.appConfigApps`](automation/auto.md#plusappconfigapps) | Work apps that offer settings | normal |
| [`plus.appConfigSchema`](automation/auto.md#plusappconfigschema) | The settings an app offers | normal |
| [`plus.appConfigGet`](automation/auto.md#plusappconfigget) | An app's current settings | delete/expose |
| [`plus.appConfigSet`](automation/auto.md#plusappconfigset) | Set an app's settings | delete/expose, kids mode |
| [`plus.appConfigClear`](automation/auto.md#plusappconfigclear) | Clear an app's settings | delete/expose, kids mode |
| [`plus.delegations`](automation/auto.md#plusdelegations) | Powers on offer, and which apps hold them | normal |
| [`plus.delegate`](automation/auto.md#plusdelegate) | Give an app powers, or take them away | delete/expose |
| [`main.folders`](automation/auto.md#mainfolders) | List the work folders | normal |
| [`main.folderPut`](automation/auto.md#mainfolderput) | Create or change a work folder | normal |
| [`main.folderDelete`](automation/auto.md#mainfolderdelete) | Delete a work folder | normal |
| [`main.folderOpen`](automation/auto.md#mainfolderopen) | Open a work folder over the screen | normal |
| [`main.folderPin`](automation/auto.md#mainfolderpin) | Put a work folder on the home screen | normal |
| [`main.shortcut`](automation/auto.md#mainshortcut) | A home-screen shortcut with its own name and colour | normal |
| [`plus.nfcTags`](automation/auto.md#plusnfctags) | Let NFC tags reach work apps, or not | normal to read or switch off; switching on: delete/expose |
| [`plus.setupExport`](automation/auto.md#plussetupexport) | A mode or rule as a code to share | normal |
| [`plus.setupImport`](automation/auto.md#plussetupimport) | Add a mode or rule from a code | normal; delete/expose with `withFilters` (not `false`); app lock for a mode with apps, and with `withSchedule=true` for a mode with a schedule; kids mode |
| [`main.setupExport`](automation/auto.md#mainsetupexport) | A work folder as a code to share | normal |
| [`main.setupImport`](automation/auto.md#mainsetupimport) | Add a work folder from a code | normal |
| **[Set-up guide](automation/guide.md)** | | |
| [`plus.guide.packs`](automation/guide.md#plusguidepacks) | Every country and trip pack, and how many of its apps are here | normal |
| [`plus.guide.pack`](automation/guide.md#plusguidepack) | One pack in detail, with its checks | normal |
| [`plus.guide.packApply`](automation/guide.md#plusguidepackapply) | Set up a pack's apps | normal |
| [`plus.guide.packUndo`](automation/guide.md#plusguidepackundo) | Give back what a pack changed | delete/expose |
| [`plus.guide.packAdd`](automation/guide.md#plusguidepackadd) | Add an app to a pack, or take it out | normal; app lock when it adds an app to a trip pack |
| [`plus.guide.inspect`](automation/guide.md#plusguideinspect) | Unfreeze an app for a few minutes and open it | normal, app lock |
| [`plus.guide.inspectApp`](automation/guide.md#plusguideinspectapp) | Choose the app of the inspection tile | normal |
| [`plus.guide.tripStart`](automation/guide.md#plusguidetripstart--plusguidetripend) | Wake a trip pack's apps | normal, app lock |
| [`plus.guide.tripEnd`](automation/guide.md#plusguidetripstart--plusguidetripend) | Freeze a trip pack's apps | normal |
| [`plus.guide.tripAuto`](automation/guide.md#plusguidetripauto) | Start and end a trip by the network's country | normal; app lock unless `on=false` |
| [`plus.guide.goalSet`](automation/guide.md#plusguidegoalset) | Choose what the work profile is for | normal |
| [`plus.guide.goal`](automation/guide.md#plusguidegoal) | The goal and the state of its steps | normal |
| [`plus.guide.goalStep`](automation/guide.md#plusguidegoalstep) | Mark a step as done, or put it back | normal |
| [`plus.guide.android17`](automation/guide.md#plusguideandroid17) | What Android 17 changed, for this profile | normal |
| [`plus.guide.openSettings`](automation/guide.md#plusguideopensettings) | Open one of the work profile's settings screens | normal, screen |
| [`plus.guide.openStore`](automation/guide.md#plusguideopenstore) | Open an app's page in the work profile's app store | normal, screen |
| [`plus.guide.reportUrl`](automation/guide.md#plusguidereporturl) | A ready GitHub issue about how an app behaves | normal |
| [`plus.guide.keeper`](automation/guide.md#plusguidekeeper) | Read or switch the sharing keeper | normal (an `on` that is not `true` or `false`: delete/expose) |
| [`plus.guide.keeperRemember`](automation/guide.md#plusguidekeeperremember) | Keep sharing as it is now | normal |
| [`plus.guide.keeperCheck`](automation/guide.md#plusguidekeepercheck) | Put back dropped sharing settings now | delete/expose |
| [`plus.guide.self`](automation/guide.md#plusguideself--mainguideself) | Shelter's permissions and data use in the work profile | normal |
| [`plus.guide.history`](automation/guide.md#plusguidehistory--mainguidehistory) | Record when Shelter goes online (work profile) | normal |
| [`plus.guide.killTestStart`](automation/guide.md#plusguidekillteststart--mainguidekillteststart) | Start the overnight test in the work profile | normal |
| [`plus.guide.killTestStop`](automation/guide.md#plusguidekillteststop--mainguidekillteststop) | Stop it | normal |
| [`plus.guide.killTestResult`](automation/guide.md#plusguidekilltestresult--mainguidekilltestresult) | Its results | normal |
| [`main.guide.self`](automation/guide.md#plusguideself--mainguideself) | Shelter's permissions, data use and update checks on the personal side | normal |
| [`main.guide.history`](automation/guide.md#plusguidehistory--mainguidehistory) | Record when Shelter goes online (personal side) | normal |
| [`main.guide.killTestStart`](automation/guide.md#plusguidekillteststart--mainguidekillteststart) | Start the overnight test on the personal side | normal |
| [`main.guide.killTestStop`](automation/guide.md#plusguidekillteststop--mainguidekillteststop) | Stop it | normal |
| [`main.guide.killTestResult`](automation/guide.md#plusguidekilltestresult--mainguidekilltestresult) | Its results | normal |

In the access column, *screen* means the command opens a screen in the work profile (it works when an automation app sends it, as Shelter's command screen is then in front). *Shizuku* in a description means Shizuku must be running and must have allowed Shelter.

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

"Send to personal profile" (and "Send to work profile" on the personal side) passes on only files the sharing app handed over itself, as `content://` addresses with permission to read them. File paths, Shelter's own files, files of another profile, and anything only Shelter's own permissions could open are left out. The confirmation names the files before anything is copied.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `share` | boolean | no | Share-menu entry. |
| `links` | boolean | no | Link entry. |

**Returns:** nothing extra.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setTransferEntries --ez share true --ez links false
```

#### `main.keyboardClipSync`

The state of the switch **Samsung Keyboard: sync clipboard between profiles** (Sharing between profiles, Clipboard). The [Samsung Keyboard port](https://github.com/essammubashir474/samsung-keyboard-android17) (package `com.samsung.android.honeyboard`) keeps one clipboard list in each profile. Its builds that make the two lists follow each other (a clip deleted in one profile is deleted in the other) need Android's permission `android.permission.INTERACT_ACROSS_USERS`, which only a shell can give. Shelter's whole part is that grant, in both profiles, through Shizuku. It does not touch the keyboard or its clips.

This is a strong permission: with it the keyboard can reach apps and data in the other profile, not only its clips. Android keeps permissions per app identity, so the apps that share the keyboard's (the Keys Cafe and Theme Park ports) get it too. What is done with it is up to the keyboard build.

Nothing is saved: the answer is what Android says at that moment, read on the personal side. It needs neither Shizuku nor the work profile's Shelter, so it also works while the work profile is paused. A Samsung phone's own keyboard has the same package name; it is part of the system and Shelter leaves it alone (`systemKeyboard`).

No arguments.

**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `on` | boolean | The keyboard is in both profiles and has the permission in both. Always `false` when `systemKeyboard` is `true`. |
| `personalInstalled`, `workInstalled` | boolean | The keyboard is installed in that profile (in the work profile: frozen or not; on Android 7 a frozen copy reads as not installed). |
| `workFrozen` | boolean | The work profile's copy is frozen. Android cannot change the permissions of a frozen app: unfreeze it first. |
| `systemKeyboard` | boolean | It is the phone's own keyboard, not the port: nothing can be switched. |
| `declaresPermission` | boolean | The installed keyboard asks for the permission in its manifest. Android can only grant what an app asks for. Read from the personal profile's copy (Android keeps one build of an app for all profiles), so it is `false` while the keyboard is not in the personal profile. It does not tell whether the build can sync: Samsung's own manifest asks for this permission, so the port's older builds do too. |
| `supportsSync` | boolean | The installed build has the code that uses the permission (the port's release v5 and later). Shelter reads this from the keyboard's app file; the version number does not tell, Android shows the same one for every release of the port so far. Missing when that file could not be read (that does not stop switching on), when the keyboard is not installed, and for a phone's own keyboard. |
| `personalGranted`, `workGranted` | boolean | The keyboard of that profile has the permission. (On Android 7 the work profile's cannot be read while the keyboard is not in the personal profile, and reads `false`.) |
| `shizuku` | boolean | Shizuku is running and has allowed Shelter. |
| `busy` | boolean | A change is running or waiting its turn right now, so the other keys may change in a moment. Only in this command's answer. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.keyboardClipSync
```

#### `main.keyboardClipSyncSet`

Switch it on or off. On runs `pm grant --user <user> com.samsung.android.honeyboard android.permission.INTERACT_ACROSS_USERS` for the personal and the work profile in one run of Shizuku's shell; off runs `pm revoke` for both. Then Shelter reads the state again and answers with it. A [slow command](#getting-the-answer): the answer comes when Shizuku is done, usually within seconds; at the latest after two minutes when it had to wait for another change first.

- If the state is already as asked, nothing runs and Shizuku is not needed (unless another change is on its way: then this one takes its turn after it).
- On is not left half done: if the keyboard does not have the permission in both profiles afterwards, what this run gave is taken back. If even that fails (Shizuku stopped in between), the reason ends with where it is still on, and `personalGranted` / `workGranted` show it.
- On needs "Copy apps with Shizuku" (the work profile keeps the shell out otherwise), and Shelter never switches that on for this command.
- Off takes the permission away wherever the keyboard has it. The personal profile's goes without "Copy apps with Shizuku"; if the work profile's cannot be reached, the answer is `ok=false` with that reason and `workGranted` still `true`.
- Taking it away stops new access at once. What the keyboard already has open may last until the keyboard is restarted.
- One change runs at a time; a second one waits for the first and then runs, so two commands sent one after the other end in the state the second asked for. A command that has waited a minute for its turn answers *Shelter is still busy with a change to this from before. Send the command again.* and is not run later.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` gives the permission in both profiles, `false` takes it away in both. |

**Returns:** the same keys as [`main.keyboardClipSync`](#mainkeyboardclipsync) (without `busy`), read after the change. Its own refusals (`ok=false`) carry them too, except the two about the argument; the delete/expose refusal comes before the command and carries none. Refusals, each with what to do:

- *Missing argument: on*, *on must be true or false*.
- *The Samsung Keyboard on this phone is the phone's own, not the port: …*
- *The work profile is gone. …* (switching on needs one).
- *Samsung Keyboard is not installed in the personal profile. …*, *… in the work profile. …*, *Samsung Keyboard is not installed. …* (switching on needs it in both).
- *Samsung Keyboard is frozen in the work profile, and Android cannot change the permissions of a frozen app. Unfreeze it, then try again.* (`workFrozen`).
- *This build of Samsung Keyboard cannot sync its clipboard, so the permission would do nothing. …* (`supportsSync` is `false`, or `declaresPermission` is). Install release v5 of the port or later. Switching off works with every build. If such a build already has the permission in both profiles, `on` = `true` answers `ok=true` as always when nothing is left to do: look at `supportsSync`.
- *This needs Shizuku. Start it in the Shizuku app …* and *Shizuku has not allowed Shelter yet. …* (allow it once in Shelter; a command cannot answer Shizuku's question).
- *Shizuku cannot reach the work profile yet. Switch on "Copy apps with Shizuku" in Settings, then try again.* If it says *… although "Copy apps with Shizuku" is on. …*, the two sides of Shelter are out of step: switch that setting off and on again, or use the switch in Shelter once.
- *Shizuku could not change this: …* with Android's own words, or *Android did not make the change and did not say why.*, for anything else; *Shizuku did not answer* when a run that has started does not end within a minute.

Most of these reasons are the texts Shelter's own page shows, so they come in the app's language (English is quoted here). A reason may end with a second paragraph, *On in the personal profile only* or *On in the work profile only*, when the permission is still held there.

**Access:** normal with `on` = `false` (taking a permission away). With `on` = `true`, or anything else, it gives another app a permission: delete/expose, so it needs "Allow commands that can delete or expose data" (without it the refusal is the delete/expose one, also when `on` is missing), and its answer goes only to the app that sent it (or to the apps you chose).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.keyboardClipSyncSet --ez on false
```

---

### Network and VPN

The work profile has **one VPN slot**. Shelter's internet block, ad filter, "internet only while open" and internet hours all use it, so they cannot run while another app is the work profile's always-on VPN (you get an error naming that app).

#### `listVpnApps`

VPN apps in the work profile and the current always-on VPN.

**Arguments:** none.
**Returns:** `packages`, `labels` (text lists), `current` (text: the always-on VPN app; missing if none or if it is Shelter's own block), `currentLabel` (text: that app's name, or its package name if it cannot be read; missing with `current`), `blockActive` (boolean: Shelter's own block holds the slot), `lockdown` (boolean, Android 10+).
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

On Android 10 and later, while lockdown stays on, the apps allowed around the lockdown ([`plus.vpnExceptions`](automation/net.md#plusvpnexceptions)) are kept, also when you switch to another VPN app. Apps that are frozen or not installed, and the VPN app itself, drop out of that list. With lockdown off, or with Shelter's own VPN, there are no such apps: after switching lockdown on again, choose them again. `plus.vpnExceptions` then lists the apps you chose last that could be allowed again as `dropped`, and Shelter's page offers "Allow your apps again".

**Returns:** nothing extra. Errors: *That app is not installed in the work profile*, *That app does not support always-on VPN*. While a kids mode is on and the ad and tracker filter is on, the command is refused (`ok=false`, `kidsLocked=true`), because another VPN, or none, would end the filter. Automation apps cannot get past this. Shelter's Network page (its VPN chooser and the VPN helper) asks for the screen lock instead and then makes the change for the owner.
**Access:** delete/expose: it takes the profile's one VPN slot, or empties it, which ends Shelter's internet block and filter, or your own VPN.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command setAlwaysOnVpn --es package com.example.vpn --ez lockdown true
```

#### `getNetBlock`

Shelter's internet block settings.

**Arguments:** none.
**Returns:** `mode` (whole number: `0` off, `1` only the listed apps, `2` every app), `packages` (text list), `vpnActive` (boolean: a VPN is up in the work profile right now; Shelter's own filter or internet block counts), `shelterVpn` (text: `filter` while Shelter's ad and tracker filter holds the VPN slot, `block` while its internet block does, `""` if Shelter's own VPN is not up; neither carries work apps' traffic anywhere, so `vpnActive=true` with `shelterVpn` set means there is no real VPN).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command getNetBlock
```

#### `setNetBlock`

Cut work apps off the internet.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | whole number | no | `0` off, `1` only the apps in `packages`, `2` every work app. Also read when sent as text (`"2"`). Any other value is refused (*mode must be 0 (off), 1 (the listed apps) or 2 (all work apps)*), never taken as `0`. |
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
**Returns:** `alwaysOn` (text: the always-on VPN app, `""` if none), `lockdown` (boolean, Android 10+), `vpnActive` (boolean: a VPN is up in the work profile right now; Shelter's own filter or internet block counts), `shelterVpn` (text: `filter`, `block` or `""`, as in [`getNetBlock`](#getnetblock)).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnCheck
```

#### `plus.vpnLockdown`

Switch lockdown (no traffic without the VPN) on or off for the current always-on VPN. On Android 10 and later, `on=true` while lockdown is already on keeps the apps allowed around it ([`plus.vpnExceptions`](automation/net.md#plusvpnexceptions)), except frozen or uninstalled ones. Switching lockdown off ends that list; after switching it on again, choose the apps again (`plus.vpnExceptions` lists them as `dropped`; Shelter's page offers "Allow your apps again").

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | Without it the command is refused (*Missing argument: on*), so a missing value never means "off". |

**Returns:** nothing extra. Error if no always-on VPN is set.
**Access:** normal to switch lockdown on. Switching it off (`on` anything but `true`) needs delete/expose: every work app could then go online outside the VPN while it is down.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnLockdown --ez on true
```

---

### Files and sync

#### `setScreenshotSync`

Switch screenshot sync (**Copy work screenshots**) on or off. The setting is kept in both profiles: the work side copies the pictures, the personal side accepts them and offers the link. Once the work side has switched, the personal side follows, so both always say the same (as with the older actions `SCREENSHOT_SYNC_ON`, `SCREENSHOT_SYNC_OFF` and `SCREENSHOT_SYNC_TOGGLE`). If the work side fails, neither side changes. The link may only come up with the next request to Shelter.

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

Shelter's own Auto Freeze runs inside the work profile without any other app: daily freeze and unfreeze times (also the "bedtime" on the Focus and screen time page), freezing after a restart, after the screen was off, or after you leave an app.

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
| `phone` | text | JSON of what the mode changes on the phone (ringer, Do Not Disturb, brightness, media volume); `""` = nothing. Set with [`plus.modePhoneSet`](automation/auto.md#plusmodephoneset). |
| `filterPackages` | text list | The apps whose settings the mode changes while it is on ([mode filters](automation/auto.md#plusmodefilter)). |

The app settings themselves (`filters`) are never in this answer: they can hold accounts or server addresses. Read them with [`plus.appConfigGet`](automation/auto.md#plusappconfigget) and its `mode` argument, which needs delete/expose.

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modes
```

#### `plus.modePut`

Create a mode, or replace one with the same `id`. **The whole mode is replaced:** fields you leave out are reset (empty app lists, no schedule). To change one field, read the mode with `plus.modes` first and send it back complete.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | object | yes | The mode, with the fields shown under `plus.modes`. Leave out `id` (or send `""`) to create a new mode. `apps` and `personal` must be JSON arrays. Defaults: `name` `"?"`, `kids` `false`, `minute` `-1`, `days` `127`. A mode sent without `phone` keeps the phone settings it had. The mode's app settings are never changed here (a `filters` field is ignored): use [`plus.modeFilter`](automation/auto.md#plusmodefilter). |

**Returns:** `id` (text): the mode's id. Refused with *Missing argument: mode (a JSON object in args)* without `mode`.
**Access:** normal. Needs the `args` JSON. **App lock** when the mode has `apps` or a time of day (`minute` `0` or more): a schedule, a rule or the calendar mode can switch to it later and wake its apps. **Kids mode:** while a kids mode is on, only the owner may create, change or delete modes; Shelter asks for the phone's unlock prompt, and without it the answer is `ok=false`, `kidsLocked=true`, *Kids mode is on. Only the owner can change modes, rules, app settings or the calendar mode, or bring back saved settings: unlock when Shelter asks.*

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modePut --es args "{\"mode\":{\"name\":\"Work\",\"apps\":[\"com.example.mail\",\"com.example.chat\"],\"minute\":540,\"days\":31}}"'
```

#### `plus.modeDelete`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The mode's id. If it is the current mode, there is no current mode afterwards. |

**Returns:** nothing extra. **Access:** normal; kids mode (as for `plus.modePut`).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modeDelete --es id lq3k2x9a
```

#### `plus.modeApply`

Switch to a mode, by name or by id. `name` wins if both are given. **With neither, or with `name` = `""`, Shelter switches to "no mode", which unfreezes the apps of every mode.** A notification offers to undo the switch for a minute (if "Offer to undo" is on). The mode's personal apps are switched through the link and Shizuku.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | no | The mode's name, any upper/lower case. |
| `id` | text | no | The mode's id. |

**Returns:** `name` (text: the new mode's name, `""` = none), `kids` (boolean), `personalOn`, `personalOff` (text lists: personal apps to be turned on/off), `phone` (text: the mode's phone settings, see `plus.modes`). The personal side changes the phone settings a moment later when the work profile tells it over the link (**Copy work screenshots** on). Only without the link, send [`main.modePhone`](automation/auto.md#mainmodephone) afterwards.
Errors: *No mode called …*, *Unknown mode*, and, while a kids mode is on and the owner did not unlock, *Kids mode is on. Only the owner can switch modes: open Shelter and unlock it.* with `kidsLocked=true`.
**Access:** normal, app lock, kids mode (see [Setup and safety](#what-is-refused-and-when-shelter-asks-first)).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.modeApply --es name Work
```

---

### Focus and screen time

Screen time is measured inside the work profile, from local midnight, and needs **usage access for Shelter inside the work profile** (Focus and screen time page → give access). Without it, `plus.unused` and `plus.usage` answer `noAccess=true`.

#### `plus.focus`

Limits, the focus session and today's usage.

**Arguments:** none.
**Returns:** `limits` (object, *json only*: `{ "<package>": minutes }`), `limitedToday` (text list: apps paused by their limit today), `focusUntil` (long: end of the running session, time; `0` = none), `friction` (text list), `bedtimeSkipped` (boolean: tonight's scheduled freeze is skipped), `weekly` (boolean: weekly report on), `calendarMode` (text: mode id, `""` = off), `usageAccess` (boolean), `usageToday` (object, *json only*: `{ "<package>": milliseconds }`), and for opens per day and "Ask for more time" `openLimits`, `opensToday`, `bonusMinutes`, `bonusOpens` (objects, *json only*, see [life.md](automation/life.md#opens-per-day-and-ask-for-more-time-work-apps)).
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

**Returns:** nothing extra. **Access:** normal; **app lock** when `minutes` is `0` or missing, because that gives a paused app back. Limits on how often an app opens are set with [`plus.openLimit`](automation/life.md#plusopenlimit).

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

Skip today's scheduled daily freeze (`auto_schedule_freeze`, the "bedtime" on the Focus and screen time page), or undo the skip.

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

While a kids mode is on, the calendar does not switch modes, and when an event ends Shelter only switches back if the event's mode is still on.

**Returns:** nothing extra. **Access:** normal; **app lock** when a mode is set (each work event will switch to it and wake its apps; `""` needs no lock); kids mode (as for `plus.modePut`).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.calendarMode --es mode lq3k2x9a
```

---

### Untrusted apps

The **Untrusted apps** page was called "Quarantine and privacy" in older versions, which is why its commands and their fields still say `quarantine`.

Permission groups used below: `camera`, `microphone`, `location`, `contacts`, `phone`, `sms`, `nearby`, `sensors`, `activity`, `calendar`, `media`, `notifications`.

#### `plus.quarantine`

The state of the Untrusted apps page.

**Arguments:** none.
**Returns:** `quarantine`, `fgNet`, `incognito`, `deniedGroups` (text lists), `strict` (boolean: strict start for new apps), `shake` (boolean: shake to freeze), `undo` (boolean: offer to undo), `usageAccess` (boolean), `disposable` (object, *json only*: `{ "<package>": time }`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.quarantine
```

#### `plus.quarantineSet`

Treat an app as untrusted (`on=true`), or stop (`on=false`). An untrusted app is refused camera, microphone, location, contacts, phone, sms, nearby, sensors, activity and calendar; it only has internet while it is open; and it is frozen right after you leave it (if it had no Auto Freeze rule of its own). Stopping undoes all of that. Permissions the app had refused before it was added (by you, by strict start or by the template for new apps) stay refused.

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

Refuse a permission group to every work app, now and for apps installed later (a profile-wide switch). Switching it off gives back only what the switch refused: an app that had the group refused before (by you, by strict start or by the template for new apps) keeps it refused.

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

Look inside every work app, frozen ones too, for known tracker libraries. Results are kept per app version, so the first run can take a while and later runs are quick.

**Arguments:** none.
**Returns:** `apps` (list of objects, *json only*, most trackers first): `package`, `label`, `trackers` (text list); `notChecked` (text list: names of apps that could not be read).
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

Muting, the history and the counts need **notification access for Shelter inside the work profile** (Notifications page). Showing work notifications in the personal profile ("relay", for watches) also needs the link. The newer parts of the page (replies from the watch, break-through, digest, after-hours answer, call check, work sound, work media) are in [Notifications and calls](#notifications-and-calls).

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

How many notifications each work app shows right now. Group summaries are not counted, and neither are Shelter's own notifications in the work profile (its watcher, the "New message" copies of disguised notifications). Empty without notification access.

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
| `soft` | boolean | no | If sent, **only** this is changed: `true` keeps the filter running while apps are cut off and blocks those apps by refusing their lookups; `false` gives cut-off apps a full block and pauses the filter. In a kids mode the filter never pauses: cut-off apps then get the `true` kind of block. |

**Returns:** `on` (boolean). On error the filter stays off.
While a kids mode is on, switching the filter off (while it is on) and any change of `soft` (while the filter is on) are refused with `ok=false`, `kidsLocked=true` and *Kids mode is on. Only the owner can switch the filter off or loosen it: change it in Shelter, which asks for the screen lock.* Automation apps cannot get past this; Shelter's Network page asks for the screen lock and then makes the change.
**Access:** normal to switch the filter on, or to set `soft`. Switching it off (`on=false`, or any value other than `true`) needs "Allow commands that can delete or expose data": SafeSearch and the filter lists stop with it.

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

While a kids mode is on, `rule=allow` for a domain not yet allowed, and `rule=clear` (or any value other than `allow` or `block`) for a domain on your block list, are refused with `ok=false`, `kidsLocked=true`: they could open an adult site. `rule=block` is always allowed. The answer then says *Kids mode is on. Only the owner can switch the filter off or loosen it: change it in Shelter, which asks for the screen lock.* Automation apps cannot get past this; in Shelter, the filter's log asks for the screen lock and then makes the change.

**Returns:** nothing extra.
**Access:** normal with `rule=block`. Any other request (`rule=allow`, `rule=clear`, another value, or no `rule`, which means `clear`) needs "Allow commands that can delete or expose data": it can let a blocked domain through.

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
| `app_open`, `app_close` | A work app comes on screen / leaves it (`package`; needs usage access in the work profile) |
| `roaming_on`, `roaming_off` | Roaming starts / ends |
| `country_in`, `country_out` | The mobile network's country becomes / stops being this one (`country`, two letters) |
| `country_changed` | The mobile network's country changes |
| `sim_changed` | A SIM of another operator is put in |
| `conditions` | All of the rule's conditions become true together |

| Action | Does |
|---|---|
| `freeze_auto` | Freeze the Auto Freeze list |
| `freeze_all` | Freeze every work app |
| `unfreeze_all` | Unfreeze every work app |
| `freeze:<packages>`, `unfreeze:<packages>` | Freeze / unfreeze these work apps (comma separated) |
| `mode:<id>` | Switch to the mode with that **id** (from `plus.modes`) |
| `focus:<minutes>` | Start a focus session, e.g. `focus:25` |

A rule can also have **conditions** ("only if"): it then runs only when all of them are true as its trigger fires. Examples: `charging`, `wifi`, `!roaming`, `battery_below:20`, `between:1320-420`, `days:31`, `country:de`, `mode:<id>`, `app:<package>`. The full lists of triggers, actions and conditions, with what each needs, are in [auto.md](automation/auto.md#rules-new-triggers-conditions-and-actions).

#### `plus.rules`

**Arguments:** none.
**Returns:** `rules` (list of objects, *json only*): `id`, `trigger`, `action` (text), `minute` (whole number), `enabled` (boolean), `arg` (text: the trigger's app or country), `conditions` (text list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rules
```

#### `plus.rulePut`

Create a rule, or replace the rule with the same `id`. Unknown triggers or conditions, and missing arguments, are refused with an error.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | no | Leave out to create a new rule. |
| `trigger` | text | yes | From the table above. |
| `action` | text | yes | From the table above. |
| `minute` | minute of day | for `time` | Default `-1`. |
| `package` / `country` / `arg` | text | for `app_*`, `country_in`, `country_out` | The trigger's app or country. |
| `conditions` | text list | for `conditions` | A JSON array in `args`, or one text with commas. |
| `enabled` | boolean | no | Default `true`; `false` pauses the rule. |

**Returns:** `id` (text): the rule's id.
**Access:** normal. **App lock** when the rule is switched on (`enabled` missing or `true`) and its action can wake apps later without asking: `unfreeze:<packages>`, `unfreeze_all`, `mode:<id>`, or an action Shelter does not know. A paused rule (`enabled=false`) and the actions `freeze:<packages>`, `freeze_auto`, `freeze_all` and `focus:<minutes>` need no app lock. Kids mode: while a kids mode is on, only the owner may add or change a rule, as for `plus.modePut`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.rulePut --es trigger charging_off --es action freeze_auto
```

#### `plus.ruleDelete`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `id` | text | yes | The rule's id. |

**Returns:** nothing extra.
**Access:** normal; kids mode. While a kids mode is on, only the owner may delete a rule (deleting the rule that switches the kids mode on each morning would end it). Shelter asks for the phone's unlock prompt ("Kids mode is on: unlock to make this change") and then deletes it for the owner; without the unlock the answer is `ok=false`, `kidsLocked=true`, *Kids mode is on. Only the owner can change modes, rules, app settings or the calendar mode, or bring back saved settings: unlock when Shelter asks.* The Rules page asks for the unlock too.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.ruleDelete --es id lq3m0b7c
```

---

### Stats and misc

#### `plus.summary`

The status shown at the top of the Plus tab.

**Arguments:** none.
**Returns:** `apps`, `frozen`, `paused` (whole numbers), `mode` (text: current mode's **name**, `""` = none), `focusUntil` (long, `0` = no session), `quarantined`, `limits`, `autoFreeze` (whole numbers: untrusted apps, apps with a limit, apps Auto Freeze acts on), `autoFreezeOn` (boolean: one of the work profile's own Auto Freeze triggers is on: after a restart, at a time of day, after the screen has been off, or after an app is left; the classic "Auto Freeze when the screen locks" switch is kept by the personal profile and is not part of it).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.summary
```

#### `plus.stats`

The statistics counters **of the work profile** (the Statistics and achievements page adds the personal side's own counters).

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
| `plus_strict_new` | Strict start: new apps start with camera, microphone, location and contacts refused. These stay refused like your own refusals (a profile-wide switch or the untrusted list does not give them back later); give one back with `plus.appGroup` `deny=false`. |
| `plus_strip_location` | Remove the location from photos sent out of the work profile (work copy only; prefer `main.setBool`, which sets both) |

**Returns:** nothing extra. Error *Unknown switch …*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setBool --es key plus_shake --ez value true
```

#### `plus.export`

Export the Shelter Plus settings kept in the work profile (modes, limits, rules, the untrusted apps and their lists, filter rules, the small-team kit in use, the lists of apps of the [Who can see in](automation/exposure.md) page…). Private, secret and momentary entries are never exported: no notification history, no notification or chat logs, no codes and no recovery code check values, no public address, no logs, no caches, no running sessions.

When another app asks (rather than Shelter's own backup screens), the export also leaves out the break-through list (names of people), the custom DNS address, the home country of the trip packs and each mode's app settings. [`plus.import`](#plusimport) then keeps the app settings the modes already have.

**Arguments:** none.
**Returns:** `json` (text): `{ "plus_…": {"t": "b"|"i"|"l"|"s", "v": value}, … }`. Because this key is also called `json`, the `json` extra of the result holds the whole result: parse it, then read its `json` field.
**Access:** delete/expose: it hands out every Plus setting of the work profile (modes, rules, lists of apps).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.export
```

#### `plus.import`

Import what `plus.export` produced. Only the work profile's Plus entries are taken (`plus_…`; the small-team kit: `life_kit`, `life_kit_policies`, `life_kit_keep`; and the lists of apps of the Who can see in page: `exposure_banking`, `exposure_disguise`, `exposure_contacts_apps`, `exposure_callerid_apps`), and never the private, secret or momentary entries that are never exported. Afterwards alarms, the watcher and the VPN are brought in line, and the feature pages put their policies in place at once (a restored list of apps that may see work contacts, for example). A mode imported without its app settings keeps the ones it has here.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `json` | text | yes | The exported text. |

**Returns:** `count` (whole number: settings taken over).
**Access:** delete/expose; app lock, always (saved settings can bring switched-on rules that unfreeze apps or switch modes, and modes with a time of day, which wake apps later without asking); kids mode (while a kids mode is on only the owner may import, as for `plus.modePut`: an import could replace the kids mode, its rules and the filter's settings).

```sh
adb shell 'am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.import --es json "{\"plus_shake\":{\"t\":\"b\",\"v\":true}}"'
```

---

### Updates and look (main.\*)

These six are answered by Shelter in the personal profile and work even when the work profile is paused. The other personal-side commands are listed with their feature: [`main.launch`](#mainlaunch), [`main.groups`](#maingroups) and [`main.group`](#maingroup) under Apps and freezing, [`main.setQuietMode`](#mainsetquietmode), [`main.keyboardClipSync`](#mainkeyboardclipsync) and [`main.keyboardClipSyncSet`](#mainkeyboardclipsyncset) under Profile, policies and lock, [`main.autoFreezeList`](#mainautofreezelist) under Automation and schedules, and the rest on the [feature pages](#feature-pages-shelter-plus-21).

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
| `receiversOnly` | boolean | "Who may receive answers and events" is set to "Only the apps I choose" |
| `link` | boolean | "Copy work screenshots" is switched on (the setting, not whether the link is up right now) |

`mode`, `kids`, `focus`, `focusUntil`, `minutesToday` and `notificationCounts` are the **last state the work profile reported over the link**. Without "Copy work screenshots" they can be out of date.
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
| `plus_simple_view` | Simple view: app lists show names only, the groups of the Plus tab start folded |
| `plus_seasonal` | Festival greetings |
| `plus_update_auto` | Updates page: tell me about new versions (needed for `update_available`). Setting it, to either value, also answers the question Shelter asks about this once. |
| `plus_strip_location` | Untrusted apps page: remove the location from photos (sets the work profile's copy too) |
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
**Returns:** `latest` (text: newest release tag), `installed` (text: your version), `newer` (boolean), `news` (text: the first lines of the release text, without Markdown marks; from 2.1.2). On a network problem `ok=false` with the reason.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.updateCheck
```

#### `main.apiReceivers`

Who may receive answers and events (see [Who receives answers and events](#who-receives-answers-and-events)).

**Arguments:** none.
**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `only` | boolean | `true`: only the chosen apps get answers and events. `false`: everyone. |
| `packages` | package list | The chosen apps. Kept while `only` is `false`, but then not used. |
| `suggested` | package list | Installed automation apps Shelter knows by name and suggests (MacroDroid, Tasker, Automate, Locale, Automagic, Llama, Easer). |
| `pluginHosts` | package list | Other installed apps whose manifest says they run Locale or Tasker plug-ins. Not checked: any app can say so. Choose them only if you know them. |
| `caller` | text | The package name Shelter saw sending this command; `""` if it could not tell. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.apiReceivers
```

#### `main.setApiReceivers`

Choose who may receive answers and events. The same as the setting on the Automation page.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | one of the two | The apps that may receive. Replaces the list; an empty list removes every app. Without it the list is kept. |
| `only` | boolean | one of the two | `true`: only the chosen apps. `false`: everyone (as in earlier versions; the list is kept for later). Default `true`. |

Send at least one of the two (otherwise *Missing argument: packages*). Package names must be real package names (*Not a package name: …*), at most 32. `only` must be `true` or `false` (*only must be true or false*).

**Returns:** the same keys as [`main.apiReceivers`](#mainapireceivers), after the change. This answer already follows the new choice: after `only=true` it goes only to the chosen apps, so the app that sent the command gets it only if it is one of them. With `only=true` and an empty list, no app gets this answer or any later one.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setApiReceivers --es packages com.arlosoft.macrodroid,net.dinglisch.android.taskerm
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.setApiReceivers --ez only false
```

---

### Feature pages (Shelter Plus 2.1)

The newer pages of the Plus tab each have a reference of their own, with every command's arguments, answers, errors and an adb example. They follow every rule of this guide (switches, access levels, the app lock, kids mode, events). All their commands are in the [overview](#all-commands-at-a-glance) above.

#### Lock and pause

Lock the work profile now, after a while without use, or as soon as you leave the work apps; make its lock stronger; pause the whole profile through Shizuku; and set a new work PIN with a recovery code if you forget it. Commands `plus.lock*` and `main.lock*`, events `work_locked`, `work_pin_recovered`, `work_paused`, `work_resumed`, `work_resume_asked`, `work_pause_failed`. Reference: [docs/automation/lock.md](automation/lock.md).

Commands can make the work lock stronger with normal access; making it weaker needs delete/expose (`plus.lockStrong`). While border mode is on, the stricter of its lock times and your own applies. When the work lock is set, changed or removed, Android tells Shelter, which puts the Lock and pause settings in place at once. A daily resume time (`main.lockPauseSchedule` with `resumeAt`) is behind the app lock, like `main.lockResume`.

#### Emergencies

For the moments the phone is in someone else's hands: border mode, the panic button, theft and seizure triggers, the intruder alert, the emergency code, repair-shop mode, hiding Shelter again, the dial code, travel mode, "If I don't unlock for days" (formerly the dead-man's switch, hence `plus.deadman`) and the cover name. Reference: [docs/automation/safety.md](automation/safety.md).

Starting a protection needs only normal access; ending one, or anything that could switch a protection off, needs delete/expose. Shelter looks at the arguments: switching something on stays normal (for example `main.hideIcon` with `on=true`). `main.travelPack` and `main.travelOpen` derive a key in the background, so their answer may take a few seconds.

#### Who can see in

Which apps can see into the work profile, and shields against them: the scam shield, the spyware and remote-access alert, the check for known spy apps, keyboard and AI shields, passwords and passkeys, the Android 17 local-network switch, work contacts (with exceptions for chosen personal apps on Android 14 and later) and disguised notifications. Reference: [docs/automation/exposure.md](automation/exposure.md).

Reading, and switching a shield on, is normal access; switching one off or letting more apps see in needs delete/expose. Its events come from the personal side. They, and the answer of `main.exposure` to other apps, name what was found only while `main.exposureEvents` is on.

#### Notifications and calls

The newer parts of the Notifications page: replies from the watch and the car, who may break through a muted app, the notification digest, the after-hours answer, the incoming-call check, a work notification sound and work media controls. The older notification commands are in [Notifications](#notifications) above. Reference: [docs/automation/notify.md](automation/notify.md).

#### More network controls

Settings → Work profile → Internet and ads → More network controls: Wi-Fi-only work apps, filter lists, encrypted DNS, SafeSearch, apps allowed around the VPN's kill switch, Android's own network log, and what work apps see of the network. Reference: [docs/automation/net.md](automation/net.md).

Filter lists, encrypted DNS and SafeSearch work through the ad and tracker filter ([`plus.dnsFilter`](#plusdnsfilter)). Android's network log (Android 12 and later): each batch Android announces is fetched right away, by the token Android names; a slow check every 4 hours catches a batch whose announcement was missed. Reading, and changes that only add protection, are normal access; a change that could take protection away needs delete/expose. In a kids mode, changes that loosen the filter are refused to other apps (see [kids mode, owner only](#what-is-refused-and-when-shelter-asks-first)).

#### App care

Plus → Apps → Updates, clean-up and battery: an update window that wakes frozen apps so the store can update them, hiding preinstalled extras, moving preinstalled apps into the work profile, keeping messengers alive, stopping every work app at once, battery settings and standby groups, a template for new apps (it can also put new apps into an app group), fix-ups for the camera, browser and other system apps, and "Do you need a copy?". Several `main.*` commands use Shizuku and answer `pending=true` first, then send the event `appcare_done`. Reference: [docs/automation/appcare.md](automation/appcare.md).

#### Life helpers

Contacts and busy times copied into the work profile, Quick Share from work apps, bank and UPI apps that check the SIM, driver set-up (with no battery limits through Shizuku), games, a small-team kit, limits on how often an app opens, "Ask for more time", limits and bedtime for personal apps (Shizuku), and an assisted space for older relatives. Reference: [docs/automation/life.md](automation/life.md).

#### Power tools

More rule triggers, actions and conditions (see [Rules](#rules)), modes that change the phone's ringer, Do Not Disturb and brightness, app settings and mode filters, powers for other apps, work folders, shortcuts with their own name and colour, NFC tags for work apps, and sharing a mode, rule or folder as a code. Reference: [docs/automation/auto.md](automation/auto.md).

A mode switched by a schedule, a rule, a tile or widget, a link or `plus.modeApply` changes the phone settings a moment later while **Copy work screenshots** is on (the work profile sends them over the link). Without it, send `main.modePhone` afterwards.

#### Set-up guide

Set up the profile by goal, country and trip packs, the inspection tile, the work profile's own settings screens, the Android 17 check, the overnight test of whether the phone stops Shelter, the sharing keeper, reports about how an app behaves, and what Shelter itself does online. Commands `plus.guide.*` and `main.guide.*`. Reference: [docs/automation/guide.md](automation/guide.md).

---

## Not yet available as a command

These can be done on Shelter's screens but have no command (or only a partial one). Where an older entry point covers it, it is named.

| Feature | Workaround |
|---|---|
| Create, rename or edit app groups (`main.groups` lists them, `main.group` freezes them) | Work tab only |
| Share-menu and link entries of the **personal** profile ("Send to work profile", "Open in work profile") | Settings screen only |
| Install / copy apps into the work profile, install an APK, uninstall a work app, "Two accounts" | Personal and Work tabs / Plus tab |
| Install a CA certificate | Work profile settings (the command needs raw bytes) |
| Cross-profile widgets, connected apps | Shelter screens |
| File Shuttle, sending or moving files and folders, folder sync from personal to work, file rescue | Files page |
| Verification-code copy ("Two accounts" page) | Plus tab |
| Shelter's own lock, "Lock work apps opened through Shelter", calculator disguise, decoy | Deliberately screen-only |
| Leaving a kids mode without the owner | Tiles, links and other apps cannot leave a kids mode without the owner's unlock; schedules and rules the owner made may end it (see [auto.md](automation/auto.md#kids-mode)) |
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
- **Condition plugin "Shelter Plus condition"** (MacroDroid constraint / Tasker state): true while *a focus session is running*, *no mode is on*, or *the mode "…" is on*. It uses the last state the work profile reported, so changes made outside Shelter's screens arrive only with "Copy work screenshots" on.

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

Trigger: **Network Transport Change**, the active network becomes cellular. A second macro (the network becomes Wi-Fi) sends `on` = `false`; switching the filter off needs "Allow commands that can delete or expose data", and is refused while a kids mode is on.

| Extra | Value | Type |
|---|---|---|
| `command` | `plus.dnsFilter` | String |
| `on` | `true` | Boolean |

The filter uses the work profile's VPN slot, so it cannot run while another VPN app is the work profile's always-on VPN.

### 5. Notify me when a work app reaches its limit

Set a limit (Focus and screen time page, or `plus.limit` with `package` and `minutes`). Switch on "Tell automation apps what happens" and Settings → "Copy work screenshots".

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

(With "Copy work screenshots" on, `main.status` gives the same numbers as the text `notificationCounts` without asking the work profile.)

### 10. Check for a Shelter Plus update weekly

Macro A. Trigger: **Day/Time**, Sunday 10:00.

| Extra | Value | Type |
|---|---|---|
| `command` | `main.updateCheck` | String |
| `request_id` | `upd` | String |

Macro B. Trigger: **Intent Received**, action `net.typeblog.shelter.api.RESULT`, extra `request_id` = `upd`, extra `newer` → text variable `shelter_newer`, extra `latest` → `shelter_latest`.
Action: **If** `shelter_newer` equals `true` → **Notification** `Shelter Plus {v=shelter_latest} is out`.

Or let Shelter check by itself (`main.setBool`, `key` = `plus_update_auto`, `value` = `true`) and listen for the event `update_available`.

---

## Troubleshooting

**The result says "Shelter: control by other apps is off (Auto Freeze and rules)."**
Switch on Plus tab → Auto Freeze and rules → Other apps → "Let other apps control Shelter".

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
The command could not be handed to the work profile, or the work profile did not accept it as coming from Shelter. Open Shelter once: it connects its two sides again. If the work profile is paused ("Work apps" off), turn work apps on, or send [`main.setQuietMode`](#mainsetquietmode) with `enabled` = `false` (if Android lets Shelter do it).

**"The work profile was locked too long, so the command did not run. …"**
Android showed the work PIN screen first, and the PIN was typed more than 30 seconds after the command was sent. Unlock the work profile first (open a work app, for example), then send the command again. See [A locked or paused work profile](#getting-the-answer).

**"The work profile did not answer in time, so the command may not have run. …"**
No answer came from the work profile within about 45 seconds: the work PIN screen or "Turn on work apps?" was closed, the work profile stayed paused, or the command screen was closed first. Unlock the work profile or turn it on, then send the command again.

**"Work profile not found. …"**
Shelter has not finished setting up the work profile on this phone.

**"Shelter's lock was not answered"**
The app-lock or kids-mode prompt was dismissed. Commands that wake apps show the phone's unlock prompt when "Lock work apps opened through Shelter" is on (not again within a minute of unlocking while the screen stays on; see **app lock** above for Android 14 and later). A macro running while you are away from the phone will wait for that prompt; plan for it. When Android takes the prompt away itself (the screen goes off, for example, or the prompt vanishes without an answer), Shelter asks again once its command screen is back in front, twice at most. If it is not back in front within a minute, this is the answer (with the phone asleep, it may only arrive once the phone wakes). On Android 11 and later it usually is the answer at once when you went to the home screen or another app came in front.

**"The screen went off before this command ran. Send it again."**
The PIN was typed (on Android 9 and 10, on Android's own PIN screen), but the screen went off, or more than 30 seconds passed, before Shelter's command screen came back to run the command. Someone else may have the phone by then, so the command did not run.

**"Shelter was closed before this command ran. Send it again."**
Shelter's command screen was closed before the command ran, or did not come back to the front (for example because the home screen was pressed just as the PIN was typed). A request that waited behind another one on the same screen gets this answer too when you went to another app meanwhile, and so does one Android brought back more than five minutes after it was sent.

**"Kids mode is on. Only the owner can switch modes …" or "… can change modes, rules, app settings or the calendar mode, or bring back saved settings …" (`kidsLocked=true`)**
Unlock when asked. If the phone has no screen lock, open Shelter to leave the kids mode or make the change there. Shelter asks again when the work profile reports a kids mode the personal side did not know about; if the unlock prompt is dismissed, the work profile's refusal is the answer.

**"Kids mode is on. Only the owner can switch the filter off or loosen it …" or "Kids mode is on. Only the owner can loosen this protection …" (`kidsLocked=true`)**
Switching the ad filter off, changing `soft`, allowing a domain, removing a blocked one, changing the always-on VPN while the filter is on, and loosening SafeSearch, the filter lists or the DNS are never possible from another app during a kids mode. Make the change in Shelter: the Network page (the filter, `soft`, the VPN chooser and the VPN helper), the filter's log (rules per domain) and More network controls ask for the screen lock and then make it.

**"Restart your phone once, then try again. …"**
After an update Android sometimes keeps Shelter's old rights until the next restart.

**Nothing happens and no result arrives**
- If **Who may receive answers and events** is set to **Only the apps I choose**, the app that waits for the answer must be one of the chosen apps.
- The answer to a *delete/expose* command never goes to everyone. With **Everyone**, it goes only to the app that sent the command; if Shelter could not tell which app that was, it shows the notification "An answer was not sent". Choose your automation app under **Who may receive answers and events** ([details](#who-receives-answers-and-events)).
- Android only lets apps open screens from the background if they have **Display over other apps**. Give it to MacroDroid or Tasker (the COMMAND door is an activity they start). The plugin and the older actions need it for Shelter itself.
- Android 14 and later hold back broadcasts to apps that are not running. MacroDroid and Tasker keep a notification (a foreground service) so they keep receiving results and events; do not switch that notification off, and exclude them from battery optimisation.
- Check the log: `adb logcat -s Shelter` shows `API: <command> -> ok` or the error. Shelter also writes `Android/data/net.typeblog.shelter/files/shelter-debug.log` in the personal profile.

**Events do not arrive**
- "Let other apps control Shelter" and "Tell automation apps what happens" must both be on.
- With **Only the apps I choose**, the app that listens must be one of the chosen apps.
- Every event that starts in the work profile ("Needs the link" in the [events tables](#events)) needs **Settings → Copy work screenshots** on: it keeps the link between the profiles open and keeps Shelter running in both profiles (with a notification). `update_available` and the events from the personal side do not.
- The work profile's Shelter must be running to notice things: `app_installed` only while its watcher runs, `limit_reached` only with limits and usage access in the work profile.
- `main.status`, the condition plugin and the kids-mode check all use the last reported state; without the link they can be out of date.

**Versioning**
Every result and event carries `api_version`, and `main.status` returns `apiVersion`. This guide describes version `1`. A macro you share with others can check it before relying on a command.
