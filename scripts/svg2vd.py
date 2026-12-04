#!/usr/bin/env python3
"""Convert a (simple) SVG file into an Android VectorDrawable.

Shelter Plus artwork is drawn as plain SVG: paths, rectangles, circles, ellipses, polygons and
lines, nested groups with translate / rotate / scale / matrix transforms, solid fills and round
strokes, opacity, and the odd linear gradient. Everything is flattened while converting: every
transform is applied to the coordinates (arcs become cubic curves first, so this stays exact),
so the VectorDrawable is a flat list of <path> elements with absolute M/L/Q/C/Z commands only,
which every Android version from 24 on draws the same way.

Usage:
    python scripts/svg2vd.py input.svg output.xml [options]

Options:
    --size W[xH]       android:width / android:height in dp (default: the SVG viewBox size)
    --tint VALUE       android:tint on the root, e.g. ?attr/colorControlNormal
    --color #RRGGBB    paint every fill and stroke with this colour (single-colour icons)
    --map #OLD=#NEW    replace a colour (may be repeated), e.g. for a night variant
    --alpha-scale F    multiply the opacity of everything by F
    --comment TEXT     a comment written at the top of the file
    --viewbox X,Y,W,H  show this part of the drawing instead of the SVG viewBox
    --crop MARGIN      show only what is drawn, plus MARGIN (in SVG units) all around
    --width DP         android:width in dp; the height follows the aspect ratio
    --opacity OLD=NEW  elements with opacity="OLD" get NEW instead (may be repeated)
"""
import argparse
import math
import re
import sys
import xml.etree.ElementTree as ET

SVG_NS = "{http://www.w3.org/2000/svg}"

# ---------------------------------------------------------------- affine transforms
# (a, b, c, d, e, f): x' = a*x + c*y + e, y' = b*x + d*y + f

IDENTITY = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def mul(m, n):
    """m * n: apply n first, then m."""
    a1, b1, c1, d1, e1, f1 = m
    a2, b2, c2, d2, e2, f2 = n
    return (a1 * a2 + c1 * b2, b1 * a2 + d1 * b2,
            a1 * c2 + c1 * d2, b1 * c2 + d1 * d2,
            a1 * e2 + c1 * f2 + e1, b1 * e2 + d1 * f2 + f1)


def apply(m, p):
    a, b, c, d, e, f = m
    x, y = p
    return (a * x + c * y + e, b * x + d * y + f)


def translate(tx, ty=0.0):
    return (1.0, 0.0, 0.0, 1.0, tx, ty)


def scale(sx, sy=None):
    return (sx, 0.0, 0.0, sx if sy is None else sy, 0.0, 0.0)


def rotate(deg, cx=0.0, cy=0.0):
    r = math.radians(deg)
    co, si = math.cos(r), math.sin(r)
    m = (co, si, -si, co, 0.0, 0.0)
    if cx or cy:
        m = mul(translate(cx, cy), mul(m, translate(-cx, -cy)))
    return m


