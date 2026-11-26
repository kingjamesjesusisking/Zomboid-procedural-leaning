"""Sanity checks for generated ext nodes: parseable, unique names, x_extends stays inside the mod."""
import sys, xml.dom.minidom
from pathlib import Path
d = Path(sys.argv[1])
files = sorted(d.glob("*.xml")); local = {f.name for f in files}; names = set()
for f in files:
    doc = xml.dom.minidom.parse(str(f))
    n = doc.getElementsByTagName("m_Name")[0].firstChild.data
    assert n not in names, f"duplicate node name {n}"; names.add(n)
    ext = doc.documentElement.getAttribute("x_extends")
    assert not ext or ext in local, f"{f.name}: x_extends {ext} not in mod"
print(f"{len(files)} nodes ok: parseable, unique names, all x_extends local")
