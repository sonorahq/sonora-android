"""Turns the desktop app's Lucide SVGs into Android vector drawables.

Android needs a few arrows and marks the desktop has no use for. Those come from Lucide itself, from a
folder with the same `lucide/` inside.

Every drawing keeps its own geometry; colours become opaque white, since Compose's Icon tints the
whole drawable. Circles, rectangles, lines and polylines are rewritten as path data, which is all a
vector drawable understands. The mask that parts a struck-out drawing from its slash becomes a clip path.
"""
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

NS = "{http://www.w3.org/2000/svg}"
WHITE = "#FFFFFFFF"
NONE = "#00000000"


def num(value, fallback=0.0):
    return float(value) if value not in (None, "") else fallback


def trim(value):
    text = f"{value:.4f}".rstrip("0").rstrip(".")
    return text if text else "0"


def ellipse_path(el):
    cx, cy = num(el.get("cx")), num(el.get("cy"))
    rx, ry = num(el.get("rx") or el.get("r")), num(el.get("ry") or el.get("r"))
    return (
        f"M{trim(cx - rx)},{trim(cy)}"
        f"a{trim(rx)},{trim(ry)} 0 1,0 {trim(rx * 2)},0"
        f"a{trim(rx)},{trim(ry)} 0 1,0 {trim(-rx * 2)},0z"
    )


def rect_path(el):
    x, y = num(el.get("x")), num(el.get("y"))
    w, h = num(el.get("width")), num(el.get("height"))
    rx = num(el.get("rx"), 0.0)
    ry = num(el.get("ry"), rx)
    rx, ry = min(rx, w / 2), min(ry or rx, h / 2)
    if rx <= 0 or ry <= 0:
        return f"M{trim(x)},{trim(y)}h{trim(w)}v{trim(h)}h{trim(-w)}z"
    return (
        f"M{trim(x + rx)},{trim(y)}"
        f"h{trim(w - rx * 2)}"
        f"a{trim(rx)},{trim(ry)} 0 0,1 {trim(rx)},{trim(ry)}"
        f"v{trim(h - ry * 2)}"
        f"a{trim(rx)},{trim(ry)} 0 0,1 {trim(-rx)},{trim(ry)}"
        f"h{trim(rx * 2 - w)}"
        f"a{trim(rx)},{trim(ry)} 0 0,1 {trim(-rx)},{trim(-ry)}"
        f"v{trim(ry * 2 - h)}"
        f"a{trim(rx)},{trim(ry)} 0 0,1 {trim(rx)},{trim(-ry)}z"
    )


def line_path(el):
    return (
        f"M{trim(num(el.get('x1')))},{trim(num(el.get('y1')))}"
        f"L{trim(num(el.get('x2')))},{trim(num(el.get('y2')))}"
    )


def points_path(el, close):
    pairs = re.findall(r"(-?[\d.]+)[ ,]+(-?[\d.]+)", el.get("points", ""))
    if not pairs:
        return None
    drawn = "M" + " L".join(f"{a},{b}" for a, b in pairs)
    return drawn + "z" if close else drawn


NUMBER = r"[-+]?(?:\d+\.?\d*|\.\d+)"
ARC = re.compile(rf"\s*,?\s*({NUMBER})\s*,?\s*({NUMBER})\s*,?\s*({NUMBER})\s*,?\s*([01])\s*,?\s*([01])\s*,?\s*({NUMBER})\s*,?\s*({NUMBER})")


def spaced(data):
    """Parts the two flags of every arc, since Android reads `00-.2` as one number."""
    def arcs(match):
        return match[1] + " ".join("{},{} {} {},{} {},{}".format(*arc) for arc in ARC.findall(match[2]))

    return re.sub(r"([Aa])([^A-Za-z]*)", arcs, data)


def data_of(el):
    tag = el.tag.replace(NS, "")
    if tag == "path":
        return spaced(el.get("d", ""))
    if tag in ("circle", "ellipse"):
        return ellipse_path(el)
    if tag == "rect":
        return rect_path(el)
    if tag == "line":
        return line_path(el)
    if tag == "polyline":
        return points_path(el, close=False)
    if tag == "polygon":
        return points_path(el, close=True)
    return None


