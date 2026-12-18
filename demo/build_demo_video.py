"""
PARKAR AI — Automated Demo Video Production & Editing Pipeline
Generates:
  1. High-clarity voiceover narration audio clips (Edge TTS / SAPI fallback)
  2. Crisp 1920x1080 dark-mode edited presentation frames wrapping real Android & Dashboard captures
  3. Synchronized ASS/SRT multi-cue captions locked to exact audio timings
  4. Final edited H.264 / AAC MP4 (`PARKAR_AI_Demo_Video.mp4`) with xfade transitions & burned-in captions
"""
import asyncio
import math
import os
import re
import subprocess
import sys
import wave
from dataclasses import dataclass
from typing import List, Tuple

import imageio_ffmpeg
from PIL import Image, ImageDraw, ImageFilter, ImageFont

FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()
ROOT = r"c:\Users\HP\OneDrive\Desktop\junction 2027\demo"
RAW = os.path.join(ROOT, "raw")
AUDIO_DIR = os.path.join(ROOT, "audio")
SCENES_DIR = os.path.join(ROOT, "scenes")
OUT_MP4 = os.path.join(ROOT, "PARKAR_AI_Demo_Video.mp4")
OUT_SRT = os.path.join(ROOT, "PARKAR_AI_Demo.srt")
OUT_ASS = os.path.join(ROOT, "PARKAR_AI_Demo.ass")

W, H = 1920, 1080
FPS = 30
XFADE_SEC = 0.40
TAIL_PAUSE = 0.55  # breathing room per scene (also overlaps with xfade cleanly)

# Brand Palette
BG_DARK = (11, 20, 32)       # #0B1420
BG_CARD = (17, 36, 56)       # #112438
BG_BORDER = (34, 62, 94)     # #223E5E
LIME = (182, 255, 53)        # #B6FF35
YELLOW = (255, 212, 59)      # #FFD43B
BLUE = (66, 165, 245)        # #42A5F5
WHITE = (255, 255, 255)
MUTED = (165, 177, 190)


def load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    candidates = (
        [
            r"C:\Windows\Fonts\segoeuib.ttf",
            r"C:\Windows\Fonts\arialbd.ttf",
            r"C:\Windows\Fonts\calibrib.ttf",
        ]
        if bold
        else [
            r"C:\Windows\Fonts\segoeui.ttf",
            r"C:\Windows\Fonts\arial.ttf",
            r"C:\Windows\Fonts\calibri.ttf",
        ]
    )
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


@dataclass
class SceneSpec:
    key: str
    badge: str
    badge_color: Tuple[int, int, int]
    title: str
    subtitle: str
    bullets: List[str]
    layout: str  # "intro", "dual_phone", "single_phone", "dashboard", "outro"
    images: List[str]
    narration: str


