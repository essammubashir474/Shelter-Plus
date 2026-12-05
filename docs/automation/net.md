# Network commands (feature group FeatNet)

Commands for ideas 38-44 of list 3: Wi-Fi-only work apps, filter lists, encrypted DNS, SafeSearch, exceptions to the VPN's kill switch, Android's own network log, and what work apps can see of the network. On the phone they live under **Settings → Work profile → Internet and ads → More network controls**.

They are sent like every other command (see [AUTOMATION.md](../AUTOMATION.md)): activity intent `net.typeblog.shelter.api.COMMAND`, extra `command`, arguments as extras or in the `args` JSON. Answers come as the broadcast `net.typeblog.shelter.api.RESULT`.

**Access** below means:

- **normal**: needs "Let other apps control Shelter".
- **delete/expose**: also needs "Allow commands that can delete or expose data".
- **main side**: answered by Shelter on the personal side; works while the work profile is paused.

For `plus.netLists`, `plus.netDns`, `plus.netSafeSearch` and `plus.vpnExceptions` the access depends on the arguments: reading, and changes that only add protection, are normal; a change that could take protection away needs delete/expose. Shelter decides this from the arguments alone, not from what is set now, so for example `lists` (which replaces the whole choice) always needs delete/expose, even if it only adds a list. Each command's section says exactly which arguments count.

None of these commands wake work apps, so none of them shows the app-lock prompt.

The arguments `lists` and `youtube` always stay text (like `provider`, `url`, `list` and `mode`): Shelter never turns them into a number or a switch.

Several settings here work **through Shelter's ad and tracker filter** (`plus.dnsFilter`): filter lists, encrypted DNS and SafeSearch only take effect while the filter is on. Their answers include `filterOn` so you can check.

**Kids modes.** While a kids mode is on, a command that would weaken a child protection is refused with `ok=false` and `kidsLocked=true`, whatever access the automation app has: switching SafeSearch off or making YouTube less strict (`plus.netSafeSearch`), taking away the `hagezi_nsfw`, `oisd_nsfw_small` or `hagezi_doh` list (`plus.netLists`), and leaving a family DNS (`plus.netDns`, `plus.netDnsCustom`). The same goes for the filter itself: switching it off, or changing `soft` while it is on (`plus.dnsFilter`), and letting a domain through or removing a domain you blocked (`plus.dnsRule`). Only the owner can make these changes, in Shelter: on the "More network controls" page, the Internet and ads page (the filter and its "soft" switch) and the filter's log (rules per domain), Shelter asks for the screen lock, as for leaving the kids mode, and then makes the change. Other apps cannot. While the filter is on, setting or removing the always-on VPN (`setAlwaysOnVpn`) is refused too, because another VPN, or none, would end the filter; the VPN chooser and VPN helper of the Internet and ads page ask for the screen lock and then make that change for the owner.

**The filter does not pause in a kids mode.** Outside a kids mode the filter pauses while apps are cut off from the internet (`setNetBlock`, `plus.netSchedule`, "internet only while open"), unless `soft` is on, because a full block needs the whole VPN. In a kids mode it keeps running whatever `soft` says: the cut-off apps then get the weaker block that `soft` describes (their lookups are refused), and every other work app stays filtered, with SafeSearch and the adult lists.

**Switching protection off.** These core commands need "delete or expose data" (besides the kids-mode rule above): `plus.dnsFilter` with `on` anything but `true`; `plus.dnsRule` with any `rule` but `block` (`allow`, `clear`, or no `rule`, which means `clear`: each can let a blocked domain through); `plus.vpnLockdown` with `on` anything but `true` (lockdown off lets every work app go online outside the VPN, which is more than any exception does; `on` is now required); and every `setAlwaysOnVpn` (it takes the profile's one VPN slot, or empties it, which ends Shelter's internet block and filter or your own VPN).

## At a glance

