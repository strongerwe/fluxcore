"""BUG-007: rebuild a disposable reactor while holding the original Boot JARs open."""
from contextlib import ExitStack
from hashlib import sha256
from pathlib import Path
from shutil import copy2, copytree
from subprocess import run
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]


def digest(stream):
    stream.seek(0)
    result = sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        result.update(chunk)
    return result.digest()


def check(work):
    copy2(ROOT / "pom.xml", work)
    copytree(ROOT / "adapters", work / "adapters")
    apps, libraries = [], []
    parent = ElementTree.parse(work / "pom.xml")
    version = parent.findtext("{*}version")
    for module in parent.findall("{*}modules/{*}module"):
        source = ROOT / module.text
        target = work / module.text
        target.mkdir()
        copy2(source / "pom.xml", target)
        if not (source / "src/main").exists():
            continue
        copytree(source / "src/main", target / "src/main")
        jar = target / "target" / f"{module.text}-{version}.jar"
        if "spring-boot-maven-plugin" in (target / "pom.xml").read_text():
            apps.append(jar)
        else:
            libraries.append(jar)

    if len(apps) < 10 or len(libraries) < 2:
        raise RuntimeError("Incomplete reactor coverage")
    command = ["mvn", "-q", "-Dmaven.test.skip=true", "package"]
    run(command, cwd=work, check=True)
    with ExitStack() as stack:
        handles = [stack.enter_context(path.open("rb")) for path in apps]
        before = [digest(handle) for handle in handles]
        run(command + ["-Dmaven.jar.forceCreation=true"], cwd=work, check=True)
        changed = [path.name for path, handle, old in zip(apps, handles, before)
                   if digest(handle) != old]
        if changed:
            raise RuntimeError(f"Open JARs overwritten: {changed}")
    for path in apps:
        with ZipFile(path) as boot, ZipFile(path.parent / "plain" / path.name) as plain:
            if (b"Start-Class:" not in boot.read("META-INF/MANIFEST.MF")
                    or not any(name.startswith("BOOT-INF/lib/") for name in boot.namelist())
                    or any(name.startswith("BOOT-INF/") for name in plain.namelist())):
                raise RuntimeError(f"Invalid packaging: {path.name}")
    for path in libraries:
        with ZipFile(path) as library:
            if not any(name.endswith(".class") for name in library.namelist()):
                raise RuntimeError(f"Missing library classes: {path.name}")
    print(f"PASS: {len(apps)} open Boot JARs unchanged, {len(libraries)} libraries preserved")


if __name__ == "__main__":
    with TemporaryDirectory(prefix="fluxcore-repackage-") as directory:
        check(Path(directory))