SCENES: List[SceneSpec] = [
    SceneSpec(
        key="01_intro",
        badge="NAGPUR SMART MOBILITY PILOT",
        badge_color=LIME,
        title="PARKAR AI: See Hidden Parking.\nNavigate Smarter.",
        subtitle="Camera-to-Curb Spatial Intelligence & Map-First Parking Discovery for Nagpur.",
        bullets=[
            "Solves main-road congestion across Sitabuldi, Dharampeth & Sadar",
            "Discovers legal, underutilized side-lane bays instead of crowding main streets",
            "Separates visual detections, municipal legal verification & live reports",
        ],
        layout="intro",
        images=["03_map_home_car.png"],
        narration=(
            "Every peak hour in Nagpur, drivers pack crowded streets like Sitabuldi and Dharampeth, "
            "while safe legal parking bays stay hidden in nearby side lanes. "
            "Meet PARKAR AI, a map-first parking discovery and augmented reality navigation platform."
        ),
    ),
    SceneSpec(
        key="02_onboarding_perms",
        badge="SIMPLE FIRST-RUN EXPERIENCE",
        badge_color=BLUE,
        title="Built for Everyday Drivers\n& Non-Technical Users",
        subtitle="Clean multilingual onboarding with transparent privacy-first permission requests.",
        bullets=[
            "3-step guided introduction plus instant English, Hindi & Marathi UI switching",
            "Location, Camera, Compass & Notification consent explained clearly upfront",
            "Graceful manual-pin fallback so the map still works if GPS is restricted",
        ],
        layout="dual_phone",
        images=["01_onboarding.png", "02_permissions.png"],
        narration=(
            "Designed for every commuter, PARKAR AI opens with a simple three-step guide "
            "and clear permission prompts for GPS, camera, and motion sensors, "
            "while supporting instant English, Hindi, and Marathi switching."
        ),
    ),
    SceneSpec(
        key="03_map_first",
        badge="MAP-FIRST AUTO DISCOVERY",
        badge_color=LIME,
        title="Instant Nearest Verified Bay\nfor Your Vehicle",
        subtitle="One-tap switching between Car, Bike, and Cycle recomputes eligible side-lane routes live.",
        bullets=[
            "Zero typing required: automatically locates nearby OpenStreetMap & municipal zones",
            "Ranks verified bays by real road distance, schedule legality & report freshness",
            "1-tap switch between Car, Bike & Cycle filters compatible pockets & routes",
        ],
        layout="dual_phone",
        images=["03_map_home_car.png", "04_map_home_bike.png"],
        narration=(
            "On launch, the Google Maps style dark interface detects your live corridor automatically. "
            "Tap Car, Bike, or Cycle, adjust your search radius, and PARKAR AI recommends "
            "the nearest legally verified side-lane bay with its real driving route."
        ),
    ),
    SceneSpec(
        key="04_side_lane_map",
        badge="EXPLORE CORRIDORS & FILTERS",
        badge_color=YELLOW,
        title="Corridor Discovery Map\nwith Honest Legality Labels",
        subtitle="Filter Nagpur side lanes by status, distance threshold, and verified restrictions.",
        bullets=[
            "Quick corridor shortcuts for Live GPS, Sitabuldi, Dharampeth & Sadar",
            "Strict color key: Green verified open, Yellow unverified/stale, Red restricted",
            "Live OpenStreetMap vector rendering plus automatic offline vector canvas fallback",
        ],
        layout="single_phone",
        images=["05_side_lane_map.png"],
        narration=(
            "Drivers can explore every mapped corridor on the Side-Lane Discovery Map. "
            "Clear green, yellow, and red markers separate verified legal bays from unverified alleys "
            "and no-parking restrictions."
        ),
    ),
    SceneSpec(
        key="05_live_nav_ar",
        badge="TURN-BY-TURN & AR GUIDANCE",
        badge_color=BLUE,
        title="Live Foreground Navigation\n& AR Street Scanner",
        subtitle="Seamless transition from turn-by-turn route guidance to ARCore compass arrows.",
        bullets=[
            "Foreground tracking service updates remaining route distance, ETA & rerouting",
            "Switch into AR Street Scanner for live camera overlay & directional arrow guidance",
            "Safe fallback automatically reverts to map view whenever tracking confidence drops",
        ],
        layout="dual_phone",
        images=["06_live_navigation.png", "07_ar_scanner.png"],
        narration=(
            "Tap Navigate to begin real foreground turn-by-turn guidance along the snapped street polyline. "
            "As you approach a lane entrance, switch into the AR Street Scanner "
            "for live camera directional arrows locked to your compass heading."
        ),
    ),
    SceneSpec(
        key="06_legal_ai_vision",
        badge="DETERMINISTIC RULES + HYBRID AI",
        badge_color=LIME,
        title="Verified Legal Engine &\nHybrid Gemini Vision",
        subtitle="AI assists scene and sign inspection, while deterministic rules hold final legal truth.",
        bullets=[
            "On-demand Gemini Vision analyzes parking gaps & signs only when requested",
            "Never overwrites municipal legal status from camera pixels alone",
            "Separate freshness tracker marks aging crowd reports as STALE after 15 minutes",
        ],
        layout="dual_phone",
        images=["12_parking_result.png", "09_ai_vision_sign.png"],
        narration=(
            "Every bay screen clearly separates verified municipal rules, freshness timestamps, "
            "and statistical availability predictions. Drivers can also run on-demand Gemini Vision "
            "for curb gap and sign OCR analysis without ever altering official rules."
        ),
    ),
    SceneSpec(
        key="07_community_shopkeeper",
        badge="CROWDSOURCED FRESHNESS NETWORK",
        badge_color=YELLOW,
        title="Driver Confirmations &\nSimple Shopkeeper Mode",
        subtitle="Low-cost street-level updates powered by nearby shopkeepers and commuters.",
        bullets=[
            "Drivers confirm open bays, mark full pockets & upvote live reports with anti-spam guards",
            "5-step Shopkeeper Mode logs local side-lane vacancies in seconds with optional photo",
            "Zero expensive road sensors needed — offline queue syncs when back online",
        ],
        layout="dual_phone",
        images=["10_community_updates.png", "11_shopkeeper_mode.png"],
        narration=(
            "Without installing expensive street hardware, availability stays current through community updates "
            "and a five-step Shopkeeper Mode. Local shopkeepers can update open spaces in seconds, "
            "and duplicate submissions are automatically throttled."
        ),
    ),
    SceneSpec(
        key="08_municipal_dashboard",
        badge="PARKAR MUNICIPAL INTELLIGENCE",
        badge_color=BLUE,
        title="Real-Time Civic Analytics &\nRule Administration Console",
        subtitle="Connected directly to FastAPI & PostGIS for Nagpur city planners and traffic officers.",
        bullets=[
            "Tracks mapped bays, live reports, active sessions & corridor utilization side-by-side",
            "JWT-protected Official Rules Console manages vehicle rules with full audit trails",
        ],
        layout="dashboard",
        images=["dashboard_live.png"],
        narration=(
            "On the backend, the React Municipal Intelligence dashboard connects live to FastAPI and PostGIS. "
            "Civic officials monitor corridor utilization, inspect crowd ledger activity, "
            "and manage official parking rules behind JWT authentication with audit logs."
        ),
    ),
    SceneSpec(
        key="09_outro",
        badge="END-TO-END PRODUCTION STACK",
        badge_color=LIME,
        title="PARKAR AI v3.0 — Ready to\nDeclutter Nagpur Streets",
        subtitle="Android Kotlin Compose • MapLibre / Google Maps • ARCore • FastAPI + PostGIS • Gemini AI • React",
        bullets=[
            "Offline-first Room cache & WorkManager sync built for reliable urban connectivity",
            "Transparent DEMO DATA labeling & strict secret-free mobile client architecture",
            "All backend APIs, Android screens, tests & municipal dashboard verified end-to-end",
        ],
        layout="outro",
        images=["03_map_home_car.png", "dashboard_live.png"],
        narration=(
            "Built with Kotlin Compose, ARCore, FastAPI, PostGIS, React, and Gemini AI, "
            "PARKAR AI turns hidden side lanes into discoverable, verified parking. "
            "See hidden parking, and navigate smarter."
        ),
    ),
]


