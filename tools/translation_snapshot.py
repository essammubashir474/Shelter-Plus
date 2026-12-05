"""Remember the English texts the translations were made from, and list the ones that changed since.

Usage (from the repository root):
  python -I tools/translation_snapshot.py             save the snapshot
  python -I tools/translation_snapshot.py --changed   list entries whose English text changed, per file
  python -I tools/translation_snapshot.py --changed -v   the same, with the old and the new text

The snapshot is tools/translation_source.json. For every translatable entry (string, plurals,
string-array without translatable="false") of values/strings*.xml it keeps the kind, the raw
English text (plurals: quantity -> text, string-array: the list of items) and a hash of it.
The hash ignores runs of whitespace, so re-indenting a long string does not count as a change.

Save the snapshot right after a translation pass. Later, --changed prints per English file:
  changed  the English text differs from the snapshot (the translations need a look)
  new      the name was not in the snapshot at all (not translated yet)
  removed  the name is in the snapshot but no longer in English (informational)
An entry that only moved to another strings*.xml file with the same text is not reported,
because a translation may live in any values-<locale>/strings*.xml file.
Exit code 1 if anything changed or is new, 0 otherwise.
"""
import glob
import hashlib
import json
import os
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
SNAPSHOT = os.path.join(ROOT, "tools", "translation_source.json")
KINDS = ("string", "plurals", "string-array")


def raw_text(el):
    # Text including nested tags such as <b>, as it appears in the file
    s = el.text or ""
    for c in el:
        s += ET.tostring(c, encoding="unicode")
    return s


def squash(s):
    return " ".join(s.split())


def digest(kind, text):
    if isinstance(text, dict):
        norm = {q: squash(t) for q, t in text.items()}
    elif isinstance(text, list):
        norm = [squash(t) for t in text]
    else:
        norm = squash(text)
    blob = json.dumps([kind, norm], ensure_ascii=False, sort_keys=True)
    return hashlib.sha256(blob.encode("utf-8")).hexdigest()[:16]


def read_file(path):
    out = {}
    for el in ET.parse(path).getroot():
        if el.tag not in KINDS or el.get("translatable") == "false":
            continue
        if el.tag == "string":
            text = raw_text(el)
        elif el.tag == "plurals":
            text = {i.get("quantity"): raw_text(i) for i in el.findall("item")}
        else:
            text = [raw_text(i) for i in el.findall("item")]
        out[el.get("name")] = {"kind": el.tag, "hash": digest(el.tag, text), "text": text}
    return out


def read_english():
    files = sorted(glob.glob(os.path.join(RES, "values", "strings*.xml")))
    return {os.path.basename(p): read_file(p) for p in files}


def save():
    english = read_english()
    with open(SNAPSHOT, "w", encoding="utf-8", newline="\n") as f:
        json.dump(english, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.write("\n")
    total = sum(len(v) for v in english.values())
    print("saved %d entries from %d files to %s" % (total, len(english), os.path.relpath(SNAPSHOT, ROOT)))


def show(text):
    if isinstance(text, (dict, list)):
        return json.dumps(text, ensure_ascii=False, sort_keys=True)
    return text


def changed(verbose):
    if not os.path.exists(SNAPSHOT):
        print("no snapshot yet; run without --changed first")
        sys.exit(2)
    with open(SNAPSHOT, encoding="utf-8") as f:
        old = json.load(f)
    english = read_english()
    old_any = {}
    for fname, entries in old.items():
        for name, e in entries.items():
            old_any[name] = e
    new_names = {name for entries in english.values() for name in entries}
    n_changed = n_new = n_removed = 0
    for fname in sorted(set(english) | set(old)):
        cur = english.get(fname, {})
        prev = old.get(fname, {})
        lines = []
        for name, e in cur.items():
            o = prev.get(name) or old_any.get(name)
            if o is None:
                n_new += 1
                lines.append("  new      " + name)
                if verbose:
                    lines.append("           now: " + show(e["text"]))
            elif o["hash"] != e["hash"]:
                n_changed += 1
                lines.append("  changed  " + name)
                if verbose:
                    lines.append("           was: " + show(o["text"]))
                    lines.append("           now: " + show(e["text"]))
        for name in prev:
            if name not in new_names:
                n_removed += 1
                lines.append("  removed  " + name)
        if lines:
            print(fname)
            print("\n".join(lines))
    print("%d changed, %d new, %d removed since the snapshot" % (n_changed, n_new, n_removed))
    sys.exit(1 if n_changed or n_new else 0)


def main():
    # A piped Windows console may not know every character of the English texts
    sys.stdout.reconfigure(errors="backslashreplace")
    args = sys.argv[1:]
    if any(a in ("-h", "--help") for a in args):
        print(__doc__)
        sys.exit(0)
    if "--changed" in args:
        changed("-v" in args or "--verbose" in args)
    elif args:
        print(__doc__)
        sys.exit(2)
    else:
        save()


if __name__ == "__main__":
    main()
