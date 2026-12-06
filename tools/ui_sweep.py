#!/usr/bin/env python3
"""Screenshot sweep: every settings page of Shelter Plus, on an emulator, for visual review.

Needs a debug build of Shelter Plus (debug/TestReceiver "openPage" and "prefBool") on an
emulator that has a work profile. Python 3 with Pillow; run with "python -I".

    # 1. pick a look (records the emulator's own values the first time)
    python -I tools/ui_sweep.py --serial emulator-5554 --setup en_light
    # 2. take the screenshots (all 46 pages, or some with --pages)
    python -I tools/ui_sweep.py --serial emulator-5554 --config en_light [--pages LookPage,HelpPage]
    # 3. put the emulator back as it was (language, dark mode, font size, "Fold long pages")
    python -I tools/ui_sweep.py --serial emulator-5554 --restore

Looks: en_folded en_light en_dark ar_light xa_big (see LOOKS). Output, per look:
    <out>/<config>/full/<Page>_<n>.png      every screen, full size
    <out>/<config>/sheets/<Page>_<k>.jpg    up to 3 screens side by side, 400 px wide each
    <out>/<config>/index.json               page -> sheets, screens, errors, notes

Every adb call carries "-s <serial>"; only emulators are accepted.
"""

import argparse
import datetime
import io
import json
import os
import re
import shlex
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

from PIL import Image, ImageChops, ImageDraw, ImageFont

PKG = "net.typeblog.shelter"
RECEIVER = PKG + "/.debug.TestReceiver"
MAIN_ACTIVITY = "MainScreenActivity"
SETTINGS_ACTIVITY = "SettingsActivity"
# A main screen started from the launcher goes through an alias (AndroidManifest.xml): its task
# record then carries the alias's name, not MainScreenActivity
ACTIVITY_ALIASES = {MAIN_ACTIVITY: (".MainActivity", ".DisguisedLauncher")}
FOLD_KEY = "plus_fold_pages"  # WorkSettingsFragments.PREF_FOLD ("Fold long pages", default on)

_SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
DEFAULT_ADB = os.path.join(_SDK, "platform-tools", "adb") if _SDK else "adb"
DEFAULT_OUT = "shots/sweep"

# Classes in net.typeblog.shelter.ui (tools/baseline_sections.txt), plus the main screen's tabs
PAGES = [
    "MAIN_TABS", "SettingsFragment", "ToolsFragment", "WorkHubPage", "HelpPage", "StatsPage",
    "LookPage", "UpdatesPage", "HealthPage", "AppsPage", "AppCarePage", "AppManageFragment",
    "FilesPage", "DualPage", "QuarantinePage", "PermissionsPage", "TrackersPage", "SafetyPage",
    "LockPlusPage", "ExposurePage", "ExposurePage$CheckPage", "ExposurePage$LeakPage",
    "ExposurePage$PlanPage", "WorkSettingsFragments$SecurityFragment",
    "WorkSettingsFragments$PrivacyFragment", "NetPlusPage", "NetActivityPage", "NetworkLogPage",
    "WorkSettingsFragments$NetworkFragment", "WorkSettingsFragments$SharingFragment",
    "NotificationsPage", "NotifyCallCheckPage", "LifePage", "FocusPage", "ModesPage",
    "AutomationFragment", "RulesPage", "PowerPage", "AutoConfigPage", "GuidePage",
    "GuideGoalPage", "GuidePackPage", "GuidePacksPage", "GuideSelfPage", "GuideSettingsPage",
    "BatteryGuidePage",
]

# Arguments some pages need (TestReceiver turns "arg_<name>" into the page's String <name>)
PAGE_ARGS = {
    "GuidePackPage": {"arg_pack": "cn"},  # GuidePacks.PACKS: ru cn ir vn gulf trip_cn trip
}

# Pages about one work app (AppManageFragment, and these, which read the String arguments
# "package" and "label"). Without an app they show "null" or "Not installed in the work profile".
APP_PAGES = {"AutoConfigPage", "NotifyCallCheckPage"}