def draw_grid_bg(img: Image.Image):
    draw = ImageDraw.Draw(img)
    for x in range(0, W, 64):
        draw.line([(x, 0), (x, H)], fill=(18, 34, 54), width=1)
    for y in range(0, H, 64):
        draw.line([(0, y), (W, y)], fill=(18, 34, 54), width=1)
    # Soft radial glow top-left
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(glow)
    gdraw.ellipse((-260, -260, 760, 760), fill=(182, 255, 53, 20))
    gdraw.ellipse((W - 650, H - 550, W + 250, H + 250), fill=(66, 165, 245, 24))
    glow = glow.filter(ImageFilter.GaussianBlur(70))
    base = img.convert("RGBA")
    return Image.alpha_composite(base, glow).convert("RGB")


def paste_phone(canvas: Image.Image, img_path: str, cx: int, cy: int, phone_h: int):
    raw = Image.open(img_path).convert("RGBA")
    aspect = raw.width / raw.height
    inner_h = phone_h - 24
    inner_w = int(inner_h * aspect)
    resized = raw.resize((inner_w, inner_h), Image.Resampling.LANCZOS)

    # Rounded mask for screen
    mask = Image.new("L", (inner_w, inner_h), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, inner_w - 1, inner_h - 1), radius=28, fill=255)
    screen = Image.new("RGBA", (inner_w, inner_h), (0, 0, 0, 0))
    screen.paste(resized, (0, 0), mask)

    frame_w, frame_h = inner_w + 18, inner_h + 18
    # Drop shadow
    shadow = Image.new("RGBA", (frame_w + 48, frame_h + 48), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((24, 28, frame_w + 24, frame_h + 28), radius=36, fill=(0, 0, 0, 155))
    shadow = shadow.filter(ImageFilter.GaussianBlur(16))

    x0 = cx - frame_w // 2
    y0 = cy - frame_h // 2
    c_rgba = canvas.convert("RGBA")
    c_rgba.alpha_composite(shadow, (x0 - 24, y0 - 24))

    bezel = Image.new("RGBA", (frame_w, frame_h), (0, 0, 0, 0))
    bdraw = ImageDraw.Draw(bezel)
    bdraw.rounded_rectangle((0, 0, frame_w - 1, frame_h - 1), radius=34, fill=(14, 24, 38, 255), outline=(68, 102, 138, 255), width=3)
    bezel.alpha_composite(screen, (9, 9))
    c_rgba.alpha_composite(bezel, (x0, y0))
    return c_rgba.convert("RGB")


def wrap_text(draw: ImageDraw.ImageDraw, text: str, font: ImageFont.FreeTypeFont, max_w: int) -> List[str]:
    lines = []
    for para in text.split("\n"):
        words = para.split(" ")
        cur = ""
        for w in words:
            test = (cur + " " + w).strip()
            if draw.textlength(test, font=font) <= max_w:
                cur = test
            else:
                if cur:
                    lines.append(cur)
                cur = w
        if cur:
            lines.append(cur)
    return lines


def draw_header_bar(canvas: Image.Image, idx: int, total: int):
    draw = ImageDraw.Draw(canvas)
    # Brand P icon top-left
    draw.rounded_rectangle((72, 42, 118, 88), radius=10, fill=LIME)
    f_logo = load_font(28, bold=True)
    draw.text((86, 47), "P", font=f_logo, fill=BG_DARK)
    draw.text((134, 46), "PARKAR AI", font=load_font(24, bold=True), fill=WHITE)
    draw.text((274, 51), "v3.0  •  Nagpur Pilot", font=load_font(18, bold=False), fill=MUTED)

    # Progress dots top-right
    dot_x = W - 72 - total * 24
    for i in range(total):
        col = LIME if i == idx else (YELLOW if i < idx else BG_BORDER)
        r = 6 if i == idx else 4
        cx = dot_x + i * 24
        cy = 65
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=col)


