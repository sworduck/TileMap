"""Smoke test an installed debug or release example on an isolated API 26 emulator."""
import argparse
from pathlib import Path
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--serial", required=True)
parser.add_argument("--kind", choices=["android", "kmp"], required=True)
parser.add_argument("--polygon", action="store_true", help="Exercise an installed polygon example")
parser.add_argument("--lifecycle", action="store_true", help="Rotate an isolated emulator and cold-start a fresh default demo")
parser.add_argument("--simple", action="store_true", help="Check the Simple screens and confirmed results")
args = parser.parse_args()
if args.simple and args.lifecycle:
    parser.error("Lifecycle checks use the Advanced store")
if args.polygon and args.lifecycle:
    parser.error("--lifecycle starts on the line screen")
if not re.fullmatch(r"emulator-\d+", args.serial):
    parser.error("Select a disposable emulator")
name = "polygoneditor" if args.polygon else "lineeditor"
if args.simple:
    name = "simple" + name
package = f"dev.tilemap.{name}.{args.kind}.local"
adb = Path(os.environ["ANDROID_HOME"]) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")


def command(*cmd):
    return subprocess.check_output([str(adb), "-s", args.serial, *map(str, cmd)], timeout=90)


def assert_accessible(tree, expected):
    """Check actual Android actions, including merged Compose labels and disabled state."""
    found = {}
    for node in tree.iter("node"):
        if node.get("package") != package or node.get("clickable") != "true":
            continue
        for child in node.iter("node"):
            label = child.get("content-desc") or child.get("text")
            if label in expected:
                found[label] = (node.get("enabled") == "true", node.get("focusable") == "true")
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                if min(x2-x1,y2-y1) < 126:  # 48 dp at 420 dpi
                    raise AssertionError(("small target", label, node.get("bounds")))
    for label, enabled in expected.items():
        if found.get(label) != (enabled,enabled):
            raise AssertionError(("action state", label, enabled, found))


