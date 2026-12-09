"""
실제 웹 앱을 띄워서 실행 화면(PNG), 동작 영상(MP4), API 호출 화면(PNG)을 찍는다.

    python webapp.py <scenario.py>                # 전부
    python webapp.py <scenario.py> shots          # 정지 화면만
    python webapp.py <scenario.py> videos booking # 영상 중 booking 만
    python webapp.py <scenario.py> --no-start     # 앱이 이미 떠 있을 때

scenario.py (덱 폴더의 assets/capture/ 에 둔다) 에 쓰는 것:

    APP = {
        "before": [["docker", "compose", "up", "-d", "mysql", "redis"]],  # 먼저 끝까지 실행할 명령(선택)
        "start":  ["./gradlew", "bootRun"],          # 계속 떠 있는 앱 명령 (없으면 정적 파일/이미 실행 중)
        "cwd":    r"C:\\work\\my-project",
        "env":    {"SPRING_PROFILES_ACTIVE": "local"},
        "ready":  "http://localhost:8080/actuator/health",  # 200 이 나올 때까지 기다림
        "timeout": 300,
        "after":  [["docker", "compose", "stop"]],    # 끝난 뒤 실행(선택)
    }
    BASE = "http://localhost:8080"                   # url 이 / 로 시작하면 앞에 붙는다
    VIEWPORT = (1280, 800)

    SHOTS = {   # 이름: {url, steps, clip(선택자 또는 (x,y,w,h)), full_page}
        "home": {"url": "/", "steps": [("wait", 500)]},
        "swagger": {"url": "/swagger-ui.html", "steps": [("click", "text=reservation-controller")],
                    "clip": "#swagger-ui"},
    }
    VIDEOS = {  # 이름: {url, steps, max_seconds} — 사람이 쓰는 흐름 그대로
        "booking": {"url": "/", "steps": [("click", "text=예매하기"), ("wait", 800),
                                           ("fill", "#email", "a@b.c"), ("press", "#email", "Enter"),
                                           ("wait_for", ".result"), ("wait", 1500)], "max_seconds": 25},
    }
    API = {     # 이름: [요청…] — 실제로 보내고, 실제 응답을 터미널 모양 PNG 로
        "login_and_hold": [
            {"title": "로그인", "method": "POST", "url": "/api/auth/login",
             "json": {"email": "a@b.c", "password": "password123"}, "save": {"token": "accessToken"}},
            {"title": "좌석 점유", "method": "POST", "url": "/api/reservations",
             "headers": {"Authorization": "Bearer {token}"}, "json": {"concertId": 1, "seatId": 101}},
        ],
    }

SHOTS 항목에 "parts": {"라벨": 선택자 | [선택자…]} 를 주면 같은 장면에서 그 영역들만 따로 찍어
<이름>__1.png… 과 그것을 붙인 <이름>_zoom.png(위아래·좌우 중 슬라이드 칸에 더 크게 들어가는 쪽) 를 만든다(슬라이드에서 작은 글자가 읽히게). Pillow 필요.
API 요청 항목에는 {"sleep": 초} (다음 요청 전 대기), "repeat": N (같은 요청 N번 → 상태 코드별 개수) 도 쓸 수 있다.
API 화면마다 같은 이름의 .txt (실제 출력 원문) 도 남는다.
항목 하나가 실패해도 나머지를 계속 찍고, 끝에 실패 목록을 출력한다(종료 코드 1).

steps 동작: ("goto", url) ("click", 선택자) ("fill", 선택자, 값) ("press", 선택자, 키)
           ("hover", 선택자) ("scroll", px) ("wait", ms) ("wait_for", 선택자) ("eval", 자바스크립트)

결과:
    assets/shots/<이름>.png              정지 화면
    assets/videos/<이름>.mp4             영상 (H.264, 소리 없음)
    assets/videos/<이름>.png             영상 첫 장면 = 포스터. 덱에는 이 PNG 를 visual 로 넣고,
                                         빌드 뒤 embed_videos.py 가 같은 자리를 MP4 로 바꾼다.
    assets/gifs/<이름>.gif               (--gif 를 주면) 같은 영상의 움짤
    assets/shots/api_<이름>.png          API 호출과 실제 응답

필요한 것: pip install playwright, ffmpeg (PATH). 브라우저는 설치된 Chrome 을 먼저 쓰고,
없으면 `python -m playwright install chromium` 으로 받은 것을 쓴다.
"""
from __future__ import annotations