| Command | What it does | Access |
|---|---|---|
| [`plus.wifiOnly`](#pluswifionly) | Read or set the apps that may use only Wi-Fi | normal |
| [`plus.wifiOnlyApp`](#pluswifionlyapp) | One app Wi-Fi only, or not | normal |
| [`plus.netLists`](#plusnetlists) | Read or choose the filter lists, weekly updates | normal to read or add; delete/expose to take away |
| [`plus.netListsUpdate`](#plusnetlistsupdate) | Download the chosen filter lists | normal |
| [`plus.netDns`](#plusnetdns) | Encrypted DNS: choose a known provider, or off | normal to read or send `strict=true`; delete/expose with any `provider` |
| [`plus.netDnsCustom`](#plusnetdnscustom) | Encrypted DNS: any DNS-over-HTTPS address | delete/expose |
| [`plus.netSafeSearch`](#plusnetsafesearch) | SafeSearch and YouTube restricted mode | normal to read or set the strongest; delete/expose otherwise |
| [`plus.vpnExceptions`](#plusvpnexceptions) | Apps allowed around the VPN's kill switch | normal to read or clear; delete/expose to allow apps or with `lockdown` anything but `true` |
| [`plus.netActivityOn`](#plusnetactivityon) | Android's network log on or off | normal |
| [`plus.netActivity`](#plusnetactivity) | Read Android's network log | delete/expose |
| [`plus.netActivityClear`](#plusnetactivityclear) | Delete the saved network log | delete/expose |
| [`plus.netSee`](#plusnetsee) | The network as work apps see it | normal |
| [`plus.netPublicIp`](#plusnetpublicip) | Work profile's public address (asks a server) | delete/expose |
| [`main.netSee`](#mainnetsee) | The network as personal apps see it | normal, main side |
| [`main.netPublicIp`](#mainnetpublicip) | Personal side's public address (asks a server) | delete/expose, main side |

---

## Wi-Fi only

Android's own switch (`DevicePolicyManager.setMeteredDataDisabledPackages`, Android 9 and later): chosen work apps cannot use mobile data or a metered Wi-Fi (such as a phone's hotspot), not even while open. No VPN needed. It also works while Shelter's filter runs: Shelter's VPN is not metered by itself, so it is exactly as metered as the network underneath. (A VPN app of your own in the work profile may be counted as metered by Android; then these apps are blocked on every network.) To make every work app Wi-Fi only while roaming, let your automation app watch for roaming and send `plus.wifiOnly` with all packages (from `plus.listApps`), and the old list when roaming ends.

### `plus.wifiOnly`

Read the list, or replace it.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The apps that may use only Wi-Fi. Replaces the whole list; an empty text clears it. Without it the list is only read. |

**Returns:** `supported` (boolean), `packages` (package list: the apps now limited to Wi-Fi), `failed` (package list: apps Android refused, for example ones that are not installed). On Android 8 and older: `ok=false`, `supported=false`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.wifiOnly --es packages com.google.android.youtube,com.spotify.music
```

### `plus.wifiOnlyApp`

Put one app on the list or take it off, leaving the others.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | `true`: Wi-Fi only. `false`: mobile data allowed again. |

**Returns:** as `plus.wifiOnly`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.wifiOnlyApp --es package com.google.android.youtube --ez on true
```

---

## Filter lists

The filter blocks every name on the chosen lists (and their subdomains). The built-in StevenBlack list needs no download; the others are fetched from GitHub (HaGeZi) or oisd.nl only when you send `plus.netListsUpdate` or tap Download, or once a week if `auto` is on (only on an unmetered network). A list that is chosen but not downloaded yet blocks nothing.

List ids: `stevenblack` (built in), `hagezi_light`, `hagezi_multi`, `hagezi_pro`, `hagezi_proplus`, `hagezi_tif_mini` (phishing and malware), `hagezi_fake`, `hagezi_popup`, `hagezi_doh` (encrypted DNS servers, stops apps going around the filter), `hagezi_nsfw` (adult), `oisd_small`, `oisd_big`, `oisd_nsfw_small` (adult).

### `plus.netLists`

Read the lists, choose them, or switch weekly updates.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `lists` | text list, or one text with commas | no | The ids of all lists to use. Replaces the choice. Lists no longer chosen are deleted from the phone. |
| `list` | text | no | One list id to switch, together with `on`. |
| `on` | boolean | with `list` | `true` adds that list, `false` removes it. |
| `auto` | boolean | no | `true`: download new versions once a week, on unmetered networks only. |

Without arguments the state is only read. While a kids mode is on, taking away `hagezi_nsfw`, `oisd_nsfw_small` or `hagezi_doh` is refused (`ok=false`, `kidsLocked=true`); nothing is changed then, not even `auto`.

**Returns:** `lists` (text list: chosen ids), `domains` (whole number: domains in the chosen lists that are on the phone), `auto` (boolean), `updating` (boolean: a download is running), `lastRun` (time of the last download, `0` = never), `lastError` (text), `filterOn` (boolean), and per list, in the same order: `ids`, `names` (text lists), `chosen`, `downloaded` *(json only)*, `counts`, `approx` (domains: actual / approximate) *(json only)*, `updated` (times) *(json only)*.
**Access:** normal to read, to add one list (`list` with `on=true`) and to switch weekly updates on (`auto=true`). Delete/expose for anything that could take protection away: `lists` (it replaces the whole choice, so it can drop a list), `list` with `on` anything but `true`, and `auto` anything but `true`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netLists --es lists stevenblack,hagezi_pro,hagezi_doh
```

### `plus.netListsUpdate`

Download the chosen lists in the background. The command answers at once; when the download is finished Shelter shows a notification in the work profile and sends the event `net_lists_updated`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `missing` | boolean | no | `true`: only lists that are not on the phone yet. Default `false` (all chosen lists). |
| `quietly` | boolean | no | `true`: no notification when done. |

**Returns:** `started` (boolean: `false` if a download was already running), and everything `plus.netLists` returns. `ok=false` if no list that needs downloading is chosen (only `stevenblack`, or none).
**Access:** normal. Uses the internet.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netListsUpdate --ez missing true
```

---

## Encrypted DNS

Work apps' lookups go from Shelter's filter to an encrypted DNS server instead of the network's DNS, while the personal side keeps its own DNS. Takes effect while the filter is on.

Provider ids: `quad9`, `mullvad`, `mullvad_adblock`, `cloudflare`, `cloudflare_family`, `google`, `adguard`, `adguard_family`, `cleanbrowsing_family`.

All providers are asked with DNS over HTTPS, except **Quad9, which is asked with DNS over TLS** (port 853 of `dns.quad9.net`; `url` is then `tls://dns.quad9.net`). Quad9's DNS-over-HTTPS servers answer `HTTP 505` to HTTP/1.1, the only kind Android's own HTTP client speaks. If you chose Quad9 before this change, Shelter uses the new way by itself: you do not need to choose it again. Some networks block port 853; then Quad9 lookups fail like any unreachable server (see `strict` below).

### `plus.netDns`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `provider` | text | no | A provider id, or `off` for the network's own DNS. Without it nothing changes. |
| `strict` | boolean | no | `true`: if the encrypted server cannot be reached, the lookup fails. `false` (default): it falls back to the network's DNS. |

Without `strict`, a failed encrypted lookup is asked of the network's DNS instead, and for the next minute lookups go straight to the network's DNS before the encrypted server is tried again (so a network that blocks it does not slow every lookup down).

While a kids mode is on, leaving a family DNS (`cloudflare_family`, `adguard_family`, `cleanbrowsing_family`, or a custom address) for another provider or `off`, leaving a custom address for any provider (it may be a parent's own filtering account), or switching `strict` off while one is in use, is refused (`ok=false`, `kidsLocked=true`).

**Returns:** `provider` (text: id, `custom`, or `""` = off), `name` (text), `url` (text: the address Shelter asks, `https://…` for DNS over HTTPS or `tls://…` for DNS over TLS; for a known provider always its current address), `strict` (boolean), `filterOn`, `filterRunning` (boolean), `answered`, `failed` (long numbers: encrypted lookups since the last change), `fellBack` (long number: lookups that went to the network's DNS instead), `lastError` (text), `providers`, `providerNames` (text lists). The counters and `lastError` only count lookups sent to the server in use now: a lookup still on its way to the previous server when you switch is not counted. When the server answered with an error, `lastError` starts with `HTTP` and the code; when it could not be reached, it usually starts with the name of the error, such as `SocketTimeoutException`. Shelter's own explanations in it are in the phone's language, so a macro should look for the start (such as `HTTP 505`), not the whole text. A DNS-over-HTTPS server that only takes HTTP/2 shows `lastError` *HTTP 505: the server only takes HTTP/2, which Shelter cannot use here*.
**Access:** normal to read and to send only `strict=true`. Delete/expose for any `provider`, family providers included: Shelter decides from the arguments alone and cannot see which DNS is in use, and a new provider replaces a custom address (which may be a parent's own filtering account, with stricter rules, and is then lost), can take away a family DNS, and decides who sees every lookup. Also delete/expose for `strict` anything but `true`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netDns --es provider quad9
```

### `plus.netDnsCustom`

Any DNS-over-HTTPS address, such as NextDNS (`https://dns.nextdns.io/<your id>`). Every lookup of every work app goes to that server, which is why this needs the delete/expose switch. The server must take HTTP/1.1 (Quad9's DNS-over-HTTPS address does not: choose `quad9` with `plus.netDns` instead).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `url` | text | yes | The address; must start with `https://`. |
| `strict` | boolean | no | As in `plus.netDns`. |

While a kids mode is on and a family DNS or a custom address is in use, another address (or `strict=false`) is refused (`ok=false`, `kidsLocked=true`).

**Returns:** as `plus.netDns`.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netDnsCustom --es url https://dns.nextdns.io/abc123
```

---

## SafeSearch

### `plus.netSafeSearch`

Forces SafeSearch on Google, Bing and DuckDuckGo and restricted mode on YouTube for work apps, by answering their names with the providers' safe addresses. Takes effect while the filter is on. To also block adult sites, choose the `hagezi_nsfw` or `oisd_nsfw_small` list.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `mode` | text | no | `off`, `always`, or `kids` (only while a kids mode is on). |
| `youtube` | text | no | `strict`, `moderate` or `off` (YouTube not restricted). Default `strict`. |

Without arguments the state is only read. While a kids mode is on, switching SafeSearch off or making YouTube less strict is refused (`ok=false`, `kidsLocked=true`): only the owner can do that, in Shelter.

**Returns:** `mode`, `youtube` (text), `applies` (boolean: the mode asks for it now, that is `always`, or `kids` while a kids mode is on), `active` (boolean: lookups are answered with it right now, that is `applies` and the filter is running; the filter pauses while apps are cut off from the internet), `filterOn`, `filterRunning`, `adultList` (boolean: `hagezi_nsfw` or `oisd_nsfw_small` is chosen).
**Access:** normal to read, and to set the strongest settings: `mode=always`, `youtube=strict`. Delete/expose for any other `mode` or `youtube` (`kids`, `moderate` or `off` can be a step down from what is set).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netSafeSearch --es mode always --es youtube moderate
```

---

## Exceptions to "block connections without VPN"

### `plus.vpnExceptions`

With a VPN app as the work profile's always-on VPN and lockdown on, chosen work apps may still reach the internet directly while the VPN is down (Android 10 and later). Shelter keeps the exceptions in force when the always-on VPN or its lockdown is set again (`setAlwaysOnVpn`, `plus.vpnLockdown`, the VPN chooser on the Internet and ads page), also when you choose another VPN app; apps that are frozen or removed at that moment drop out. Switching lockdown off ends them, and Android forgets them. `saved` keeps what you chose last, and `dropped` lists the saved apps that are not in force but could be allowed again now, so you can send them again. Shelter's page offers this as "Allow your apps again". Shelter never puts them back by itself. (`setAlwaysOnVpn`, and `plus.vpnLockdown` with `on=false`, need "delete or expose data" too.)

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The apps allowed without the VPN. Replaces the list; an empty text clears it. Without it the state is only read. |
| `lockdown` | boolean | no | Only used together with `packages`. `true` also turns lockdown on. `false` turns lockdown **off** (the VPN stays always-on, but work apps may then go online without it); this works only with an empty `packages`, because exceptions need lockdown: with lockdown off and apps given, the command is refused. Without it, lockdown stays as it is. |

Without a VPN app in the slot (no always-on VPN, or Shelter's own filter or internet block, which never uses lockdown), no app is allowed around a VPN, so an empty `packages` (with `lockdown` left out or `false`) answers `ok=true`: there is nothing left to take away, and `saved` is emptied too, so those apps are not offered again later. Allowing apps or `lockdown=true` is refused then: *The work profile has no always-on VPN app. Set one on the Internet and ads page first.*, or, while Shelter holds the slot, *Shelter's own filter or internet block holds the work profile's VPN slot. It never uses lockdown, so no app needs an exception. To use exceptions, set a VPN app as the always-on VPN on the Internet and ads page.*

**Returns:** `supported` (boolean), `vpn` (text: the always-on VPN app, `""` if none), `vpnLabel` (text), `shelter` (boolean: Shelter's own filter/block holds the VPN slot; then exceptions are not possible), `lockdown` (boolean), `packages` (package list: exceptions in effect), `saved` (package list: the last exceptions you set), `dropped` (package list: apps in `saved` that are not in effect and are installed and not frozen now; to allow them again, send `packages` with these and the ones in `packages`, and `lockdown=true`).
**Access:** normal to read, and to take every exception away (`packages` empty, with `lockdown` left out or `true`). Delete/expose to allow any app (`packages` not empty: apps go around the VPN's protection) and for `lockdown` anything but `true`.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnExceptions --es packages com.example.camera --ez lockdown true
```

---

## Android's network log

Android 12 and later record, for the owner of a work profile, each name a work app looks up and each server it connects to. Unlike the filter's log this needs no VPN, so a VPN app can stay in the profile. Android hands the record over in batches, about every 90 minutes (sooner when there is a lot of traffic); when Android announces a batch, Shelter fetches exactly that batch (by the token Android names) right away, and also when asked. A slow check every 4 hours (whenever the phone is awake) catches batches whose announcement Shelter missed, for example while the work profile was off. Shelter keeps the latest 3000 entries on the phone. Android keeps only the 5 newest batches: if more pile up between two fetches the oldest are lost, and Shelter goes on from the oldest one still there.

### `plus.netActivityOn`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | Start or stop recording. |

**Returns:** `on` (boolean). `ok=false` on Android 11 and older.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netActivityOn --ez on true
```

### `plus.netActivity`

Read the saved log. From an automation app, new batches are fetched in the background; they are in the answer of the next call.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `limit` | whole number | no | How many of the newest entries to return, 1-1000. Default `100`. |
| `package` | text | no | Only this app. |
| `fetch` | boolean | no | `false`: do not ask Android for new batches. Default `true`. |

**Returns:** `supported`, `on` (boolean), `count` (whole number: entries saved), `fetched` (time of the last fetch), `newEntries` (whole number, `0` from automation apps), `events` (text: a JSON array, newest first, of `{time, package, kind ("dns" or "connect"), host, address, port, unanswered}`), `apps` (text: a JSON array of `{package, label, lookups, connections, hosts, hostCounts}`, the most contacted names first).
**Access:** delete/expose (which servers work apps talked to).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netActivity --ei limit 50 --es package com.example.app
```

### `plus.netActivityClear`

Delete every saved entry. Recording goes on if it is on.

No arguments. **Returns:** nothing beyond `ok`.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netActivityClear
```

---

## What apps see

### `plus.netSee`

The network as work apps see it. Local only: nothing is sent anywhere.

No arguments. **Returns:**

| Key | Type | Meaning |
|---|---|---|
| `side` | text | `work` |
| `online` | boolean | The network has internet. |
| `transport` | text | `wifi`, `mobile`, `ethernet`, `bluetooth`, `vpn`, `other` or `none`: the network underneath (Android gives a VPN its transports too). |
| `metered`, `roaming` | boolean | Of the network underneath, which is also what work apps see while Shelter's filter runs (its VPN is not metered by itself). `roaming` on Android 9 and later. |
| `vpn` | boolean | Work apps' traffic belongs to a VPN. |
| `vpnBy` | text | `shelter` (Shelter's filter or block), a package (the always-on VPN app), `other`, or `""`. |
| `alwaysOn`, `alwaysOnLabel` | text | The work profile's always-on VPN app. |
| `lockdown` | boolean | Its lockdown. |
| `dns` | text list | The DNS servers work apps send lookups to (`10.111.222.2` = Shelter's filter). |
| `networkDns` | text list | While the filter runs: the network's own DNS servers. |
| `upstream` | text | While the filter runs with encrypted DNS: its address. |
| `privateDns` | boolean | Android's Private DNS is in use on this network (Android 9+). The server's name (which can hold an account id, such as NextDNS's) is only shown on Shelter's own page. |
| `proxy` | text | `host:port`, or `""`. |
| `vpnInterfaces` | text list | VPN-like network interfaces (`tun0`, `wg0`…) any app on the phone can list, including those of a VPN on the personal side. |
| `filterRunning` | boolean | Shelter's filter is running. |
| `safeSearch`, `safeSearchActive` | text, boolean | The SafeSearch setting and whether it is in effect. |

The last public address is not in this answer: ask `plus.netPublicIp`, which needs the delete/expose switch.

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netSee
```

### `plus.netPublicIp`

The public address and country servers see for the work profile. Asks `ifconfig.co` (or `am.i.mullvad.net` if that fails), which sees your address as every website does. From an automation app the answer comes later, as the event `net_public_ip`; the command itself answers at once with `started=true` and the previous result: `lastIp`, `lastCountry`, `lastCity`, `lastOrg`, `lastServer` (text), `lastIpTime` (time, `0` = never).

No arguments. **Returns** (from Shelter's own page, or in the event): `side` (`work`), `ip`, `country`, `city`, `org` (the network operator), `server` (text).
**Access:** delete/expose (your address and rough location, even when the personal side hides its own behind a VPN). The answer and the event never go to everyone: see [Who receives answers and events](../AUTOMATION.md#who-receives-answers-and-events). Uses the internet.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netPublicIp
```

### `main.netSee`

As `plus.netSee`, for personal apps (`side` = `personal`); without the work-only keys (`alwaysOn`, `lockdown`, `networkDns`, `upstream`, `filterRunning`, `safeSearch…`), and likewise without the Private DNS server's name or the last public address.

**Access:** normal, main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.netSee
```

### `main.netPublicIp`

As `plus.netPublicIp`, for the personal side, but it answers with the new result when the lookup is done (usually within a few seconds; up to about half a minute when a server does not answer). No event is sent. Meanwhile Shelter's invisible command screen lets taps through.

**Returns:** `side` (`personal`), `ip`, `country`, `city`, `org`, `server` (text). If both servers fail: `ok=false` and `error`.
**Access:** delete/expose, main side. Uses the internet.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.netPublicIp
```

---

## Events

| `event` | When | Extras | Needs the link |
|---|---|---|---|
| `net_lists_updated` | A download of filter lists finished (by command, by tapping Download, or the weekly update). | `downloaded` (whole number: lists fetched), `domains` (whole number: domains in the chosen lists), `failed` (text, comma-joined list ids) | yes |
| `net_public_ip` | A public-address lookup that an automation app started with `plus.netPublicIp` finished. (`main.netPublicIp` answers directly instead.) Never sent to everyone: it goes only where the answer of `plus.netPublicIp` went (see [Who receives answers and events](../AUTOMATION.md#who-receives-answers-and-events)). | `side` (`work`), `ok`, `error`, `ip`, `country`, `city`, `org`, `server` | yes |

"Needs the link" means the event starts in the work profile and only reaches the personal side while **Settings → Copy work screenshots** is on.
