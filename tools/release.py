# SPDX-License-Identifier: MPL-2.0
"""Build only selected clients. Requires Python 3.11+, no third-party modules."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build" / "release"
TARGETS = json.loads((ROOT / "release-targets.json").read_text())["include"]


def property_value(path, key):
    for line in path.read_text().splitlines():
        if line.startswith(key + "="):
            return line.split("=", 1)[1].strip()
    raise ValueError(f"{path}: missing {key}")


RELEASE = property_value(ROOT / "gradle.properties", "mod_version")
DESCRIPTORS = {
    "fabric": "fabric.mod.json",
    "forge": "META-INF/mods.toml",
    "neoforge": "META-INF/neoforge.mods.toml",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def verify_jar(target, path):
    with zipfile.ZipFile(path) as jar:
        names = set(jar.namelist())
        require(len(names) == len(jar.infolist()), "duplicate archive entries")
        require(jar.testzip() is None, "corrupt archive")
        loader = target["loader"]
        desc = DESCRIPTORS[loader]
        require(names.intersection(DESCRIPTORS.values()) == {desc}, "wrong or mixed loader descriptors")
        for suffix in ("CaveDustMoteParticle.class", "CaveDustPlumeParticle.class"):
            require("net/lizistired/cavedust/" + suffix in names, "missing particle: " + suffix)
        for helper in ("DustMath", "DustMotion", "DustEnvironmentCache", "DustConfigStore", "DustSpawnBudget"):
            require("net/lizistired/cavedust/shared/" + helper + ".class" in names,
                    "missing shared implementation: " + helper)
        require("assets/cavedust/lang/en_us.json" in names and "assets/cavedust/lang/ru_ru.json" in names,
                "missing translated resources")
        require(not any(name.startswith(("net/minecraft/", "net/fabricmc/", "net/neoforged/"))
                        for name in names), "unexpected bundled game/loader classes")
        for cls in (s for s in names if s.endswith(".class")):
            data = jar.read(cls)
            require(data[:4] == b"\xca\xfe\xba\xbe" and 8 <= len(data), "not a JVM class: " + cls)
            require(int.from_bytes(data[6:8], "big") <= target["java"] + 44, "incompatible JVM class: " + cls)
        if loader == "fabric":
            mod = json.loads(jar.read(desc))
            require(mod["id"] == "cavedust" and mod["name"] == "Cave Dust Rethinking", "incorrect identity")
            require(mod.get("environment") == "client", "not client-only")
            require("fabric-api" in mod["depends"], "missing Fabric API dependency")
            versions = mod["depends"]["minecraft"]
            versions = [versions] if isinstance(versions, str) else versions
            require(set(versions) == set(target["versions"]), "expected exact Minecraft versions, got " + str(versions))
            ep = mod["entrypoints"]["client"]
            require(len(ep) > 0 and all(s.replace(".", "/") + ".class" in names for s in ep),
                    "missing client entrypoint")
            version = mod["version"]
        else:
            meta = tomllib.loads(jar.read(desc).decode())
            mod, = meta["mods"]
            require(mod["modId"] == "cavedust" and mod["displayName"] == "Cave Dust Rethinking", "incorrect identity")
            require(meta.get("clientSideOnly") is True or mod.get("displayTest") in {"IGNORE_ALL_VERSION", "IGNORE_SERVER_VERSION"},
                    "missing client-only/optional display declaration")
            deps = {d["modId"]: d for d in meta["dependencies"]["cavedust"]}
            require(loader in deps and "minecraft" in deps and "fabric-api" not in deps, "invalid dependencies")
            versions = target["versions"]
            number, = versions
            accepted = {"[" + number + "]"}
            if number == "1.20.1":
                accepted.add("[1.20.1,1.20.2)")
            require(deps["minecraft"]["versionRange"] in accepted, "incorrect Minecraft dependency range")
            version = mod["version"]
        require(version == RELEASE or version.startswith(RELEASE + "+"), "outdated mod version " + str(version))
        require("assets/cavedust/icon.png" in names or "icon.png" in names, "missing mod icon")
    return hashlib.sha256(path.read_bytes()).hexdigest()


def release_name(target):
    return f"cave_dust_rethinking-{RELEASE}+{target['label']}-{target['loader']}.jar"


def build(target, staging):
    project = ROOT / target["project"]
    env = os.environ.copy()
    home = env.get("JAVA" + str(target["java"]) + "_HOME") or env.get("JAVA_HOME")
    if home:
        env["JAVA_HOME"] = home
        env["PATH"] = str(Path(home) / "bin") + os.pathsep + env.get("PATH", "")
    java = shutil.which("java", path=env.get("PATH"))
    require(java, f"set JAVA{target['java']}_HOME")
    info = subprocess.run([java, "-version"], env=env, text=True, capture_output=True, check=True)
    require(re.search(r'version "' + str(target["java"]) + r'([.-]|")', info.stderr + info.stdout),
            f"{target['id']}: expected JDK {target['java']}; set JAVA{target['java']}_HOME")
    wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
    subprocess.run([str(wrapper), "clean", "build", "--no-daemon", "--max-workers=2"],
                   env=env, cwd=project, check=True)
    modver = property_value(project / "gradle.properties", "mod_version")
    source = project / "build" / "libs" / ("cave_dust_rethinking-" + modver + ".jar")
    checksum = verify_jar(target, source)
    name = release_name(target)
    shutil.copyfile(source, staging / name)
    print(checksum, name, flush=True)
    return name


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--list", action="store_true")
    group.add_argument("--target", choices=["all"] + [r["id"] for r in TARGETS], default="all")
    group.add_argument("--verify", nargs=2, metavar=("TARGET", "JAR"), help="validate an existing archive; do not build")
    args = parser.parse_args()
    if args.list:
        for t in TARGETS:
            print(t["id"], "JDK", t["java"], "Minecraft", ", ".join(t["versions"]))
        return
    if args.verify:
        selected, path = args.verify
        target = next((t for t in TARGETS if t["id"] == selected), None)
        require(target is not None, "unknown target: " + selected)
        print(verify_jar(target, Path(path)))
        return
    selected = [t for t in TARGETS if args.target in ("all", t["id"])]
    OUT.mkdir(exist_ok=True, parents=True)
    # Do not publish a half-built matrix or mix outputs left by failed builds.
    with tempfile.TemporaryDirectory(dir=OUT.parent) as temp:
        staging = Path(temp)
        names = [build(target, staging) for target in selected]
        for name in names:
            (staging / name).replace(OUT / name)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, zipfile.BadZipFile, subprocess.CalledProcessError) as err:
        sys.exit(f"Release failed: {err}")
