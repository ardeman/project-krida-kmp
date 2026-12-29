#!/usr/bin/env python3
"""Build the website share previews: web/public/og.png and og-en.png (1200x630).

Only the screens are taken from the store screenshots; the bezels are drawn in
CSS, so they are always whole. Needs Google Chrome. From the repo root:

  python3 docs/brand/social/build-og.py

After changing the picture, raise the ?v= number in web/src/layouts/Base.astro
so chat apps fetch the new one.
"""
import os, pathlib, subprocess, tempfile

ROOT = pathlib.Path(__file__).resolve().parents[3]
SHOTS = ROOT / "docs/brand/store/screenshots"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# Screen area inside each store screenshot: image width, then x, y, w, h.
TABLET = (2560, 962, 349, 1485, 901)
PHONE = (1320, 207, 792, 906, 1972)

def screen(path, area, width):
    """CSS that shows only the screen area of a screenshot, `width` px wide."""
    full, x, y, w, h = area
    k = width / w
    return (f"width:{width}px;height:{h * k:.2f}px;background:url('{path.as_uri()}') "
            f"{-x * k:.2f}px {-y * k:.2f}px/{full * k:.2f}px auto no-repeat")

def page(lang, tagline):
    tablet = screen(SHOTS / f"android-tablet-10-2560x1600/{lang}/03-congklak.png", TABLET, 478)
    phone = screen(SHOTS / f"iphone-6.9-1320x2868/{lang}/02-home.png", PHONE, 226)
    return f"""<!doctype html><meta charset="utf-8"><style>
@font-face{{font-family:Nunito;src:url('{(ROOT / "androidApp/src/main/res/font/nunito.ttf").as_uri()}');font-weight:200 1000}}
*{{box-sizing:border-box;margin:0}}
body{{width:1200px;height:630px;overflow:hidden;position:relative;
  background:radial-gradient(circle at 28% 30%,#f7d7b5,#f1c497 50%,#e9ab72)}}
.brand{{position:absolute;left:48px;top:50%;transform:translateY(-50%);width:276px}}
.brand img{{width:270px;display:block}}
.brand p{{font:700 23px Nunito;color:#5a4537;margin-top:16px;white-space:nowrap}}
.device{{position:absolute;top:50%;transform:translateY(-50%)}}
.tablet{{left:362px;padding:11px;border-radius:21px;background:#1c1c1f;
  box-shadow:inset 0 0 0 1.5px #45454b,0 14px 28px rgba(90,48,18,.36)}}
.tablet .screen{{border-radius:10px}}
.phone{{left:902px;padding:8px;border-radius:46px;background:#050506;
  box-shadow:inset 0 0 0 2px #55555b,0 14px 28px rgba(90,48,18,.36)}}
.phone .screen{{border-radius:37px}}
.phone i{{position:absolute;width:3px;background:#36363b;border-radius:2px}}
</style>
<div class="brand"><img src="{(ROOT / "docs/brand/wordmark.svg").as_uri()}"><p>{tagline}</p></div>
<div class="device tablet"><div class="screen" style="{tablet}"></div></div>
<div class="device phone"><i style="left:-2px;top:96px;height:21px"></i><i style="left:-2px;top:134px;height:35px"></i>
<i style="left:-2px;top:178px;height:35px"></i><i style="right:-2px;top:146px;height:55px"></i>
<div class="screen" style="{phone}"></div></div>"""

for lang, name, tagline in (("id", "og.png", "Main bareng, di mana saja."),
                            ("en", "og-en.png", "Play together, anywhere.")):
    with tempfile.TemporaryDirectory() as tmp:
        html = pathlib.Path(tmp, "og.html")
        html.write_text(page(lang, tagline), encoding="utf-8")
        subprocess.run([CHROME, "--headless", "--disable-gpu", "--hide-scrollbars",
                        "--allow-file-access-from-files", "--force-device-scale-factor=1",
                        f"--user-data-dir={tmp}/profile", "--window-size=1200,630",
                        "--virtual-time-budget=3000",
                        f"--screenshot={ROOT / 'web/public' / name}", html.as_uri()],
                       check=True, stderr=subprocess.DEVNULL, timeout=90)
    print(name, os.path.getsize(ROOT / "web/public" / name) // 1024, "KB")
