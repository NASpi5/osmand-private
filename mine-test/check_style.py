#!/usr/bin/env python3
"""Checks a map style the way OsmAnd's Java parser does before the app can use it.

RenderingRulesStorage stops at the first "$name" value that the same file does not define: a
renderingConstant anywhere in it (RendererRegistry reads those first), or a renderingAttribute or
renderingClass above it. A style that depends on another cannot use that one's attributes or
constants: they are merged in only after parsing. When the parse fails the app loads no map style,
and the map stays blank.

Usage: check_style.py file.render.xml ...
"""
import sys
import xml.etree.ElementTree as ET

DEFINES = {"renderingAttribute", "renderingClass"}


def check(path):
    defined = {e.get("name") for e in ET.parse(path).iter("renderingConstant") if e.get("name")}
    errors = []
    for _, element in ET.iterparse(path, events=("start",)):
        for key, value in element.attrib.items():
            if value.startswith("$") and value[1:] not in defined:
                errors.append(f"{path}: <{element.tag} {key}=\"{value}\">: '{value[1:]}' is not defined above it")
        if element.tag in DEFINES and element.get("name"):
            defined.add(element.get("name"))
    return errors


def main():
    errors = []
    for path in sys.argv[1:]:
        try:
            errors += check(path)
        except ET.ParseError as e:
            errors.append(f"{path}: {e}")
    for error in errors:
        print(error)
    if errors:
        sys.exit(1)
    print(f"{len(sys.argv) - 1} style(s) OK")


if __name__ == "__main__":
    main()