import html as _html
import importlib.util
import json
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path


# ---------------------------------------------------------------------------
# 앱 실행·종료
# ---------------------------------------------------------------------------

def _run_blocking(cmd, cwd, env):
    print("  $", " ".join(cmd))
    r = subprocess.run(cmd, cwd=cwd, env=env, shell=(os.name == "nt"))
    if r.returncode != 0:
        raise SystemExit(f"명령 실패({r.returncode}): {' '.join(cmd)}")


def start_app(app: dict, log_path: Path):
    env = dict(os.environ, **{k: str(v) for k, v in app.get("env", {}).items()})
    cwd = app.get("cwd")
    for cmd in app.get("before", []):
        _run_blocking(cmd, cwd, env)
    proc = None
    if app.get("start"):
        print("  $", " ".join(app["start"]), f"(로그: {log_path})")
        log = open(log_path, "w", encoding="utf-8", errors="replace")
        kw = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {"start_new_session": True}
        proc = subprocess.Popen(app["start"], cwd=cwd, env=env, stdout=log, stderr=subprocess.STDOUT,
                                shell=(os.name == "nt"), **kw)
    if app.get("ready"):
        wait_ready(app["ready"], app.get("timeout", 300), proc, log_path)
    return proc


def wait_ready(url, timeout, proc, log_path):
    deadline = time.time() + timeout
    last = ""
    while time.time() < deadline:
        if proc is not None and proc.poll() is not None:
            tail = Path(log_path).read_text(encoding="utf-8", errors="replace")[-3000:]
            raise SystemExit(f"앱이 뜨기 전에 종료됨 (코드 {proc.returncode}). 로그 끝:\n{tail}")
        try:
            with urllib.request.urlopen(url, timeout=3) as r:
                if r.status < 500:
                    print(f"  준비됨: {url} ({r.status})")
                    return
        except urllib.error.HTTPError as e:
            if e.code < 500:
                print(f"  준비됨: {url} ({e.code})")
                return
            last = str(e)
        except Exception as e:      # 아직 안 뜸
            last = str(e)
        time.sleep(2)
    raise SystemExit(f"{timeout}초 안에 준비되지 않음: {url} ({last})")


def stop_app(proc, app):
    if proc is not None and proc.poll() is None:
        try:
            if os.name == "nt":
                subprocess.run(["taskkill", "/T", "/F", "/PID", str(proc.pid)], capture_output=True)
            else:
                os.killpg(proc.pid, signal.SIGTERM)
                try:
                    proc.wait(20)
                except subprocess.TimeoutExpired:
                    os.killpg(proc.pid, signal.SIGKILL)
        except Exception as e:
            print("  앱 종료 실패:", e)
    env = dict(os.environ, **{k: str(v) for k, v in app.get("env", {}).items()})
    for cmd in app.get("after", []):
        try:
            _run_blocking(cmd, app.get("cwd"), env)
        except SystemExit as e:
            print(" ", e)


# ---------------------------------------------------------------------------
# 브라우저 동작
# ---------------------------------------------------------------------------

def _abs(base, url):
    return url if url.startswith(("http://", "https://", "file://")) else base.rstrip("/") + url


