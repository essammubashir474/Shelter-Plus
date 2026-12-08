"""Generate ui/SettingsIndex.java: every setting, section and page the search page can find.

Usage: python -I tools/gen_settings_index.py   (run from anywhere; rerun after adding settings)

It reads the settings pages and picks up the rows they create with a fixed string resource:
addAction / addPolicy / addCategory (work settings), item / toggle / row / link / section (Plus
pages), pref.setTitle(R.string.x) + pref.setSummary(R.string.y) statements, the old titles that
needs() rows keep for the search (EXTRA_SEARCH_TITLE), the hub cards and
preferences_settings.xml. A row whose summary changes (not a fixed string) is found with its
title only. Strings with placeholders are left out. Page classes nested in a page
(ExposurePage$CheckPage) count as pages of their own. Strings come from every
res/values/strings*.xml file.

The scanner (collect()) is shared with tools/list_sections.py and tools/check_ui_text.py.
"""
import glob
import os
import re
import xml.etree.ElementTree as ET

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main")
UI = os.path.join(ROOT, "java", "net", "typeblog", "shelter", "ui")
RES = os.path.join(ROOT, "res")
OUT = os.path.join(UI, "SettingsIndex.java")

# Pages that need arguments (search opens a page without them) or are not settings pages
SKIP = {"AppListFragment", "AppManageFragment", "SetupWizardActivity", "PlusPage",
        "NotifyCallCheckPage", "AutoConfigPage", "GuidePackPage"}
# Code in a helper file that belongs to a page
HELPERS = {"NetworkPlus.java": "WorkSettingsFragments$NetworkFragment"}

S = r"R\.string\.(\w+)"
# The argument after the title: a fixed string becomes the summary, anything else is left out.
# Only looked at (a lookahead), so the next row's call is never swallowed.
ARG = r"(?=((?:getString\()?R\.string\.\w+(?=\)?\s*[,)])|[^,;]*))"
# Groups: the section (or screen) the row is added to, its title, its summary
PATTERNS = [
    re.compile(r"addAction\(\s*(\w+),\s*" + S + r",\s*" + ARG),
    re.compile(r"addPolicy\(\s*(\w+),\s*[^,]+,\s*" + S + r",\s*" + ARG),
    re.compile(r"\bitem\(\s*(\w+),\s*(?:getString\()?" + S + r"\)?,\s*" + ARG),
    re.compile(r"\btoggle\(\s*(\w+),\s*(?:getString\()?" + S + r"\)?,\s*" + ARG),
    re.compile(r"\brow\(\s*(\w+),\s*" + S + r",\s*" + ARG),
    # link(group, R.string.title, R.string.summary, icon, Page.class, R.string.section)
    re.compile(r"\blink\(\s*(\w+),\s*" + S + r",\s*" + ARG),
    re.compile(r"addEntrySwitch\(\s*(\w+),\s*[^,]+,\s*\"[^\"]*\",\s*\w+,\s*" + S + r",\s*" + ARG),
    # addLockSwitch(section, AppLock.PREF_..., R.string.title, R.string.summary, short)
    re.compile(r"addLockSwitch\(\s*(\w+),\s*[^,]+,\s*" + S + r",\s*" + ARG),
    # ExposurePage: contactsApps(section, chosen, "argument", R.string.title, R.string.summary)
    re.compile(r"\bcontactsApps\(\s*(\w+),\s*[^,]+,\s*\"[^\"]*\",\s*" + S + r",\s*" + ARG),
    # A needs() row that replaced an old row keeps the old title for the search (no summary):
    # need.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(R.string.title))
    re.compile(r"\b(\w+)\.getExtras\(\)\.putCharSequence\(\s*EXTRA_SEARCH_TITLE,\s*(?:getText|getString)\(\s*"
               + S + r"\s*\)\s*\)()"),
]
FIXED = re.compile(r"\s*(?:getString\()?R\.string\.(\w+)\s*$")
# A section's title id, then ")" or "," (the 3-argument form passes a short title after it:
# section(g, R.string.x, R.string.x_short), addCategory(s, R.string.x, R.string.x_short))
SECTION_CALL = r"(?:section|addCategory)\(\s*\w+\s*,\s*(?:getString\()?" + S + r"\)?\s*[,)]"
SECTIONS = [
    re.compile(r"addCategory\(\s*\w+\s*,\s*" + S + r"\s*[,)]"),
    re.compile(r"\bsection\(\s*\w+\s*,\s*(?:getString\()?" + S + r"\)?\s*[,)]"),
]
# PreferenceCategory apps = section(screen, R.string.x): rows added to "apps" are in it
ASSIGNED = re.compile(r"\b(\w+)\s*=\s*(?:\w+\.)?" + SECTION_CALL)
# buildBorder(section(screen, R.string.safety_border), ...): the rows of buildBorder are in it
SECTION_ARG = re.compile(r"\b(\w+)\(\s*" + SECTION_CALL)
SET_TITLE = re.compile(r"^\s*(\w+)\.setTitle\(" + S + r"\);", re.M)
METHOD = re.compile(r"^[ \t]+(?:(?:public|protected|private|static|final|synchronized|abstract)\s+)*"
                    r"([\w.<>\[\]]+(?:<[^>()]*>)?)\s+(\w+)\s*\(([^;{}]*?)\)\s*(?:throws\s+[\w.,\s]+)?\{", re.M)
