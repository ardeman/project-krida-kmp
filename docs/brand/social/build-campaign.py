#!/usr/bin/env python3
"""Render the tester videos and the referral loker.

From the repo root:
  python3 docs/brand/social/build-campaign.py

Screenshots land in .tmp/campaign/. Finished png and mp4 land next to this file.
Needs ffmpeg and Google Chrome. On-screen words are the post: the bed is quiet
so a trending sound can replace it on TikTok and Reels.
"""
import os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "../../.."))
TMP = os.path.join(ROOT, ".tmp/campaign")
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
RAW = os.path.join(ROOT, "androidApp/src/main/res/raw/bgm_congklak.m4a")
os.makedirs(TMP, exist_ok=True)

# id, seconds. Stills have no seconds.
VIDEOS = {
    "uji-tiktok": [("uji-tt-1", 1.7), ("uji-tt-2", 1.8), ("uji-tt-3", 2.0), ("uji-tt-4", 2.0), ("uji-tt-5", 2.4)],
    "uji-instagram": [("uji-ig-1", 2.1), ("uji-ig-2", 2.2), ("uji-ig-3", 2.1), ("uji-ig-4", 2.6), ("uji-ig-5", 2.2)],
    "uji-youtube": [("uji-yt-1", 2.8), ("uji-yt-2", 3.0), ("uji-yt-3", 3.0), ("uji-yt-4", 3.8), ("uji-yt-5", 2.6)],
    "uji-facebook": [("uji-fb-1", 2.8), ("uji-fb-2", 3.0), ("uji-fb-3", 3.4), ("uji-fb-4", 3.8)],
    "loker-tiktok": [("loker-tt-1", 1.6), ("loker-tt-2", 1.8), ("loker-tt-3", 2.8), ("loker-tt-4", 2.2), ("loker-tt-5", 2.2)],
    "loker-youtube": [("loker-yt-1", 2.6), ("loker-yt-2", 3.2), ("loker-yt-3", 4.0), ("loker-yt-4", 3.6), ("loker-yt-5", 2.8)],
}
STILLS = {
    "uji-threads": "uji-threads.png",
    "loker": "loker.png",
    "loker-ig-1": "loker-ig-1.png",
    "loker-ig-2": "loker-ig-2.png",
    "loker-ig-3": "loker-ig-3.png",
    "loker-ig-4": "loker-ig-4.png",
}

def run(args):
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL)

def shoot(lid):
    # Height is on the section; Chrome's window has to match or the shot is padded.
    h = "1350" if lid in STILLS or lid == "uji-threads" else "1920"
    out = os.path.join(TMP, lid + ".png")
    subprocess.run([
        CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
        "--allow-file-access-from-files", "--no-first-run", "--disable-extensions",
        f"--user-data-dir={TMP}/prof", "--force-device-scale-factor=2",
        "--default-background-color=00000000", f"--window-size=1080,{h}",
        "--virtual-time-budget=4000", f"--screenshot={out}",
        f"file://{HERE}/campaign.html?l={lid}",
    ], check=True, stderr=subprocess.DEVNULL)
    return out

def clip(png, dur, dest, w, h, drift):
    # Slow drift so a still reads as video. Source is 2x from Chrome.
    sw, sh = w * 2, h * 2
    # drift in CSS pixels across the 2x shot, then we scale... simpler: crop the 2x image.
    cw, ch = int(w * 2), int(h * 2)
    # The screenshot is already 2x the CSS size. A small zoom gives the pan room.
    sw, sh = int(cw * 1.06) // 2 * 2, int(ch * 1.06) // 2 * 2
    frames_scale = f"scale={sw}:{sh}"
    if drift == "down":
        xy = f"'(iw-{cw})/2':'(ih-{ch})*t/{dur}'"
    elif drift == "up":
        xy = f"'(iw-{cw})/2':'(ih-{ch})*(1-t/{dur})'"
    else:
        xy = f"'(iw-{cw})*t/{dur}':'(ih-{ch})/2'"
    vf = f"{frames_scale},crop={cw}:{ch}:{xy},scale={w}:{h},fps=30,format=yuv420p"
    run(["ffmpeg", "-v", "error", "-y", "-loop", "1", "-i", png, "-vf", vf,
         "-t", str(dur), "-c:v", "libx264", "-crf", "18", "-preset", "veryfast", dest])

def finish(name, parts, music):
    lst = os.path.join(TMP, name + ".txt")
    with open(lst, "w") as f:
        f.write("".join(f"file '{p}'\n" for p in parts))
    silent = os.path.join(TMP, name + "-v.mp4")
    run(["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", lst, "-c", "copy", silent])
    dest = os.path.join(HERE, name + ".mp4")
    if music:
        run(["ffmpeg", "-v", "error", "-y", "-i", silent, "-stream_loop", "-1", "-i", RAW,
             "-filter_complex", "[1:a]volume=0.22,afade=in:d=0.3,afade=out:st=" + music + ":d=0.8[a]",
             "-map", "0:v", "-map", "[a]", "-c:v", "copy", "-c:a", "aac", "-b:a", "160k",
             "-shortest", "-movflags", "+faststart", dest])
    else:
        run(["ffmpeg", "-v", "error", "-y", "-i", silent, "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
             "-c:v", "copy", "-c:a", "aac", "-shortest", "-movflags", "+faststart", dest])
    print(name, "ok")

def main():
    # The mp4s are screen recordings from build-play.py. This script only paints stills.
    wanted = sys.argv[1:] or list(STILLS)
    wanted = [n for n in wanted if n not in VIDEOS]
    shots = {}
    ids = []
    for name in wanted:
        if name in VIDEOS:
            ids += [i for i, _ in VIDEOS[name]]
        elif name in STILLS:
            ids.append(name)
    for lid in dict.fromkeys(ids):
        shots[lid] = shoot(lid)
        print("shot", lid)
    drifts = ["down", "up", "down", "up", "down"]
    for name, slides in VIDEOS.items():
        if name not in wanted and wanted != list(VIDEOS) + list(STILLS):
            if name not in wanted:
                continue
        if wanted and name not in wanted:
            continue
        parts = []
        total = 0
        for n, (lid, dur) in enumerate(slides):
            dest = os.path.join(TMP, f"{name}-{n}.mp4")
            h = 1920
            clip(shots[lid], dur, dest, 1080, h, drifts[n % 3])
            parts.append(dest)
            total += dur
        finish(name, parts, f"{total - 0.8:.2f}" if name.startswith("uji-") else None)
    for lid, filename in STILLS.items():
        if wanted and lid not in wanted:
            continue
        # Chrome already wrote a 2x png. Scale to the posted size.
        src = shots[lid]
        h = 1350
        dest = os.path.join(HERE, filename)
        run(["ffmpeg", "-v", "error", "-y", "-i", src, "-vf", f"scale=1080:{h}", dest])
        print(filename, "ok")

if __name__ == "__main__":
    main()