def run_steps(page, base, steps):
    for st in steps or []:
        op, *a = st
        if op == "goto":
            page.goto(_abs(base, a[0]), wait_until="networkidle")
        elif op == "click":
            page.click(a[0])
        elif op == "fill":
            page.fill(a[0], a[1])
        elif op == "type":                       # 한 글자씩 — 영상에서 입력이 보이게
            page.type(a[0], a[1], delay=a[2] if len(a) > 2 else 60)
        elif op == "press":
            page.press(a[0], a[1])
        elif op == "hover":
            page.hover(a[0])
        elif op == "scroll":
            page.mouse.wheel(0, a[0])
        elif op == "wait":
            page.wait_for_timeout(a[0])
        elif op == "wait_for":
            page.wait_for_selector(a[0])
        elif op == "eval":
            page.evaluate(a[0])
        else:
            raise SystemExit(f"모르는 동작: {op}")


def launch(pw, headless=True):
    try:
        return pw.chromium.launch(channel="chrome", headless=headless)
    except Exception:
        return pw.chromium.launch(headless=headless)


FAILED: list[str] = []


def shoot_pages(pw, base, viewport, shots, out_dir: Path, only=None):
    out_dir.mkdir(parents=True, exist_ok=True)
    browser = launch(pw)
    try:
        for name, s in shots.items():
            if only and name not in only:
                continue
            try:
                _shoot_one(browser, base, viewport, name, s, out_dir)
            except Exception as e:
                FAILED.append(f"shot {name}: {e}".splitlines()[0])
                print("  실패", FAILED[-1])
    finally:
        browser.close()


def _shoot_one(browser, base, viewport, name, s, out_dir):
    if True:
        if True:
            ctx = browser.new_context(viewport={"width": viewport[0], "height": viewport[1]},
                                      device_scale_factor=2, locale="ko-KR")
            page = ctx.new_page()
            page.goto(_abs(base, s["url"]), wait_until="networkidle")
            run_steps(page, base, s.get("steps"))
            out = out_dir / f"{name}.png"
            clip = s.get("clip")
            if isinstance(clip, str):
                page.locator(clip).first.screenshot(path=str(out))
            elif clip:
                x, y, w, h = clip
                page.screenshot(path=str(out), clip={"x": x, "y": y, "width": w, "height": h})
            else:
                page.screenshot(path=str(out), full_page=s.get("full_page", False))
            print("  shot", out)
            if s.get("parts"):
                shoot_parts(page, out_dir, name, s["parts"])
            ctx.close()


def shoot_parts(page, out_dir, name, parts, padx=10, pady=3):
    """같은 장면에서 선택자 영역만 따로 찍고, 위아래로 붙여 <이름>_zoom.png 를 만든다.
    parts = {"라벨": "선택자" 또는 ["선택자", ...]}  — 여러 개면 둘을 감싸는 영역(겹쳐 뜬 토스트 + 버튼 등)."""
    from PIL import Image, ImageDraw, ImageFont
    vw = page.viewport_size["width"]
    files = []
    for i, (label, sels) in enumerate(parts.items()):
        sels = [sels] if isinstance(sels, str) else sels
        boxes = [b for b in (page.locator(x).first.bounding_box() for x in sels) if b]
        if not boxes:
            raise RuntimeError(f"parts {label}: 선택자에 맞는 요소가 없음 {sels}")
        # 위아래 여백은 작게: 목록(로그 줄)에서 옆 줄이 반쯤 걸리지 않게
        x0 = max(0, min(b["x"] for b in boxes) - padx)
        y0 = max(0, min(b["y"] for b in boxes) - pady)
        x1 = min(vw, max(b["x"] + b["width"] for b in boxes) + padx)
        y1 = max(b["y"] + b["height"] for b in boxes) + pady
        f = out_dir / f"{name}__{i + 1}.png"
        page.screenshot(path=str(f), clip={"x": x0, "y": y0, "width": x1 - x0, "height": y1 - y0}, full_page=True)
        files.append((label, f))
    tiles = [(label, Image.open(f).convert("RGB")) for label, f in files]
    font = None
    for cand in ("/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc", "C:/Windows/Fonts/malgunbd.ttf",
                 "/System/Library/Fonts/AppleSDGothicNeo.ttc"):
        if os.path.exists(cand):
            font = ImageFont.truetype(cand, 30)
            break
    canvas = compose_parts(tiles, font)
    z = out_dir / f"{name}_zoom.png"
    canvas.save(z)
    print("  zoom", z)


