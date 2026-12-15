#!/usr/bin/env python3
"""Builds <campaign>-tiktok.mp4 from simulator recordings (simctl recordVideo, r-*.mov).
Usage, from the repo root: python3 docs/brand/social/build-tiktok.py <community-tester|partner> <folder with r-*.mov>
Needs ffmpeg and Google Chrome. Clip start times below belong to the recordings of 2026-12-15."""
import os, subprocess, sys
CAMPAIGN = sys.argv[1]; W = os.path.abspath(sys.argv[2]); HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.abspath(HERE + "/../../../androidApp/src/main/res/raw")
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
run = lambda *a: subprocess.run(a, check=True, stdout=subprocess.DEVNULL)

SHARED = "bg fp mp fl ml g1 g2 g3 g4".split()  # background, phone frames and game names
LAYERS = {"community-tester": "t1 t1b t2 t3 t4 t5 c1 c2 c3", "partner": "t1 t1b t2 k1 k2 t3 t4 r1 r2 r3 t5 e1 e2"}[CAMPAIGN].split()
for l in SHARED + LAYERS:
    page = "community-tester-tiktok" if l in SHARED or CAMPAIGN == "community-tester" else "partner"
    size = "1700,800" if l in ("fl", "ml") else "1080,1920"
    subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files",
        f"--user-data-dir={W}/prof", "--default-background-color=00000000", f"--window-size={size}",
        "--virtual-time-budget=6000", f"--screenshot={W}/L-{l}.png",
        f"file://{HERE}/{page}.html?l={l}"], check=True, stderr=subprocess.DEVNULL)

def scene(n, dur, clip=None, wide=False, layers=(), freeze=None, pan=None):
    """layers: (png id, time it pops in). freeze: second at which the clip stops with a camera flash."""
    inp = ["-loop", "1", "-t", str(dur), "-i", f"{W}/L-bg.png"]; f = "[0]fps=30,format=rgba[v0];"; cur = "v0"; k = 1
    if clip:
        name, ss, speed = clip; m, fr = ("ml", "fl") if wide else ("mp", "fp")
        w, h = (1570, 722) if wide else (600, 1304)
        inp += ["-ss", str(ss), "-t", str(dur * speed + .5), "-i", f"{W}/r-{name}.mov", "-loop", "1", "-t", str(dur), "-i", f"{W}/L-{m}.png",
                "-loop", "1", "-t", str(dur), "-i", f"{W}/L-{fr}.png"]
        hold = f",trim=0:{freeze},tpad=stop_mode=clone:stop_duration={dur}" if freeze else f",tpad=stop_mode=clone:stop_duration={dur}"
        f += (f"[1]setpts=(PTS-STARTPTS)/{speed},fps=30{hold},trim=0:{dur},setpts=PTS-STARTPTS,scale={w}:{h},format=rgba[c];"
              f"[2]fps=30,format=rgba,crop={w}:{h}:0:0,alphaextract[m];[c][m]alphamerge[r];"
              f"[3]fps=30,format=rgba[b];[b][r]overlay=54:54:shortest=1[ph];")
        x, y = pan or ("186", "506")
        f += f"[{cur}][ph]overlay=x='{x}':y='{y}':shortest=1[v1];"; cur = "v1"; k = 4
    for i, (l, t0) in enumerate(layers):
        inp += ["-loop", "1", "-t", str(dur), "-i", f"{W}/L-{l}.png"]
        # Drop up into place with an ease-out, fading in.
        fade = f",fade=in:st={t0}:d=0.18:alpha=1" if t0 is not None else ""
        yy = f"70*pow(1-min(max((t-{t0})/0.35,0),1),3)" if t0 is not None else "0"
        f += f"[{k}]fps=30,format=rgba{fade}[l{i}];[{cur}][l{i}]overlay=x=0:y='{yy}':shortest=1[o{i}];"; cur = f"o{i}"; k += 1
    if freeze:
        f += f"color=white:s=1080x1920:r=30:d={dur},format=rgba,fade=in:st={freeze-.03}:d=0.03:alpha=1,fade=out:st={freeze+.05}:d=0.3:alpha=1[fl];[{cur}][fl]overlay=shortest=1[fz];"; cur = "fz"
    f += f"[{cur}]format=yuv420p[out]"
    run("ffmpeg", "-v", "error", "-y", *inp, "-filter_complex", f, "-map", "[out]", "-t", str(dur), "-c:v", "libx264", "-crf", "16", f"{W}/S{n}.mp4")
    return dur

