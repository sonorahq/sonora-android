"""Writes the translations in `i18n/` as Android resources. Gradle runs it before every build.

usage: tools/strings.py RES KOTLIN

RES takes a `strings.xml` for every locale and the list of languages the system offers for the app. A key
becomes a resource with underscores for its hyphens, a string or, where the message chooses by a number,
a plural. What a text is given goes in as strings, in the order it stands in the English one.

KOTLIN takes the resources by their keys, for the texts that the core names by key.
"""
import sys
from pathlib import Path

from fluent import SOURCE, Var, load

HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by tools/strings.py. -->\n'
ESCAPES = {"\\": "\\\\", "'": "\\'", '"': '\\"', "\n": "\\n", "&": "&amp;", "<": "&lt;", ">": "&gt;"}


def folder(locale):
    """The resource folder of a locale. Android still calls Indonesian by its old code."""
    language, _, region = locale.replace("id", "in").partition("-")
    return "values" if locale == SOURCE else f"values-{language}" + (f"-r{region}" if region else "")


def written(parts, args):
    """A text as a resource holds it, with the places it is filled in numbered by `args`."""
    text = ""
    for part in parts:
        if isinstance(part, Var):
            text += f"%{args.index(part.name) + 1}$s"
        else:
            text += "".join(ESCAPES.get(letter, letter) for letter in (part.replace("%", "%%") if args else part))
    # Android drops spaces at the ends and takes these signs at the start for references.
    if text != text.strip():
        return f'"{text}"'
    return f"\\{text}" if text.startswith(("@", "?")) else text


def resources(messages, english):
    """The strings.xml of a locale."""
    lines = []
    for key, message in messages.items():
        name, args = key.replace("-", "_"), english[key].args()
        if not english[key].count:
            lines.append(f'    <string name="{name}">{written(message.forms["other"], args)}</string>')
            continue
        lines.append(f'    <plurals name="{name}">')
        lines += (f'        <item quantity="{form}">{written(parts, args)}</item>' for form, parts in message.forms.items())
        lines.append("    </plurals>")
    return f"{HEAD}<resources>\n" + "\n".join(lines) + "\n</resources>\n"


def main(res, kotlin):
    found = load()
    english = found[SOURCE]
    for locale, messages in found.items():
        path = Path(res) / folder(locale) / "strings.xml"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(resources(messages, english), encoding="utf-8")

    path = Path(res) / "xml/locales_config.xml"
    path.parent.mkdir(parents=True, exist_ok=True)
    names = "\n".join(f'    <locale android:name="{locale}" />' for locale in found)
    schema = 'xmlns:android="http://schemas.android.com/apk/res/android"'
    path.write_text(f"{HEAD}<locale-config {schema}>\n{names}\n</locale-config>\n", encoding="utf-8")

    path = Path(kotlin) / "org/sonorahq/sonora/look/Keys.kt"
    path.parent.mkdir(parents=True, exist_ok=True)
    # A key of one word could be what a service calls something.
    plain = [key for key, message in english.items() if "-" in key and not message.count and not message.args()]
    entries = "\n".join(f'    "{key}" to R.string.{key.replace("-", "_")},' for key in plain)
    path.write_text(
        "package org.sonorahq.sonora.look\n\nimport org.sonorahq.sonora.R\n\n"
        "/** The texts that need nothing filled in, by their Fluent keys. */\n"
        f"internal val Keys: Map<String, Int> = mapOf(\n{entries}\n)\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: strings.py RES KOTLIN")
    main(*sys.argv[1:])