def render_scene_frame(scene: SceneSpec, idx: int, total: int) -> str:
    os.makedirs(SCENES_DIR, exist_ok=True)
    canvas = draw_grid_bg(Image.new("RGB", (W, H), BG_DARK))
    draw_header_bar(canvas, idx, total)
    draw = ImageDraw.Draw(canvas)

    f_badge = load_font(18, bold=True)
    f_title = load_font(48, bold=True)
    f_sub = load_font(24, bold=False)
    f_bullet = load_font(22, bold=False)

    if scene.layout == "intro":
        # Left big editorial block + Right hero phone
        left_x, top_y = 90, 185
        badge_w = int(draw.textlength(scene.badge, font=f_badge)) + 36
        draw.rounded_rectangle((left_x, top_y, left_x + badge_w, top_y + 38), radius=19, fill=(24, 48, 36), outline=scene.badge_color, width=2)
        draw.text((left_x + 18, top_y + 8), scene.badge, font=f_badge, fill=scene.badge_color)

        y = top_y + 62
        for line in scene.title.split("\n"):
            draw.text((left_x, y), line, font=load_font(56, bold=True), fill=WHITE)
            y += 68
        y += 12
        for line in wrap_text(draw, scene.subtitle, f_sub, 980):
            draw.text((left_x, y), line, font=f_sub, fill=BLUE)
            y += 34

        y += 28
        for b in scene.bullets:
            draw.rounded_rectangle((left_x, y, left_x + 980, y + 66), radius=14, fill=BG_CARD, outline=BG_BORDER, width=1)
            draw.ellipse((left_x + 20, y + 25, left_x + 34, y + 39), fill=LIME)
            draw.text((left_x + 50, y + 19), b, font=f_bullet, fill=WHITE)
            y += 82

        canvas = paste_phone(canvas, os.path.join(RAW, scene.images[0]), cx=1470, cy=505, phone_h=780)

    elif scene.layout == "dual_phone":
        # Two crisp phones on left (x=320 & x=740), rich narrative column on right (x=1010)
        canvas = paste_phone(canvas, os.path.join(RAW, scene.images[0]), cx=310, cy=505, phone_h=770)
        canvas = paste_phone(canvas, os.path.join(RAW, scene.images[1]), cx=725, cy=505, phone_h=770)
        draw = ImageDraw.Draw(canvas)

        rx, ry = 995, 170
        badge_w = int(draw.textlength(scene.badge, font=f_badge)) + 36
        draw.rounded_rectangle((rx, ry, rx + badge_w, ry + 38), radius=19, fill=(22, 42, 66), outline=scene.badge_color, width=2)
        draw.text((rx + 18, ry + 8), scene.badge, font=f_badge, fill=scene.badge_color)

        y = ry + 62
        for line in scene.title.split("\n"):
            draw.text((rx, y), line, font=f_title, fill=WHITE)
            y += 58
        y += 12
        for line in wrap_text(draw, scene.subtitle, f_sub, 840):
            draw.text((rx, y), line, font=f_sub, fill=MUTED)
            y += 33

        y += 28
        for b in scene.bullets:
            wrapped = wrap_text(draw, b, f_bullet, 760)
            box_h = 34 + len(wrapped) * 30
            draw.rounded_rectangle((rx, y, rx + 845, y + box_h), radius=14, fill=BG_CARD, outline=BG_BORDER, width=1)
            draw.ellipse((rx + 20, y + 21, rx + 34, y + 35), fill=scene.badge_color)
            ty = y + 15
            for wl in wrapped:
                draw.text((rx + 48, ty), wl, font=f_bullet, fill=WHITE)
                ty += 30
            y += box_h + 16

    elif scene.layout == "single_phone":
        canvas = paste_phone(canvas, os.path.join(RAW, scene.images[0]), cx=460, cy=505, phone_h=780)
        draw = ImageDraw.Draw(canvas)
        rx, ry = 820, 175
        badge_w = int(draw.textlength(scene.badge, font=f_badge)) + 36
        draw.rounded_rectangle((rx, ry, rx + badge_w, ry + 38), radius=19, fill=(22, 42, 66), outline=scene.badge_color, width=2)
        draw.text((rx + 18, ry + 8), scene.badge, font=f_badge, fill=scene.badge_color)

        y = ry + 62
        for line in scene.title.split("\n"):
            draw.text((rx, y), line, font=f_title, fill=WHITE)
            y += 58
        y += 12
        for line in wrap_text(draw, scene.subtitle, f_sub, 980):
            draw.text((rx, y), line, font=f_sub, fill=MUTED)
            y += 33

        y += 28
        for b in scene.bullets:
            wrapped = wrap_text(draw, b, f_bullet, 900)
            box_h = 34 + len(wrapped) * 30
            draw.rounded_rectangle((rx, y, rx + 995, y + box_h), radius=14, fill=BG_CARD, outline=BG_BORDER, width=1)
            draw.ellipse((rx + 20, y + 21, rx + 34, y + 35), fill=scene.badge_color)
            ty = y + 15
            for wl in wrapped:
                draw.text((rx + 48, ty), wl, font=f_bullet, fill=WHITE)
                ty += 30
            y += box_h + 16

    elif scene.layout == "dashboard":
        # Browser chrome frame showing entire real live Municipal Dashboard (16:9 uncropped)
        target_h = 706
        dash = Image.open(os.path.join(RAW, scene.images[0])).convert("RGB")
        target_w = int(dash.width * target_h / dash.height)
        dash_scaled = dash.resize((target_w, target_h), Image.Resampling.LANCZOS)

        bw, bh = target_w + 16, target_h + 50
        bx = (W - bw) // 2
        by = 128
        draw.rounded_rectangle((bx, by, bx + bw, by + bh), radius=18, fill=BG_CARD, outline=BLUE, width=2)
        draw.rounded_rectangle((bx, by, bx + bw, by + 42), radius=18, fill=(20, 38, 60))
        draw.ellipse((bx + 18, by + 14, bx + 32, by + 28), fill=(255, 95, 86))
        draw.ellipse((bx + 42, by + 14, bx + 56, by + 28), fill=(255, 189, 46))
        draw.ellipse((bx + 66, by + 14, bx + 80, by + 28), fill=(39, 201, 63))
        draw.text((bx + 104, by + 10), "http://localhost:5173  —  PARKAR MUNICIPAL INTELLIGENCE (Live Backend)", font=load_font(17, True), fill=MUTED)
        canvas.paste(dash_scaled, (bx + 8, by + 44))

    elif scene.layout == "outro":
        # Center headline + side cards
        y = 148
        badge_w = int(draw.textlength(scene.badge, font=f_badge)) + 36
        draw.rounded_rectangle((90, y, 90 + badge_w, y + 38), radius=19, fill=(24, 48, 36), outline=LIME, width=2)
        draw.text((108, y + 8), scene.badge, font=f_badge, fill=LIME)

        y += 58
        for line in scene.title.split("\n"):
            draw.text((90, y), line, font=load_font(50, bold=True), fill=WHITE)
            y += 62
        y += 10
        draw.text((90, y), scene.subtitle, font=f_sub, fill=BLUE)
        y += 56
        for b in scene.bullets:
            draw.rounded_rectangle((90, y, 1130, y + 64), radius=14, fill=BG_CARD, outline=BG_BORDER, width=1)
            draw.ellipse((110, y + 24, 124, y + 38), fill=LIME)
            draw.text((142, y + 18), b, font=f_bullet, fill=WHITE)
            y += 80

        # Mini dashboard card + mini phone on right
        dash = Image.open(os.path.join(RAW, scene.images[1])).convert("RGB").resize((580, 326), Image.Resampling.LANCZOS)
        draw.rounded_rectangle((1242, 470, 1838, 812), radius=16, fill=BG_CARD, outline=BLUE, width=2)
        canvas.paste(dash, (1250, 478))
        canvas = paste_phone(canvas, os.path.join(RAW, scene.images[0]), cx=1340, cy=410, phone_h=520)

    out_path = os.path.join(SCENES_DIR, f"{scene.key}.png")
    canvas.save(out_path, "PNG")
    print(f"[FRAME] {out_path}")
    return out_path


