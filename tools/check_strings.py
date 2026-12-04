"""Check a translated strings_plus.xml against the English one.

Usage: python -I check_strings.py <english strings_plus.xml> <translated strings_plus.xml>

Reports: XML errors, names that do not exist in English, format placeholders that differ
(%1$s, %d, ...), unescaped apostrophes or quotes, values that start with @ or ? unescaped,
plurals without an "other" item, and HTML-ish tags that differ. Exit code 1 if anything is wrong.
"""
import re
import sys
import xml.etree.ElementTree as ET

FMT = re.compile(r"%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[sdfxXcob%]")
TAG = re.compile(r"</?([a-zA-Z]+)[^>]*>")


def raw_text(el):
    # Text including nested tags such as <b>, as it appears in the file
    s = el.text or ""
    for c in el:
        s += ET.tostring(c, encoding="unicode")
    return s


def placeholders(s):
    out = []
    for m in FMT.finditer(s):
        t = m.group(0)
        if t == "%%":
            continue
        out.append(re.sub(r"[-#+ 0,(]|\d+(?!\$)|\.\d+", "", t) if not m.group(1) else m.group(1) + t[-1])
    return sorted(out)


def unescaped_quote(s):
    # Android needs ' and " escaped as \' and \" unless the whole value is in double quotes
    if len(s) >= 2 and s.startswith('"') and s.endswith('"'):
        return False
    i = 0
    while i < len(s):
        if s[i] == "\\":
            i += 2
            continue
        if s[i] in "'\"":
            return True
        i += 1
    return False


def load(path):
    tree = ET.parse(path)
    strings, plurals = {}, {}
    for el in tree.getroot():
        name = el.get("name")
        if el.get("translatable") == "false":
            continue
        if el.tag == "string":
            strings[name] = raw_text(el)
        elif el.tag == "plurals":
            plurals[name] = {i.get("quantity"): raw_text(i) for i in el.findall("item")}
    return strings, plurals


def main():
    en_path, tr_path = sys.argv[1], sys.argv[2]
    try:
        en_s, en_p = load(en_path)
        tr_s, tr_p = load(tr_path)
    except ET.ParseError as e:
        print("XML ERROR:", e)
        sys.exit(1)
    problems = []

    def check_value(name, en, tr, loose=False):
        if loose:
            # Plural forms such as "one" may leave the number out
            if not set(placeholders(tr)) <= set(placeholders(en)):
                problems.append(f"{name}: placeholders {placeholders(en)} vs {placeholders(tr)}")
        elif placeholders(en) != placeholders(tr):
            problems.append(f"{name}: placeholders {placeholders(en)} vs {placeholders(tr)}")
        if unescaped_quote(tr):
            problems.append(f"{name}: unescaped ' or \" (write \\' or \\\")")
        if tr.strip().startswith(("@", "?")):
            problems.append(f"{name}: starts with @ or ? (escape it as \\@ or \\?)")
        if sorted(TAG.findall(en)) != sorted(TAG.findall(tr)):
            problems.append(f"{name}: tags differ {TAG.findall(en)} vs {TAG.findall(tr)}")
        if not tr.strip():
            problems.append(f"{name}: empty")

    for name, tr in tr_s.items():
        if name not in en_s:
            problems.append(f"{name}: not in the English file")
            continue
        check_value(name, en_s[name], tr)
    for name, items in tr_p.items():
        if name not in en_p:
            problems.append(f"{name}: plurals not in the English file")
            continue
        if "other" not in items:
            problems.append(f"{name}: plurals without an 'other' item")
        en_other = en_p[name].get("other", "")
        for q, tr in items.items():
            check_value(f"{name}[{q}]", en_other, tr, loose=(q != "other"))
    missing = [n for n in en_s if n not in tr_s] + [n for n in en_p if n not in tr_p]
    for p in problems:
        print(p)
    print(f"{len(tr_s)} strings, {len(tr_p)} plurals; {len(missing)} not translated; {len(problems)} problems")
    if missing and len(missing) <= 30:
        print("not translated:", ", ".join(missing))
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
