"""Build the fictional city shared by the search and track examples. Pillow >= 11."""
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

root = Path(__file__).resolve().parents[1]
canvas = Image.new("RGB", (2048, 2048), "#f4f1e9")
d = ImageDraw.Draw(canvas)


def line(points, color, width):
    d.line([(x*2,y*2) for x,y in points], color, width*2, joint="curve")


def area(box, radius, color):
    d.rounded_rectangle(tuple(x*2 for x in box), radius=radius*2, fill=color)


for x in range(-20, 1024, 83):
    for y in range(10, 1024, 74):
        area((x,y,x+71,y+63),6,"#e7e3da")
        area((x+6,y+8,x+31,y+53),2,"#dcd9d1")
        area((x+36,y+8,x+64,y+36),2,"#dcd9d1")

for x,y,w,h in [(244,264,218,152),(660,585,205,192),(95,720,116,140),(715,55,170,122)]:
    area((x,y,x+w,y+h), 22, "#c0dfbd")
    for i in range(45):
        a,b = x+12+((i*41)%(w-24)), y+12+((i*29)%(h-24))
        area((a-6,b-6,a+7,b+7),6,"#a5cfa7")
    line([(x+8,y+h-18),(x+w//2,y+h//2),(x+w-6,y+16)], "#f6f5ea",4)

river = [(x,486 + 68*math.sin((x-50)/119) - .2*(x-500)) for x in range(-80,1105,4)]
line(river,"#95c8ce",94)
line(river,"#b0dce1",85)
roads = [[(-10,194),(740,194),(1030,265)],[(560,-10),(560,820),(668,1030)],
         [(222,-10),(222,1030)],[(0,711),(392,711),(550,611),(1024,611)],
         [(0,855),(475,855),(805,832),(1024,985)],[(725,-10),(725,415),(881,563),(1024,563)],
         [(80,0),(80,320),(222,444),(392,444),(560,390),(725,390),(1024,300)],
         [(392,444),(392,855)],[(901,340),(901,909)]]
for pts in roads:
    line(pts, "#c8c4bb",21)
    line(pts, "#ffffff",17)
for pts in (roads[0], roads[3]):
    line(pts,"#f6cc86",10)
for x,y,title in [(345,307,"CEDAR PARK"),(766,737,"WILLOW PARK"), (381,92,"NORTH END"),
                  (750,512,"THE QUAYS"),(227,925,"WEST BANK"),(570,802,"MARKET")]:
    d.text((2*x,2*y),title,font=ImageFont.load_default(size=29),anchor="mm",
           fill="#536968",stroke_width=3,stroke_fill="#f4f1e9")
for z in range(4):
    side = 256 << z
    level = canvas.resize((side,side), Image.Resampling.LANCZOS)
    for x in range(1<<z):
        for y in range(1<<z):
            tile = level.crop((x*256,y*256,(x+1)*256,(y+1)*256))
            for folder in ["sample/fixtures", "android-only/app/src/main/assets"]:
                path = root / folder / "city" / str(z) / str(x) / f"{y}.png"
                path.parent.mkdir(parents=True, exist_ok=True)
                tile.save(path, optimize=True)
