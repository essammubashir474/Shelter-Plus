"""Generate ui/SettingsIndex.java: every setting, section and page the search page can find.

Usage: python -I gen_settings_index.py   (run from anywhere; rerun after adding settings)

It reads the settings pages and picks up the rows they create with a fixed string resource:
addAction / addPolicy / addCategory (work settings), item / toggle / row / section (Plus pages),
pref.setTitle(R.string.x) + pref.setSummary(R.string.y) statements, the hub cards and
preferences_settings.xml. A row whose summary changes (not a fixed string) is found with its
title only. Strings with placeholders are left out. Page classes nested in a page
(ExposurePage$CheckPage) count as pages of their own. Strings come from every
res/values/strings*.xml file.
"""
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
    re.compile(r"addEntrySwitch\(\s*(\w+),\s*[^,]+,\s*\"[^\"]*\",\s*\w+,\s*" + S + r",\s*" + ARG),
    # ExposurePage: contactsApps(section, chosen, "argument", R.string.title, R.string.summary)
    re.compile(r"\bcontactsApps\(\s*(\w+),\s*[^,]+,\s*\"[^\"]*\",\s*" + S + r",\s*" + ARG),
]
FIXED = re.compile(r"\s*(?:getString\()?R\.string\.(\w+)\s*$")
SECTIONS = [
    re.compile(r"addCategory\(\s*\w+,\s*" + S + r"\)"),
    re.compile(r"\bsection\(\s*\w+,\s*(?:getString\()?" + S + r"\)?\)"),
]
# PreferenceCategory apps = section(screen, R.string.x): rows added to "apps" are in it
ASSIGNED = re.compile(r"\b(\w+)\s*=\s*(?:\w+\.)?(?:section|addCategory)\(\s*\w+,\s*(?:getString\()?" + S + r"\)?\)")
# buildBorder(section(screen, R.string.safety_border), ...): the rows of buildBorder are in it
SECTION_ARG = re.compile(r"\b(\w+)\(\s*(?:section|addCategory)\(\s*\w+,\s*(?:getString\()?" + S + r"\)?\)")
SET_TITLE = re.compile(r"^\s*(\w+)\.setTitle\(" + S + r"\);", re.M)
METHOD = re.compile(r"^[ \t]+(?:(?:public|protected|private|static|final|synchronized|abstract)\s+)*"
                    r"([\w.<>\[\]]+(?:<[^>()]*>)?)\s+(\w+)\s*\(([^;{}]*?)\)\s*(?:throws\s+[\w.,\s]+)?\{", re.M)
NOT_METHODS = {"if", "for", "while", "switch", "catch", "synchronized", "return", "new", "else", "try"}
NESTED = re.compile(r"^[ \t]+public static class (\w+) extends (\w+)", re.M)


def strings():
    out = {}
    folder = os.path.join(RES, "values")
    for name in sorted(os.listdir(folder)):
        if not (name.startswith("strings") and name.endswith(".xml")):
            continue
        for el in ET.parse(os.path.join(folder, name)).getroot():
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


def scan(code, page, title_of, entries, known):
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
            # ...or kept in a field that only ever holds one section
            made = {t for p, v, t in assigned if v == var}
            return made.pop() if len(made) == 1 else None
        # Rows not added through a helper: the last section made above them in the same method
        above = [t for p, t in sections if start <= p < pos]
        return above[-1] if above else None

    for pos, kind, title, summary, var in sorted(found):
        if kind == "section":
            entries.append((page, title, None, None))
        else:
            entries.append((page, title, summary, section_of(pos, var)))


def main():
    known = strings()
    title_of, entries = {}, []
    for f in sorted(os.listdir(UI)):
        if not f.endswith(".java") or f == "SettingsIndex.java":
            continue
        code = open(os.path.join(UI, f), encoding="utf-8").read()
        cls = f[:-5]
        if f in HELPERS:
            scan(code, HELPERS[f], title_of, entries, known)
        elif f == "WorkSettingsFragments.java":
            parts = re.split(r"public static class (\w+) extends Base", code)
            for i in range(1, len(parts), 2):
                scan(parts[i + 1], "WorkSettingsFragments$" + parts[i], title_of, entries, known)
        elif cls not in SKIP and re.search(r"extends (PlusPage|WorkSettingsFragments\.Base)\b", code):
            own, nested = split_nested(code, cls)
            scan(own, cls, title_of, entries, known)
            for page, part in nested:
                scan(part, page, title_of, entries, known)
                if page not in title_of and cls in title_of:
                    title_of[page] = title_of[cls]

    # Root settings page from XML
    ns = "{http://schemas.android.com/apk/res/android}"
    for el in ET.parse(os.path.join(RES, "xml", "preferences_settings.xml")).iter():
        t = (el.get(ns + "title") or "")
        if t.startswith("@string/"):
            s = el.get(ns + "summary") or ""
            entries.append(("SettingsFragment", t[8:], s[8:] if s.startswith("@string/") else None, None))
    title_of["SettingsFragment"] = "settings"

    # Hub cards: the page itself, with the card's description
    hub = open(os.path.join(UI, "HubFragment.java"), encoding="utf-8").read()
    cards = re.findall(r"new Card\([^;]*?" + S + r",\s*" + S + r",\s*P \+ \"([\w$]+)\"", hub)
    for title, desc, page in cards:
        entries.insert(0, (page, title, desc, None))
        title_of.setdefault(page, title)

    seen, seen_text, rows = set(), set(), []
    for page, title, summary, section in entries:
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