def parse_transform(text):
    m = IDENTITY
    if not text:
        return m
    for name, args in re.findall(r"([a-zA-Z]+)\s*\(([^)]*)\)", text):
        v = [float(x) for x in re.findall(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?", args)]
        if name == "matrix":
            t = tuple(v[:6])
        elif name == "translate":
            t = translate(v[0], v[1] if len(v) > 1 else 0.0)
        elif name == "scale":
            t = scale(v[0], v[1] if len(v) > 1 else None)
        elif name == "rotate":
            t = rotate(v[0], v[1], v[2]) if len(v) >= 3 else rotate(v[0])
        elif name == "skewX":
            t = (1.0, 0.0, math.tan(math.radians(v[0])), 1.0, 0.0, 0.0)
        elif name == "skewY":
            t = (1.0, math.tan(math.radians(v[0])), 0.0, 1.0, 0.0, 0.0)
        else:
            raise ValueError("unknown transform " + name)
        m = mul(m, t)
    return m


def scale_factor(m):
    a, b, c, d, _, _ = m
    return math.sqrt(abs(a * d - b * c))

# ---------------------------------------------------------------- path data
# A path is a list of subpaths; a subpath is a list of segments:
#   ("M", p) ("L", p) ("Q", c, p) ("C", c1, c2, p) ("Z",)


class Scanner:
    NUM = re.compile(r"\s*,?\s*([-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?)")
    FLAG = re.compile(r"\s*,?\s*([01])")
    CMD = re.compile(r"\s*([MmLlHhVvCcSsQqTtAaZz])")

    def __init__(self, text):
        self.s = text
        self.i = 0

    def done(self):
        return self.s[self.i:].strip(" \t\r\n,") == ""

    def command(self):
        m = self.CMD.match(self.s, self.i)
        if not m:
            return None
        self.i = m.end()
        return m.group(1)

    def has_number(self):
        return self.NUM.match(self.s, self.i) is not None

    def number(self):
        m = self.NUM.match(self.s, self.i)
        if not m:
            raise ValueError("number expected at %d in %r" % (self.i, self.s[:80]))
        self.i = m.end()
        return float(m.group(1))

    def flag(self):
        m = self.FLAG.match(self.s, self.i)
        if not m:
            raise ValueError("flag expected at %d" % self.i)
        self.i = m.end()
        return m.group(1) == "1"


def arc_to_cubics(p1, rx, ry, phi_deg, large, sweep, p2):
    x1, y1 = p1
    x2, y2 = p2
    if (x1, y1) == (x2, y2):
        return []
    if rx == 0 or ry == 0:
        return [("L", p2)]
    rx, ry = abs(rx), abs(ry)
    phi = math.radians(phi_deg)
    co, si = math.cos(phi), math.sin(phi)
    dx2, dy2 = (x1 - x2) / 2.0, (y1 - y2) / 2.0
    x1p = co * dx2 + si * dy2
    y1p = -si * dx2 + co * dy2
    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1:
        rx *= math.sqrt(lam)
        ry *= math.sqrt(lam)
    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = math.sqrt(max(0.0, num / den)) if den else 0.0
    if large == sweep:
        coef = -coef
    cxp = coef * rx * y1p / ry
    cyp = -coef * ry * x1p / rx
    cx = co * cxp - si * cyp + (x1 + x2) / 2.0
    cy = si * cxp + co * cyp + (y1 + y2) / 2.0

    def angle(u, v):
        return math.atan2(u[0] * v[1] - u[1] * v[0], u[0] * v[0] + u[1] * v[1])

    u = ((x1p - cxp) / rx, (y1p - cyp) / ry)
    v = ((-x1p - cxp) / rx, (-y1p - cyp) / ry)
    theta1 = angle((1.0, 0.0), u)
    dtheta = angle(u, v)
    if not sweep and dtheta > 0:
        dtheta -= 2 * math.pi
    elif sweep and dtheta < 0:
        dtheta += 2 * math.pi
    n = max(1, int(math.ceil(abs(dtheta) / (math.pi / 2) - 1e-9)))
    delta = dtheta / n
    t = 4.0 / 3.0 * math.tan(delta / 4.0)

    def pt(ux, uy):
        return (cx + rx * ux * co - ry * uy * si, cy + rx * ux * si + ry * uy * co)

    out = []
    for k in range(n):
        a1 = theta1 + k * delta
        a2 = a1 + delta
        c1 = pt(math.cos(a1) - t * math.sin(a1), math.sin(a1) + t * math.cos(a1))
        c2 = pt(math.cos(a2) + t * math.sin(a2), math.sin(a2) - t * math.cos(a2))
        end = p2 if k == n - 1 else pt(math.cos(a2), math.sin(a2))
        out.append(("C", c1, c2, end))
    return out


def parse_path(d):
    sc = Scanner(d)
    subpaths = []
    cur = None
    pos = (0.0, 0.0)
    start = (0.0, 0.0)
    last_ctrl = None  # (kind, point) of the previous curve, for S and T
    cmd = None
    while not sc.done():
        c = sc.command()
        if c is None:
            if cmd is None:
                raise ValueError("path must start with a command: %r" % d[:40])
            c = cmd
            if c in "Mm":  # implicit lineto after moveto
                c = "L" if c == "M" else "l"
        elif c in "Zz":
            pass
        cmd = c
        rel = c.islower()
        C = c.upper()
        if C == "Z":
            if cur is not None:
                cur.append(("Z",))
            pos = start
            last_ctrl = None
            cur_closed = True
            # a new segment after Z starts a new subpath at the same point
            cur = None
            if not sc.done() and not sc.CMD.match(sc.s, sc.i):
                raise ValueError("numbers after Z")
            continue

        def P():
            x = sc.number()
            y = sc.number()
            return (pos[0] + x, pos[1] + y) if rel else (x, y)

        if C == "M":
            p = P()
            cur = [("M", p)]
            subpaths.append(cur)
            pos = start = p
            last_ctrl = None
            continue
        if cur is None:
            cur = [("M", pos)]
            subpaths.append(cur)
            start = pos
        if C == "L":
            p = P()
            cur.append(("L", p))
            pos = p
            last_ctrl = None
        elif C == "H":
            x = sc.number()
            p = (pos[0] + x if rel else x, pos[1])
            cur.append(("L", p))
            pos = p
            last_ctrl = None
        elif C == "V":
            y = sc.number()
            p = (pos[0], pos[1] + y if rel else y)
            cur.append(("L", p))
            pos = p
            last_ctrl = None
        elif C == "C":
            c1 = P(); c2 = P(); p = P()
            cur.append(("C", c1, c2, p))
            pos = p
            last_ctrl = ("C", c2)
        elif C == "S":
            c1 = (2 * pos[0] - last_ctrl[1][0], 2 * pos[1] - last_ctrl[1][1]) if last_ctrl and last_ctrl[0] == "C" else pos
            c2 = P(); p = P()
            cur.append(("C", c1, c2, p))
            pos = p
            last_ctrl = ("C", c2)
        elif C == "Q":
            c1 = P(); p = P()
            cur.append(("Q", c1, p))
            pos = p
            last_ctrl = ("Q", c1)
        elif C == "T":
            c1 = (2 * pos[0] - last_ctrl[1][0], 2 * pos[1] - last_ctrl[1][1]) if last_ctrl and last_ctrl[0] == "Q" else pos
            p = P()
            cur.append(("Q", c1, p))
            pos = p
            last_ctrl = ("Q", c1)
        elif C == "A":
            rx = sc.number(); ry = sc.number(); rot = sc.number()
            large = sc.flag(); sweep = sc.flag()
            p = P()
            cur.extend(arc_to_cubics(pos, rx, ry, rot, large, sweep, p))
            pos = p
            last_ctrl = None
    return subpaths


K = 0.5522847498307936  # cubic approximation of a quarter circle


def ellipse_path(cx, cy, rx, ry):
    kx, ky = rx * K, ry * K
    return [[("M", (cx + rx, cy)),
             ("C", (cx + rx, cy + ky), (cx + kx, cy + ry), (cx, cy + ry)),
             ("C", (cx - kx, cy + ry), (cx - rx, cy + ky), (cx - rx, cy)),
             ("C", (cx - rx, cy - ky), (cx - kx, cy - ry), (cx, cy - ry)),
             ("C", (cx + kx, cy - ry), (cx + rx, cy - ky), (cx + rx, cy)),
             ("Z",)]]


def rect_path(x, y, w, h, rx, ry):
    if w <= 0 or h <= 0:
        return []
    if rx is None and ry is None:
        rx = ry = 0.0
    elif rx is None:
        rx = ry
    elif ry is None:
        ry = rx
    rx = min(max(rx, 0.0), w / 2.0)
    ry = min(max(ry, 0.0), h / 2.0)
    if rx == 0 or ry == 0:
        return [[("M", (x, y)), ("L", (x + w, y)), ("L", (x + w, y + h)), ("L", (x, y + h)), ("Z",)]]
    kx, ky = rx * K, ry * K
    r, b = x + w, y + h
    return [[("M", (x + rx, y)),
             ("L", (r - rx, y)),
             ("C", (r - rx + kx, y), (r, y + ry - ky), (r, y + ry)),
             ("L", (r, b - ry)),
             ("C", (r, b - ry + ky), (r - rx + kx, b), (r - rx, b)),
             ("L", (x + rx, b)),
             ("C", (x + rx - kx, b), (x, b - ry + ky), (x, b - ry)),
             ("L", (x, y + ry)),
             ("C", (x, y + ry - ky), (x + rx - kx, y), (x + rx, y)),
             ("Z",)]]


def points_path(text, close):
    v = [float(x) for x in re.findall(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?", text or "")]
    pts = list(zip(v[0::2], v[1::2]))
    if not pts:
        return []
    sp = [("M", pts[0])] + [("L", p) for p in pts[1:]]
    if close:
        sp.append(("Z",))
    return [sp]


def transform_path(subpaths, m):
    out = []
    for sp in subpaths:
        out.append([(seg[0],) + tuple(apply(m, p) for p in seg[1:]) for seg in sp])
    return out


def bbox(subpaths):
    xs, ys = [], []
    for sp in subpaths:
        for seg in sp:
            for p in seg[1:]:
                xs.append(p[0]); ys.append(p[1])
    if not xs:
        return (0, 0, 0, 0)
    return (min(xs), min(ys), max(xs), max(ys))


def fmt(v):
    s = "%.3f" % v
    s = s.rstrip("0").rstrip(".")
    if s in ("-0", ""):
        s = "0"
    return s


def path_data(subpaths):
    parts = []
    for sp in subpaths:
        for seg in sp:
            if seg[0] == "Z":
                parts.append("Z")
            else:
                parts.append(seg[0] + " ".join(fmt(p[0]) + "," + fmt(p[1]) for p in seg[1:]))
    return "".join(parts)

# ---------------------------------------------------------------- style

NAMED = {"black": "#000000", "white": "#FFFFFF", "red": "#FF0000", "green": "#008000", "blue": "#0000FF",
         "transparent": "none"}


def norm_color(c):
    if c is None:
        return None
    c = c.strip()
    c = NAMED.get(c.lower(), c)
    if c == "none" or c.startswith("url("):
        return c
    if re.fullmatch(r"#[0-9a-fA-F]{3}", c):
        c = "#" + "".join(ch * 2 for ch in c[1:])
    if not re.fullmatch(r"#[0-9a-fA-F]{6}", c):
        m = re.fullmatch(r"rgb\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)", c)
        if not m:
            raise ValueError("unsupported colour " + c)
        c = "#%02X%02X%02X" % tuple(int(x) for x in m.groups())
    return c.upper()


INHERITED = ("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit",
             "fill-rule", "fill-opacity", "stroke-opacity")


def element_style(el):
    st = {}
    for k in INHERITED + ("opacity",):
        if k in el.attrib:
            st[k] = el.attrib[k]
    if "style" in el.attrib:
        for decl in el.attrib["style"].split(";"):
            if ":" in decl:
                k, v = decl.split(":", 1)
                st[k.strip()] = v.strip()
    return st

# ---------------------------------------------------------------- conversion


class Converter:
    def __init__(self, color=None, color_map=None, alpha_scale=1.0, opacity_map=None):
        self.color = norm_color(color) if color else None
        self.color_map = {norm_color(k): norm_color(v) for k, v in (color_map or {}).items()}
        self.alpha_scale = alpha_scale
        self.opacity_map = {float(k): float(v) for k, v in (opacity_map or {}).items()}
        self.gradients = {}
        self.paths = []  # xml snippets
        self.extent = None  # (x0, y0, x1, y1) of everything drawn, strokes included

    def grow(self, box, pad):
        x0, y0, x1, y1 = box[0] - pad, box[1] - pad, box[2] + pad, box[3] + pad
        if self.extent is None:
            self.extent = (x0, y0, x1, y1)
        else:
            e = self.extent
            self.extent = (min(e[0], x0), min(e[1], y0), max(e[2], x1), max(e[3], y1))

    def map_color(self, c):
        if self.color:
            return self.color
        return self.color_map.get(c, c)

    def collect_gradients(self, root):
        for el in root.iter():
            tag = el.tag.replace(SVG_NS, "")
            if tag == "linearGradient":
                stops = []
                for s in el:
                    if s.tag.replace(SVG_NS, "") != "stop":
                        continue
                    st = element_style(s)
                    st.update({k: v for k, v in s.attrib.items()})
                    off = st.get("offset", "0")
                    off = float(off[:-1]) / 100.0 if off.endswith("%") else float(off)
                    stops.append((off, norm_color(st.get("stop-color", "#000000")),
                                  float(st.get("stop-opacity", "1"))))
                self.gradients[el.attrib.get("id")] = {
                    "units": el.attrib.get("gradientUnits", "objectBoundingBox"),
                    "x1": el.attrib.get("x1", "0%"), "y1": el.attrib.get("y1", "0%"),
                    "x2": el.attrib.get("x2", "100%"), "y2": el.attrib.get("y2", "0%"),
                    "transform": parse_transform(el.attrib.get("gradientTransform")),
                    "stops": stops,
                }

    def walk(self, el, ctm, style, opacity):
        tag = el.tag.replace(SVG_NS, "")
        if tag in ("defs", "linearGradient", "radialGradient", "title", "desc", "metadata", "clipPath", "mask"):
            return
        own = element_style(el)
        st = dict(style)
        for k in INHERITED:
            if k in own:
                st[k] = own[k]
        own_op = float(own.get("opacity", "1"))
        op = opacity * self.opacity_map.get(own_op, own_op)
        m = mul(ctm, parse_transform(el.attrib.get("transform")))
        if tag in ("svg", "g"):
            for child in el:
                self.walk(child, m, st, op)
            return
        f = lambda k, d=0.0: float(el.attrib.get(k, d))
        if tag == "path":
            geo = parse_path(el.attrib.get("d", ""))
        elif tag == "rect":
            geo = rect_path(f("x"), f("y"), f("width"), f("height"),
                            float(el.attrib["rx"]) if "rx" in el.attrib else None,
                            float(el.attrib["ry"]) if "ry" in el.attrib else None)
        elif tag == "circle":
            geo = ellipse_path(f("cx"), f("cy"), f("r"), f("r"))
        elif tag == "ellipse":
            geo = ellipse_path(f("cx"), f("cy"), f("rx"), f("ry"))
        elif tag == "line":
            geo = [[("M", (f("x1"), f("y1"))), ("L", (f("x2"), f("y2")))]]
        elif tag == "polygon":
            geo = points_path(el.attrib.get("points"), True)
        elif tag == "polyline":
            geo = points_path(el.attrib.get("points"), False)
        else:
            raise ValueError("unsupported element <%s>" % tag)
        if not geo:
            return
        self.emit(geo, m, st, op, tag)

    def emit(self, geo, m, st, op, tag):
        fill = norm_color(st.get("fill", "#000000"))
        stroke = norm_color(st.get("stroke", "none"))
        if tag in ("line", "polyline"):
            fill = "none"
        sw = float(st.get("stroke-width", "1")) * scale_factor(m)
        world = transform_path(geo, m)
        attrs = [("android:pathData", path_data(world))]
        children = ""
        fill_alpha = op * float(st.get("fill-opacity", "1")) * self.alpha_scale
        stroke_alpha = op * float(st.get("stroke-opacity", "1")) * self.alpha_scale
        has_fill = fill != "none" and fill_alpha > 0
        has_stroke = stroke != "none" and stroke_alpha > 0 and sw > 0
        if not has_fill and not has_stroke:
            return
        self.grow(bbox(world), sw / 2.0 if has_stroke else 0.0)
        if has_fill:
            if fill.startswith("url("):
                if self.color:
                    attrs.append(("android:fillColor", self.color))
                else:
                    children = self.gradient_xml(fill[5:-1].strip(), geo, m)
            else:
                attrs.append(("android:fillColor", self.map_color(fill)))
            if abs(fill_alpha - 1) > 1e-6:
                attrs.append(("android:fillAlpha", fmt(fill_alpha)))
            if st.get("fill-rule") == "evenodd":
                attrs.append(("android:fillType", "evenOdd"))
        if has_stroke:
            if stroke.startswith("url("):
                raise ValueError("gradient strokes are not supported")
            attrs.append(("android:strokeColor", self.map_color(stroke)))
            attrs.append(("android:strokeWidth", fmt(sw)))
            if abs(stroke_alpha - 1) > 1e-6:
                attrs.append(("android:strokeAlpha", fmt(stroke_alpha)))
            cap = st.get("stroke-linecap", "butt")
            join = st.get("stroke-linejoin", "miter")
            if cap != "butt":
                attrs.append(("android:strokeLineCap", cap))
            if join != "miter":
                attrs.append(("android:strokeLineJoin", join))
            ml = float(st.get("stroke-miterlimit", "4"))
            if join == "miter" and ml != 4:
                attrs.append(("android:strokeMiterLimit", fmt(ml)))
        a = "\n        ".join('%s="%s"' % kv for kv in attrs)
        if children:
            self.paths.append("    <path\n        %s>\n%s\n    </path>" % (a, children))
        else:
            self.paths.append("    <path\n        %s />" % a)

    def gradient_xml(self, gid, geo, m):
        g = self.gradients.get(gid.lstrip("#"))
        if g is None:
            raise ValueError("unknown gradient " + gid)

        def val(s, lo, size):
            s = s.strip()
            if s.endswith("%"):
                frac = float(s[:-1]) / 100.0
            else:
                frac = float(s)
                if g["units"] == "userSpaceOnUse":
                    return frac
            return lo + frac * size if g["units"] == "objectBoundingBox" else frac

        if g["units"] == "objectBoundingBox":
            x0, y0, x1, y1 = bbox(geo)
            w, h = x1 - x0, y1 - y0
            p1 = (val(g["x1"], x0, w), val(g["y1"], y0, h))
            p2 = (val(g["x2"], x0, w), val(g["y2"], y0, h))
        else:
            p1 = (val(g["x1"], 0, 1), val(g["y1"], 0, 1))
            p2 = (val(g["x2"], 0, 1), val(g["y2"], 0, 1))
        gm = mul(m, g["transform"])
        p1, p2 = apply(gm, p1), apply(gm, p2)
        items = []
        for off, col, a in g["stops"]:
            col = self.map_color(col)
            argb = "#%02X%s" % (int(round(a * 255)), col[1:])
            items.append('                <item android:offset="%s" android:color="%s" />' % (fmt(off), argb))
        return ('        <aapt:attr name="android:fillColor">\n'
                '            <gradient\n'
                '                android:type="linear"\n'
                '                android:startX="%s"\n                android:startY="%s"\n'
                '                android:endX="%s"\n                android:endY="%s">\n'
                '%s\n'
                '            </gradient>\n'
                '        </aapt:attr>') % (fmt(p1[0]), fmt(p1[1]), fmt(p2[0]), fmt(p2[1]), "\n".join(items))


def convert(svg_text, size=None, tint=None, color=None, color_map=None, alpha_scale=1.0, comment=None,
            viewbox=None, crop=None, width=None, opacity_map=None):
    """viewbox: (x, y, w, h) to show instead of the SVG's own viewBox.
    crop: a margin; the viewport becomes the drawn extent plus this margin (overrides viewbox).
    width: android:width in dp, the height follows the viewport's aspect ratio (overrides size).
    opacity_map: {old: new} for elements whose own opacity attribute is exactly old."""
    root = ET.fromstring(svg_text)
    vb = root.attrib.get("viewBox")
    if vb:
        vx, vy, vw, vh = [float(v) for v in re.split(r"[\s,]+", vb.strip())]
    else:
        vx, vy = 0.0, 0.0
        vw = float(re.sub(r"[a-z]+$", "", root.attrib["width"]))
        vh = float(re.sub(r"[a-z]+$", "", root.attrib["height"]))
    if viewbox:
        vx, vy, vw, vh = viewbox
    if crop is not None:
        probe = Converter(color=color, color_map=color_map, alpha_scale=alpha_scale, opacity_map=opacity_map)
        probe.collect_gradients(root)
        for child in root:
            probe.walk(child, IDENTITY, {}, 1.0)
        x0, y0, x1, y1 = probe.extent
        vx, vy = math.floor(x0 - crop), math.floor(y0 - crop)
        vw, vh = math.ceil(x1 + crop) - vx, math.ceil(y1 + crop) - vy
    conv = Converter(color=color, color_map=color_map, alpha_scale=alpha_scale, opacity_map=opacity_map)
    conv.collect_gradients(root)
    base = translate(-vx, -vy)
    for child in root:
        conv.walk(child, base, {}, 1.0)
    w, h = size if size else (vw, vh)
    if width:
        w, h = width, width * vh / vw
    uses_aapt = any("aapt:attr" in p for p in conv.paths)
    head = ['<?xml version="1.0" encoding="utf-8"?>']
    if comment:
        head.append("<!-- %s -->" % comment.replace("--", "-"))
    ns = 'xmlns:android="http://schemas.android.com/apk/res/android"'
    if uses_aapt:
        ns += '\n    xmlns:aapt="http://schemas.android.com/aapt"'
    root_attrs = ['android:width="%sdp"' % fmt(w), 'android:height="%sdp"' % fmt(h),
                  'android:viewportWidth="%s"' % fmt(vw), 'android:viewportHeight="%s"' % fmt(vh)]
    if tint:
        root_attrs.append('android:tint="%s"' % tint)
    head.append("<vector %s\n    %s>" % (ns, "\n    ".join(root_attrs)))
    return "\n".join(head) + "\n" + "\n".join(conv.paths) + "\n</vector>\n"


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input")
    ap.add_argument("output")
    ap.add_argument("--size")
    ap.add_argument("--tint")
    ap.add_argument("--color")
    ap.add_argument("--map", action="append", default=[])
    ap.add_argument("--alpha-scale", type=float, default=1.0)
    ap.add_argument("--comment")
    ap.add_argument("--viewbox", help="x,y,w,h to show instead of the SVG viewBox")
    ap.add_argument("--crop", type=float, help="crop to the drawing plus this margin")
    ap.add_argument("--width", type=float, help="width in dp; the height follows the aspect ratio")
    ap.add_argument("--opacity", action="append", default=[], help="OLD=NEW for an element opacity")
    a = ap.parse_args(argv)
    size = None
    if a.size:
        parts = a.size.lower().split("x")
        size = (float(parts[0]), float(parts[1] if len(parts) > 1 else parts[0]))
    cmap = dict(m.split("=", 1) for m in a.map)
    omap = dict(m.split("=", 1) for m in a.opacity)
    vbox = tuple(float(v) for v in re.split(r"[\s,]+", a.viewbox.strip())) if a.viewbox else None
    with open(a.input, encoding="utf-8") as fh:
        text = fh.read()
    out = convert(text, size=size, tint=a.tint, color=a.color, color_map=cmap, alpha_scale=a.alpha_scale,
                  comment=a.comment, viewbox=vbox, crop=a.crop, width=a.width, opacity_map=omap)
    with open(a.output, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(out)


if __name__ == "__main__":
    sys.exit(main())