def compose_parts(tiles, font=None, box=(1100, 744), maxup=1.8, lab=52, gap=36):
    """조각을 위아래 또는 좌우로 붙인다 — 슬라이드 칸(box)에 더 크게 들어가는 쪽을 고른다.
    좁은 조각은 넓은 조각 폭(좌우면 높이)에 맞춰 maxup 배까지 키운다."""
    from PIL import Image, ImageDraw

    def scaled(axis):
        ref = max((t.width if axis == "v" else t.height) for _, t in tiles)
        out = []
        for label, t in tiles:
            k = min(maxup, ref / (t.width if axis == "v" else t.height))
            out.append((label, t.resize((round(t.width * k), round(t.height * k)), Image.LANCZOS) if k > 1.01 else t))
        return out

    best = None
    for axis in ("v", "h"):
        ts = scaled(axis)
        if axis == "v":
            W = max(t.width for _, t in ts)
            H = sum(t.height + lab for _, t in ts) + gap * (len(ts) - 1)
        else:
            W = sum(t.width for _, t in ts) + gap * (len(ts) - 1)
            H = max(t.height for _, t in ts) + lab
        k = min(box[0] / W, box[1] / H)
        if not best or k > best[0]:
            best = (k, axis, ts, W, H)
    _, axis, ts, W, H = best
    canvas = Image.new("RGB", (W, H), "white")
    d = ImageDraw.Draw(canvas)
    x = y = 0
    for label, t in ts:
        d.text((x + 2, y + 4), label, font=font, fill=(91, 100, 118))
        canvas.paste(t, (x, y + lab))
        d.rectangle((x, y + lab, x + t.width - 1, y + lab + t.height - 1), outline=(214, 220, 231), width=3)
        if axis == "v":
            y += t.height + lab + gap
        else:
            x += t.width + gap
    return canvas


def record_videos(pw, base, viewport, videos, out_dir: Path, gif_dir: Path | None, only=None):
    out_dir.mkdir(parents=True, exist_ok=True)
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg 가 PATH 에 없습니다. (Windows: winget install Gyan.FFmpeg)")
    browser = launch(pw)
    try:
        for name, v in videos.items():
            if only and name not in only:
                continue
            try:
                _record_one(browser, ffmpeg, base, viewport, name, v, out_dir, gif_dir)
            except Exception as e:
                FAILED.append(f"video {name}: {e}".splitlines()[0])
                print("  실패", FAILED[-1])
    finally:
        browser.close()


def _record_one(browser, ffmpeg, base, viewport, name, v, out_dir, gif_dir):
    if True:
        if True:
            with tempfile.TemporaryDirectory() as tmp:
                ctx = browser.new_context(viewport={"width": viewport[0], "height": viewport[1]},
                                          record_video_dir=tmp,
                                          record_video_size={"width": viewport[0], "height": viewport[1]},
                                          locale="ko-KR")
                page = ctx.new_page()            # 녹화는 페이지가 생길 때 시작된다
                t0 = time.time()
                page.goto(_abs(base, v["url"]), wait_until="networkidle")
                skip = max(0.0, time.time() - t0 - 0.1)   # 빈 화면·로딩 구간만 잘라낸다
                page.wait_for_timeout(v.get("head_ms", 700))   # 첫 장면(포스터)을 잠깐 보여 준다
                run_steps(page, base, v.get("steps"))
                page.wait_for_timeout(v.get("tail_ms", 800))
                ctx.close()                      # 여기서 webm 파일이 완성된다
                webm = Path(page.video.path())
                mp4 = out_dir / f"{name}.mp4"
                max_s = v.get("max_seconds", 30)
                subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-ss", f"{skip:.2f}", "-i", str(webm),
                                "-t", str(max_s), "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                                "-pix_fmt", "yuv420p", "-movflags", "+faststart", "-an", str(mp4)], check=True)
                poster = out_dir / f"{name}.png"
                subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", str(mp4), "-frames:v", "1",
                                str(poster)], check=True)
                print(f"  video {mp4} ({mp4.stat().st_size // 1024} KB) + poster")
                if gif_dir:
                    gif_dir.mkdir(parents=True, exist_ok=True)
                    gif = gif_dir / f"{name}.gif"
                    fps = v.get("gif_fps", 10)
                    w = v.get("gif_width", 800)
                    subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", str(mp4), "-vf",
                                    f"fps={fps},scale={w}:-1:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse",
                                    str(gif)], check=True)
                    print("  gif", gif)


