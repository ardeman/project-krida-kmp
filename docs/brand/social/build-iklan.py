#!/usr/bin/env python3
"""Build the paid ad for Penyusup: iklan-penyusup.mp4, 15 s, 1080x1920.

Sources are Android emulator takes in .tmp/campaign/ads (not in git):
penyusup-intip.webm (passing the phone) and penyusup-tuduh.webm (a wrong
accusation). Sound is the game's own music and effects. From the repo root:

  python3 docs/brand/social/build-iklan.py
"""
import os, subprocess
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "../../.."))
TMP = os.path.join(ROOT, ".tmp/campaign/ads")
RES = os.path.join(ROOT, "androidApp/src/main/res")
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# The card screens: the plain area above the card holds the line of text.
CARD = "crop=1080:1920:0:305"
# The fairground: trimmed to the scene, with its sky carried up behind the text.
FAIR = "crop=980:1442:50:420,scale=1080:-2,pad=1080:1920:0:330:color=0x1D1639"

# source, start, seconds of source, seconds on screen, filter, text
SCENES = [
    ("intip", 2.30, 2.0, 2.0, CARD, "Lima orang. Satu HP.<br><b>Satu penyusup.</b>"),
    ("intip", 6.90, 3.0, 3.0, CARD, "Empat orang<br>tahu katanya."),
    ("intip", 1.60, 2.0, 2.0, CARD, "Satu orang<br><b>pura-pura tahu.</b>"),
    ("tuduh", 1.90, 2.7, 2.7, FAIR, "Beri petunjuk.<br>Cari siapa yang bohong."),
    ("tuduh", 5.20, 3.6, 2.9, FAIR, "Yah, salah tuduh.<br><b>Penyusup lolos!</b>"),
]
END = 2.4
# effect, second in the video, volume
SOUNDS = [
    ("sfx_unmask", 0.0, 0.9), ("sfx_peek", 2.81, 1.0), ("sfx_peek", 5.58, 1.0),
    ("sfx_vote", 9.36, 1.0), ("sfx_escape", 10.2, 0.9), ("sfx_flourish", 12.6, 0.8),
]

def run(args):
    subprocess.run(args, check=True)

def page(body, dest, height):
    src = os.path.join(TMP, "page.html")
    with open(src, "w") as f:
        f.write(f"""<!doctype html><meta charset="utf-8"><style>
@font-face{{font-family:N;src:url(file://{RES}/font/nunito.ttf);font-weight:200 1000}}
*{{box-sizing:border-box;margin:0}}
body{{width:1080px;height:{height}px;font-family:N;font-weight:900;color:#F6EADC;text-align:center;
display:flex;flex-direction:column;align-items:center;justify-content:center}}
.t{{font-size:78px;line-height:1.14;-webkit-text-stroke:14px #1A120D;paint-order:stroke fill}}
b{{font-weight:900;color:#F2A65A}}
.end{{width:100%;height:100%;background:radial-gradient(circle at 50% 40%,#4A3423,#1A120D 75%);
padding:0 90px 260px;display:flex;flex-direction:column;align-items:center;justify-content:center}}
.end img{{width:640px;margin-bottom:90px}}
.end p{{font-size:84px;line-height:1.15}}
.end i{{font-style:normal;margin-top:70px;background:#C97A3A;color:#fff;font-size:54px;padding:30px 60px;border-radius:40px}}
</style>{body}""")
    run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--no-first-run",
         "--allow-file-access-from-files", f"--user-data-dir={TMP}/prof",
         "--force-device-scale-factor=1", "--default-background-color=00000000",
         f"--window-size=1080,{height}", "--virtual-time-budget=2000",
         f"--screenshot={dest}", f"file://{src}"])

args, graph, names = [], [], []
for i, (src, start, take, shown, vf, text) in enumerate(SCENES):
    png = f"{TMP}/text-{i}.png"
    page(f'<div class="t">{text}</div>', png, 240)
    args += ["-ss", str(start), "-t", str(take), "-i", f"{TMP}/penyusup-{src}.webm", "-i", png]
    graph.append(f"[{2*i}:v]setpts=(PTS-STARTPTS)*{shown/take},{vf},fps=30,setsar=1[a{i}];"
                 f"[a{i}][{2*i+1}:v]overlay=0:255,tpad=stop_mode=clone:stop_duration=1,"
                 f"trim=duration={shown},setpts=PTS-STARTPTS,format=yuv420p[v{i}]")
    names.append(f"[v{i}]")
n = 2 * len(SCENES)
page(f'<div class="end"><img src="file://{ROOT}/docs/brand/wordmark-dark.svg">'
     '<p>Main Penyusup<br>di Krida.</p><i>Gratis di Google Play</i></div>', f"{TMP}/end.png", 1920)
args += ["-loop", "1", "-t", str(END), "-i", f"{TMP}/end.png"]
graph.append(f"[{n}:v]fps=30,setsar=1,format=yuv420p[ve]")
graph.append("".join(names) + f"[ve]concat=n={len(SCENES)+1}:v=1:a=0[v]")
total = sum(s[3] for s in SCENES) + END
args += ["-i", f"{RES}/raw/bgm_penyusup.m4a"]
graph.append(f"[{n+1}:a]aformat=sample_rates=48000:channel_layouts=stereo,atrim=duration={total},"
             f"volume=0.7,afade=t=out:st={total-1}:d=1[m]")
mix = "[m]"
for k, (name, at, vol) in enumerate(SOUNDS):
    args += ["-i", f"{RES}/raw/{name}.m4a"]
    graph.append(f"[{n+2+k}:a]aformat=sample_rates=48000:channel_layouts=stereo,volume={vol},"
                 f"adelay={int(at*1000)}:all=1[s{k}]")
    mix += f"[s{k}]"
graph.append(f"{mix}amix=inputs={len(SOUNDS)+1}:normalize=0:duration=first,"
             "loudnorm=I=-16:TP=-1.5,aresample=48000[a]")
out = os.path.join(HERE, "iklan-penyusup.mp4")
run(["ffmpeg", "-v", "error", "-y", *args, "-filter_complex", ";".join(graph),
     "-map", "[v]", "-map", "[a]", "-t", str(total), "-c:v", "libx264", "-crf", "18", "-preset", "medium",
     "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", out])
print(out, total)