if CAMPAIGN == "community-tester":
    CUT = 1.7
    d = [scene(0, 3.6, ("CongklakComputer", 19, 1.3), True, [("t1", None), ("t1b", 1.0)], pan=("-20-130*t", "690")),
         scene(1, CUT, ("UlarTangga", 16.4, 1.15), layers=[("t2", 0.0), ("g1", 0.1)]),
         scene(2, CUT, ("Balok", 28.2, 1.0), layers=[("t2", None), ("g2", 0.0)]),
         scene(3, CUT, ("Gaple", 4.6, 1.6), True, [("t2", None), ("g3", 0.0)], pan=("-330-60*t", "690")),
         scene(4, CUT, ("Werewolf", 7.4, 1.2), layers=[("t2", None), ("g4", 0.0)]),
         scene(5, 2.6, ("UlarTangga", 29.0, 1.0), layers=[("t3", 0.0)], freeze=1.3),
         scene(6, 3.4, ("Uji", 2.0, 1.0), layers=[("t4", 0.0)]),
         scene(7, 4.6, layers=[("t5", 0.0), ("c1", 0.35), ("c2", 0.8), ("c3", 1.4)])]
else:
    CUT = 1.5
    d = [scene(0, 3.6, ("CongklakComputer", 22, 1.3), True, [("t1", None), ("t1b", 1.1)], pan=("-20-130*t", "690")),
         scene(1, 3.0, layers=[("t2", 0.0), ("k1", 0.3), ("k2", 0.9)]),
         scene(2, CUT, ("UlarTangga", 16.4, 1.15), layers=[("t3", 0.0), ("g1", 0.1)]),
         scene(3, CUT, ("Gaple", 4.6, 1.6), True, [("t3", None), ("g3", 0.0)], pan=("-330-60*t", "690")),
         scene(4, CUT, ("Werewolf", 7.4, 1.2), layers=[("t3", None), ("g4", 0.0)]),
         scene(5, 5.0, layers=[("t4", 0.0), ("r1", 0.4), ("r2", 1.5), ("r3", 2.4)]),
         scene(6, 5.0, layers=[("t5", 0.0), ("e1", 0.3), ("e2", 1.2)])]
st = [sum(d[:i]) for i in range(len(d))]; total = sum(d)
open(f"{W}/list.txt", "w").write("".join(f"file '{W}/S{i}.mp4'\n" for i in range(len(d))))
if CAMPAIGN == "community-tester":
    fx = [("sfx_sow", .2), ("sfx_flourish", 1.0), ("sfx_step", st[1] + .7), ("sfx_place", st[2] + 1.2), ("sfx_domino", st[3] + .4),
          ("sfx_bell", st[4] + .1), ("sfx_tap", st[5] + 1.27), ("sfx_tap", st[6] + .1), ("sfx_store", st[7] + .35), ("sfx_win", st[7] + .8)]
else:
    fx = [("sfx_sow", .2), ("sfx_flourish", 1.1), ("sfx_place", st[1] + .4), ("sfx_tap", st[1] + .95), ("sfx_step", st[2] + .7),
          ("sfx_domino", st[3] + .4), ("sfx_bell", st[4] + .1), ("sfx_store", st[5] + .45), ("sfx_store", st[5] + 1.55), ("sfx_tap", st[6] + .3)]
a = f"[1]volume=0.75,afade=in:d=0.1,afade=out:st={total-1}:d=1[m];" + "".join(
    f"[{i+2}]volume=0.9,adelay={int(t*1000)}:all=1[a{i}];" for i, (_, t) in enumerate(fx))
a += "[m]" + "".join(f"[a{i}]" for i in range(len(fx))) + f"amix=inputs={len(fx)+1}:duration=first:normalize=0,loudnorm=I=-15:TP=-1.5,aresample=48000[a]"
run("ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", f"{W}/list.txt", "-t", str(total), "-i", f"{RAW}/bgm_congklak.m4a",
    *sum([["-i", f"{RAW}/{n}.m4a"] for n, _ in fx], []), "-filter_complex", a, "-map", "0:v", "-map", "[a]",
    "-c:v", "libx264", "-crf", "19", "-preset", "slow", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k", "-ar", "48000",
    "-movflags", "+faststart", "-t", str(total), f"{HERE}/{CAMPAIGN}-tiktok.mp4")
print("seconds", total)
