"""Check the on-screen texts of the Plus pages against the "make it simple" rules.

Usage:
  python -I tools/check_ui_text.py                    all checks; exit code 1 on errors
  python -I tools/check_ui_text.py -v                 the same, and list the warnings too
  python -I tools/check_ui_text.py --worklist PAGE..  rows to shorten on these pages ("all": every page)
  python -I tools/check_ui_text.py --translated KEY.. whether any values-* folder has these keys
  python -I tools/check_ui_text.py --write-baseline   save the string ids that exist now as "old"
                                                      (only ever run before the redesign)

Checks (spec sections 2.10, 5 and 6):
- Length budgets of new strings: a comment "<!-- max N -->" on the line before the string (or at
  the end of its line) sets the budget; without one these defaults apply: _lead 90, _status_* 40,
  _hero_* 14, _tile and guide_goal_*_short 14, hub_*_short 22 (title) or 40 (*_desc_short),
  term_* 28 and term_*_desc 90, other _short 70 (32 when the long key is used as a title).
- Typed symbols (check marks, warning and info signs, stars, dots, arrows) in new strings and in
  Java string literals under ui/ (CalculatorActivity excepted). A bullet is allowed only in new
  keys ending _text, _confirm or _more (in Java it is a warning).
- New strings that start with "Tap ".
- Command names (main.x, plus.x) in any English value, outside the allow-list.
- "above" / "below" in any English value, outside the allow-list.

"New" means not in tools/baseline_strings.txt (the ids before the redesign).
"""
import glob
import html
import os
import re
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_settings_index as index  # noqa: E402

# The texts hold symbols a Windows console code page cannot print
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

TOOLS = os.path.dirname(os.path.abspath(__file__))
RES = index.RES
UI = index.UI
BASELINE = os.path.join(TOOLS, "baseline_strings.txt")

SYMBOLS = "\u2714\u2713\u2717\u26a0\u2139\u2605\u2606\u25cf\u203a\u2192"  # check, tick, cross, warning, info, stars, dot, >, arrow
BULLET = "\u2022"
BULLET_KEYS = ("_text", "_confirm", "_more")
# The search breadcrumb's separator is meant (translators turn it around for right-to-left)
SYMBOL_ALLOWED = {"search_crumb"}
COMMAND = re.compile(r"\b(main|plus)\.[a-z][A-Za-z.]*[A-Za-z]")
COMMAND_ALLOWED = re.compile(r"^(help_recipe\w*|api_\w+|automation_api_\w+|links_text)$")
POSITION = re.compile(r"\b(above|below)\b", re.I)
# Upstream long texts, "less than", and one guide text (spec 2.10a)
POSITION_ALLOWED = {"setup_wizard_compatibility_text", "tools_notifications_text", "setup_manual_text",
                    "recipes_text", "auto_cond_battery_below", "guide_pack_vn_text"}
POSITION_ALLOWED_TEXT = re.compile(r"^Battery below")
JAVA_SYMBOLS_EXCEPT = {"CalculatorActivity.java"}