def probe_duration(path: str) -> float:
    proc = subprocess.run([FFMPEG, "-i", path], capture_output=True, text=True)
    m = re.search(r"Duration:\s*(\d+):(\d+):(\d+\.\d+)", proc.stderr)
    if not m:
        raise RuntimeError(f"Could not probe duration for {path}:\n{proc.stderr}")
    h, mn, s = map(float, m.groups())
    return h * 3600 + mn * 60 + s


async def synth_edge_tts(text: str, out_mp3: str, voice: str):
    import edge_tts
    comm = edge_tts.Communicate(text, voice=voice, rate="+3%")
    await comm.save(out_mp3)


def synth_sapi_wav_to_mp3(text: str, out_mp3: str):
    wav_path = out_mp3[:-4] + ".wav"
    ps_script = f"""
Add-Type -AssemblyName System.Speech
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$zira = $s.GetInstalledVoices() | Where-Object {{ $_.VoiceInfo.Name -like '*Zira*' }} | Select-Object -First 1
if ($zira) {{ $s.SelectVoice($zira.VoiceInfo.Name) }}
$s.Rate = 1
$s.SetOutputToWaveFile('{wav_path}')
$s.Speak(@'
{text}
'@)
$s.Dispose()
"""
    subprocess.run(["powershell", "-NoProfile", "-Command", ps_script], check=True)
    subprocess.run([FFMPEG, "-y", "-i", wav_path, "-ar", "48000", "-ac", "2", "-b:a", "192k", out_mp3], check=True, capture_output=True)
    if os.path.exists(wav_path):
        os.remove(wav_path)


