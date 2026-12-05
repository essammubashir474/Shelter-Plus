#!/usr/bin/env python3
"""Turn the Shelter Plus artwork (design/assets, one folder above this repository) into app
resources. Run it again after the artwork changes:

    python scripts/import_art.py [--assets PATH]

Every SVG becomes a VectorDrawable through svg2vd.py: drawable/art_* (hub cards, mascot and
seasonal accessories, medals, page pictures, with dark-mode versions of the pictures in
drawable-night), the launcher, disguise, shortcut, Quick Settings tile and notification icons, and
the Android 7 versions of the disguise and shortcut icons in mipmap-anydpi. Only the Android 7
launcher icons (mipmap-*dpi/ic_launcher_egg*.png) are bitmaps, scaled down from the PNG exports
with Pillow. Adaptive icon XML files (mipmap-anydpi-v26 / -v31) are written by hand and only point
to the drawables made here.
"""
import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import svg2vd  # noqa: E402

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(REPO, "app", "src", "main", "res")

HUB_CARDS = ["apps", "automation", "dual", "files", "focus", "health", "help", "look", "modes", "network",
             "notifications", "quarantine", "settings", "stats", "update", "work_settings"]
ACHIEVEMENTS = ["collector", "courier", "deep_work", "first_focus", "first_freeze", "freezer", "ice_age",
                "limit", "quarantine", "shake", "shapeshifter", "wall"]
SEASONS = ["christmas_hat", "diwali_diya", "eid_crescent_stars", "lunar_new_year_lantern",
           "new_year_confetti", "nowruz_sprout", "ramadan_lantern"]
ILLUSTRATIONS = ["health_all_good", "health_problems", "update_available", "no_connection", "quarantine",
                 "two_accounts"]
TILES = ["freeze_all", "unfreeze_all", "lock", "panic", "screenshot_sync", "mode"]


def vectors():
    """(source svg, drawable name, convert() options)"""
    out = [
        ("01-app-icon/ic_launcher_background.svg", "ic_launcher_egg_background", {}),
        ("01-app-icon/ic_launcher_foreground.svg", "ic_launcher_egg_foreground", {}),
        ("01-app-icon/ic_launcher_monochrome.svg", "ic_launcher_egg_foreground_monochrome", {}),
        ("02-disguise-icon/ic_disguise_background.svg", "ic_disguise_background", {}),
        ("02-disguise-icon/ic_disguise_foreground.svg", "ic_disguise_calculator", {}),
        ("02-disguise-icon/ic_disguise_monochrome.svg", "ic_disguise_monochrome", {}),
        ("03-system-icons/ic_notification.svg", "ic_notification_white_24dp", {"color": "#FFFFFF"}),
        ("03-system-icons/ic_shortcut_background.svg", "ic_shortcut_background", {}),
        ("03-system-icons/ic_shortcut_freeze_foreground.svg", "ic_freeze_foreground", {}),
        ("03-system-icons/ic_shortcut_unfreeze_foreground.svg", "ic_shortcut_unfreeze_foreground", {}),
        ("03-system-icons/ic_shortcut_lock_foreground.svg", "ic_shortcut_lock_foreground", {}),
    ]
    out += [("03-system-icons/ic_tile_%s.svg" % t, "ic_tile_" + t, {"color": "#FFFFFF"}) for t in TILES]
    out += [("04-hub-cards/card_%s.svg" % c, "art_card_" + c, {"size": (56, 56)}) for c in HUB_CARDS]
    out += [("06-mascot/%s.svg" % f, "art_" + f, {"size": (144, 144)})
            for f in ("egg_closed", "egg_crack_1", "egg_crack_2", "egg_hatched")]
    out += [("06-mascot/season_%s.svg" % s, "art_season_" + s, {"size": (144, 144)}) for s in SEASONS]
    out += [("06-mascot/pip_think.svg", "art_pip_think", {"crop": 6, "width": 112})]
    for a in ACHIEVEMENTS:
        out.append(("08-achievements/ach_%s.svg" % a, "art_ach_" + a, {"size": (40, 40)}))
        out.append(("08-achievements/ach_%s_locked.svg" % a, "art_ach_%s_locked" % a, {"size": (40, 40)}))
    out += [("07-illustrations/%s.svg" % i, "art_" + i, {"crop": 6, "width": 240}) for i in ILLUSTRATIONS]
    return out


