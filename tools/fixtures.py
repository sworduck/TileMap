"""Regenerate the local PNG fixtures with Python 3 and Pillow >= 11."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1] / "sample/fixtures"
INK = "#172d40"
PAPER = "#fbf9f3"


def label(draw, point, text, size, color, anchor="mm"):
    draw.text(point, text, fill=color, font=ImageFont.load_default(size=size), anchor=anchor)


def save(image, name, z, x, y):
    path = ROOT / name / str(z) / str(x) / f"{y}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, optimize=True)


for name, accent in [("A", "#136655"), ("B", "#934320")]:
    for z in range(3):
        for x in range(2**z):
            for y in range(2**z):
                fill = (171 + x * 12, 233 - y * 13, 224) if name == "A" else (255, 220 - x * 12, 153 - y * 12)
                tile = Image.new("RGB", (256, 256), fill)
                d = ImageDraw.Draw(tile)
                for i in range(32, 256, 32):
                    for j in range(32, 256, 32):
                        d.point((i, j), accent)
                d.line((0, 1, 256, 1), accent, 3)
                d.line((1, 0, 1, 256), accent, 3)
                d.polygon([(128, 6), (121, 16), (135, 16)], accent)
                d.polygon([(6, 128), (16, 121), (16, 135)], accent)
                d.rounded_rectangle((21, 21, 51, 51), radius=9, fill=accent)
                label(d, (36, 35), name, 18, "white")
                label(d, (128, 112), f"{z}/{x}/{y}", 44, INK)
                label(d, (128, 154), "Z     X     Y", 14, accent)
                label(d, (235, 231), f"{x * 256}, {y * 256}", 14, accent, "rm")
                save(tile, name, z, x, y)

for folder, number, rack in [("floor", "01", "#71869b"), ("floor2", "02", "#7e738b")]:
    plan = Image.new("RGB", (1024, 1024), PAPER)
    d = ImageDraw.Draw(plan)
    d.polygon([(32, 32), (992, 32), (992, 628), (760, 628), (760, 992), (32, 992)], "#e7e9e9", INK, 10)
    for x, y, w, h, color, name in [
        (50, 50, 220, 250, "#75c8b6", "IN"),
        (50, 320, 220, 250, "#f1b984", "CHECK"),
        (50, 753, 320, 220, "#8fbcdc", "PACK"),
        (400, 753, 340, 220, "#ccaeec", "OUT"),
    ]:
        d.rounded_rectangle((x, y, x + w, y + h), radius=12, fill=color)
        label(d, (x + w // 2, y + h // 2), name, 32, INK)
    for i in range(6):
        x = 328 + i * 110
        for y in range(80, 570, 60):
            d.rectangle((x, y, x + 68, y + 55), "#71869b")
        label(d, (x + 34, 52), f"R{i + 1}", 20, INK)
    d.line((106, 607, 106, 670, 570, 670, 570, 706), "#ca6931", 10)
    d.polygon([(550, 701), (590, 701), (570, 727)], "#ca6931")
    label(d, (881, 842), number, 64, INK)
    label(d, (881, 898), "WAREHOUSE", 20, INK)
    for x in range(4):
        for y in range(4):
            save(plan.crop((x * 256, y * 256, (x + 1) * 256, (y + 1) * 256)), folder, 0, x, y)