# Open sections of each page (spec section 8), used by --worklist while a page has no
# openSections() of its own yet. None: the page does not fold (every section counts as open).
# Sections that are open only in some states are included: they are on screen then.
OPEN = {
    "ModesPage": ["modes_now", "modes_yours"],
    "FocusPage": ["focus_session", "focus_limits", "focus_bedtime"],
    "DualPage": ["dual_whatsapp", "dual_codes", "dual_sets"],
    "NotificationsPage": ["notif_watch", "notif_mute"],
    "NotifyCallCheckPage": ["fn_call_bad", "fn_call_warn"],
    "LifePage": [],
    "FilesPage": ["files_sync", "files_share"],
    "QuarantinePage": ["quarantine_apps"],
    "PermissionsPage": None,
    "TrackersPage": ["trackers_found", "trackers_clean"],
    "ExposurePage": ["exposure_check", "exposure_alert"],
    "ExposurePage$CheckPage": None,
    "ExposurePage$LeakPage": ["exposure_leaks_screen", "exposure_leaks_notifications", "exposure_leaks_shared"],
    "ExposurePage$PlanPage": None,
    "WorkSettingsFragments$NetworkFragment": ["netplus_category", "category_internet", "category_vpn"],
    "NetPlusPage": ["netx_lists", "netx_wifi"],
    "NetActivityPage": ["netx_activity_by_app", "netx_activity_latest"],
    "NetworkLogPage": ["netlog_recent"],
    "LockPlusPage": ["lockplus_section_lock", "lockplus_section_auto", "lockplus_section_recovery",
                     "lockplus_section_cold", "lockplus_section_pause"],
    "SafetyPage": ["safety_hidden_now", "safety_emergency", "safety_apps", "safety_deadman", "safety_travel"],
    "AppsPage": ["appcare_title", "apps_new", "apps_install"],
    "AppCarePage": ["appcare_updates", "appcare_keep"],
    "AutomationFragment": ["automation_category_when", "automation_category_what"],
    "RulesPage": None,
    "PowerPage": ["auto_folders", "auto_shortcuts"],
    "AutoConfigPage": ["auto_cfg_quick", "auto_cfg_settings"],
    "WorkHubPage": None,
    "GuidePage": ["guide_goal_section", "guide_phone_section"],
    "GuideGoalPage": ["guide_goal_next", "guide_goal_todo", "guide_goal_optional"],
    "GuidePacksPage": ["guide_packs_countries", "guide_packs_trips"],
    "GuidePackPage": ["guide_pack_apps", "guide_pack_setup"],
    "GuideSettingsPage": None,
    "GuideSelfPage": ["guide_self_online", "guide_self_permissions"],
    "BatteryGuidePage": ["battery_open", "guide_kt_section"],
    "HelpPage": ["help_start", "help_guides"],
    "HealthPage": ["health_checks", "guide_a17_section"],
    "UpdatesPage": ["update_this", "update_auto_title"],
    "LookPage": ["look_theme", "look_lists"],
    "StatsPage": ["stats_numbers", "stats_achievements"],
}
# Pages that are not folded in this round (All settings and the work settings pages)
NOT_PLUS = {"SettingsFragment", "AppManageFragment", "ToolsFragment", "WorkSettingsFragments$SharingFragment",
            "WorkSettingsFragments$PrivacyFragment", "WorkSettingsFragments$SecurityFragment"}

TOKEN = re.compile(r"<!--(?P<comment>.*?)-->"
                   r"|<(?P<tag>string-array|plurals|string)(?=[\s>/])(?P<attrs>[^>]*?)(?:/>|>(?P<body>.*?)</(?P=tag)>)",
                   re.S)
ITEM = re.compile(r"<item\b[^>]*?(?:quantity=\"(\w+)\")?[^>]*>(.*?)</item>", re.S)
MAX = re.compile(r"\bmax\s+(\d+)")


class Text:
    def __init__(self, file, name, kind, values, line, budget):
        self.file, self.name, self.kind, self.values, self.line, self.budget = file, name, kind, values, line, budget


def plain(raw):
    """What a raw XML string value shows on screen."""
    s = raw.strip()
    if len(s) >= 2 and s.startswith('"') and s.endswith('"'):
        s = s[1:-1]
    s = re.sub(r"<[^>]+>", "", s)
    s = html.unescape(s)
    s = re.sub(r"\\(['\"@?])", r"\1", s).replace("\\n", "\n").replace("\\t", "\t")
    return s


def parse(path):
    """Texts of one strings file, with the budget of a "max N" comment next to them."""
    raw = open(path, encoding="utf-8").read()
    out, pending, last, last_end_line = [], [], None, -1
    pos_line = lambda p: raw.count("\n", 0, p) + 1
    prev_end = 0
    for m in TOKEN.finditer(raw):
        between = raw[prev_end:m.start()]
        prev_end = m.end()
        if m.group("comment") is not None:
            text = m.group("comment")
            if last is not None and pos_line(m.start()) == last_end_line and "\n" not in between:
                # At the end of the previous string's line: its own comment
                mm = MAX.search(text)
                if mm and last.budget is None:
                    last.budget = int(mm.group(1))
                continue
            if between.strip():
                pending = []
            pending.append(text)
            continue
        attrs = m.group("attrs") or ""
        name = re.search(r'name="([^"]+)"', attrs)
        if not name or 'translatable="false"' in attrs:
            pending, last = [], None
            continue
        body = m.group("body") or ""
        if m.group("tag") == "string":
            values = [plain(body)]
        else:
            values = [plain(v) for q, v in ITEM.findall(body)]
        budget = None
        if not between.strip():
            for c in pending:
                mm = MAX.search(c)
                if mm:
                    budget = int(mm.group(1))
        pending = []
        last = Text(os.path.basename(path), name.group(1), m.group("tag"), values, pos_line(m.start()), budget)
        last_end_line = pos_line(m.end())
        out.append(last)
    return out