# The work app for those pages: --app, or the first of these that is installed in the work profile
MANAGE_CANDIDATES = [
    ("com.android.chrome", "Chrome"),
    ("com.google.android.calendar", "Calendar"),
    ("com.google.android.contacts", "Contacts"),
    ("com.google.android.deskclock", "Clock"),
]

# locale: per-app language ("" = follow the phone); night: cmd uimode night; font: font_scale;
# fold: "Fold long pages". Every look also turns the system's animations off (fewer frames to
# draw, so a slow emulator answers in time, and no screenshot catches a page half-way in).
LOOKS = {
    "en_folded": {"locale": "en-US", "night": "no", "font": "1.0", "fold": True},
    "en_light": {"locale": "en-US", "night": "no", "font": "1.0", "fold": False},
    "en_dark": {"locale": "en-US", "night": "yes", "font": "1.0", "fold": False},
    "ar_light": {"locale": "ar", "night": "no", "font": "1.0", "fold": False},
    "xa_big": {"locale": "en-XA", "night": "no", "font": "1.3", "fold": False},
}
ANIM_SETTINGS = {"window": "window_animation_scale", "transition": "transition_animation_scale",
                 "animator": "animator_duration_scale"}

MAX_SCREENS = 16           # App care and Exposure take 12 in xa_big (font 1.3); room to see the end
MAX_ANR = 6                # "isn't responding" dialogs per page before the page is given up
SHEET_WIDTH = 400          # each screen in a contact sheet
SHEET_PER = 3              # screens per contact sheet
SETTLE_SAME = 0.0005       # share of changed pixels that still counts as "not moving"
END_SAME = 0.004           # ...and as "the scroll did not move the page any more"


def is_screen(cls, want):
    """True when the task record's class cls is Shelter's screen `want`, also when it was started
    through one of its aliases (the launcher's .ui.MainActivity for the main screen)."""
    return cls.endswith(want) or any(cls.endswith(a) for a in ACTIVITY_ALIASES.get(want, ()))


class TooManyAnr(Exception):
    pass


