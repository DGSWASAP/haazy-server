#!/usr/bin/env python3
"""Stage exactly one executable JAR, rejecting accidentally packaged env files."""
from pathlib import Path
import shutil
import sys
import zipfile


def stage(project: Path) -> Path:
    jars = [p for p in (project / "build/libs").glob("*.jar")
            if not p.name.endswith("-plain.jar")]
    if len(jars) != 1:
        raise RuntimeError("Expected exactly one executable JAR in build/libs.")
    source = jars[0]
    with zipfile.ZipFile(source) as jar:
        names = jar.namelist()
        if not any(name.startswith("BOOT-INF/classes/") for name in names):
            raise RuntimeError("JAR is not a Spring Boot executable archive.")
        if any(Path(name).name == ".env" or Path(name).name.startswith(".env.")
               for name in names):
            raise RuntimeError("JAR contains an environment file; refusing to package it.")
    destination = project / "dist/app.jar"
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, destination)
    destination.chmod(0o644)
    return destination


if __name__ == "__main__":
    try:
        path = stage(Path(__file__).resolve().parents[1])
        print(f"Prepared {path.name}; no .env files are packaged.")
    except (OSError, RuntimeError, zipfile.BadZipFile) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        sys.exit(1)