NOT_METHODS = {"if", "for", "while", "switch", "catch", "synchronized", "return", "new", "else", "try"}
NESTED = re.compile(r"^[ \t]+public static class (\w+) extends (\w+)", re.M)
# The parts of WorkSettingsFragments.java: one page class each
WSF_SPLIT = re.compile(r"public static class (\w+) extends (?:Base|PlusPage)\b")
# Hub cards. The old form: new Card(icon, color, R.string.title, R.string.desc, P + "Page"...)
# The new form (spec 3.3): new Card(icon, color, title, titleShort, desc, descShort, P + "Page", group),
# where a short id may be 0
CARD_OLD = re.compile(r"new Card\(\s*[^,()]+,\s*[^,()]+,\s*" + S + r",\s*" + S + r",\s*P \+ \"([\w$]+)\"")
CARD_NEW = re.compile(r"new Card\(\s*[^,()]+,\s*[^,()]+,\s*" + S + r",\s*(?:R\.string\.(\w+)|0),\s*"
                      + S + r",\s*(?:R\.string\.(\w+)|0),\s*P \+ \"([\w$]+)\"")


def strings():
    """name -> English text of every <string> in res/values/strings*.xml."""
    out = {}
    for path in sorted(glob.glob(os.path.join(RES, "values", "strings*.xml"))):
        for el in ET.parse(path).getroot():
            if el.tag == "string":
                out[el.get("name")] = "".join(el.itertext())
    return out


def block_end(code, start):
    """Index just after the { ... } block that opens at or after start (skips text and comments)."""
    i, depth, n = code.find("{", start), 0, len(code)
    if i < 0:
        return n
    while i < n:
        if code.startswith("//", i):
            i = code.find("\n", i)
            if i < 0:
                return n
            continue
        if code.startswith("/*", i):
            i = code.find("*/", i + 2)
            if i < 0:
                return n
            i += 2
            continue
        c = code[i]
        if c in "\"'":
            j = i + 1
            while j < n and code[j] != c:
                j += 2 if code[j] == "\\" else 1
            i = j + 1
            continue
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return n


def split_nested(code, outer):
    """The outer page's own code, and (page, code) of each page class nested in it."""
    pages, cuts = [], []
    for m in NESTED.finditer(code):
        if m.group(2) not in (outer, "PlusPage"):
            continue
        end = block_end(code, m.end())
        pages.append((outer + "$" + m.group(1), code[m.start():end]))
        cuts.append((m.start(), end))
    for start, end in reversed(cuts):
        code = code[:start] + code[end:]
    return code, pages


