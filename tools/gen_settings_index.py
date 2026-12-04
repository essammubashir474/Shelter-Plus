"""Generate ui/SettingsIndex.java: every setting, section and page the search page can find.

Usage: python -I gen_settings_index.py   (run from anywhere; rerun after adding settings)

It reads the settings pages and picks up the rows they create with a fixed string resource:
addAction / addPolicy / addCategory (work settings), item / toggle / section (Plus pages),
pref.setTitle(R.string.x) + pref.setSummary(R.string.y) statements, the hub cards and
preferences_settings.xml. Strings with placeholders are left out.
"""
import os
import re
import xml.etree.ElementTree as ET

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main")
UI = os.path.join(ROOT, "java", "net", "typeblog", "shelter", "ui")
RES = os.path.join(ROOT, "res")
OUT = os.path.join(UI, "SettingsIndex.java")

# Pages that need arguments or are not settings pages
SKIP = {"AppListFragment", "AppManageFragment", "SetupWizardActivity", "PlusPage"}
# Code in a helper file that belongs to a page
HELPERS = {"NetworkPlus.java": "WorkSettingsFragments$NetworkFragment"}

S = r"R\.string\.(\w+)"
OPT = r"(?:R\.string\.(\w+)|0)"
PATTERNS = [
    re.compile(r"addAction\(\s*\w+,\s*" + S + r",\s*" + OPT),
    re.compile(r"addPolicy\(\s*\w+,\s*[^,]+,\s*" + S + r",\s*" + OPT),
    re.compile(r"\bitem\(\s*\w+,\s*(?:getString\()?" + S + r"\)?,\s*" + OPT),
    re.compile(r"\btoggle\(\s*\w+,\s*(?:getString\()?" + S + r"\)?,\s*" + OPT),
    re.compile(r"addEntrySwitch\(\s*\w+,\s*[^,]+,\s*\"[^\"]*\",\s*\w+,\s*" + S + r",\s*" + OPT),
]
SECTIONS = [
    re.compile(r"addCategory\(\s*\w+,\s*" + S + r"\)"),
    re.compile(r"\bsection\(\s*\w+,\s*(?:getString\()?" + S + r"\)?\)"),
]
SET_TITLE = re.compile(r"^\s*(\w+)\.setTitle\(" + S + r"\);", re.M)


def strings():
    out = {}
    for name in ("strings.xml", "strings_plus.xml"):
        path = os.path.join(RES, "values", name)
        if not os.path.exists(path):
            continue
        for el in ET.parse(path).getroot():
            if el.tag == "string":
                out[el.get("name")] = "".join(el.itertext())
    return out


def scan(code, page, title_of, entries, known):
    m = re.search(r"int getTitle\(\)\s*\{\s*return\s+" + S, code)
    if m and page not in title_of:
        title_of[page] = m.group(1)
    found = []  # (position, kind, title, summary)
    for p in PATTERNS:
        for m in p.finditer(code):
            found.append((m.start(), "row", m.group(1), m.group(2)))
    for p in SECTIONS:
        for m in p.finditer(code):
            found.append((m.start(), "section", m.group(1), None))
    for m in SET_TITLE.finditer(code):
        var, title = m.group(1), m.group(2)
        s = re.search(r"^\s*" + re.escape(var) + r"\.setSummary\(" + S + r"\);", code[m.end():m.end() + 600], re.M)
        found.append((m.start(), "row", title, s.group(1) if s else None))
    # Rows belong to the section above them in the code
    section = None
    for pos, kind, title, summary in sorted(found):
        if kind == "section":
            section = title
            entries.append((page, title, None, None))
        else:
            entries.append((page, title, summary, section))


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
            scan(code, cls, title_of, entries, known)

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
        if summary and (summary not in known or "%" in known[summary]):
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

// Generated by scripts/gen_settings_index.py - do not edit by hand, run the script again.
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