def screen(actions=None):
    time.sleep(0.75)
    xml = f"/sdcard/tilemap-{name}-check.xml"
    result = command("shell", "uiautomator", "dump", xml)
    if b"dumped to" not in result:
        raise RuntimeError(result)
    tree = ET.fromstring(command("exec-out", "cat", xml))
    if actions is not None:
        assert_accessible(tree, actions)
    nodes = {}
    for node in tree.iter("node"):
        label = node.get("text") or node.get("content-desc")
        if label and node.get("package") == package:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            nodes[label] = ((x1+x2)//2, (y1+y2)//2)
    if not nodes:
        raise RuntimeError("Editor did not stay in foreground")
    return nodes


def tap(nodes, key):
    command("shell", "input", "tap", *nodes[key])
    return screen()


def drag(nodes, key, dx, dy):
    x, y = nodes[key]
    command("shell", "input", "swipe", x, y, x+dx, y+dy, 550)
    return screen()


def check(nodes, count, steps, action):
    status = f"Вершин {count}    Шагов {steps}"
    if not any(k.startswith(status) for k in nodes):
        raise AssertionError((action, status, nodes))
    print(f"{args.kind} {action} PASS vertices={count} steps={steps}", flush=True)


def parcel(nodes):
    # The selector does not commit a vertex or change the active ring.
    nodes = tap(nodes, "Динамическая заливка")
    check(nodes, 4, 0, "dynamic-fill-on")
    # Use real handle positions, so the invalid drop lands past the shell on either build.
    shell = nodes["Вершина 1"]
    nodes = drag(nodes, "Вершина 4", 30, -40)
    check(nodes, 4, 1, "outer-last-move")
    nodes = tap(nodes, "Назад")
    check(nodes, 4, 0, "outer-undo")
    nodes = tap(nodes, "Вставить после точки 4")
    check(nodes, 5, 1, "outer-closure")
    nodes = tap(tap(nodes, "Сброс"), "Сбросить правки")
    nodes = tap(nodes, "Вырез 1")
    if not any(k.endswith("Вырез 1") and k.startswith("Вершин") for k in nodes):
        raise AssertionError(nodes)
    first = nodes["Вершина 1"]
    nodes = drag(nodes, "Вершина 1", shell[0] - first[0] - 44, 0)
    check(nodes, 4, 0, "hole-reject")
    if first != nodes["Вершина 1"] or not any("Границы не должны" in k for k in nodes):
        raise AssertionError(("Missing rejection or changed geometry", nodes))
    nodes = drag(nodes, "Вершина 1", 48, 36)
    check(nodes, 4, 1, "hole-move")
    moved = nodes["Вершина 1"]
    if abs(moved[0]-first[0]-48) > 1 or abs(moved[1]-first[1]-36) > 1:
        raise AssertionError(("unexpected move", first, moved))
    nodes = tap(nodes, "Удалить")
    check(nodes, 3, 2, "hole-triangle")
    nodes = tap(nodes, "Вершина 1")
    nodes = tap(nodes, "Удалить")
    check(nodes, 3, 2, "triangle-limit")
    nodes = tap(nodes, "Назад")
    check(nodes, 4, 1, "hole-undo")
    if moved != nodes["Вершина 1"]:
        raise AssertionError(("Undo lost hole or vertex", nodes))
    nodes = tap(nodes, "Повтор")
    check(nodes, 3, 2, "hole-redo")
    nodes = tap(nodes, "Вырез 2")
    nodes = tap(nodes, "Вершина 4")
    nodes = tap(nodes, "Вставить")
    check(nodes, 5, 3, "hole-closure")
    if "Вершина 5" not in nodes:
        raise AssertionError(nodes)
    nodes = tap(nodes, "Прицел")
    if "Вершина 5" in nodes or "Применить" not in nodes:
        raise AssertionError(nodes)
    command("shell", "input", "keyevent", "4")
    nodes = screen()
    check(nodes, 5, 3, "hole-picker-back")
    nodes = tap(nodes, "Прицел")
    command("shell", "input", "swipe", 535, 1080, 590, 1080, 500)
    time.sleep(1)
    nodes = tap(nodes, "Применить")
    check(nodes, 5, 4, "hole-picker-confirm")
    nodes = tap(tap(nodes, "Сброс"), "Сбросить правки")
    check(nodes, 4, 0, "outer-reset")
    for i in [1, 2]:
        nodes = tap(nodes, f"Вырез {i}")
        check(nodes, 4, 0, f"hole-{i}-reset")
    nodes = tap(nodes, "Динамическая заливка")
    check(nodes, 4, 0, "dynamic-fill-off")


def expect(nodes, text):
    if not any(text in label for label in nodes):
        raise AssertionError((text, list(nodes)))


def back():
    command("shell", "input", "keyevent", "4")
    return screen()


def rotate(value):
    command("shell", "settings", "put", "system", "user_rotation", value)
    time.sleep(1.4)
    size = command("exec-out", "screencap", "-p")
    w = int.from_bytes(size[16:20], "big")
    h = int.from_bytes(size[20:24], "big")
    if (w > h) != (value == 1):
        raise AssertionError(("orientation", w, h, value))
    return screen()


def restart():
    # Force a real cold start. The previous VM and saved instance state are gone.
    command("shell", "am", "force-stop", package)
    command("shell", "am", "start", "-W", "-n", package + "/example.MainActivity")
    time.sleep(1)
    return screen()


def lifecycle(nodes):
    """Run on a fresh, disposable line-first demo, including its polygon screen."""
    sensor = command("shell", "settings", "get", "system", "accelerometer_rotation").strip().decode()
    orientation = command("shell", "settings", "get", "system", "user_rotation").strip().decode()
    try:
        command("shell", "settings", "put", "system", "accelerometer_rotation", 0)
        nodes = tap(nodes, "Следующая вершина")
        expect(nodes, "Выбрана вершина 1")
        nodes = tap(nodes, "Вставить")
        check(nodes, 5, 1, "accessible-insert")
        expect(nodes, "Черновик")
        positions = nodes["Вершина 2"]
        nodes = tap(nodes, "Назад")
        check(nodes, 4, 0, "undo-before-rotation")
        nodes = rotate(1)
        expect(nodes, "Редактор трека")
        nodes = rotate(0)
        expect(nodes, "Выбрана вершина 1")
        nodes = tap(nodes, "Повтор")
        check(nodes, 5, 1, "redo-after-rotation")
        expect(nodes, "Черновик")
        nodes = restart()
        check(nodes, 5, 1, "draft-after-process-death")
        expect(nodes, "Выбрана вершина 2")
        if nodes["Вершина 2"] != positions:
            raise AssertionError(("Moved after reopening", nodes))
        nodes = tap(nodes, "Прицел")
        expect(nodes,"Сдвинуть вправо")
        nodes = tap(nodes, "Сдвинуть вправо")
        nodes = rotate(1)
        expect(nodes,"Редактор трека")
        nodes = rotate(0)
        check(nodes, 5, 1, "unconfirmed-reticle-rotation")
        nodes = tap(nodes, "Прицел")
        nodes = back()
        check(nodes, 5, 1, "back-cancels-first")
        nodes = back()
        expect(nodes, "Сохранить изменения?")
        nodes = back()
        check(nodes, 5, 1, "dismiss-keeps-draft")
        nodes = tap(nodes, "Закрыть")
        nodes = tap(nodes, "Без сохранения")
        expect(nodes, "Просмотр")
        check(nodes, 4, 0, "discard")
        if "Вершина 1" in nodes or "Вставить" in nodes:
            raise AssertionError(("Live handles in viewer", nodes))
        nodes = tap(nodes, "Редактировать")
        nodes = tap(nodes, "Следующая вершина")
        nodes = tap(nodes, "Вставить")
        nodes = tap(nodes, "Сохранить")
        expect(nodes, "Просмотр")
        check(nodes, 5, 0, "commit")
        nodes = restart()
        expect(nodes, "Редактировать")
        check(nodes, 5, 0, "published-after-process-death")
        nodes = tap(nodes, "К участку")
        nodes = tap(nodes, "Вырез 2")
        nodes = tap(nodes, "Предыдущая вершина")
        expect(nodes, "Выбрана вершина 4")
        nodes = tap(nodes, "Вставить")
        check(nodes, 5, 1, "new-closing-vertex")
        expect(nodes, "Черновик")
        nodes = restart()
        nodes = tap(nodes, "К участку")
        check(nodes, 5, 1, "restored-hole")
        expect(nodes, "Выбрана вершина 5")
        expect(nodes, "Шагов 1    Вырез 2")
        nodes = tap(nodes, "Прицел")
        nodes = tap(nodes, "Сдвинуть влево")
        nodes = tap(nodes, "Применить")
        check(nodes, 5, 2, "accessible-move")
        nodes = back()
        nodes = tap(nodes, "Сохранить")
        check(nodes, 4, 0, "confirm-from-back")
        nodes = tap(nodes, "Редактировать")
        nodes = tap(nodes, "Вырез 2")
        check(nodes, 5, 0, "reopen-committed-hole")
        nodes = tap(nodes, "Закрыть")
        nodes = tap(nodes, "К треку")
        check(nodes, 5, 0, "independent-track")
    finally:
        for key, value in [("user_rotation", orientation), ("accelerometer_rotation", sensor)]:
            if value == "null":
                command("shell", "settings", "delete", "system", key)
            else:
                command("shell", "settings", "put", "system", key, value)


def simple(nodes):
    def expect(text):
        if text not in nodes:
            raise AssertionError((text, nodes))
        print("PASS", text)

    if args.polygon:
        nodes = tap(nodes, "Done")
        expect("Parcel · 4 points · holes [4, 4]")
        nodes = tap(nodes, "Edit line")
    for action in ("Next", "Insert", "Hide plan", "Undo", "Show plan", "Redo", "Done"):
        nodes = tap(nodes, action)
    expect("Line · 5 points")
    nodes = tap(tap(nodes, "Edit line"), "Cancel")
    expect("Canceled")
    for action in ("Edit parcel", "Hole 2", "Next", "Hide plan", "Insert", "Show plan", "Done"):
        nodes = tap(nodes, action)
    expect("Parcel · 4 points · holes [4, 5]")
    for parcel in (False, True):
        nodes = tap(nodes, "Draw parcel" if parcel else "Draw line")
        if "Review" not in nodes or "Done" in nodes:
            raise AssertionError(nodes)
        for x, y in [(420, 830), (650, 830), (540, 1080)][:3 if parcel else 2]:
            command("shell", "input", "tap", x, y)
            time.sleep(0.7)
        expected = 3 if parcel else 2
        nodes = screen({"Review": True, "Undo": True})
        if not any("· " + str(expected) + " / " in text for text in nodes):
            raise AssertionError(("initial framing", nodes))
        for action in ("Undo", "Hide plan", "Redo", "Show plan", "Review", "Done"):
            nodes = tap(nodes, action)
        expect("Parcel · 3 points · holes []" if parcel else "Line · 2 points")


def run():
    command("shell", "am", "start", "-W", "-S", "-n", package + "/example.MainActivity")
    time.sleep(2)
    if args.simple:
        return simple(screen({"Undo": False, "Redo": False, "Next": True, "Done": True}))
    actions = {"Следующая вершина": True, "Предыдущая вершина": True, "Вершина 1": True,
               "Прицел": False, "Вставить": False, "Удалить": False, "Сохранить": False}
    nodes = screen(actions if args.lifecycle else None)
    check(nodes, 4, 0, "start")
    if args.lifecycle:
        return lifecycle(nodes)
    if args.polygon:
        return parcel(nodes)
    old = nodes["Вершина 2"]
    nodes = drag(nodes, "Вершина 2", 64, -98)
    check(nodes, 4, 1, "move")
    x, y = nodes["Вершина 2"]
    if abs(x-old[0]-64) > 1 or abs(y-old[1]+98) > 1:
        raise AssertionError(("unexpected drop", old, (x, y)))
    nodes = drag(nodes, "Вставить после точки 2", -68, 120)
    check(nodes, 5, 2, "insert-drag")
    inserted = nodes["Вершина 3"]
    nodes = tap(nodes, "Назад")
    check(nodes, 4, 1, "undo")
    nodes = tap(nodes, "Повтор")
    check(nodes, 5, 2, "redo")
    if nodes["Вершина 3"] != inserted:
        raise AssertionError("Redo changed the inserted vertex")
    nodes = tap(nodes, "Удалить")
    check(nodes, 4, 3, "delete")
    nodes = tap(tap(nodes, "Сброс"), "Сбросить правки")
    check(nodes, 4, 0, "discard")
    if nodes["Вершина 2"] != old:
        raise AssertionError("Discard moved an original vertex")
    nodes = tap(nodes, "Вставить после точки 2")
    check(nodes, 5, 1, "insert-tap")
    nodes = tap(tap(nodes, "Сброс"), "Сбросить правки")
    nodes = tap(nodes, "Вершина 2")
    nodes = tap(nodes, "Прицел")
    check(nodes, 4, 0, "pick")
    if "Вершина 2" in nodes or "Применить" not in nodes:
        raise AssertionError(nodes)
    command("shell", "input", "keyevent", "4")
    nodes = screen()
    check(nodes, 4, 0, "picker-back")
    nodes = tap(nodes, "Прицел")
    command("shell", "input", "swipe", 535, 1080, 425, 1080, 500)
    time.sleep(1)
    nodes = tap(nodes, "Отмена")
    check(nodes, 4, 0, "picker-cancel")
    nodes = tap(nodes, "Прицел")
    command("shell", "input", "swipe", 535, 1080, 635, 1100, 500)
    time.sleep(1)
    nodes = tap(nodes, "Применить")
    check(nodes, 4, 1, "picker-confirm")
    if "Вершина 2" not in nodes:
        raise AssertionError(nodes)
    nodes = tap(nodes, "Назад")
    check(nodes, 4, 0, "picker-undo")


try:
    run()
finally:
    command("shell", "am", "force-stop", package)