def methods(code):
    """(start, end, name, parameters) of every method body in the code."""
    out = []
    for m in METHOD.finditer(code):
        if m.group(1) in NOT_METHODS or m.group(2) in NOT_METHODS:
            continue
        out.append((m.start(), block_end(code, m.end() - 1), m.group(2), m.group(3)))
    return out


def scan(code, page, title_of, records):
    """Adds (page, kind, title, summary, section) records: kind is "section" or "row"."""
    m = re.search(r"int getTitle\(\)\s*\{\s*return\s+" + S, code)
    if m and page not in title_of:
        title_of[page] = m.group(1)
    found = []  # (position, kind, title, summary, the variable the row is added to)
    for p in PATTERNS:
        for m in p.finditer(code):
            s = FIXED.match(m.group(3))
            found.append((m.start(), "row", m.group(2), s.group(1) if s else None, m.group(1)))
    for p in SECTIONS:
        for m in p.finditer(code):
            found.append((m.start(), "section", m.group(1), None, None))
    for m in SET_TITLE.finditer(code):
        var, title = m.group(1), m.group(2)
        s = re.search(r"^\s*" + re.escape(var) + r"\.setSummary\(" + S + r"\);", code[m.end():m.end() + 600], re.M)
        found.append((m.start(), "row", title, s.group(1) if s else None, None))
    sections = [(pos, title) for pos, kind, title, _, _ in found if kind == "section"]
    assigned = [(m.start(), m.group(1), m.group(2)) for m in ASSIGNED.finditer(code)]
    handed = {}
    for m in SECTION_ARG.finditer(code):
        handed.setdefault(m.group(1), m.group(2))
    bodies = methods(code)

    def section_of(pos, var):
        # The outermost method around the row (a row in an anonymous class still belongs to
        # the method that made the section)
        around = [b for b in bodies if b[0] <= pos < b[1]]
        start, end, name, params = min(around) if around else (0, len(code), None, "")
        if var:
            # The section the row is added to: made in the same method, above the row...
            made = [t for p, v, t in assigned if v == var and start <= p < pos]
            if made:
                return made[-1]
            # ...or handed to the method: buildBorder(section(screen, R.string.safety_border))
            if name and re.search(r"\b" + re.escape(var) + r"\b", params):
                return handed.get(name)
            # ...or the method is a builder of one section, whatever the row is added to
            if name in handed:
                return handed[name]
            # ...or kept in a field that only ever holds one section
            made = {t for p, v, t in assigned if v == var}
            return made.pop() if len(made) == 1 else None
        # Rows not added through a helper: the last section made above them in the same method,
        # else the section the method builds
        above = [t for p, t in sections if start <= p < pos]
        if above:
            return above[-1]
        return handed.get(name) if name else None

    for pos, kind, title, summary, var in sorted(found):
        if kind == "section":
            records.append((page, "section", title, None, None))
        else:
            records.append((page, "row", title, summary, section_of(pos, var)))


def page_sources(include_skipped=False):
    """(page, code, outer page) for every page the search knows, in file order. Nested page
    classes (ExposurePage$CheckPage) come right after their outer page. include_skipped: also
    the pages search cannot open (they need arguments), for tools/list_sections.py."""
    out = []
    for f in sorted(os.listdir(UI)):
        if not f.endswith(".java") or f == "SettingsIndex.java":
            continue
        code = open(os.path.join(UI, f), encoding="utf-8").read()
        cls = f[:-5]
        if f in HELPERS:
            out.append((HELPERS[f], code, None))
        elif f == "WorkSettingsFragments.java":
            parts = WSF_SPLIT.split(code)
            for i in range(1, len(parts), 2):
                out.append(("WorkSettingsFragments$" + parts[i], parts[i + 1], None))
        elif (cls not in SKIP or (include_skipped and cls != "PlusPage")) and re.search(r"extends (PlusPage|WorkSettingsFragments\.Base)\b", code):
            own, nested = split_nested(code, cls)
            out.append((cls, own, None))
            for page, part in nested:
                out.append((page, part, cls))
    return out