# ---------------------------------------------------------------------------
# API 호출 화면 — 실제 요청과 실제 응답만
# ---------------------------------------------------------------------------

def _subst(obj, vars_):
    if isinstance(obj, str):
        for k, v in vars_.items():
            obj = obj.replace("{" + k + "}", str(v))
        return obj
    if isinstance(obj, dict):
        return {k: _subst(v, vars_) for k, v in obj.items()}
    if isinstance(obj, list):
        return [_subst(v, vars_) for v in obj]
    return obj


def _send(base, r):
    url = _abs(base, r["url"])
    data = None
    headers = dict(r.get("headers", {}))
    if "json" in r:
        data = json.dumps(r["json"]).encode()
        headers.setdefault("Content-Type", "application/json")
    req = urllib.request.Request(url, data=data, headers=headers, method=r.get("method", "GET"))
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


def call_api(base, reqs, max_body_lines=14):
    vars_, lines = {}, []
    for r in reqs:
        if "sleep" in r:                       # {"sleep": 1.5, "title": "..."} — 다음 요청 전 대기
            if r.get("title"):
                lines.append(f"$ # {r['title']}")
            lines.append(f"$ sleep {r['sleep']}")
            time.sleep(r["sleep"])
            continue
        r = _subst(r, vars_)
        if r.get("repeat"):                    # 같은 요청 N번 → 상태 코드별 개수만
            counts = {}
            for _ in range(int(r["repeat"])):
                st, _b = _send(base, r)
                counts[st] = counts.get(st, 0) + 1
            if r.get("title"):
                lines.append(f"$ # {r['title']}")
            lines.append(f"$ for i in $(seq {r['repeat']}); do curl -X {r.get('method', 'GET')} {r['url']}; done")
            for st in sorted(counts):
                lines.append(f"HTTP {st}  × {counts[st]}")
            lines.append("")
            continue
        headers = dict(r.get("headers", {}))
        status, body = _send(base, r)
        try:
            parsed = json.loads(body) if body else None
        except ValueError:
            parsed = None
        for k, path in r.get("save", {}).items():
            if isinstance(parsed, dict) and path in parsed:
                vars_[k] = parsed[path]
        if r.get("title"):
            lines.append(f"$ # {r['title']}")
        shown_headers = " ".join(f"-H '{k}: {v[:24] + '…' if len(v) > 28 else v}'" for k, v in headers.items()
                                 if k != "Content-Type")
        lines.append(f"$ curl -X {r.get('method', 'GET')} {r['url']} {shown_headers}".rstrip())
        if "json" in r:
            lines.append("  " + json.dumps(r["json"], ensure_ascii=False))
        lines.append(f"HTTP {status}")
        pretty = json.dumps(parsed, ensure_ascii=False, indent=2) if parsed is not None else body
        pl = pretty.splitlines()
        for ln in pl[:max_body_lines]:
            lines.append(ln[:90] + ("…" if len(ln) > 90 else ""))
        if len(pl) > max_body_lines:
            lines.append(f"… ({len(pl) - max_body_lines}줄 생략)")
        lines.append("")
    return lines


