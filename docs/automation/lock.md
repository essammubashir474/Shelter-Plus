# Lock and pause: locking and unlocking the profile (`plus.lock*`, `main.lock*`)

Commands of the feature group **FeatLock** (`plus/FeatLock.java`), shown in Shelter under **Plus → Lock and pause**. They follow the rules of the [automation guide](../AUTOMATION.md): "Let other apps control Shelter" must be on, commands marked *delete/expose* also need "Allow commands that can delete or expose data", and every answer arrives as the `net.typeblog.shelter.api.RESULT` broadcast.

**The work profile's own lock.** Almost everything here acts on the work profile's *own* lock. While the work profile shares the phone's lock ("one lock"), Android would apply these policies to the phone's lock screen instead (for example `plus.lockNow` would switch the screen off and lock the whole phone, and the idle timer would shorten the phone's screen timeout). So they are refused with *The work profile needs a lock of its own for this…* until the work profile has a PIN, pattern or password of its own, and Android 9 or later is needed to tell. Turning on auto-lock or any stronger-lock setting also turns on "Always keep a separate work lock".

**A new, changed or removed work lock is picked up at once.** Android tells Shelter when the work lock is set, changed or removed, and Shelter then puts this page's settings in place right away (or stops applying them while the work profile has no lock of its own), instead of at the next check. Android only tells device admins that declare the "limit password" policy, so Shelter declares it (`limit-password` in its admin policies) for this alone; Shelter sets no password rules with it. The stronger-lock settings use other calls.

**Arguments sent as text.** Shelter turns `true`/`false` and plain numbers into booleans and numbers. A switch may also be sent as `1`/`0`, `yes`/`no` or `on`/`off`. `code`, `pin`, `text` and `longText` always stay text, exactly as sent (leading zeros too).

**Stronger with normal access, weaker only with delete/expose.** `plus.lockIdle`, `plus.lockOnLeave` and `plus.lockHarden` can only make the work lock stronger; a value that would make it weaker (switching auto-lock off, a longer time, no deep lock, fingerprint allowed again…) is refused with *This would make the work lock weaker…*. `plus.lockStrong` takes the same settings and may change them either way, so it needs "Allow commands that can delete or expose data". Shelter's own Lock and pause page can always change them.

**Deep lock.** What Shelter's pages call a deep lock ("Deep lock now", "Deep lock when I leave") is the `cold` lock of these commands (older versions of this guide called it a cold lock): Android also drops the key to the work profile's storage, as after a restart. The argument and answer names (`cold`, `leaveCold`, `coldLock`) stay as they are.

**Border mode.** While border mode is on ([`plus.borderStart`](safety.md#plusborderstart)), it may ask for a shorter idle timeout and a shorter PIN interval for the work profile. The stricter of border mode's value and your own setting here is used. When border mode ends, your own settings (or none) apply again. The answers' `idleMinutes` and `pinHours` are always your own settings; `plus.lockStatus` also shows what is in effect (`maximumTimeToLock`, `strongAuthTimeout`) and what border mode asks for (`borderMaxTimeToLock`, `borderStrongAuthTimeout`). Like everything here, these only apply while the work profile has its own lock; with "one lock" the work profile locks together with the phone, and border mode sets the phone's own lock itself. Before Android 9, where Shelter cannot tell one lock from two, border mode's values are put on the work profile anyway while it has a PIN, pattern or password (with one lock they are the same as the phone's own, which border mode sets too); your own settings here still wait for Android 9.

## At a glance

| Command | What it does | Access |
|---|---|---|
| [`plus.lockStatus`](#pluslockstatus) | Everything the Lock and pause page shows | normal |
| [`plus.lockPrepare`](#pluslockprepare) | Makes Shelter's lock screens reachable from the personal side | normal |
| [`plus.lockNow`](#pluslocknow) | Lock the work profile now, optionally a deep lock | normal |
| [`plus.lockIdle`](#pluslockidle) | Lock after N minutes without use (on or sooner only) | normal |
| [`plus.lockOnLeave`](#pluslockonleave) | Lock when the user leaves the work apps (on, sooner or deep lock only) | normal |
| [`plus.lockHarden`](#pluslockharden) | Make the work lock stronger (never weaker) | normal |
| [`plus.lockStrong`](#pluslockstrong) | Change any work-lock setting either way | delete/expose |
| [`plus.lockRecoverySetup`](#pluslockrecoverysetup) | Make a new recovery code | delete/expose |
| [`plus.lockRecoveryCheck`](#pluslockrecoverycheck) | Is this the right recovery code? | normal |
| [`plus.lockRecover`](#pluslockrecover) | Set a new work PIN with the recovery code | delete/expose |
| [`plus.lockRecoveryRemove`](#pluslockrecoveryremove) | Remove the recovery code | delete/expose |
| [`plus.lockBiometricCheck`](#pluslockbiometriccheck) | Why work apps do (not) offer fingerprint unlock | normal |
| [`plus.lockSupport`](#pluslocksupport) | Switch Shelter's texts for "blocked by your admin" on or off | normal |
| [`plus.lockSupportText`](#pluslocksupporttext) | Your own words for those texts | delete/expose |
| [`main.lockPause`](#mainlockpause) | Pause the whole work profile (Shizuku) | normal |
| [`main.lockResume`](#mainlockresume) | Turn the work profile back on | normal, app lock |
| [`main.lockPauseStatus`](#mainlockpausestatus) | Is it paused; is Shizuku ready; the daily times | normal |
| [`main.lockPauseSchedule`](#mainlockpauseschedule) | Pause / turn on every day at a time | normal; app lock when it sets a resume time |
| [`main.lockOpen`](#mainlockopen) | Open a lock or settings screen | normal |

---

## Commands (work profile)

#### `plus.lockStatus`

The state of the work lock and of every switch on the Lock and pause page.

**Arguments:** none.
**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `sdk` | whole number | Android API level |
| `userId` | whole number | The work profile's user id |
| `separateKnown` | boolean | Android could say whether the work lock is separate (Android 9 and later) |
| `separate` | boolean | The work profile does not use "one lock" with the phone |
| `secure` | boolean | The work profile has a PIN, pattern or password |
| `ready` | boolean | `separate` and `secure`: the commands below may act |
| `usageAccess` | boolean | Shelter has usage access in the work profile (needed by `plus.lockOnLeave`) |
| `idleMinutes` | whole number | `plus.lockIdle` setting, 0 = off |
| `leaveMinutes` | whole number | `plus.lockOnLeave` setting, -1 = off, 0 = right away |
| `leaveCold` | boolean | "Deep lock when I leave" |
| `keepSeparate` | boolean | "Always keep a separate work lock" |
| `biometrics` | boolean | `false` = fingerprint and face are off for the work profile |
| `complexity` | text | `none`, `low`, `medium` or `high` |
| `pinHours` | whole number | 0 = Android's default (72 hours) |
| `passwordSufficientKnown`, `passwordSufficient` | boolean | Whether the current work PIN meets `complexity` (Android 12 and later; before that `passwordSufficientKnown` is `false`) |
| `passwordComplexity` | whole number | Android's rating of the current work PIN (Android 12 and later; missing before that) |
| `maximumTimeToLock` | long number | The idle timeout Shelter has in effect for the work profile, in milliseconds, 0 = none. The stricter of `idleMinutes` and border mode's. |
| `strongAuthTimeout` | long number | The PIN interval Shelter has in effect, in milliseconds, 0 = Android's default of 72 hours. The stricter of `pinHours` and border mode's (Android 8 and later; missing before that). |
| `borderMaxTimeToLock`, `borderStrongAuthTimeout` | long number | What border mode asks for right now, in milliseconds, 0 = nothing |
| `support`, `supportText`, `supportCustom` | boolean, text, boolean | `plus.lockSupport` state and the short text in use |
| `recoverySet`, `recoveryActive` | boolean | A recovery code exists; Android has switched it on |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockStatus
```

#### `plus.lockPrepare`

Makes sure the personal side can open Shelter's lock screens inside the work profile (recovery, typing the work PIN once, adding a fingerprint). Shelter's start-up rebuilds the list of what the personal side may open, and Shelter puts this way in back each time, right after; it is also added again before every lock. So this command is only an extra check; it does nothing else. Shelter's own page sends it before opening one of these screens, and you may send it before [`main.lockOpen`](#mainlockopen).

**Arguments:** none. **Returns:** nothing extra.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockPrepare
```

#### `plus.lockNow`

Lock the work profile now. The phone stays unlocked; work apps ask for the work PIN again. Shelter first checks that every switch of this page is in place (for example "no fingerprint or face", which other parts of Shelter may change), so the lock is as strong as set, and that the recovery screen can be reached once the work profile is locked.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `cold` | boolean | no | `true`: deep lock ("Deep lock now"). Android also drops the key to the work profile's storage, as after a restart: work apps (Shelter's too) stop until the work PIN is typed, and the recovery code cannot be used until then. Android 8 and later, phones with file-based encryption. Default `false`. |

**Returns:** nothing extra. After a deep lock the answer may not arrive, because the Shelter inside the work profile is stopped as well; the `work_locked` event is sent before that.
**Access:** normal. Needs the work profile's own lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockNow --ez cold false
```

#### `plus.lockIdle`

Lock the work profile after N minutes without touching a work app (Android's own profile timeout; nothing of Shelter needs to run). This command only switches it on or makes it sooner; to switch it off or make it later, use [`plus.lockStrong`](#pluslockstrong) with `idleMinutes`. While border mode asks for a shorter time (see **Border mode** at the top), the shorter one is used.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `minutes` | whole number | yes | 1-1440. 0 (off) or more minutes than now is refused while it is on. |

**Returns:** `minutes`, and everything `plus.lockHarden` returns.
**Access:** normal. Needs the work profile's own lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockIdle --ei minutes 5
```

#### `plus.lockOnLeave`

Lock the work profile when the user leaves the work apps: another app comes to the front or the screen goes off. Uses Shelter's work-app watcher (it shows a notification while it runs; it starts and stops with this setting) and needs usage access for Shelter inside the work profile. The watcher looks at the screen about every 4 seconds while it is on, so "right away" means within a few seconds; switching the screen off counts at once. Shelter's own screens do not count as work apps. This command only switches it on, makes it sooner or makes it a deep lock; to switch it off, make it later or stop the deep lock, use [`plus.lockStrong`](#pluslockstrong) with `leaveMinutes` and `leaveCold`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `minutes` | whole number | yes | 0 = right away (within a few seconds), or minutes after leaving (up to 1440). Coming back to a work app before then cancels it. -1 (off) or more minutes than now is refused while it is on. |
| `cold` | boolean | no | `true`: deep lock ("Deep lock when I leave", see `plus.lockNow`). Unchanged if left out; `false` is refused while it is on. |

**Returns:** `minutes`, `cold`, `usageAccess` (boolean: if `false`, nothing will happen until Shelter has usage access in the work profile), and everything `plus.lockHarden` returns.
**Access:** normal. Needs the work profile's own lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockOnLeave --ei minutes 1
```

#### `plus.lockHarden`

Make the work lock stronger. Each argument is optional, but give at least one; a value that would make the lock **weaker** than now is refused with *This would make the work lock weaker…* (use `plus.lockStrong` for that).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `separate` | boolean | no | `true`: the work profile can no longer be switched to "one lock" with the phone (Android 9 and later) |
| `biometrics` | boolean | no | `false`: fingerprint and face cannot unlock the work profile, and work apps cannot use them either |
| `complexity` | text | no | Required strength of the work PIN: `none`, `low`, `medium`, `high` (Android 12 and later). Android asks for a stronger PIN only when it is next changed. |
| `pinHours` | whole number | no | Ask for the work PIN at least every N hours (1-72) even when fingerprint or face is used; 0 = Android's default of 72 hours (Android 8 and later). While border mode asks for a shorter interval, the shorter one is used. |
| `idleMinutes` | whole number | no | Lock after N minutes without use, 1-1440; 0 = off (as `plus.lockIdle`) |
| `leaveMinutes` | whole number | no | Lock on leaving the work apps: 0 = right away, N minutes after, -1 = off (as `plus.lockOnLeave`) |
| `leaveCold` | boolean | no | "Deep lock when I leave" (Android 8 and later) |

**Returns:** `separate`, `biometrics`, `complexity`, `pinHours`, `idleMinutes`, `leaveMinutes`, `leaveCold` (the settings now), `usageAccess`, `passwordSufficientKnown`, `passwordSufficient`.
**Access:** normal. `biometrics=false`, a `complexity` other than `none`, `pinHours` above 0, `idleMinutes` above 0 and `leaveMinutes` of 0 or more need the work profile's own lock, and also switch on `separate`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockHarden --ez biometrics false --ei pinHours 4
```

#### `plus.lockStrong`

Same arguments and answer as `plus.lockHarden`, but the settings may also be made weaker: fingerprint allowed again, a lower strength, a longer interval, `separate=false`, auto-lock off or later (`idleMinutes`), lock on leaving off or later (`leaveMinutes`), no deep lock (`leaveCold=false`). `separate=false` is refused while auto-lock, leaving-lock or any stronger-lock setting stays on, because they would then reach the phone's own lock screen. Shelter's own Lock and pause page uses this command.

**Access:** delete/expose (it can switch protections off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockStrong --ez biometrics true --ei idleMinutes 0 --ei leaveMinutes -1
```

#### `plus.lockRecoverySetup`

Make a new recovery code for a forgotten work PIN (Android 8.1 and later, needs the work profile's own lock). Shelter does not keep the code: Android keeps a reset token derived from it. A new code replaces the old one. Android switches the code on only after the work PIN has been typed once (`recoveryActive` in `plus.lockStatus`; [`main.lockOpen`](#mainlockopen) with `screen=confirm` asks for it).

**Arguments:** none.
**Returns:** `code` (text, 20 letters and digits in groups of four), `active` (boolean).
**Access:** delete/expose. **The result broadcast contains the code.** Like every answer to a delete/expose command, it never goes to everyone: only to the app that sent the command, or to the apps you chose (see [Who receives answers and events](../AUTOMATION.md#who-receives-answers-and-events)). Still, prefer Shelter's own page.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockRecoverySetup
```

#### `plus.lockRecoveryCheck`

Check a recovery code without changing anything. Spaces, dashes and upper/lower case do not matter; O counts as 0, I and L as 1. After five wrong codes Shelter makes you wait (30 seconds, then doubling up to a day), for this command and `plus.lockRecover` alike.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `code` | text | yes | The recovery code |

**Returns:** `valid` (boolean); `active` if valid; `waitSeconds` (long number) after a wrong code when a wait started. `ok=false` (*Too many wrong codes…*, with `waitSeconds`) while waiting, or if no code is set up.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockRecoveryCheck --es code ABCD-EFGH-JKMN-PQRS-TVWX
```

#### `plus.lockRecover`

Set a new work PIN (or password) with the recovery code. This is what Shelter's recovery screen does. From an automation app it only works while the work profile can be reached, that is while it is unlocked, so it is mainly useful for testing; someone who forgot the work PIN uses the recovery screen ([`main.lockOpen`](#mainlockopen) `screen=recover`, or the "Forgot work PIN" home-screen shortcut).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `code` | text | yes | The recovery code |
| `pin` | text | yes | The new password, at least 4 characters, and as strong as `complexity` requires. Send it as text: a text extra (`--es pin 01234`) or a JSON string in `args` (`{"pin":"01234"}`) stays exactly as sent, so a PIN of digits only, leading zeros included, works. Sent as a number (`--ei`, or a JSON number such as `{"pin":1234}`) it is refused rather than setting a PIN nobody chose, because a number has lost any leading zeros. |

**Returns:** nothing extra. Errors: wrong code, waiting, code never switched on, `pin` not text, PIN rejected (when the work profile requires a strength, the error says so and, for `medium` and `high`, what the PIN needs).
**Access:** delete/expose. Sends `work_pin_recovered`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockRecover --es code ABCD-EFGH-JKMN-PQRS-TVWX --es pin Tulip4829
```

#### `plus.lockRecoveryRemove`

Remove the recovery code (Android forgets the token). If the work PIN is then forgotten, the only way out is to delete the work profile and everything in it.

**Arguments:** none. **Returns:** nothing extra.
**Access:** delete/expose (it throws away the only way back in).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockRecoveryRemove
```

#### `plus.lockBiometricCheck`

Looks at why work apps (banking apps, password managers) do or do not offer fingerprint unlock (Android 10 and later for the details).

**Arguments:** none.
**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `state` | text | `ok`, `shelter` (Shelter's "no fingerprint" switch is on), `no_lock`, `no_hardware`, `weak_only` (only "weak" biometrics), `none_enrolled`, `update_required`, `unavailable`, `unknown`, `old_android` |
| `text` | text | The explanation shown in Shelter, in the phone's language |
| `action` | text | What would fix it, if anything: `enroll` (add a fingerprint for the work profile: `main.lockOpen screen=enroll`), `personal` (the phone's fingerprint settings: `screen=fingerprint`), `worklock` (`screen=worklock`), `shelter` (`plus.lockStrong biometrics=true`) |
| `strong`, `weak` | whole number | Android's answers (`BiometricManager.canAuthenticate`) for strong and weak biometrics |
| `separate`, `secure`, `shelterOff` | boolean | The work lock is separate; it exists; Shelter has switched biometrics off |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockBiometricCheck
```

#### `plus.lockSupport`

When one of Shelter's switches blocks something, Android shows "blocked by your IT admin". With this on, the message explains that the user manages the work profile in Shelter (Android 7 and later). The long text appears in Settings, under the device admin apps. This command only switches the texts on or off; the words are chosen with [`plus.lockSupportText`](#pluslocksupporttext).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | Show Shelter's texts, or the user's own if set (`false`: Android's own) |

**Returns:** `text` (the short text in use). `text` or `longText` as arguments are refused.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockSupport --ez on true
```

#### `plus.lockSupportText`

Your own words for the "blocked by your admin" texts. Android shows them as coming from the system or "your admin", which is why choosing them needs delete/expose access: otherwise any app could put a misleading message there.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `text` | text | one of the two | The short text, at most 200 characters; empty = Shelter's |
| `longText` | text | one of the two | The long text, at most 2000 characters; empty = Shelter's. Always kept as text, even if it is only digits. |
| `on` | boolean | no | Also switch the texts on or off. Unchanged if left out. |

**Returns:** `on` (boolean), `text` (the short text in use).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.lockSupportText --es text "Turned off on purpose, see Shelter" --ez on true
```

---

## Commands (personal side)

Pausing turns the work profile off the way the system's "Work apps" switch does: its apps stop and send no notifications. Android lets only the home-screen app and the system do this; Shelter does it through **Shizuku** (started through wireless debugging or adb; a Shizuku started as root cannot do it). Shelter must have been allowed to use Shizuku (Plus → Lock and pause asks). Turning the work profile back on asks for the work PIN if it has a lock of its own: Android does that itself.

#### `main.lockPause`

Pause the work profile.

**Arguments:** none.
**Returns:** `pending` (boolean): the answer of Shizuku arrives later as the event `work_paused`, or `work_pause_failed`. `done` instead of `pending` if Android let Shelter do it directly. `ok=false` at once if there is no work profile, Shizuku is not running, or Shelter may not use it.
**Access:** normal. Shows a notification with a **Resume** button.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.lockPause
```

#### `main.lockResume`

Turn the paused work profile back on.

**Arguments:** none.
**Returns:** like `main.lockPause`; the events are `work_resumed`, or `work_resume_asked` when Android is asking for the work PIN first, or `work_pause_failed`.
**Access:** normal, app lock (it wakes work apps).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.lockResume
```

#### `main.lockPauseStatus`

**Arguments:** none.
**Returns:** `found` (a work profile exists), `paused`, `shizuku` (running), `shizukuAllowed` (Shelter may use it) — all boolean — and `pauseAt`, `resumeAt` (whole numbers, minute of the day, -1 = off).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.lockPauseStatus
```

#### `main.lockPauseSchedule`

Pause and/or turn the work profile back on every day at a time. Needs Shizuku running at that time; if it is not, Shelter shows a notification instead. At that time Shelter keeps running while it waits for Shizuku's answer (up to about 35 seconds); the **Resume** button of the "paused" notification works the same way. If Shizuku has still not answered a minute later (Android may stop Shelter in the background), Shelter tries once more, then shows a notification.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pauseAt` | whole number | one of the two | Minute of the day (0-1439, e.g. 1320 = 22:00), or -1 for off |
| `resumeAt` | whole number | one of the two | Minute of the day, or -1 for off. With a separate work lock Android asks for the work PIN at that time. |

**Returns:** `pauseAt`, `resumeAt` (now in effect).
**Access:** normal. When `resumeAt` is given and is not -1 (a resume time turns the work profile back on later, waking its apps), it is behind Shelter's app lock, like `main.lockResume`; a `resumeAt` that is not a whole number counts as a resume time. Setting or removing `pauseAt`, and `resumeAt=-1`, need no app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.lockPauseSchedule --ei pauseAt 1320 --ei resumeAt 420
```

#### `main.lockOpen`

Open a screen.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `screen` | text | yes | `recover`: Shelter's recovery screen in the work profile (it opens even while the work profile is locked, as long as the phone has not been restarted since the work profile was last unlocked); `confirm`: type the work PIN once, which switches a new recovery code on; `enroll`: add a fingerprint for the work profile; `worklock`: the work profile's lock settings; `security`: the phone's security settings; `fingerprint`: the phone's fingerprint settings |

**Returns:** nothing extra. `recover`, `confirm` and `enroll` fail with *Shelter cannot open its screen in the work profile right now* if the way in is missing. Shelter puts it back each time its start-up removes it, so this should be rare; [`plus.lockPrepare`](#pluslockprepare) adds it again (that needs the work profile to be reachable). After a restart, a deep lock or a pause the screen cannot open until the work PIN has been typed.
**Access:** normal. The recovery screen can do nothing without the recovery code.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.lockOpen --es screen recover
```

---

## Events

Sent as `net.typeblog.shelter.api.EVENT` with the extra `event`. Events from the work profile need "Sync Work Screenshots" (the link) to be on.

| Event | From | Extras | When |
|---|---|---|---|
| `work_locked` | work profile | `reason` (`command` or `leave`), `cold` (boolean: a deep lock) | Shelter locked the work profile (`plus.lockNow`, the Lock and pause page, or leaving the work apps). Not sent for Android's own idle timeout. |
| `work_pin_recovered` | work profile | — | A new work PIN was set with the recovery code |
| `work_paused` | personal side | — | The work profile was paused |
| `work_resumed` | personal side | — | The work profile was turned back on |
| `work_resume_asked` | personal side | — | Android is asking for the work PIN before turning the work profile on |
| `work_pause_failed` | personal side | `pause` (boolean: pausing or resuming), `error` (text) | Pausing or resuming did not work |