def generate_audio_clips() -> List[Tuple[str, float]]:
    os.makedirs(AUDIO_DIR, exist_ok=True)
    results = []
    voice_choice = "en-IN-NeerjaNeural"
    for sc in SCENES:
        mp3_path = os.path.join(AUDIO_DIR, f"{sc.key}.mp3")
        if not os.path.exists(mp3_path) or os.path.getsize(mp3_path) < 1000:
            try:
                asyncio.run(synth_edge_tts(sc.narration, mp3_path, voice_choice))
                print(f"[TTS edge-tts {voice_choice}] {sc.key}")
            except Exception as e1:
                print(f"[WARN] {voice_choice} failed ({e1}), trying en-US-AriaNeural...")
                try:
                    asyncio.run(synth_edge_tts(sc.narration, mp3_path, "en-US-AriaNeural"))
                    print(f"[TTS edge-tts en-US-AriaNeural] {sc.key}")
                except Exception as e2:
                    print(f"[WARN] edge-tts unavailable ({e2}), using Windows SAPI fallback...")
                    synth_sapi_wav_to_mp3(sc.narration, mp3_path)
                    print(f"[TTS SAPI] {sc.key}")
        dur = probe_duration(mp3_path)
        print(f"  -> duration: {dur:.2f}s")
        results.append((mp3_path, dur))
    return results