class Sweep:
    def __init__(self, serial, adb=DEFAULT_ADB, verbose=False):
        if not re.fullmatch(r"emulator-\d+", serial or ""):
            sys.exit("Only emulators may be used (a serial like emulator-5554), not %r" % serial)
        self.serial = serial
        self.adb_path = adb
        self.verbose = verbose
        if self.sh("getprop ro.kernel.qemu").strip() != "1" and self.sh("getprop ro.boot.qemu").strip() != "1":
            sys.exit("%s does not look like an emulator; stopping" % serial)
        size = re.search(r"(\d+)x(\d+)", self.sh("wm size").split("Override size")[-1])
        self.width, self.height = int(size.group(1)), int(size.group(2))
        dens = re.findall(r"density: (\d+)", self.sh("wm density"))
        self.density = int(dens[-1]) if dens else 420
        self.events = []    # what happened on the current page (errors)
        self.notes = []     # things worth knowing that are not errors
        self.anr_count = 0  # "isn't responding" dialogs on the current page
        self.extra_wait = 0.0  # seconds more before the first screenshot of a page (--wait)
        self.wanted_app = None  # --app

    # ---- adb ----
    def adb(self, *args, timeout=60, binary=False):
        cmd = [self.adb_path, "-s", self.serial] + list(args)
        if self.verbose:
            print("   $", " ".join(args)[:160])
        try:
            r = subprocess.run(cmd, capture_output=True, timeout=timeout)
        except subprocess.TimeoutExpired:
            return b"" if binary else ""
        return r.stdout if binary else r.stdout.decode("utf-8", "replace")

    def sh(self, command, timeout=60):
        return self.adb("shell", command, timeout=timeout)

    def broadcast(self, method, strings=None, ints=None, user=0):
        parts = ["am broadcast --user %d -f 32 -n %s --es method %s" % (user, RECEIVER, method)]
        for k, v in (strings or {}).items():
            parts.append("--es %s %s" % (k, shlex.quote(str(v))))
        for k, v in (ints or {}).items():
            parts.append("--ei %s %d" % (k, int(v)))
        out = self.sh(" ".join(parts))
        m = re.search(r'data="(.*)"', out, re.S)
        return m.group(1) if m else ""

    def key(self, code):
        self.sh("input keyevent %s" % code)

    def tap(self, x, y):
        self.sh("input tap %d %d" % (x, y))

    def scroll(self, units):
        # A mouse wheel: no fling, so every step moves the page by the same amount.
        # Near the right edge, so no row shows a hover highlight.
        self.sh("input mouse scroll %d %d --axis VSCROLL,%d" % (self.width - 10, int(self.height * 0.6), units))

    def page_step(self):
        # Wheel clicks for a bit more than half a screen (one click = 64 dp)
        return max(3, int(self.height * 0.55 / (64 * self.density / 160.0)))

    # ---- what is on screen ----
    def screencap(self):
        for _ in range(3):
            data = self.adb("exec-out", "screencap -p", binary=True, timeout=30)
            if data[:8] == b"\x89PNG\r\n\x1a\n":
                try:
                    img = Image.open(io.BytesIO(data))
                    img.load()
                    return img.convert("RGB"), data
                except OSError:
                    pass
            time.sleep(0.5)
        raise RuntimeError("screencap failed")

    def top_activity(self):
        out = self.sh("dumpsys activity activities | grep topResumedActivity")
        m = re.search(r"ActivityRecord\{(\w+) u\d+ ([\w.]+)/([\w.$]+)", out)
        if not m:
            return ("", "", "")
        return (m.group(1), m.group(2), m.group(3))

    def focus(self):
        out = self.sh("dumpsys window | grep mCurrentFocus")
        return out.strip()

    def keyboard_shown(self):
        return "mInputShown=true" in self.sh("dumpsys input_method | grep mInputShown")

    def ui_button(self, res_ids, texts=()):
        """Bounds centre of a button in the window hierarchy, or None."""
        self.sh("uiautomator dump /sdcard/ui_sweep.xml", timeout=30)
        xml = self.adb("exec-out", "cat /sdcard/ui_sweep.xml", timeout=30)
        self.sh("rm -f /sdcard/ui_sweep.xml")
        try:
            root = ET.fromstring(xml[xml.find("<"):])
        except ET.ParseError:
            return None
        for node in root.iter("node"):
            if node.get("resource-id") in res_ids or node.get("text") in texts:
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    return ((x1 + x2) // 2, (y1 + y2) // 2)
        return None

    def crash_count(self):
        out = self.sh("logcat -b crash -d | grep -c 'Process: %s'" % PKG)
        try:
            return int(out.strip() or 0)
        except ValueError:
            return 0

    def last_crash(self):
        out = self.sh("logcat -b crash -d | grep -A3 'Process: %s' | tail -3" % PKG)
        lines = [l.split(": ", 1)[-1].strip() for l in out.splitlines() if l.strip()]
        return " | ".join(lines)[:300]

    def handle_dialogs(self):
        """Answer the system's "isn't responding" and "has stopped" dialogs. True if one was there."""
        handled = False
        for _ in range(5):
            f = self.focus()
            if "Application Not Responding" in f:
                who = f.split("Application Not Responding:")[-1].strip(" }")
                self.events.append("isn't responding: %s (chose Wait)" % who)
                self.anr_count += 1
                if self.anr_count > MAX_ANR:
                    # One "isn't responding" after the other: the emulator itself is struggling
                    raise TooManyAnr()
                pos = self.ui_button({"android:id/aerr_wait"}, ("Wait",))
                if pos:
                    self.tap(*pos)
                time.sleep(1.5)
                handled = True
            elif "Application Error" in f:
                who = f.split("Application Error:")[-1].strip(" }")
                self.events.append("stopped: %s" % who)
                pos = self.ui_button({"android:id/aerr_close"}, ("Close app",))
                if pos:
                    self.tap(*pos)
                else:
                    self.key("BACK")
                time.sleep(1.5)
                handled = True
            else:
                break
        return handled

    @staticmethod
    def changed(a, b, top):
        """Share of pixels that differ between two screenshots, the status bar left out."""
        if a.size != b.size:
            return 1.0
        box = (0, top, a.size[0], a.size[1])
        diff = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 24 else 0)
        count = diff.histogram()[255]
        return count / float((a.size[1] - top) * a.size[0])

    def status_bar(self):
        return int(self.height * 0.05)

    def frames(self):
        """Frames Shelter has drawn so far (all its processes), or None if unknown."""
        counts = re.findall(r"Total frames rendered: (\d+)",
                            self.sh("dumpsys gfxinfo %s | grep 'Total frames rendered'" % PKG))
        return sum(int(c) for c in counts) if counts else None

    def settle(self, timeout=10.0, first_wait=0.5, own=True, quiet=2):
        """Wait until the screen stops moving, then take a screenshot. Returns (image, png bytes).

        For Shelter's own screens, "not moving" means Shelter drew no frame in `quiet` checks
        in a row, about half a second apart (cheap: a screenshot stalls an emulator's graphics,
        so they are not taken in a loop). Otherwise: two screenshots in a row that are the same."""
        time.sleep(first_wait)
        end = time.time() + timeout
        last, still, prev = None, 0, None
        while time.time() < end:
            if self.handle_dialogs():
                last, still, prev = None, 0, None
                continue
            n = self.frames() if own else None
            if n is not None:
                still = still + 1 if n == last else 0
                last = n
                if still >= quiet:
                    return self.screencap()
                time.sleep(0.45)
                continue
            img, data = self.screencap()
            if prev is not None and self.changed(prev, img, self.status_bar()) <= SETTLE_SAME:
                return img, data
            prev = img
            time.sleep(0.8)
        self.notes.append("the screen kept changing")
        return self.screencap()

    # ---- the look ----
    def get_look(self):
        locales = re.search(r"\[(.*)\]", self.sh("cmd locale get-app-locales %s --user 0" % PKG))
        night = re.search(r"Night mode: (\w+)", self.sh("cmd uimode night"))
        font = self.sh("settings get system font_scale").strip()
        fold = re.search(r"before=(\w+)", self.broadcast("prefBool", {"key": FOLD_KEY}))
        anim = {}
        for name, setting in ANIM_SETTINGS.items():
            value = self.sh("settings get global %s" % setting).strip()
            anim[name] = value if value and value != "null" else None
        return {
            "locale": locales.group(1).replace(" ", "") if locales else "",
            "night": night.group(1) if night else "no",
            "font": font if font and font != "null" else None,
            "fold": fold.group(1) if fold else "unset",
            "anim": anim,
        }

    def set_look(self, look):
        # The app language for both copies: the work copy makes text too (labels, answers)
        users = [0]
        work = self.work_user()
        if work is not None:
            users.append(work)
        for user in users:
            if look.get("locale"):
                self.sh("cmd locale set-app-locales %s --user %d --locales %s"
                        % (PKG, user, shlex.quote(look["locale"])))
            else:
                self.sh("cmd locale set-app-locales %s --user %d" % (PKG, user))
        night = look.get("night", "no")
        if night in ("yes", "no", "auto"):
            self.sh("cmd uimode night %s" % night)
        else:
            print("  dark mode was %r; setting it to no" % night)
            self.sh("cmd uimode night no")
        if look.get("font"):
            self.sh("settings put system font_scale %s" % shlex.quote(str(look["font"])))
        else:
            self.sh("settings delete system font_scale")
        fold = look.get("fold")
        if fold in (True, "true"):
            self.broadcast("prefBool", {"key": FOLD_KEY, "value": "true"})
        elif fold in (False, "false"):
            self.broadcast("prefBool", {"key": FOLD_KEY, "value": "false"})
        elif fold == "unset":
            self.broadcast("prefRemove", {"key": FOLD_KEY})
        anim = look.get("anim", {})
        for name, setting in ANIM_SETTINGS.items():
            if isinstance(anim, dict) and name not in anim:
                continue
            value = anim.get(name) if isinstance(anim, dict) else anim
            if value is None:
                self.sh("settings delete global %s" % setting)
            else:
                self.sh("settings put global %s %s" % (setting, shlex.quote(str(value))))

    # ---- pages ----
    def work_user(self):
        for m in re.finditer(r"UserInfo\{(\d+):[^:]*:([0-9a-fA-F]+)\}", self.sh("pm list users")):
            if int(m.group(1)) != 0 and int(m.group(2), 16) & 0x20:  # FLAG_MANAGED_PROFILE
                return int(m.group(1))
        return None

    def manage_app(self, wanted=None):
        user = self.work_user()
        if user is None:
            return None, None
        installed = set(re.findall(r"package:(\S+)", self.sh("pm list packages --user %d" % user)))
        if wanted:
            return (wanted, wanted) if wanted in installed else (None, None)
        for pkg, label in MANAGE_CANDIDATES:
            if pkg in installed:
                return pkg, label
        for pkg in re.findall(r"package:(\S+)", self.sh("pm list packages --user %d -3" % user)):
            if pkg != PKG:
                return pkg, pkg
        return None, None

    def wait_for(self, want, old_id, timeout):
        """Wait until Shelter's activity `want` (new, not old_id) is on top.
        Returns "ok", "other:<package/class>" (another app's screen) or "timeout"."""
        end = time.time() + timeout
        other_since = None
        while time.time() < end:
            self.handle_dialogs()
            rid, pkg, cls = self.top_activity()
            if pkg == PKG and is_screen(cls, want) and rid != old_id:
                return "ok"
            if pkg and pkg != PKG:
                # Give a page's own start-up a moment; a screen of another app that stays is real
                other_since = other_since or time.time()
                if time.time() - other_since > 2.0:
                    return "other:%s/%s" % (pkg, cls)
            else:
                other_since = None
            time.sleep(0.5)
        return "timeout"

    def back_to_shelter(self, want):
        """Another app's screen came up: press Back until Shelter is on top again."""
        for _ in range(3):
            self.key("BACK")
            time.sleep(1.2)
            self.handle_dialogs()
            rid, pkg, cls = self.top_activity()
            if pkg == PKG and is_screen(cls, want):
                return True
        return False

    def open_main(self, tab=None, timeout=90):
        old = self.top_activity()
        ints = {"tab": tab} if tab is not None else {}
        self.broadcast("openPage", ints=ints)
        if old[1] == PKG and is_screen(old[2], MAIN_ACTIVITY):
            old_id = None  # the same main screen stays; only its tab changes
        else:
            old_id = old[0]
        return self.wait_for(MAIN_ACTIVITY, old_id, timeout)

    def open_page(self, page, timeout=45):
        strings = {"page": page}
        strings.update(PAGE_ARGS.get(page, {}))
        if page == "AppManageFragment":
            pkg, label = self.manage_app(self.wanted_app)
            if not pkg:
                return "no work app found for AppManageFragment"
            strings = {"page": "manage", "package": pkg, "label": label}
            self.notes.append("app: %s" % pkg)
        elif page in APP_PAGES:
            pkg, label = self.manage_app(self.wanted_app)
            if not pkg:
                return "no work app found for %s" % page
            strings.update({"arg_package": pkg, "arg_label": label})
            self.notes.append("app: %s" % pkg)
        old_id = self.top_activity()[0]
        self.broadcast("openPage", strings)
        return self.wait_for(SETTINGS_ACTIVITY, old_id, timeout)

    def warm_up(self):
        """Bring Shelter up and wait until the work profile has connected (a page opens only then)."""
        print("Waiting for Shelter and the work profile...")
        result = self.open_page("SettingsFragment", timeout=120)
        if result != "ok":
            return result
        self.settle(timeout=6)
        self.leave_page()
        return "ok"

    def leave_page(self):
        rid, pkg, cls = self.top_activity()
        if pkg == PKG and is_screen(cls, MAIN_ACTIVITY):
            return  # Back here would close Shelter
        self.key("BACK")
        time.sleep(0.8)
        self.handle_dialogs()

    def hide_keyboard(self):
        if self.keyboard_shown():
            self.notes.append("the keyboard came up (hidden for the screenshots)")
            self.key("BACK")
            time.sleep(0.8)
            return True
        return False

    def capture_scrolling(self, want, max_screens):
        """Screens of the page on top, scrolling down until nothing moves any more."""
        shots = []
        # The first screen: a page may still be loading what it shows, so wait for a longer calm
        img, data = self.settle(timeout=15, first_wait=1.0 + self.extra_wait, quiet=4)
        rid, pkg, cls = self.top_activity()
        if pkg and pkg != PKG:
            # The page sent the person to a screen of the system or another app
            self.events.append("opened another app's screen: %s/%s" % (pkg, cls))
            shots.append(data)
            if not self.back_to_shelter(want):
                return shots
            img, data = self.settle(timeout=10, quiet=3)
        if self.hide_keyboard():
            img, data = self.settle(timeout=6)
        shots.append(data)
        step = self.page_step()
        while len(shots) < max_screens:
            self.scroll(-step)
            new, new_data = self.settle(timeout=8, first_wait=0.4)
            rid, pkg, cls = self.top_activity()
            if pkg and pkg != PKG:
                self.events.append("another app's screen came up while scrolling: %s/%s" % (pkg, cls))
                self.back_to_shelter(want)
                break
            if self.changed(img, new, self.status_bar()) <= END_SAME:
                break
            shots.append(new_data)
            img = new
        else:
            self.notes.append("stopped after %d screens" % max_screens)
        return shots

    def to_top(self):
        for _ in range(3):
            self.scroll(40)
            time.sleep(0.3)

    def capture_main_tabs(self):
        shots = []
        for tab, name in ((0, "Personal"), (1, "Work"), (2, "Plus")):
            result = self.open_main(tab, timeout=90)
            if result != "ok":
                self.events.append("main screen, %s tab: %s" % (name, result))
                if result.startswith("other:"):
                    self.back_to_shelter(MAIN_ACTIVITY)
                continue
            time.sleep(0.8)  # the tab slides in
            self.to_top()
            if tab < 2:
                shots.append(self.settle(timeout=10, first_wait=0.5, quiet=3)[1])
            else:
                shots.extend(self.capture_scrolling(MAIN_ACTIVITY, MAX_SCREENS - 2))
        # Back to the first tab, as people usually find it
        self.open_main(0, timeout=30)
        return shots

    def capture_page(self, page):
        if page == "MAIN_TABS":
            return self.capture_main_tabs()
        result = self.open_page(page)
        if result.startswith("other:"):
            self.events.append("opened another app's screen: %s" % result[6:])
            img, data = self.settle(timeout=6, own=False)
            shots = [data]
            if self.back_to_shelter(SETTINGS_ACTIVITY):
                shots.extend(self.capture_scrolling(SETTINGS_ACTIVITY, MAX_SCREENS - 1))
            self.leave_page()
            return shots
        if result != "ok":
            self.events.append("the page did not open (%s)" % result)
            return []
        shots = self.capture_scrolling(SETTINGS_ACTIVITY, MAX_SCREENS)
        self.leave_page()
        return shots