def english():
    texts = []
    for path in sorted(glob.glob(os.path.join(RES, "values", "strings*.xml"))):
        texts.extend(parse(path))
    return texts


def baseline():
    if not os.path.exists(BASELINE):
        return None
    with open(BASELINE, encoding="utf-8") as f:
        return {l.strip() for l in f if l.strip() and not l.startswith("#")}


def translated_in(key):
    out = []
    for folder in sorted(glob.glob(os.path.join(RES, "values-*"))):
        for path in glob.glob(os.path.join(folder, "strings*.xml")):
            if re.search(r'name="' + re.escape(key) + r'"', open(path, encoding="utf-8").read()):
                out.append(os.path.basename(folder)[7:])
                break
    return out


def title_keys():
    """String ids used as titles in code: row titles, sections, cards, and short titles passed
    to retitle() or as the third argument of section() / addCategory()."""
    known, title_of, records = index.collect(include_skipped=True)
    keys = {title for page, kind, title, summary, section in records}
    for path in glob.glob(os.path.join(UI, "*.java")):
        code = open(path, encoding="utf-8").read()
        keys.update(re.findall(r"\bretitle\([^;]*?R\.string\.(\w+)\s*\)", code))
        keys.update(re.findall(r"\b(?:section|addCategory)\(\s*\w+\s*,\s*R\.string\.\w+\s*,\s*R\.string\.(\w+)\s*\)", code))
    return keys


def default_budget(name, titles):
    if name.endswith("_lead"):
        return 90
    if "_status_" in name:
        return 40
    if "_hero_" in name or name.endswith("_tile"):
        return 14
    if name.startswith("guide_goal_") and name.endswith("_short"):
        return 14
    if name.startswith("term_"):
        return 90 if name.endswith("_desc") else 28
    if name.startswith("hub_") and name.endswith("_short"):
        return 40 if name.endswith("_desc_short") else 22
    if name.endswith("_short"):
        return 32 if name in titles or name[:-6] in titles else 70
    return None


def java_literals(code):
    """(line, text) of every string literal, comments skipped."""
    i, n, line, out = 0, len(code), 1, []
    while i < n:
        c = code[i]
        if c == "\n":
            line += 1
            i += 1
        elif code.startswith("//", i):
            j = code.find("\n", i)
            i = n if j < 0 else j
        elif code.startswith("/*", i):
            j = code.find("*/", i + 2)
            j = n if j < 0 else j + 2
            line += code.count("\n", i, j)
            i = j
        elif c in "\"'":
            j = i + 1
            while j < n and code[j] != c and code[j] != "\n":
                j += 2 if code[j] == "\\" else 1
            if c == '"':
                out.append((line, code[i + 1:j]))
            i = j + 1
        else:
            i += 1
    return out


def unescape_java(s):
    return re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m.group(1), 16)), s)


def check(verbose):
    texts = english()
    old = baseline()
    if old is None:
        print("No tools/baseline_strings.txt: every string counts as new")
        old = set()
    titles = title_keys()
    errors, warnings = [], []
    for t in texts:
        new = t.name not in old
        where = "%s:%d %s" % (t.file, t.line, t.name)
        found = []
        for v in t.values:
            if COMMAND.search(v) and not COMMAND_ALLOWED.match(t.name):
                found.append("%s: command name %s in the text" % (where, COMMAND.search(v).group(0)))
            if POSITION.search(v) and t.name not in POSITION_ALLOWED and not POSITION_ALLOWED_TEXT.match(v):
                found.append("%s: position word \"%s\"" % (where, POSITION.search(v).group(0).lower()))
        # Once per key, not once per plural form
        errors.extend(sorted(set(found), key=found.index))
        if not new:
            continue
        budget = t.budget if t.budget is not None else default_budget(t.name, titles)
        if t.kind != "string-array":
            longest = max((len(v) for v in t.values), default=0)
            if budget is not None and longest > budget:
                errors.append("%s: %d characters, the most is %d" % (where, longest, budget))
            if budget is None and t.budget is None:
                warnings.append("%s: new string without a <!-- max N --> comment" % where)
        for v in t.values:
            bad = [ch for ch in v if ch in SYMBOLS]
            if bad and t.name not in SYMBOL_ALLOWED:
                errors.append("%s: typed symbol %s (use mark() or an icon)" % (where, bad[0]))
            if BULLET in v and not t.name.endswith(BULLET_KEYS):
                errors.append("%s: bullet in a key that does not end in _text, _confirm or _more" % where)
            if re.match(r"\s*Tap\b", v):
                errors.append("%s: starts with \"Tap\" (say what happens instead)" % where)
    for path in sorted(glob.glob(os.path.join(UI, "*.java"))):
        f = os.path.basename(path)
        if f in JAVA_SYMBOLS_EXCEPT:
            continue
        for line, lit in java_literals(open(path, encoding="utf-8").read()):
            s = unescape_java(lit)
            bad = [ch for ch in s if ch in SYMBOLS]
            if bad:
                errors.append("%s:%d: typed symbol %s in a string literal" % (f, line, bad[0]))
            elif BULLET in s:
                warnings.append("%s:%d: bullet in a string literal (a list built in code)" % (f, line))
    for e in errors:
        print("ERROR  " + e)
    if verbose:
        for w in warnings:
            print("warn   " + w)
    print("%d errors, %d warnings%s" % (len(errors), len(warnings), "" if verbose else " (-v lists the warnings)"))
    return 1 if errors else 0