def split_caption_cues(text: str, t_start: float, t_end: float) -> List[Tuple[float, float, str]]:
    """Split spoken paragraph into crisp 1-to-2 line captions (~60 chars each) aligned by character weight."""
    words = text.split()
    chunks = []
    cur = []
    cur_len = 0
    for w in words:
        if cur and cur_len + len(w) + 1 > 64:
            chunks.append(" ".join(cur))
            cur = [w]
            cur_len = len(w)
        else:
            cur.append(w)
            cur_len += len(w) + (1 if cur_len else 0)
    if cur:
        chunks.append(" ".join(cur))

    total_chars = sum(len(c) for c in chunks)
    span = max(0.5, t_end - t_start)
    cues = []
    cursor = t_start
    for c in chunks:
        frac = len(c) / total_chars
        dur = span * frac
        cues.append((cursor, min(t_end, cursor + dur), c))
        cursor += dur
    return cues


def fmt_srt_time(sec: float) -> str:
    ms = int(round(sec * 1000))
    h, ms = divmod(ms, 3600000)
    m, ms = divmod(ms, 60000)
    s, ms = divmod(ms, 1000)
    return f"{h:02d}:{m:02d}:{s:02d},{ms:03d}"


def fmt_ass_time(sec: float) -> str:
    cs = int(round(sec * 100))
    h, cs = divmod(cs, 360000)
    m, cs = divmod(cs, 6000)
    s, cs = divmod(cs, 100)
    return f"{h:d}:{m:02d}:{s:02d}.{cs:02d}"


