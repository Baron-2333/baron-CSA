"""Run the real-Minecraft component regression offline, without launching a game."""
import argparse
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory


ROOT = Path(__file__).resolve().parent.parent
VERSION = "26.3-0.20.1"
FABRIC_LIBRARIES = ("net.fabricmc:fabric-loader:0.20.1", "net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7")


def maven(meta, coordinate):
    group, name, version = coordinate.split(":")[:3]
    return meta / "libraries" / group.replace(".", "/") / name / version / f"{name}-{version}.jar"


def run(jdk_tool, args_file, args, cwd, env):
    args_file.write_text("\n".join('"' + str(arg).replace("\\", "\\\\").replace('"', '\\"') + '"'
                                  for arg in args), encoding="utf-8")
    subprocess.run([jdk_tool, "@" + str(args_file)], cwd=cwd, env=env, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", type=Path, required=True)
    parser.add_argument("--modrinth-meta", type=Path, required=True)
    args = parser.parse_args()
    meta = args.modrinth_meta.resolve()
    version = meta / "versions" / VERSION
    manifest = json.loads((version / f"{VERSION}.json").read_text(encoding="utf-8"))
    libraries = []
    for entry in manifest["libraries"]:
        artifact = entry.get("downloads", {}).get("artifact")
        if artifact is not None:
            path = meta / "libraries" / artifact["path"] if "path" in artifact else maven(meta, entry["name"])
            if path.is_file():
                libraries.append(path)
    inputs = [version / f"{VERSION}.jar", *libraries, *(maven(meta, lib) for lib in FABRIC_LIBRARIES)]
    for path in inputs:
        if not path.is_file():
            parser.error(f"Missing cached input: {path}")
    suffix = ".exe" if os.name == "nt" else ""
    jdk = args.jdk.resolve() / "bin"
    scratch = ROOT / "build"
    scratch.mkdir(exist_ok=True)
    with TemporaryDirectory(prefix="component-harness-", dir=scratch) as directory:
        work = Path(directory)
        classes = work / "classes"
        classes.mkdir()
        env = dict(os.environ, TEMP=directory, TMP=directory, TMPDIR=directory)
        cp = os.pathsep.join(map(str, inputs))
        sources = [*sorted((ROOT / "src/main/java").rglob("*.java")), ROOT / "tools/ComponentTransferHarness.java"]
        run(jdk / ("javac" + suffix), work / "javac.args",
            ["-encoding", "UTF-8", "--release", "25", "-proc:none", "-Xlint:all,-classfile", "-Werror",
             "-cp", cp, "-d", classes, *sources], work, env)
        run(jdk / ("java" + suffix), work / "java.args",
            [f"-Djava.io.tmpdir={work}", "-cp", str(classes) + os.pathsep + cp,
             "b23.csa.client.ComponentTransferHarness"], work, env)


if __name__ == "__main__":
    main()
