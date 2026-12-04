# Network commands (feature group FeatNet)

Commands for ideas 38-44 of list 3: Wi-Fi-only work apps, filter lists, encrypted DNS, SafeSearch, exceptions to the VPN's kill switch, Android's own network log, and what work apps can see of the network. On the phone they live under **Settings → Network → Shelter Plus → More network controls**.

They are sent like every other command (see [AUTOMATION.md](../AUTOMATION.md)): activity intent `net.typeblog.shelter.api.COMMAND`, extra `command`, arguments as extras or in the `args` JSON. Answers come as the broadcast `net.typeblog.shelter.api.RESULT`.

**Access** below means:

- **normal**: needs "Let other apps control Shelter".
- **delete/expose**: also needs "Allow commands that can delete or expose data".
- **main side**: answered by Shelter on the personal side; works while the work profile is paused.

None of these commands wake work apps, so none of them shows the app-lock prompt.

Several settings here work **through Shelter's ad and tracker filter** (`plus.dnsFilter`): filter lists, encrypted DNS and SafeSearch only take effect while the filter is on. Their answers include `filterOn` so you can check.

## At a glance

| Command | What it does | Access |
|---|---|---|
| [`plus.wifiOnly`](#pluswifionly) | Read or set the apps that may use only Wi-Fi | normal |
| [`plus.wifiOnlyApp`](#pluswifionlyapp) | One app Wi-Fi only, or not | normal |
| [`plus.netLists`](#plusnetlists) | Read or choose the filter lists, weekly updates | normal |
| [`plus.netListsUpdate`](#plusnetlistsupdate) | Download the chosen filter lists | normal |
| [`plus.netDns`](#plusnetdns) | Encrypted DNS: choose a known provider, or off | normal |
| [`plus.netDnsCustom`](#plusnetdnscustom) | Encrypted DNS: any DNS-over-HTTPS address | delete/expose |
| [`plus.netSafeSearch`](#plusnetsafesearch) | SafeSearch and YouTube restricted mode | delete/expose |
| [`plus.vpnExceptions`](#plusvpnexceptions) | Apps allowed around the VPN's kill switch | delete/expose |
| [`plus.netActivityOn`](#plusnetactivityon) | Android's network log on or off | normal |
| [`plus.netActivity`](#plusnetactivity) | Read Android's network log | delete/expose |
| [`plus.netActivityClear`](#plusnetactivityclear) | Delete the saved network log | delete/expose |
| [`plus.netSee`](#plusnetsee) | The network as work apps see it | normal |
| [`plus.netPublicIp`](#plusnetpublicip) | Work profile's public address (asks a server) | normal |
| [`main.netSee`](#mainnetsee) | The network as personal apps see it | normal, main side |
| [`main.netPublicIp`](#mainnetpublicip) | Personal side's public address (asks a server) | normal, main side |

---

## Wi-Fi only

Android's own switch (`DevicePolicyManager.setMeteredDataDisabledPackages`, Android 9 and later): chosen work apps cannot use mobile data or a metered Wi-Fi (such as a phone's hotspot), not even while open. No VPN needed. To make every work app Wi-Fi only while roaming, let your automation app watch for roaming and send `plus.wifiOnly` with all packages (from `plus.listApps`), and the old list when roaming ends.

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

**Returns:** `lists` (text list: chosen ids), `domains` (whole number: domains in the chosen lists that are on the phone), `auto` (boolean), `updating` (boolean: a download is running), `lastRun` (time of the last download, `0` = never), `lastError` (text), `filterOn` (boolean), and per list, in the same order: `ids`, `names` (text lists), `chosen`, `downloaded` *(json only)*, `counts`, `approx` (domains: actual / approximate) *(json only)*, `updated` (times) *(json only)*.
**Access:** normal.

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

Work apps' lookups go from Shelter's filter to a DNS-over-HTTPS server instead of the network's DNS, while the personal side keeps its own DNS. Takes effect while the filter is on.

Provider ids: `quad9`, `mullvad`, `mullvad_adblock`, `cloudflare`, `cloudflare_family`, `google`, `adguard`, `adguard_family`, `cleanbrowsing_family`.

### `plus.netDns`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `provider` | text | no | A provider id, or `off` for the network's own DNS. Without it nothing changes. |
| `strict` | boolean | no | `true`: if the encrypted server cannot be reached, the lookup fails. `false` (default): it falls back to the network's DNS. |

**Returns:** `provider` (text: id, `custom`, or `""` = off), `name` (text), `url` (text), `strict` (boolean), `filterOn`, `filterRunning` (boolean), `answered`, `failed`, `fellBack` (long numbers, since the last change), `lastError` (text), `providers`, `providerNames` (text lists).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netDns --es provider quad9
```

### `plus.netDnsCustom`

Any DNS-over-HTTPS address, such as NextDNS (`https://dns.nextdns.io/<your id>`). Every lookup of every work app goes to that server, which is why this needs the delete/expose switch.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `url` | text | yes | The address; must start with `https://`. |
| `strict` | boolean | no | As in `plus.netDns`. |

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

**Returns:** `mode`, `youtube` (text), `active` (boolean: in effect right now), `filterOn`, `filterRunning`, `adultList` (boolean: an adult list is chosen).
**Access:** delete/expose (it can switch a child protection off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netSafeSearch --es mode always --es youtube moderate
```

---

## Exceptions to "block connections without VPN"

### `plus.vpnExceptions`

With a VPN app as the work profile's always-on VPN and lockdown on, chosen work apps may still reach the internet directly while the VPN is down (Android 10 and later). Android forgets the exceptions when the always-on VPN is set again; `saved` keeps what you chose, so you can send it again.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The apps allowed without the VPN. Replaces the list; an empty text clears it. Without it the state is only read. |
| `lockdown` | boolean | no | `true` also turns lockdown on. Exceptions need lockdown: with lockdown off and apps given, the command is refused. |

**Returns:** `supported` (boolean), `vpn` (text: the always-on VPN app, `""` if none), `vpnLabel` (text), `shelter` (boolean: Shelter's own filter/block holds the VPN slot; then exceptions are not possible), `lockdown` (boolean), `packages` (package list: exceptions in effect), `saved` (package list: the last exceptions you set).
**Access:** delete/expose (apps go around the VPN's protection).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.vpnExceptions --es packages com.example.camera --ez lockdown true
```

---

## Android's network log

Android 12 and later record, for the owner of a work profile, each name a work app looks up and each server it connects to. Unlike the filter's log this needs no VPN, so a VPN app can stay in the profile. Android hands the record over in batches, about every 90 minutes; Shelter fetches them every 45 minutes and when asked, and keeps the latest 3000 entries on the phone.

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
| `transport` | text | `wifi`, `mobile`, `ethernet`, `bluetooth`, `vpn`, `other` or `none`. |
| `metered`, `roaming` | boolean | `roaming` on Android 9 and later. |
| `vpn` | boolean | Work apps' traffic belongs to a VPN. |
| `vpnBy` | text | `shelter` (Shelter's filter or block), a package (the always-on VPN app), `other`, or `""`. |
| `alwaysOn`, `alwaysOnLabel` | text | The work profile's always-on VPN app. |
| `lockdown` | boolean | Its lockdown. |
| `dns` | text list | The DNS servers work apps send lookups to (`10.111.222.2` = Shelter's filter). |
| `networkDns` | text list | While the filter runs: the network's own DNS servers. |
| `upstream` | text | While the filter runs with encrypted DNS: its address. |
| `privateDns`, `privateDnsServer` | boolean, text | Android's Private DNS on this network (Android 9+). |
| `proxy` | text | `host:port`, or `""`. |
| `vpnInterfaces` | text list | VPN-like network interfaces (`tun0`, `wg0`…) any app on the phone can list, including those of a VPN on the personal side. |
| `filterRunning` | boolean | Shelter's filter is running. |
| `safeSearch`, `safeSearchActive` | text, boolean | The SafeSearch setting and whether it is in effect. |
| `lastIp`, `lastCountry`, `lastCity`, `lastOrg`, `lastServer` | text | The last `plus.netPublicIp` result. |
| `lastIpTime` | long number | When it was looked up (time), `0` = never. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netSee
```

### `plus.netPublicIp`

The public address and country servers see for the work profile. Asks `ifconfig.co` (or `am.i.mullvad.net` if that fails), which sees your address as every website does. From an automation app the answer comes later, as the event `net_public_ip`; the command itself answers at once with `started=true` and the previous result (`lastIp` …).

No arguments. **Returns** (from Shelter's own page, or in the event): `side` (`work`), `ip`, `country`, `city`, `org` (the network operator), `server` (text).
**Access:** normal. Uses the internet.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.netPublicIp
```

### `main.netSee`

As `plus.netSee`, for personal apps (`side` = `personal`); without the work-only keys (`alwaysOn`, `lockdown`, `networkDns`, `upstream`, `filterRunning`, `safeSearch…`).

**Access:** normal, main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.netSee
```

### `main.netPublicIp`

As `plus.netPublicIp`, for the personal side. Answers at once with `started=true` and the previous result; the new result comes as the event `net_public_ip` with `side` = `personal`.

**Access:** normal, main side. Uses the internet.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.netPublicIp
```

---

## Events

| `event` | When | Extras | Needs the link |
|---|---|---|---|
| `net_lists_updated` | A download of filter lists finished (by command, by tapping Download, or the weekly update). | `downloaded` (whole number: lists fetched), `domains` (whole number: domains in the chosen lists), `failed` (text, comma-joined list ids) | yes |
| `net_public_ip` | A public-address lookup that an automation app started finished. | `side` (`work` or `personal`), `ok`, `error`, `ip`, `country`, `city`, `org`, `server` | yes for `work`, no for `personal` |

"Needs the link" means the event starts in the work profile and only reaches the personal side while **Settings → Sync Work Screenshots** is on.
