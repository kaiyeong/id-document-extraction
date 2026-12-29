"""Second batch of SYNTHETIC test images (fictional data only). Run: python3 make_samples_2.py"""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

OUT = "samples"
os.makedirs(OUT, exist_ok=True)
FONTS = ["/System/Library/Fonts/Menlo.ttc", "/System/Library/Fonts/Monaco.ttf",
         "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"]
def font(size):
    for f in FONTS:
        if os.path.exists(f):
            return ImageFont.truetype(f, size)
    return ImageFont.load_default()

# ---- MRZ helpers (ICAO 9303, TD3) ----
def val(c):
    if c.isdigit(): return int(c)
    if c == "<": return 0
    return ord(c) - 55
def cd(s):
    return str(sum(val(c) * (7, 3, 1)[i % 3] for i, c in enumerate(s)) % 10)

def td3_line2(number, nat, dob, sex, exp):
    number = number.ljust(9, "<")
    personal = "<" * 14
    body = (number + cd(number) + nat + dob + cd(dob) + sex + exp + cd(exp)
            + personal + cd(personal))
    composite = cd(body[0:10] + body[13:20] + body[21:43])
    return body + composite

def td3_line1(country, surname, given):
    return ("P<" + country + surname + "<<" + "<".join(given)).ljust(44, "<")[:44]

def passport(name, surname, given, number="K01234567", country="MYS",
             nat_word="MALAYSIA", dob="900315", dob_txt="15 MAR 1990",
             sex="M", exp="330914", exp_txt="14 SEP 2033"):
    l1 = td3_line1(country, surname, given)
    l2 = td3_line2(number, country, dob, sex, exp)
    assert len(l1) == 44 and len(l2) == 44
    img = Image.new("RGB", (1500, 760), "white")
    d = ImageDraw.Draw(img)
    f, big, mono = font(34), font(42), font(46)
    d.text((60, 40), "PASSPORT / PASPORT", font=big, fill="black")
    d.text((60, 120), f"Type P   Code {country}   Passport No: {number}", font=f, fill="black")
    d.text((60, 180), "Surname: " + surname, font=f, fill="black")
    d.text((60, 235), "Given names: " + " ".join(given), font=f, fill="black")
    d.text((60, 290), "Nationality: " + nat_word, font=f, fill="black")
    d.text((60, 345), f"Date of birth: {dob_txt}    Sex: {sex}", font=f, fill="black")
    d.text((60, 400), "Date of expiry: " + exp_txt, font=f, fill="black")
    d.text((40, 560), l1, font=mono, fill="black")
    d.text((40, 640), l2, font=mono, fill="black")
    img.save(f"{OUT}/{name}.png")
    print(name, "\n  ", l1, "\n  ", l2)
    return img, l2

# 1. clean, NOT expired, real ISO country code -> should be able to reach ACCEPTED
valid, l2 = passport("synthetic_passport_mys_valid", "TAN", ["JOHN", "WEI"])
# 2. one given name
passport("synthetic_passport_mys_one_given", "TAN", ["JOHN"])
# 3. three given names
passport("synthetic_passport_mys_three_given", "TAN", ["JOHN", "WEI", "MING"])

# 4. mild degradations of the clean passport (should pass the blur gate, scores may drift)
valid.filter(ImageFilter.GaussianBlur(1)).save(f"{OUT}/synthetic_passport_mys_blur1.png")
valid.filter(ImageFilter.GaussianBlur(1.5)).save(f"{OUT}/synthetic_passport_mys_blur15.png")
valid.save(f"{OUT}/synthetic_passport_mys_jpeg20.jpg", quality=20)
w, h = valid.size
valid.resize((w // 2, h // 2)).save(f"{OUT}/synthetic_passport_mys_half.png")

# 5. MyKad with a NON-citizen label: must NOT yield nationality MYS
img = Image.new("RGB", (1200, 760), (235, 240, 250))
d = ImageDraw.Draw(img)
f, big = font(34), font(46)
d.text((60, 40), "MALAYSIA", font=big, fill="black")
d.text((60, 110), "KAD PENGENALAN  MYKAD", font=f, fill="black")
d.text((60, 260), "850320-14-5124", font=big, fill="black")
d.text((60, 360), "NURUL AINA BINTI AHMAD", font=f, fill="black")
d.text((60, 420), "NO 12 JALAN BUNGA RAYA", font=f, fill="black")
d.text((60, 470), "50000 KUALA LUMPUR", font=f, fill="black")
d.text((60, 560), "BUKAN WARGANEGARA    PEREMPUAN", font=f, fill="black")
img.save(f"{OUT}/synthetic_mykad_non_citizen.png")

# 6. text but not an identity document
img = Image.new("RGB", (1200, 600), "white")
d = ImageDraw.Draw(img)
d.text((60, 100), "SHOPPING LIST", font=font(40), fill="black")
d.text((60, 200), "MILK  EGGS  BREAD  RICE", font=font(40), fill="black")
img.save(f"{OUT}/not_a_document.png")
print("done:", sorted(os.listdir(OUT)))