def compose(svg_texts, viewbox, before="", wrap=None):
    """One SVG made of the children of several, e.g. an adaptive icon's layers for Android 7."""
    ET.register_namespace("", "http://www.w3.org/2000/svg")
    body = []
    for text in svg_texts:
        root = ET.fromstring(text)
        for child in root:
            body.append(ET.tostring(child, encoding="unicode"))
    inner = "".join(body)
    if wrap:
        inner = '<g transform="%s">%s</g>' % (wrap, inner)
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%s">%s%s</svg>' % (viewbox, before, inner))


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(text)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--assets", default=os.path.join(os.path.dirname(REPO), "design", "assets"))
    a = ap.parse_args()
    read = lambda rel: open(os.path.join(a.assets, rel), encoding="utf-8").read()

    for src, name, opts in vectors():
        text = svg2vd.convert(read(src), comment="Shelter Plus artwork: design/assets/%s (scripts/import_art.py)" % src,
                              **opts)
        write(os.path.join(RES, "drawable", name + ".xml"), text)

    # Dark mode: the pale backdrop of the scenes (opacity 0.27) would glow grey on a dark page
    for i in ILLUSTRATIONS:
        src = "07-illustrations/%s.svg" % i
        text = svg2vd.convert(read(src), crop=6, width=240, opacity_map={0.27: 0.07},
                              comment="Shelter Plus artwork: design/assets/%s, dark mode (scripts/import_art.py)" % src)
        write(os.path.join(RES, "drawable-night", "art_" + i + ".xml"), text)

    # Android 7 has no adaptive icons: the layers drawn together, as before
    disguise = compose([read("02-disguise-icon/ic_disguise_background.svg"),
                        read("02-disguise-icon/ic_disguise_foreground.svg")], "0 0 108 108")
    write(os.path.join(RES, "mipmap-anydpi", "ic_disguise.xml"),
          svg2vd.convert(disguise, comment="The disguise icon for Android 7 (scripts/import_art.py)"))
    shortcut_bg = re.search(r'fill="(#[0-9A-Fa-f]{6})"', read("03-system-icons/ic_shortcut_background.svg")).group(1)
    for fg, names in (("freeze", ("ic_freeze", "ic_freeze_round")), ("unfreeze", ("ic_shortcut_unfreeze",)),
                      ("lock", ("ic_shortcut_lock",))):
        svg = compose([read("03-system-icons/ic_shortcut_%s_foreground.svg" % fg)], "16 16 76 76",
                      before='<circle cx="54" cy="54" r="36" fill="%s"/>' % shortcut_bg,
                      wrap="translate(54 54) scale(0.92) translate(-54 -54)")
        for n in names:
            write(os.path.join(RES, "mipmap-anydpi", n + ".xml"),
                  svg2vd.convert(svg, size=(48, 48), comment="Shortcut icon for Android 7 (scripts/import_art.py)"))

    # Legacy launcher bitmaps (Android 7): the full-bleed icon as a rounded square, and the
    # round export for the round icon
    from PIL import Image, ImageDraw
    full = Image.open(os.path.join(a.assets, "01-app-icon", "ic_launcher_full_512.png")).convert("RGBA")
    mask = Image.new("L", (2048, 2048), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 2047, 2047), radius=round(2048 * 0.23), fill=255)
    square = full.copy()
    square.putalpha(mask.resize(full.size, Image.LANCZOS))
    round_src = Image.open(os.path.join(a.assets, "01-app-icon", "ic_launcher_round_512.png")).convert("RGBA")
    for folder, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        inner = round(px * 46 / 48)
        off = (px - inner) // 2
        for n, src in (("ic_launcher_egg", square), ("ic_launcher_egg_round", round_src)):
            icon = Image.new("RGBA", (px, px), (0, 0, 0, 0))
            icon.alpha_composite(src.resize((inner, inner), Image.LANCZOS), (off, off))
            icon.save(os.path.join(RES, "mipmap-" + folder, n + ".png"), optimize=True)


if __name__ == "__main__":
    main()