def hub_cards():
    """(page, title, desc, titleShort, descShort) of the Plus tab's cards (short ids may be None)."""
    hub = open(os.path.join(UI, "HubFragment.java"), encoding="utf-8").read()
    out = []
    for m in CARD_NEW.finditer(hub):
        out.append((m.group(5), m.group(1), m.group(3), m.group(2), m.group(4)))
    for m in CARD_OLD.finditer(hub):
        out.append((m.group(3), m.group(1), m.group(2), None, None))
    return out


def collect(include_skipped=False):
    """Scan everything. Returns (strings, title_of, records): records are
    (page, kind, title, summary, section) with kind "section", "row" or "card"."""
    known = strings()
    title_of, records = {}, []
    for page, code, outer in page_sources(include_skipped):
        scan(code, page, title_of, records)
        if outer and page not in title_of and outer in title_of:
            title_of[page] = title_of[outer]

    # Root settings page from XML
    ns = "{http://schemas.android.com/apk/res/android}"
    for el in ET.parse(os.path.join(RES, "xml", "preferences_settings.xml")).iter():
        t = (el.get(ns + "title") or "")
        if t.startswith("@string/"):
            s = el.get(ns + "summary") or ""
            records.append(("SettingsFragment", "row", t[8:], s[8:] if s.startswith("@string/") else None, None))
    title_of["SettingsFragment"] = "settings"

    # Hub cards: the page itself, with the card's description; a card with a short title is
    # found by both titles
    cards = []
    for page, title, desc, title_short, desc_short in hub_cards():
        cards.append((page, "card", title, desc, None))
        if title_short:
            cards.append((page, "card", title_short, desc_short or desc, None))
        title_of.setdefault(page, title)
    records[:0] = list(reversed(cards))
    return known, title_of, records


def main():
    known, title_of, records = collect()
    seen, seen_text, rows = set(), set(), []
    for page, kind, title, summary, section in records:
        if title not in known or "%" in known[title]:
            continue
        # No placeholders, and no stand-ins such as "…" that the page replaces once it knows more
        if summary and (summary not in known or "%" in known[summary] or not re.search(r"\w", known[summary])):
            summary = None
        if section and (section not in known or section == title):
            section = None
        # The same row reachable from two pages: keep the first
        if (page, title) in seen or (title, summary) in seen_text:
            continue
        seen.add((page, title))
        seen_text.add((title, summary))
        rows.append((page, title, summary, title_of.get(page), section))

    lines = []
    for page, title, summary, crumb, section in rows:
        ref = lambda n: "R.string." + n if n else "0"
        lines.append('            new Entry("%s", R.string.%s, %s, %s, %s),' % (page, title, ref(summary), ref(crumb), ref(section)))
    java = TEMPLATE.replace("@ROWS@", "\n".join(lines))
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write(java)
    print(len(rows), "entries on", len({r[0] for r in rows}), "pages ->", OUT)


TEMPLATE = """package net.typeblog.shelter.ui;

import net.typeblog.shelter.R;

// Generated by tools/gen_settings_index.py - do not edit by hand, run the script again.
// Everything the settings search can find: page class, title, summary, page title, section (0 = none).
final class SettingsIndex {
    private SettingsIndex() {
    }

    static final class Entry {
        final String page;
        final int title, summary, pageTitle, section;

        Entry(String page, int title, int summary, int pageTitle, int section) {
            this.page = page;
            this.title = title;
            this.summary = summary;
            this.pageTitle = pageTitle;
            this.section = section;
        }
    }

    static final Entry[] ENTRIES = {
@ROWS@
    };
}
"""

if __name__ == "__main__":
    main()
