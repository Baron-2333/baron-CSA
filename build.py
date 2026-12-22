"""Offline 26.3 / Fabric 0.20.1 build from a Modrinth cache (no downloads)."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
VERSION = "26.3-0.20.1"
LIBRARIES = (
    "net.fabricmc:fabric-loader:0.20.1",
    "net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7",
    "com.mojang:brigadier:1.3.11",
    "com.mojang:datafixerupper:10.0.21",
    "org.jspecify:jspecify:1.0.0",
    "org.joml:joml:1.10.9",  # Minecraft 26.3 GUI matrix API; use the existing Modrinth cache.
    "com.google.guava:guava:33.6.0-jre",
    "org.slf4j:slf4j-api:2.0.17",
    "com.mojang:authlib:10.0.77",
    "com.google.code.gson:gson:2.14.0",
    "it.unimi.dsi:fastutil:8.5.18",
    "io.netty:netty-buffer:4.2.16.Final",
    "io.netty:netty-common:4.2.16.Final",
)


def library(meta, coordinate):
    group, name, version = coordinate.split(":")
    return meta / "libraries" / group.replace(".", "/") / name / version / f"{name}-{version}.jar"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", type=Path, required=True)
    parser.add_argument("--modrinth-meta", type=Path, required=True)
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    tools = {name: args.jdk.resolve() / "bin" / (name + suffix) for name in ("java", "javac", "javap", "jar")}
    meta = args.modrinth_meta.resolve()
    game = meta / "versions" / VERSION / f"{VERSION}.jar"
    dependencies = [library(meta, coordinate) for coordinate in LIBRARIES]
    for required in [*tools.values(), game, *dependencies]:
        if not required.is_file():
            parser.error(f"Missing cached input: {required}")
    resources = ROOT / "src/main/resources"
    expected_mod = json.loads((resources / "fabric.mod.json").read_text(encoding="utf-8"))
    version = expected_mod.get("version", "")
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?", version):
        parser.error("Invalid artifact version")
    output = ROOT / "build/libs" / f"b23-csa-{version}.jar"
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix="work-", dir=output.parent.parent) as workspace:
        work = Path(workspace)
        env = dict(os.environ, TEMP=workspace, TMP=workspace, TMPDIR=workspace)
        jvm_tmp = f"-Djava.io.tmpdir={workspace}"

        def run(tool, *arguments, **kwargs):
            return subprocess.run([str(tools[tool]), *map(str, arguments)], cwd=ROOT, env=env, check=True, **kwargs)

        main_classes = work / "main"
        tests = work / "tests"
        main_classes.mkdir()
        tests.mkdir()
        compile_flags = ("-encoding", "UTF-8", "--release", "25", "-proc:none", "-Xlint:all,-classfile", "-Werror")
        run("javac", *compile_flags, "-cp", os.pathsep.join(map(str, [game, *dependencies])), "-d", main_classes,
            *sorted((ROOT / "src/main/java").rglob("*.java")))
        run("javac", *compile_flags, "-cp", main_classes, "-d", tests,
            *sorted((ROOT / "src/test/java").rglob("*.java")))
        test_cp = os.pathsep.join(map(str, [main_classes, tests]))
        for test, directory in (("storage.BindingStoreTest", "storage"), ("client.BindingPanelTest", "panel"),
                                ("storage.WarehouseRegionTest", "regions"), ("client.RegionSelectionTest", "selection"),
                                ("client.L10nTest", "l10n"), ("storage.CatalogStoreTest", "catalog"),
                                ("client.ItemIndexTest", "itemindex"), ("client.ItemVisibilityTest", "visibility"),
                                ("client.PickerSettingsTest", "picker-settings"),
                                ("client.WarehouseItemViewTest", "inventory-view"),
                                ("client.StockSortPreferenceTest", "stock-sort"),
                                ("client.LayoutTest", "layout"),
                                ("client.AppearanceTest", "appearance"),
                                ("client.SmoothTextTest", "smooth-text"),
                                ("client.LabelCacheTest", "label-cache"),
                                ("client.AuditNoticeSettingsTest", "audit"),
                                ("client.AuditIssuesTest", "audit-issues"),
                                ("client.WarehouseStockTest", "warehouse-stock"),
                                ("client.WarehouseScanBoundsTest", "warehouse-scan"),
                                ("client.WarehouseOrderTest", "warehouse-order"),
                                ("client.InventoryTallyTest", "inventory-tally"),
                                ("client.PathPlannerTest", "path-planner"),
                                ("client.TransferPlannerTest", "transfer-planner"),
                                ("client.TransferTripTest", "transfer-trip"),
                                ("client.WarehouseSortTest", "warehouse-sort"),
                                ("client.TransferClickBatchTest", "transfer-click-batch")):
            run("java", jvm_tmp, "-cp", test_cp, "b23.csa." + test, work / directory)

        target = run("javap", "-s", "-classpath", game, "net.minecraft.client.KeyboardHandler",
                     capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"keyPress\(long, int, net\.minecraft\.client\.input\.KeyEvent\);\s+descriptor: "
                         r"\(JILnet/minecraft/client/input/KeyEvent;\)V", target):
            raise RuntimeError("Missing 26.3 keyboard injection target")
        graphics = run("javap", "-p", "-s", "-classpath", game, "net.minecraft.client.gui.GuiGraphicsExtractor",
                       capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"setPreeditOverlay\([^)]*\);\s+descriptor: \(Lnet/minecraft/client/gui/components/Renderable;\)V", graphics):
            raise RuntimeError("Missing 26.3 IME overlay injection target")
        if not re.search(r"setTooltipForNextFrameInternal\([^)]*\);\s+descriptor: \(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;ZZ\)V", graphics):
            raise RuntimeError("Missing 26.3 tooltip injection target")
        mouse = run("javap", "-s", "-classpath", game, "net.minecraft.client.MouseHandler",
                    capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"onButton\(long, net\.minecraft\.client\.input\.MouseButtonInfo, int\);\s+descriptor: "
                         r"\(JLnet/minecraft/client/input/MouseButtonInfo;I\)V", mouse):
            raise RuntimeError("Missing 26.3 mouse injection target")
        options = run("javap", "-s", "-classpath", game, "net.minecraft.client.Options",
                      capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"public void load\(\);\s+descriptor: \(\)V", options):
            raise RuntimeError("Missing 26.3 key mapping load target")
        for owner, method in (("net.minecraft.client.renderer.extract.LevelExtractor", "extractGizmos"),
                              ("net.minecraft.client.Minecraft", "tick")):
            signatures = run("javap", "-s", "-p", "-classpath", game, owner,
                             capture_output=True, text=True, encoding="utf-8").stdout
            if not re.search(rf"void {method}\(\);\s+descriptor: \(\)V", signatures):
                raise RuntimeError(f"Missing 26.3 injection target: {owner}.{method}")
        hud = run("javap", "-s", "-p", "-classpath", game, "net.minecraft.client.gui.Hud",
                  capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"void extractRenderState\(net\.minecraft\.client\.gui\.GuiGraphicsExtractor, "
                         r"net\.minecraft\.client\.DeltaTracker\);\s+descriptor: "
                         r"\(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;\)V", hud):
            raise RuntimeError("Missing 26.3 audit HUD injection target")
        server_player = run("javap", "-s", "-classpath", game, "net.minecraft.server.level.ServerPlayer",
                            capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"void doCloseContainer\(\);\s+descriptor: \(\)V", server_player):
            raise RuntimeError("Missing 26.3 server container close hook")
        listener = run("javap", "-c", "-classpath", game, "net.minecraft.server.network.ServerGamePacketListenerImpl",
                       capture_output=True, text=True, encoding="utf-8").stdout
        block_use = listener.split("void handleUseItemOn(net.minecraft.network.protocol.game.ServerboundUseItemOnPacket);", 1)
        invocation = ("// Method net/minecraft/server/level/ServerPlayerGameMode.useItemOn:"
                      "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                      "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                      "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;")
        if len(block_use) != 2 or block_use[1].split("\n  public ", 1)[0].count(invocation) != 1:
            raise RuntimeError("Missing or ambiguous 26.3 block use call site")
        menu_click = listener.split("void handleContainerClick(net.minecraft.network.protocol.game.ServerboundContainerClickPacket);", 1)
        click_call = ("// Method net/minecraft/world/inventory/AbstractContainerMenu.clicked:"
                      "(IILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V")
        if len(menu_click) != 2 or menu_click[1].split("\n  public ", 1)[0].count(click_call) != 1:
            raise RuntimeError("Missing or ambiguous 26.3 container click call site")
        prediction = run("javap", "-p", "-s", "-classpath", game, "net.minecraft.client.multiplayer.ClientLevel",
                         capture_output=True, text=True, encoding="utf-8").stdout
        if not re.search(r"blockStatePredictionHandler;\s+descriptor: Lnet/minecraft/client/multiplayer/prediction/BlockStatePredictionHandler;", prediction):
            raise RuntimeError("Missing 26.3 prediction handler accessor target")
        candidate = work / output.name
        run("jar", "--create", "--file", candidate, "-C", main_classes, ".", "-C", resources, ".")
        with ZipFile(candidate) as archive:
            names = set(archive.namelist())
            mod = json.loads(archive.read("fabric.mod.json"))
            if (mod != expected_mod or mod["id"] != "b23_csa" or mod["environment"] != "client"
                    or mod["depends"] != {"minecraft": "26.3", "fabricloader": ">=0.20.1", "java": ">=25"}):
                raise RuntimeError("Incorrect client mod metadata")
            entry, = mod["entrypoints"]["client"]
            mixin_file, = mod["mixins"]
            mixin = json.loads(archive.read(mixin_file))
            required_files = {entry.replace(".", "/") + ".class"}
            for client_mixin in mixin["client"]:
                required_files.add((mixin["package"] + "." + client_mixin).replace(".", "/") + ".class")
            if not required_files <= names or any(not name.startswith(("b23/", "META-INF/"))
                   and name not in {"fabric.mod.json", mixin_file} for name in names) or any(
                    name.endswith("Test.class") or name.endswith(".jar") for name in names):
                raise RuntimeError("Unexpected JAR contents")
        run("java", jvm_tmp, "-cp", os.pathsep.join(map(str, [candidate, dependencies[0]])),
            ROOT / "tools/VerifyEntrypoint.java", entry)
        candidate.replace(output)
    print(f"Built and verified: {output}", flush=True)


if __name__ == "__main__":
    main()
