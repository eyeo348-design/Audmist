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

if errors:
    print("Architecture check failed:")
    print("\n".join(errors))
    sys.exit(1)
print("Architecture check passed")
