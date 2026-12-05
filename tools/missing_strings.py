"""List the English strings a translation still lacks.

Usage: python -I tools/missing_strings.py <locale> [strings_x.xml ...]
  <locale> is the folder suffix, for example ar, pt-rBR, zh-rCN.
  With no file names, every values/strings*.xml is checked.

For each English file it prints the translatable names (string, plurals, string-array) that
are in neither values-<locale>/<same file> nor any other values-<locale>/strings*.xml file,
and the names in values-<locale>/<same file> that English does not have. Run it from the
repository root. Exit code 1 if anything is missing or extra.
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET

RES = os.path.join("app", "src", "main", "res")
KINDS = ("string", "plurals", "string-array")


def names(path):
    if not os.path.exists(path):
        return []
    out = []
    for e in ET.parse(path).getroot():
        if e.tag in KINDS and e.get("translatable") != "false":
            out.append(e.get("name"))
    return out


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    locale = sys.argv[1]
    files = sys.argv[2:] or sorted(os.path.basename(p) for p in glob.glob(os.path.join(RES, "values", "strings*.xml")))
    have_all = set()
    for p in glob.glob(os.path.join(RES, "values-" + locale, "strings*.xml")):
        have_all |= set(names(p))
    bad = False
    total = 0
    for f in files:
        en = names(os.path.join(RES, "values", f))
        tr = names(os.path.join(RES, "values-" + locale, f))
        missing = [n for n in en if n not in have_all]
        extra = [n for n in tr if n not in set(en)]
        total += len(missing)
        if missing or extra:
            bad = True
            print("%s: %d missing, %d extra" % (f, len(missing), len(extra)))
            for n in missing:
                print("  missing " + n)
            for n in extra:
                print("  extra " + n)
    print("values-%s: %d missing in total" % (locale, total))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