def cut_path(mask):
    """The clip path of a mask that is a white rectangle with one black line across it.

    The line runs against the rectangle, so the nonzero rule leaves it out. Any other mask is refused.
    """
    shapes = list(mask)
    line = re.fullmatch(rf"M({NUMBER}) ({NUMBER})L({NUMBER}) ({NUMBER})", shapes[-1].get("d", "")) if shapes else None
    if [el.tag for el in shapes] != [f"{NS}rect", f"{NS}path"] or not line or shapes[1].get("stroke-linecap") != "round":
        raise SystemExit(f"mask {mask.get('id')}: only a rectangle with a round line across it can be converted")
    x1, y1, x2, y2 = map(float, line.groups())
    radius = num(shapes[1].get("stroke-width"), 1.0) / 2
    length = math.hypot(x2 - x1, y2 - y1)
    nx, ny = (y1 - y2) / length * radius, (x2 - x1) / length * radius
    arc = f"A{trim(radius)},{trim(radius)} 0 0,0"
    return (
        f"{rect_path(shapes[0])}"
        f"M{trim(x1 + nx)},{trim(y1 + ny)}L{trim(x2 + nx)},{trim(y2 + ny)}"
        f"{arc} {trim(x2 - nx)},{trim(y2 - ny)}"
        f"L{trim(x1 - nx)},{trim(y1 - ny)}"
        f"{arc} {trim(x1 + nx)},{trim(y1 + ny)}z"
    )


INHERITED = ("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin")


def draw(el, style, masks, indent="    "):
    """The lines of an element and everything in it, painted with what the groups around it set."""
    if el.tag == f"{NS}mask":
        return []
    style = style | {key: el.get(key) for key in INHERITED if el.get(key)}
    masked = re.fullmatch(r"url\(#(.+)\)", el.get("mask", ""))
    inner = indent + "    " if masked else indent
    lines = []
    data = data_of(el)
    if data:
        stroke = style.get("stroke", "none")
        fill = style.get("fill", "black" if stroke == "none" else "none")
        attrs = [
            f'android:pathData="{data.strip()}"',
            f'android:fillColor="{WHITE if fill != "none" else NONE}"',
        ]
        if stroke != "none":
            attrs.extend([
                f'android:strokeColor="{WHITE}"',
                f'android:strokeWidth="{style.get("stroke-width", "2")}"',
                f'android:strokeLineCap="{style.get("stroke-linecap", "butt")}"',
                f'android:strokeLineJoin="{style.get("stroke-linejoin", "miter")}"',
            ])
        lines.append(f"{inner}<path")
        lines.extend(f"{inner}    {attr}" for attr in attrs[:-1])
        lines.append(f"{inner}    {attrs[-1]} />")
    for child in el:
        lines.extend(draw(child, style, masks, inner))
    if masked and lines:
        clip = f'{inner}<clip-path android:pathData="{cut_path(masks[masked[1]])}" />'
        lines = [f"{indent}<group>", clip, *lines, f"{indent}</group>"]
    return lines


# Drawings that point the way the text runs, which Android turns round for a language read from the right.
MIRRORED = {"arrow-left", "arrow-right"}


def convert(source: Path, into: Path):
    root = ET.parse(source).getroot()
    # A drawing without a viewBox states its size instead, and taking 24 there would squeeze the
    # whole picture into a corner.
    fallback = f"0 0 {root.get('width') or 24} {root.get('height') or 24}"
    box = (root.get("viewBox") or fallback).split()
    width, height = box[2], box[3]
    if any(el.get("transform") for el in root.iter()):
        raise SystemExit(f"{source.name}: holds a transform, which this converter does not apply")
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Lucide, from the desktop app's assets/icons. Generated; do not edit by hand. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="24dp"',
        '    android:height="24dp"',
        f'    android:viewportWidth="{width}"',
        f'    android:viewportHeight="{height}"' + ("" if source.stem in MIRRORED else ">"),
    ]
    if source.stem in MIRRORED:
        lines.append('    android:autoMirrored="true">')
    drawn = draw(root, {}, {mask.get("id"): mask for mask in root.iter(f"{NS}mask")})
    if not drawn:
        raise SystemExit(f"{source}: nothing to draw")
    lines.extend(drawn)
    lines.append("</vector>")
    into.write_text("\n".join(lines) + "\n")


if __name__ == "__main__":
    packs = [Path(sys.argv[1]) / "lucide", Path(sys.argv[1]) / "common"]
    out = Path(sys.argv[2])
    for name in sys.argv[3:]:
        found = next((pack / f"{name}.svg" for pack in packs if (pack / f"{name}.svg").exists()), None)
        if found is None:
            raise SystemExit(f"no icon named {name}")
        target = out / ("ic_" + name.replace("-", "_") + ".xml")
        convert(found, target)
        print(f"{found.parent.name}/{name}.svg -> {target.name}")
