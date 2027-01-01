#!/usr/bin/env python3
"""Fails the build when a module depends on something it must not."""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent

# module -> modules it may depend on
ALLOWED = {
    "core": set(),
    "audio": {"core"},
    "ui": {"core"},
    "app": {"core", "audio", "ui"},
}

errors = []

settings = (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
for module in re.findall(r'":([\w-]+)"', settings):
    if module not in ALLOWED:
        errors.append(f"settings.gradle.kts: module '{module}' has no rule in this script")

for module, allowed in ALLOWED.items():
    build = ROOT / module / "build.gradle.kts"
    for dep in re.findall(r'project\(\s*":([\w-]+)"\s*\)', build.read_text(encoding="utf-8")):
        if dep not in allowed:
            errors.append(f"{module}/build.gradle.kts: must not depend on ':{dep}'")

    forbidden = {f"com.audmist.{m}" for m in ALLOWED if m != module and m not in allowed}
    if module == "core":
        forbidden |= {"android", "androidx"}

    for source in (ROOT / module / "src").rglob("*"):
        if source.suffix not in {".kt", ".java"}:
            continue
        for number, line in enumerate(source.read_text(encoding="utf-8").splitlines(), 1):
            match = re.match(r"\s*import\s+([\w.]+)", line)
            if match and any(match[1] == p or match[1].startswith(p + ".") for p in forbidden):
                errors.append(f"{source.relative_to(ROOT)}:{number}: forbidden import {match[1]}")

# Raw bytes stay inside the codec package; everything else passes samples
RAW = re.compile(r"\b(ByteArray|ByteBuffer)\b")
CODEC = ROOT / "audio/src/main/kotlin/com/audmist/audio/codec"
PUBLIC_TOP_LEVEL = re.compile(
    r"^(public\s+)?((data|sealed|abstract|open|inline|suspend|const|enum|value|fun)\s+)*"
    r"(class|interface|object|fun|val|var|typealias)\b"
)

for module in ALLOWED:
    for source in (ROOT / module / "src/main").rglob("*"):
        if source.suffix not in {".kt", ".java"}:
            continue
        in_codec = CODEC in source.parents
        for number, line in enumerate(source.read_text(encoding="utf-8").splitlines(), 1):
            where = f"{source.relative_to(ROOT)}:{number}"
            code = line.split("//")[0]
            if in_codec and PUBLIC_TOP_LEVEL.match(code):
                errors.append(f"{where}: codec declarations must be internal or private")
            if not in_codec and RAW.search(code):
                errors.append(f"{where}: raw bytes are only allowed in audio/codec")

# The user's files are only ever read: no way to open one for writing. An export
# will write new files, and gets its own exception here when it comes
OPENS_A_DOCUMENT = re.compile(r"\b(openFileDescriptor|openAssetFileDescriptor|openTypedAssetFileDescriptor)\s*\(")
READ_ONLY = re.compile(r',\s*"r"\s*\)')
WRITES_A_DOCUMENT = re.compile(r"\b(openOutputStream|deleteDocument|renameDocument)\s*\(")

for module in ALLOWED:
    for source in (ROOT / module / "src/main").rglob("*"):
        if source.suffix not in {".kt", ".java"}:
            continue
        for number, line in enumerate(source.read_text(encoding="utf-8").splitlines(), 1):
            where = f"{source.relative_to(ROOT)}:{number}"
            code = line.split("//")[0]
            if OPENS_A_DOCUMENT.search(code) and not READ_ONLY.search(code):
                errors.append(f'{where}: a user file is opened only with "r"')
            if WRITES_A_DOCUMENT.search(code):
                errors.append(f"{where}: user files are never written, deleted or renamed")

# The edits are not saved yet and live in the main screen: no change of the
# phone may start it again
KEPT_THROUGH = {
    "orientation", "screenSize", "screenLayout", "smallestScreenSize", "density", "fontScale",
    "fontWeightAdjustment", "uiMode", "colorMode", "locale", "layoutDirection", "keyboard",
    "keyboardHidden", "navigation", "touchscreen", "mcc", "mnc", "grammaticalGender",
}
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
declared = re.search(r'android:name="\.MainActivity"\s+android:configChanges="([^"]*)"', manifest)
missing = KEPT_THROUGH - set(declared[1].split("|") if declared else [])
if missing:
    errors.append(f"AndroidManifest.xml: MainActivity configChanges lacks {', '.join(sorted(missing))}")

# One colour system: a colour is named in Palette.kt and used by its name
COLOR = re.compile(r"Color\.(rgb|argb|parseColor|hsv|HSVToColor|(?!TRANSPARENT)[A-Z]{3,})|0x[0-9A-Fa-f]{8}\b")
for module in ("app", "ui"):
    for source in (ROOT / module / "src/main").rglob("*.kt"):
        if source.name == "Palette.kt":
            continue
        for number, line in enumerate(source.read_text(encoding="utf-8").splitlines(), 1):
            if COLOR.search(line.split("//")[0]):
                errors.append(f"{source.relative_to(ROOT)}:{number}: colours come from Palette")

# One scale of text: a size is named in Type.kt. TransportIcon draws on its own
# grid, where a number is part of a picture
SIZE = re.compile(r"textSize\s*=\s*\d|TextTypeUniformWithConfiguration\(\s*\d")
for module in ("app", "ui"):
    for source in (ROOT / module / "src/main").rglob("*.kt"):
        if source.name in ("Type.kt", "TransportIcon.kt"):
            continue
        for number, line in enumerate(source.read_text(encoding="utf-8").splitlines(), 1):
            if SIZE.search(line.split("//")[0]):
                errors.append(f"{source.relative_to(ROOT)}:{number}: text sizes come from Type")

# The system's widgets read theirs from XML: no colour there that Palette lacks
palette = (ROOT / "ui/src/main/kotlin/com/audmist/ui/Palette.kt").read_text(encoding="utf-8").upper()
xml = (ROOT / "app/src/main/res/values/colors.xml").read_text(encoding="utf-8")
for name, value in re.findall(r'<color name="([^"]+)">#([0-9A-Fa-f]{6})</color>', xml):
    if f"0XFF{value.upper()}" not in palette:
        errors.append(f"colors.xml: {name} is not a colour of Palette")

if errors:
    print("Architecture check failed:")
    print("\n".join(errors))
    sys.exit(1)
print("Architecture check passed")
