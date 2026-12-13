"""Overlay rebuilt application classes on the existing dependency bundle."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parents[1]
classes = root / "build/classes"
with ZipFile(root / "litellab.jar") as original, ZipFile(root / "build/litellab-uc.jar", "w", ZIP_DEFLATED) as output:
    for entry in original.infolist():
        name = entry.filename
        if name.startswith("liTeLLab/") or name == "META-INF/MANIFEST.MF":
            continue
        # The upstream fat JAR contains signatures belonging to its dependencies.
        if name.startswith("META-INF/") and name.upper().endswith((".SF", ".RSA", ".DSA", ".EC")):
            continue
        output.writestr(entry, original.read(name))
    output.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMain-Class: liTeLLab.LiTeLLab\n\n")
    for path in sorted(classes.rglob("*.class")):
        output.write(path, path.relative_to(classes).as_posix())
print("Built build/litellab-uc.jar (Java 17)")