def open_sections(page, code):
    """The page's openSections() from its code, else the spec's list. None: no folding."""
    if code is not None:
        m = re.search(r"int\[\]\s+openSections\(\)\s*\{(.*?)\n\s*\}", code, re.S)
        if m:
            body = m.group(1)
            if re.search(r"return\s+null\s*;", body) and "R.string." not in body:
                return None, "code"
            return re.findall(r"R\.string\.(\w+)", body), "code"
    if page in OPEN:
        return OPEN[page], "spec 8"
    return None, "not folded"


def worklist(pages):
    known, title_of, records = index.collect(include_skipped=True)
    texts = {t.name: t for t in english()}
    # A page's code; a helper file (NetworkPlus.java) adds to its page's
    sources = {}
    for page, code, outer in index.page_sources(include_skipped=True):
        sources[page] = sources.get(page, "") + code
    all_pages = []
    for page, kind, title, summary, section in records:
        if kind != "card" and page not in all_pages:
            all_pages.append(page)
    out = []
    if pages == ["all"]:
        pages = [p for p in all_pages if p not in NOT_PLUS]
        out += ["Worklist of the \"make it simple\" redesign (python -I tools/check_ui_text.py --worklist all)",
                "",
                "For each page: its sections, the open ones (from openSections() in the code, else spec section 8),",
                "the row summaries over 70 characters without a <key>_short (open sections first), titles over 32,",
                "and what each text() paragraph becomes (spec section 4). Rows whose text is built in code are not",
                "listed: check those by eye. The [file] is where the long key lives; put the new _short key in your",
                "own strings file (spec 6.3). At the end: typed symbols in Java, and English strings with position",
                "words or command names.",
                ""]
    for page in pages:
        if page not in all_pages:
            out.append("== %s: no such page (pages: %s)" % (page, ", ".join(all_pages)))
            continue
        opened, source = open_sections(page, sources.get(page))
        rows = [r for r in records if r[0] == page and r[1] == "row"]
        sections = [r[2] for r in records if r[0] == page and r[1] == "section"]
        is_open = lambda sec: opened is None or sec is None or sec in opened
        head = "open: " + (", ".join(opened) if opened else "none (every section folds)") if opened is not None \
            else "not folded: every section is on screen"
        out.append("== %s  (%s; from %s)" % (page, head, source))
        out.append("   sections: " + ", ".join(sections))
        todo_open, todo_folded, titles = [], [], []
        seen = set()
        for _, _, title, summary, section in rows:
            if (title, summary) in seen:
                continue
            seen.add((title, summary))
            t = texts.get(title)
            if t and t.kind == "string" and len(t.values[0]) > 32 and title + "_short" not in texts:
                titles.append("   title  %-28s %-40s %3d  %s" % (section or "-", title, len(t.values[0]),
                                                                  short(t.values[0])))
            s = texts.get(summary) if summary else None
            if not s or s.kind != "string" or len(s.values[0]) <= 70 or summary + "_short" in texts:
                continue
            line = "   %-28s %-40s %3d  %s  [%s]" % (section or "-", summary, len(s.values[0]),
                                                      short(s.values[0]), s.file)
            (todo_open if is_open(section) else todo_folded).append(line)
        out.append(" summaries over 70 in open sections (add <key>_short, max 70):")
        out.extend(todo_open or ["   none"])
        out.append(" summaries over 70 in folded sections (optional, after the open ones):")
        out.extend(todo_folded or ["   none"])
        out.append(" titles over 32 (retitle() with <key>_short, max 32):")
        out.extend(titles or ["   none"])
        out.append(" paragraphs (text() rows): spec section 4, the mechanical edit:")
        out.extend(paragraphs(sources.get(page) or "", texts) or ["   none"])
        out.append("")
    out.extend(symbol_report())
    print("\n".join(out))
    return 0