def render_terminal(pw, lines, out: Path, width=900, title="실제 실행 결과"):
    body = "".join(f'<div class="{"cmd" if l.startswith("$") else "out"}">{_html.escape(l) or "&nbsp;"}</div>'
                   for l in lines)
    page_html = f"""<html><head><meta charset="utf-8"><style>
    body{{margin:0;background:#fff}}
    .win{{width:{width}px;background:#1E2330;border-radius:14px;overflow:hidden;
         font:22px/1.5 'D2Coding','Noto Sans Mono CJK KR','Consolas','DejaVu Sans Mono',monospace}}
    .bar{{background:#2B3142;padding:12px 18px;color:#9AA3B5;font:18px Pretendard,'Malgun Gothic',sans-serif}}
    .bar i{{display:inline-block;width:12px;height:12px;border-radius:6px;margin-right:8px;background:#5B6275}}
    .t{{padding:18px 24px 22px}} .cmd{{color:#8FC1FF;white-space:pre}} .out{{color:#E6E9EF;white-space:pre}}
    </style></head><body><div class="win"><div class="bar"><i></i><i></i><i></i>&nbsp; {_html.escape(title)}</div>
    <div class="t">{body}</div></div></body></html>"""
    browser = launch(pw)
    try:
        page = browser.new_page(device_scale_factor=2)
        page.set_content(page_html)
        page.locator(".win").screenshot(path=str(out))
    finally:
        browser.close()
    print("  api", out)


# ---------------------------------------------------------------------------

def load_scenario(path: Path):
    spec = importlib.util.spec_from_file_location("scenario", path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def main(argv):
    if not argv:
        print(__doc__)
        return 2
    scen_path = Path(argv[0]).resolve()
    flags = {a for a in argv[1:] if a.startswith("--")}
    rest = [a for a in argv[1:] if not a.startswith("--")]
    kinds = {"shots", "videos", "api"}
    want = set(rest) & kinds or kinds
    only = set(rest) - kinds or None

    sc = load_scenario(scen_path)
    deck_assets = scen_path.parent.parent            # <덱>/assets
    app = getattr(sc, "APP", {}) or {}
    base = getattr(sc, "BASE", "")
    viewport = getattr(sc, "VIEWPORT", (1280, 800))

    from playwright.sync_api import sync_playwright
    proc = None
    try:
        if "--no-start" not in flags and app:
            proc = start_app(app, scen_path.parent / "app.log")
        with sync_playwright() as pw:
            if "shots" in want and getattr(sc, "SHOTS", None):
                shoot_pages(pw, base, viewport, sc.SHOTS, deck_assets / "shots", only)
            if "videos" in want and getattr(sc, "VIDEOS", None):
                record_videos(pw, base, viewport, sc.VIDEOS, deck_assets / "videos",
                              deck_assets / "gifs" if "--gif" in flags else None, only)
            if "api" in want and getattr(sc, "API", None):
                for name, reqs in sc.API.items():
                    if only and name not in only:
                        continue
                    try:
                        lines = call_api(base, reqs)
                        (deck_assets / "shots").mkdir(parents=True, exist_ok=True)
                        (deck_assets / "shots" / f"api_{name}.txt").write_text("\n".join(lines), encoding="utf-8")
                        render_terminal(pw, lines, deck_assets / "shots" / f"api_{name}.png",
                                        title=f"{name} — 실제 요청과 응답")
                    except Exception as e:
                        FAILED.append(f"api {name}: {e}".splitlines()[0])
                        print("  실패", FAILED[-1])
    finally:
        if "--no-start" not in flags and app:
            stop_app(proc, app)
    if FAILED:
        print("\n실패한 항목 (나머지는 정상):")
        for f in FAILED:
            print("  -", f)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