def write_subtitles(cues: List[Tuple[float, float, str]]):
    # SRT
    with open(OUT_SRT, "w", encoding="utf-8") as f:
        for i, (t0, t1, txt) in enumerate(cues, 1):
            f.write(f"{i}\n{fmt_srt_time(t0)} --> {fmt_srt_time(t1)}\n{txt}\n\n")

    # Styled ASS captions pinned cleanly in dedicated bottom bar (MarginV=34)
    header = """[Script Info]
ScriptType: v4.00+
PlayResX: 1920
PlayResY: 1080
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,Segoe UI,40,&H00FFFFFF,&H0035FFB6,&H0014202C,&HD808101A,-1,0,0,0,100,100,0,0,4,16,0,2,120,120,34,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""
    with open(OUT_ASS, "w", encoding="utf-8") as f:
        f.write(header)
        for t0, t1, txt in cues:
            clean = txt.replace("\n", "\\N")
            f.write(f"Dialogue: 0,{fmt_ass_time(t0)},{fmt_ass_time(t1)},Default,,0,0,0,,{clean}\n")
    print(f"[SUBS] Wrote {len(cues)} cues to {OUT_SRT} & {OUT_ASS}")


def build_video():
    os.makedirs(ROOT, exist_ok=True)
    # 1. Render static studio 1920x1080 scene frames
    scene_paths = [render_scene_frame(sc, i, len(SCENES)) for i, sc in enumerate(SCENES)]

    # 2. Generate voice narration clips & probe durations
    audio_info = generate_audio_clips()

    # Calculate per-clip video durations and exact start offsets in timeline
    # Total clip display duration i: spoken_dur + TAIL_PAUSE (+ XFADE_SEC if not last, so transition blends smoothly!)
    clip_durations = []
    spoken_starts = []
    timeline_cursor = 0.0
    all_cues = []

    for i, ((mp3_path, spoken_dur), sc) in enumerate(zip(audio_info, SCENES)):
        extra = TAIL_PAUSE + (XFADE_SEC if i < len(SCENES) - 1 else 0.35)
        clip_dur = spoken_dur + extra
        clip_durations.append(clip_dur)
        voice_start = timeline_cursor + 0.15
        voice_end = voice_start + spoken_dur
        spoken_starts.append(voice_start)
        all_cues.extend(split_caption_cues(sc.narration, voice_start, voice_end))
        timeline_cursor += (clip_dur - (XFADE_SEC if i < len(SCENES) - 1 else 0.0))

    total_video_sec = timeline_cursor
    print(f"[TIMELINE] Total final video duration target: {total_video_sec:.2f}s across {len(SCENES)} scenes")

    write_subtitles(all_cues)

    # 3. Build single unified audio track using adelay at exact spoken_starts milliseconds
    audio_inputs = []
    adelay_filters = []
    for i, ((mp3_path, _), t_start) in enumerate(zip(audio_info, spoken_starts)):
        audio_inputs.extend(["-i", mp3_path])
        ms = int(round(t_start * 1000))
        adelay_filters.append(f"[{i}:a]aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo,adelay={ms}|{ms}[a{i}]")
    mix_inputs = "".join(f"[a{i}]" for i in range(len(audio_info)))
    # Note: amix normalize=0 preserves full crisp narration volume without attenuating by 1/N!
    af_graph = ";".join(adelay_filters) + f";{mix_inputs}amix=inputs={len(audio_info)}:normalize=0,apad=whole_dur={total_video_sec:.3f}[aout]"
    full_audio = os.path.join(AUDIO_DIR, "full_narration.m4a")
    subprocess.run(
        [FFMPEG, "-y", *audio_inputs, "-filter_complex", af_graph, "-map", "[aout]", "-t", f"{total_video_sec:.3f}", "-c:a", "aac", "-b:a", "192k", full_audio],
        check=True,
    )
    print(f"[AUDIO] Mastered {full_audio} ({probe_duration(full_audio):.2f}s)")

    # 4. Assemble Video with gentle subtle motion + smooth xfade transitions + burned-in ASS captions!
    vid_inputs = []
    v_filters = []
    transitions = ["fade", "smoothleft", "fade", "smoothright", "fade", "smoothleft", "fade", "fadeblack"]

    for i, (img_path, dur) in enumerate(zip(scene_paths, clip_durations)):
        n_frames = int(math.ceil(dur * FPS)) + 2
        vid_inputs.extend(["-loop", "1", "-t", f"{dur:.3f}", "-i", img_path])
        # Subtle slow zoom-in on alternate scenes (upscaled 1.25x for butter-smooth anti-aliased motion)
        if i % 2 == 0:
            v_filters.append(
                f"[{i}:v]scale=2400:1350:flags=lanczos,"
                f"zoompan=z='1+0.035*on/{n_frames}':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d={n_frames}:s={W}x{H}:fps={FPS},"
                f"setsar=1,format=yuv420p[v{i}]"
            )
        else:
            v_filters.append(f"[{i}:v]fps={FPS},scale={W}:{H},setsar=1,format=yuv420p[v{i}]")

    # Chain xfade transitions
    cur_label = "[v0]"
    offset = clip_durations[0] - XFADE_SEC
    for i in range(1, len(SCENES)):
        tr = transitions[(i - 1) % len(transitions)]
        nxt = f"[v{i}]"
        out_lbl = f"[vx{i}]"
        v_filters.append(f"{cur_label}{nxt}xfade=transition={tr}:duration={XFADE_SEC:.2f}:offset={offset:.3f}{out_lbl}")
        cur_label = out_lbl
        if i < len(SCENES) - 1:
            offset += (clip_durations[i] - XFADE_SEC)

    # Burn crisp styled ASS subtitles (escape Windows path colons & backslashes for FFmpeg filtergraph)
    ass_escaped = OUT_ASS.replace("\\", "/").replace(":", "\\:")
    v_filters.append(f"{cur_label}ass='{ass_escaped}'[vfinal]")

    filter_complex_str = ";".join(v_filters)

    print("[RENDER] Encoding final 1080p MP4 with FFmpeg (H.264 + AAC + ASS Captions)...")
    subprocess.run(
        [
            FFMPEG,
            "-y",
            *vid_inputs,
            "-i",
            full_audio,
            "-filter_complex",
            filter_complex_str,
            "-map",
            "[vfinal]",
            "-map",
            f"{len(SCENES)}:a",
            "-t",
            f"{total_video_sec:.3f}",
            "-c:v",
            "libx264",
            "-preset",
            "medium",
            "-crf",
            "19",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "copy",
            "-movflags",
            "+faststart",
            OUT_MP4,
        ],
        check=True,
    )
    print(f"[SUCCESS] Final Demo Video ready: {OUT_MP4} ({os.path.getsize(OUT_MP4)} bytes)")


if __name__ == "__main__":
    build_video()
