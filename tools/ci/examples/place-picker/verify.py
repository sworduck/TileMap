"""Check examples/place-picker or a generated Android/KMP project on a dedicated emulator."""
import argparse
import re
import subprocess
import time
from pathlib import Path
import xml.etree.ElementTree as ET

args = argparse.ArgumentParser()
args.add_argument("project", type=Path, help="The examples directory or the generated Gradle project")
args.add_argument("--serial", required=True)
args.add_argument("--adb", default="adb")
args.add_argument("--kmp", action="store_true")
args.add_argument("--rotate", action="store_true", help="Rotate only a dedicated Android emulator")
opt = args.parse_args()
if opt.rotate and not re.fullmatch(r"emulator-\d+", opt.serial):
    args.error("--rotate requires a dedicated emulator")
if (opt.project / "place-picker/build.gradle.kts").is_file():
    if opt.kmp:
        args.error("Use --kmp only with a generated KMP project")
    package = "dev.tilemap.examples.placepicker"
    apk = opt.project / "place-picker/build/outputs/apk/debug/place-picker-debug.apk"
else:
    package = "dev.tilemap.picker." + ("kmp" if opt.kmp else "android") + ".local"
    apk = opt.project / "app/build/outputs/apk/debug/app-debug.apk"


def adb(*command):
    return subprocess.check_output([opt.adb, "-s", opt.serial, *command], timeout=80).decode("utf8", "replace")


def screen(*required, absent=()):
    end = time.monotonic() + 13
    labels = {}
    while time.monotonic() < end:
        source = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        if "</hierarchy>" not in source:
            time.sleep(.35)
            continue
        labels.clear()
        tree = ET.fromstring(source.split("</hierarchy>")[0] + "</hierarchy>")
        for node in tree.iter("node"):
            if node.get("package") != package:
                continue
            label = node.get("text") or node.get("content-desc")
            if label:
                labels.setdefault(label, []).append(list(map(int, re.findall(r"\d+", node.get("bounds")))))
        if all(s in labels for s in required) and not any(s in labels for s in absent):
            return labels
    raise AssertionError((required, absent, list(labels)))


def tap(label, *required, index=0, absent=()):
    global nodes
    if label not in nodes:
        raise AssertionError((label, list(nodes)))
    x, y, r, b = nodes[label][index]
    adb("shell", "input", "tap", str((x+r)//2), str((y+b)//2))
    nodes = screen(*required, absent=absent)
    print("ok", label, flush=True)


def check_rotation():
    original = {k: adb("shell", "settings", "get", "system", k).strip()
                for k in ("accelerometer_rotation", "user_rotation")}
    try:
        adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
        for rotation in ("1", "0"):
            adb("shell", "settings", "put", "system", "user_rotation", rotation)
            time.sleep(1.8)
            screen("Город", "Этаж 1")
            assert "SurfaceOrientation: " + rotation in adb("shell", "dumpsys", "input")
    finally:
        for key, value in reversed(list(original.items())):
            if value == "null":
                adb("shell", "settings", "delete", "system", key)
            else:
                adb("shell", "settings", "put", "system", key, value)


assert "Success" in adb("install", "-r", str(apk))
assert "Status: ok" in adb("shell", "am", "start", "-S", "-W", "-n", package + "/example.MainActivity")
nodes = screen("Город", "Мест в группе 2", "Почта")
tap("Мест в группе 2", "Почта", "У реки", absent=("Город",))
tap("Почта", "Закрыто до завтра")
tap("Открыты", "Выберите место на карте или в списке", absent=("Почта", "Закрыто до завтра"))
tap("Сад", "Выбрать")
tap("Выбрать", "Выбрано", absent=("Выбрать",))
if opt.rotate:
    check_rotation()
    nodes = screen("Выбрано", "Сад", "Закрыть", absent=("Выбрать",))
    print("ok rotate", flush=True)
tap("Закрыть", "Выберите место на карте или в списке")
tap("Открыты", "Почта")
tap("У реки", "Выбрать", index=-1)
tap("Зоны", "Выбрать")
tap("Проверки", "Основа", "Слой", "Список", "Карточка", "Статус")
tap("Статус", "Закрыто до завтра", absent=("Выбрать",))
tap("Статус", "Открыто до 21:00", "Выбрать")
tap("Основа", "Повторить карту")
tap("Слой", "Повторить карту", "Повторить зоны")
tap("Повторить карту", "Повторить зоны", absent=("Повторить карту",))
tap("Повторить зоны", "Выбрать", absent=("Повторить карту", "Повторить зоны"))
for source, message in [("Список", "Повторить список"), ("Карточка", "Повторить детали")]:
    tap(source, message)
    tap(message, "Выбрать", absent=(message,))
tap("Этаж 1", "Приёмка")
tap("Приёмка", "Выбрать", index=-1)
tap("Проверки", "Основа")
tap("5 секунд", "Основа")
tap("Основа", "Этаж 2")
tap("Этаж 2", "Отгрузка", absent=("Приёмка", "Выбрать"))
time.sleep(5.2)
nodes = screen("Отгрузка", absent=("Приёмка", "Выбрать"))
tap("Отгрузка", "Выбрать", index=-1)
tap("1 000 мест", "Проверки", absent=("Отгрузка", "Выбрать"))
assert any(label.startswith("Мест в группе ") for label in nodes)
print("PASS", package)
