import sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
S = sys.argv[1]; O = sys.argv[2]
def rounded(im, r):
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, im.width - 1, im.height - 1), r, fill=255)
    out = im.convert("RGBA"); out.putalpha(m); return out

shade = Image.open(f"{S}/03-shade.png").convert("RGB")
card = rounded(shade.crop((42, 640, 1038, 1549)), 76)
bag = Image.open(f"{S}/06-bag-secured.png").convert("RGB")
bagged = rounded(bag.crop((42, 640, 1038, 983)), 76)
desk = Image.open(f"{S}/05-desk-mode.png").convert("RGB").crop((0, 70, 2400, 1030))

def save(im, name, w):
    h = round(im.height * w / im.width)
    im.resize((w, h), Image.LANCZOS).save(f"{O}/{name}", "WEBP", quality=88, method=6)
    print(name, w, h)
save(card, "live-card.webp", 620)
save(bagged, "profit-bagged.webp", 620)
save(desk, "desk-mode.webp", 960)

# Lock screen in the Seeker's dark style: our own dark wallpaper, a plain status bar and clock,
# and the real LiveBags Live Update card from the capture.
W, H = 1080, 2400
bg = Image.new("RGB", (W, H), (6, 8, 12))
glow = Image.new("RGB", (W, H), (0, 0, 0)); g = ImageDraw.Draw(glow)
g.ellipse((-300, 1500, 900, 2700), fill=(60, 26, 110)); g.ellipse((500, -400, 1500, 500), fill=(18, 30, 52))
glow = glow.filter(ImageFilter.GaussianBlur(220))
bg = Image.blend(bg, glow, 0.85)
d = ImageDraw.Draw(bg)
F = "/usr/share/fonts/opentype/inter/"
sb = ImageFont.truetype(F + "Inter-Medium.otf", 40)
d.text((64, 44), "9:41", font=sb, fill=(236, 239, 244))
# signal bars, wifi, battery (drawn simply)
x = 820
for i, hh in enumerate((12, 20, 28, 36)):
    d.rounded_rectangle((x + i * 14, 86 - hh, x + i * 14 + 8, 86), 2, fill=(236, 239, 244))
cx, cy = 925, 88
for r in (36, 24, 12):
    d.pieslice((cx - r, cy - r, cx + r, cy + r), 225, 315, fill=(236, 239, 244))
    if r > 12: d.pieslice((cx - r + 7, cy - r + 7, cx + r - 7, cy + r - 7), 225, 315, fill=bg.getpixel((cx, cy - r + 3)))
d.rounded_rectangle((968, 56, 1022, 86), 7, outline=(236, 239, 244), width=3)
d.rounded_rectangle((973, 61, 1017, 81), 4, fill=(236, 239, 244))
d.rounded_rectangle((1024, 65, 1030, 77), 2, fill=(236, 239, 244))
big = ImageFont.truetype(F + "Inter-Thin.otf", 250)
d.text((W // 2, 300), "9:41", font=big, fill=(240, 242, 247), anchor="mm")
dt = ImageFont.truetype(F + "Inter-Regular.otf", 44)
d.text((W // 2, 470), "Monday, December 14", font=dt, fill=(196, 202, 214), anchor="mm")
bg = bg.convert("RGBA")
bg.alpha_composite(card, (42, 600))
d = ImageDraw.Draw(bg)
d.rounded_rectangle((W // 2 - 70, H - 40, W // 2 + 70, H - 30), 5, fill=(220, 224, 232))
lock = bg.convert("RGB").resize((486, 1080), Image.LANCZOS)
lock.save(f"{O}/lock-screen.webp", "WEBP", quality=88, method=6)
bg.convert("RGB").resize((540, 1200)).save(f"{O}/lock-preview.png")
print("lock-screen.webp 486 1080")
