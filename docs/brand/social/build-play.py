#!/usr/bin/env python3
"""Cut the simulator recordings into the tester and referral videos.

Sources are local takes in .tmp/campaign/sim (not in git): ular.mov, ludo.mov,
balok.mov, congklak.mov. The simulator capture has no audio. One caption line
sits on the picture. From the repo root:

  python3 docs/brand/social/build-play.py
"""
import os, subprocess
HERE = os.path.dirname(os.path.abspath(__file__))
SIM = os.path.abspath(os.path.join(HERE, "../../../.tmp/campaign/sim"))
TMP = os.path.abspath(os.path.join(HERE, "../../../.tmp/campaign/play"))
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
os.makedirs(TMP, exist_ok=True)

# Portrait phone, status bar and the empty top trimmed. Each game sits differently.
ULAR = "crop=1206:2144:0:380,scale=1080:1920,fps=30,format=yuv420p"
LUDO = "crop=1206:2144:0:180,scale=1080:1920,fps=30,format=yuv420p"
BALOK = "crop=1206:2144:0:420,scale=1080:1920,fps=30,format=yuv420p"
# Congklak is drawn sideways on the tall simulator. Turn it upright and keep the holes.
CONG = "transpose=2,crop=467:830:1000:150,scale=1080:1920,fps=30,format=yuv420p"

# name, source, start, length, filter
CLIPS = {
    "ular-open": ("ular.mov", 26.0, 12.0, ULAR),
    "ular-play": ("ular.mov", 50.0, 13.0, ULAR),
    "ular-late": ("ular.mov", 62.0, 8.0, ULAR),
    "ludo-open": ("ludo.mov", 36.0, 8.0, LUDO),
    "ludo-play": ("ludo.mov", 58.0, 13.0, LUDO),
    "balok": ("balok.mov", 40.0, 8.0, BALOK),
    "cong-a": ("congklak.mov", 46.0, 8.0, CONG),
    "cong-b": ("congklak.mov", 44.0, 13.0, CONG),
}

def run(args):
    subprocess.run(args, check=True)

def cut(name):
    src, start, dur, vf = CLIPS[name]
    dest = os.path.join(TMP, name + ".mp4")
    run(["ffmpeg", "-v", "error", "-y", "-ss", str(start), "-t", str(dur),
         "-i", os.path.join(SIM, src),
         "-f", "lavfi", "-t", str(dur), "-i", "anullsrc=r=48000:cl=stereo",
         "-vf", vf, "-map", "0:v", "-map", "1:a",
         "-c:v", "libx264", "-crf", "18", "-preset", "veryfast",
         "-c:a", "aac", "-shortest", "-movflags", "+faststart", dest])
    return dest

def join(names, dest):
    lst = dest + ".txt"
    with open(lst, "w") as f:
        f.write("".join(f"file '{os.path.join(TMP, n + '.mp4')}'\n" for n in names))
    run(["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", lst,
         "-c", "copy", "-movflags", "+faststart", dest])

def caption_png(text, dest, size):
    page = os.path.join(TMP, "cap.html")
    safe = text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>")
    html = """<!doctype html><meta charset="utf-8"><style>
body{margin:0;width:1080px;height:190px;background:transparent;display:flex;
align-items:center;justify-content:center;box-sizing:border-box;padding:0 168px 0 36px}
p{margin:0;color:#fff;font:400 %dpx/1.12 "Arial Black",Impact,sans-serif;text-align:center;
-webkit-text-stroke:8px #000;paint-order:stroke fill}
</style><p>%s</p>""" % (size, safe)
    with open(page, "w") as f:
        f.write(html)
    subprocess.run([
        CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
        "--allow-file-access-from-files", "--no-first-run",
        f"--user-data-dir={TMP}/prof", "--force-device-scale-factor=1",
        "--default-background-color=00000000", "--window-size=1080,190",
        "--virtual-time-budget=2000", f"--screenshot={dest}", f"file://{page}",
    ], check=True, stderr=subprocess.DEVNULL)

def caption(src, dest, text, at, size):
    png = os.path.join(TMP, os.path.basename(dest) + ".cap.png")
    caption_png(text, png, size)
    run(["ffmpeg", "-v", "error", "-y", "-i", src, "-i", png, "-filter_complex",
         f"[0:v][1:v]overlay=x=0:y=H-h-260:enable='gte(t,{at})'[v]",
         "-map", "[v]", "-map", "0:a", "-c:v", "libx264", "-crf", "18", "-preset", "veryfast",
         "-c:a", "copy", "-movflags", "+faststart", dest])

def length(names):
    return sum(CLIPS[n][2] for n in names)

# file, clips, caption, seconds before the line, font size
VIDEOS = [
    ("uji-tiktok.mp4", ["ular-play"], "Nemu yang aneh? Lapor.", 9.0, 52),
    ("uji-instagram.mp4", ["ludo-play"], "Kirim ke teman\nyang suka nyari salah.", 8.5, 46),
    ("uji-youtube.mp4", ["cong-a", "ular-late"], "Lapor yang aneh.\nHadiahnya bukan uang.", 0.6, 46),
    ("uji-facebook.mp4", ["ular-open"], "Masih ingat ular tangga?\nSekarang di HP.", 5.5, 46),
    ("loker-tiktok.mp4", ["cong-b"], "Bukan gaji. Ajak teman main.", 8.0, 46),
    ("loker-youtube.mp4", ["ludo-open", "balok"], "Bukan gaji. Ajak teman, dapat komisi.", 0.8, 40),
]

needed = {n for _, order, _, _, _ in VIDEOS for n in order}
for name in needed:
    cut(name)
    print("clip", name)
for filename, order, text, at, size in VIDEOS:
    bare = os.path.join(TMP, filename)
    join(order, bare)
    caption(bare, os.path.join(HERE, filename), text, at, size)
    print(filename, round(length(order), 1))