# ---- files ----
def font(size):
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()


def make_sheets(page, shots, sheet_dir, config):
    files = []
    gap, head = 12, 40
    for k in range(0, len(shots), SHEET_PER):
        chunk = shots[k:k + SHEET_PER]
        imgs = []
        for data in chunk:
            im = Image.open(io.BytesIO(data)).convert("RGB")
            h = round(im.size[1] * SHEET_WIDTH / im.size[0])
            imgs.append(im.resize((SHEET_WIDTH, h), Image.LANCZOS))
        height = max(i.size[1] for i in imgs)
        width = len(imgs) * SHEET_WIDTH + (len(imgs) + 1) * gap
        sheet = Image.new("RGB", (width, head + height + gap), (96, 96, 96))
        draw = ImageDraw.Draw(sheet)
        first, last = k + 1, k + len(chunk)
        label = "%s  %s %s of %d  [%s]" % (page, "screen" if first == last else "screens",
                                           str(first) if first == last else "%d-%d" % (first, last),
                                           len(shots), config)
        draw.text((gap, 9), label, fill=(255, 255, 255), font=font(20))
        for i, im in enumerate(imgs):
            sheet.paste(im, (gap + i * (SHEET_WIDTH + gap), head))
        name = os.path.join(sheet_dir, "%s_%d.jpg" % (page, k // SHEET_PER + 1))
        sheet.save(name, "JPEG", quality=80)
        files.append(name.replace("\\", "/"))
    return files


def clear_page_files(page, full_dir, sheet_dir):
    pattern = re.compile(re.escape(page) + r"_\d+\.(png|jpg)$")
    for d in (full_dir, sheet_dir):
        for f in os.listdir(d):
            if pattern.match(f):
                os.remove(os.path.join(d, f))


def state_file(out, serial):
    return os.path.join(out, ".look_state_%s.json" % serial)


def do_setup(sweep, look_name, out):
    if look_name not in LOOKS:
        sys.exit("Unknown look %r; looks: %s" % (look_name, " ".join(LOOKS)))
    os.makedirs(out, exist_ok=True)
    path = state_file(out, sweep.serial)
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            state = json.load(f)
        print("The emulator's own values were recorded before:", state["original"])
    else:
        state = {"original": sweep.get_look()}
        print("Recorded the emulator's own values:", state["original"])
    state["look"] = look_name
    with open(path, "w", encoding="utf-8") as f:
        json.dump(state, f, indent=1)
    sweep.set_look(dict(LOOKS[look_name], anim="0"))
    time.sleep(3)
    print("Look %s set:" % look_name, sweep.get_look())


def do_restore(sweep, out):
    path = state_file(out, sweep.serial)
    if not os.path.exists(path):
        print("Nothing to restore: no look was set on %s" % sweep.serial)
        return
    with open(path, encoding="utf-8") as f:
        state = json.load(f)
    sweep.set_look(state["original"])
    time.sleep(2)
    now = sweep.get_look()
    print("Restored:", now)
    os.remove(path)


def do_sweep(sweep, config, pages, out, wanted_app):
    base = os.path.join(out, config)
    full_dir, sheet_dir = os.path.join(base, "full"), os.path.join(base, "sheets")
    os.makedirs(full_dir, exist_ok=True)
    os.makedirs(sheet_dir, exist_ok=True)
    index_path = os.path.join(base, "index.json")
    index = {"pages": {}}
    if os.path.exists(index_path):
        with open(index_path, encoding="utf-8") as f:
            index = json.load(f)
    index["config"] = config
    index["serial"] = sweep.serial
    state = state_file(out, sweep.serial)
    if os.path.exists(state):
        with open(state, encoding="utf-8") as f:
            index["look_set"] = json.load(f).get("look")
    index["look_now"] = sweep.get_look()
    index.setdefault("pages", {})
    sweep.wanted_app = wanted_app

    def save():
        index["updated"] = datetime.datetime.now().isoformat(timespec="seconds")
        with open(index_path, "w", encoding="utf-8") as f:
            json.dump(index, f, indent=1, ensure_ascii=False)

    sweep.events, sweep.notes, sweep.anr_count = [], [], 0
    try:
        warm = sweep.warm_up()
    except TooManyAnr:
        warm = "one \"isn't responding\" after the other"
    index["warm_up"] = {"result": warm, "errors": list(dict.fromkeys(sweep.events)), "notes": sweep.notes}
    save()
    if warm != "ok":
        print("Shelter did not get ready (%s); see %s" % (warm, index_path))
        return 1
    given_up = 0
    for n, page in enumerate(pages, 1):
        started = time.time()
        sweep.events, sweep.notes, sweep.anr_count = [], [], 0
        crashes = sweep.crash_count()
        try:
            shots = sweep.capture_page(page)
            given_up = 0
        except TooManyAnr:
            sweep.events.append("page given up: one \"isn't responding\" after the other")
            shots = []
            given_up += 1
        except Exception as e:  # keep going with the next page
            sweep.events.append("sweep error: %r" % e)
            shots = []
        if sweep.crash_count() > crashes:
            sweep.events.append("Shelter crashed: %s" % sweep.last_crash())
        clear_page_files(page, full_dir, sheet_dir)
        for i, data in enumerate(shots, 1):
            with open(os.path.join(full_dir, "%s_%d.png" % (page, i)), "wb") as f:
                f.write(data)
        sheets = make_sheets(page, shots, sheet_dir, config) if shots else []
        index["pages"][page] = {"sheets": sheets, "screens": len(shots),
                                "errors": list(dict.fromkeys(sweep.events)),
                                "notes": list(dict.fromkeys(sweep.notes))}
        save()
        print("[%d/%d] %-42s %2d screens %5.1fs%s" % (
            n, len(pages), page, len(shots), time.time() - started,
            ("  ERRORS: " + "; ".join(dict.fromkeys(sweep.events))) if sweep.events else ""))
        if given_up >= 3:
            index["stopped"] = "3 pages in a row gave up: the emulator is struggling (restart it)"
            save()
            print("Stopped:", index["stopped"])
            return 1
    print("Index:", index_path.replace("\\", "/"))
    return 0


def main():
    ap = argparse.ArgumentParser(description="Screenshots of every Shelter Plus settings page (emulator only).")
    ap.add_argument("--serial", help="emulator serial, e.g. emulator-5554 (required)")
    ap.add_argument("--config", help="look name for the output folder (default: the look set with --setup)")
    ap.add_argument("--pages", help="comma-separated pages (default: all %d)" % len(PAGES))
    ap.add_argument("--setup", metavar="LOOK", help="set a look and exit: " + " ".join(LOOKS))
    ap.add_argument("--restore", action="store_true", help="put language, dark mode, font size and fold back, and exit")
    ap.add_argument("--app", help="work app for AppManageFragment, AutoConfigPage and NotifyCallCheckPage "
                                  "(default: picked automatically)")
    ap.add_argument("--wait", type=float, default=0.0,
                    help="seconds more to wait before the first screenshot of each page (slow emulator)")
    ap.add_argument("--out", default=DEFAULT_OUT, help="output folder (default %(default)s)")
    ap.add_argument("--adb", default=DEFAULT_ADB, help="adb executable")
    ap.add_argument("--list", action="store_true", help="list the pages and looks, and exit")
    ap.add_argument("-v", "--verbose", action="store_true", help="print every adb command")
    a = ap.parse_args()

    if a.list:
        print("Pages:", " ".join(PAGES))
        print("Looks:", " ".join(LOOKS))
        return 0
    if not a.serial:
        ap.error("--serial is required")
    sweep = Sweep(a.serial, a.adb, a.verbose)
    sweep.extra_wait = max(0.0, a.wait)
    if a.setup:
        do_setup(sweep, a.setup, a.out)
        return 0
    if a.restore:
        do_restore(sweep, a.out)
        return 0
    config = a.config
    if not config:
        path = state_file(a.out, a.serial)
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                config = json.load(f).get("look")
    if not config:
        sys.exit("Give --config (or set a look with --setup first)")
    pages = PAGES
    if a.pages:
        pages = [p.strip() for p in a.pages.split(",") if p.strip()]
        unknown = [p for p in pages if p not in PAGES]
        if unknown:
            sys.exit("Unknown pages: %s (see --list)" % ", ".join(unknown))
    return do_sweep(sweep, config, pages, a.out, a.app)


if __name__ == "__main__":
    sys.exit(main())