# Status texts that stay visible as text() (spec section 4, item 5)
STATUS_SUFFIXES = ("_none", "_empty", "_none_yet", "_missing", "_needs_android", "_unreachable", "_loading",
                   "_scanning", "_since", "_tested", "_untested", "_blocked", "_filter_active", "_no_access",
                   "_no_link")
NOTE_SUFFIXES = ("_desc", "_note", "_privacy", "_limits", "_intro", "_hint", "_why", "_text")
PARAGRAPH = re.compile(r"\btext\(\s*(\w+)\s*,\s*getString\(\s*R\.string\.(\w+)\s*\)\s*\)")


def paragraphs(code, texts):
    """What each text(group, getString(R.string.x)) row of a page becomes."""
    out = []
    for m in PARAGRAPH.finditer(code):
        var, key = m.group(1), m.group(2)
        t = texts.get(key)
        n = len(t.values[0]) if t and t.values else 0
        if key.endswith(STATUS_SUFFIXES):
            what = "stays text() (a status); EXTRA_KEEP if over 140" if n > 140 else "stays text() (a status)"
        elif var == "screen" and key.endswith("_intro"):
            what = "-> hero(screen, R.string.<page>_lead, R.string.%s)" % key
        elif var == "screen":
            what = "-> note(screen, ...) (added to Learn more)"
        elif key.endswith(NOTE_SUFFIXES):
            what = "-> note(%s, ...) (behind the section's (i))" % var
        else:
            what = "check by hand: note(), warning() or keep" + (" (over 140: arrange() hides it as a note)"
                                                                 if n > 140 else "")
        out.append("   %-14s %-40s %4d  %s" % (var, key, n, what))
    return out


def symbol_report():
    """Typed symbols in Java string literals, by file, for the page owners."""
    out = ["== Typed symbols in Java string literals (replace with mark() or words; spec decision 11)"]
    for path in sorted(glob.glob(os.path.join(UI, "*.java"))):
        f = os.path.basename(path)
        if f in JAVA_SYMBOLS_EXCEPT:
            continue
        for line, lit in java_literals(open(path, encoding="utf-8").read()):
            s = unescape_java(lit)
            bad = sorted({ch for ch in s if ch in SYMBOLS})
            if bad:
                out.append("   %s:%d  %s  \"%s\"" % (f, line, " ".join(bad), s.strip()[:50]))
            elif BULLET in s:
                out.append("   %s:%d  bullet (a list built in code; fine in a long dialog text)" % (f, line))
    out.append("")
    out.append("== English strings with position words or command names (fix in place; spec 6.1 rule 4, 6.4)")
    old = baseline() or set()
    for t in english():
        for v in t.values:
            hit = POSITION.search(v) if t.name not in POSITION_ALLOWED and not POSITION_ALLOWED_TEXT.match(v) else None
            cmd = COMMAND.search(v) if not COMMAND_ALLOWED.match(t.name) else None
            if hit or cmd:
                out.append("   %-22s %-36s %s" % (t.file, t.name, (hit or cmd).group(0)))
                break
    return out


def short(s):
    s = s.replace("\n", " ")
    return '"' + (s if len(s) <= 60 else s[:57] + "...") + '"'


def main(argv):
    if "--write-baseline" in argv:
        names = sorted({t.name for t in english()})
        with open(BASELINE, "w", encoding="utf-8", newline="\n") as f:
            f.write("# String ids that existed before the \"make it simple\" redesign "
                    "(tools/check_ui_text.py --write-baseline)\n")
            f.write("\n".join(names) + "\n")
        print(len(names), "ids ->", BASELINE)
        return 0
    if "--translated" in argv:
        for key in argv[argv.index("--translated") + 1:]:
            where = translated_in(key)
            print("%s: %s" % (key, ("translated in %d locales (%s)" % (len(where), ", ".join(where)))
                              if where else "English only"))
        return 0
    if "--worklist" in argv:
        return worklist([a for a in argv[argv.index("--worklist") + 1:] if not a.startswith("-")] or ["all"])
    return check("-v" in argv)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
