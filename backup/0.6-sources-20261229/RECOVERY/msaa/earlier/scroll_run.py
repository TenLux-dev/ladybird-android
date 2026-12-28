#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""5b-3 scroll physics: run scroll-probe.html scenarios on device and parse dist/dur/profile."""
import argparse, json, os, subprocess, sys, time

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
UX = "/mnt/e/Workspace/_work/release-032/release-056/ux-scroll"
LOG = os.path.join(UX, "log.txt")
PKG = "tech.tenlux.ladybird/.LadybirdActivity"
URL = "http://localhost:8091/scroll-probe.html"
SER = "ZY22DZVLMC"
APPS = {
    "limes": ("tech.tenlux.ladybird/.LadybirdActivity", True),
    "firefox": ("org.mozilla.firefox/.App", False),
    "vedalia": ("org.unllock.ladybird/org.serenityos.ladybird.LadybirdActivity", False),
}


def adb(*args, timeout=40):
    r = subprocess.run(["adb", "-s", SER] + list(args), capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout)
    return (r.stdout or "") + (r.stderr or "")


def sh(cmd, timeout=40):
    return adb("shell", cmd, timeout=timeout)


def log_size():
    try:
        return os.path.getsize(LOG)
    except OSError:
        return 0


def read_new(off):
    try:
        with open(LOG, "r", encoding="utf-8", errors="replace") as f:
            f.seek(off)
            return f.read()
    except OSError:
        return ""


def gesture(kind, y1, y2):
    if kind == "single":
        sh(f"input swipe 540 {y1} 540 {y2} 100")
    elif kind == "medium":
        sh(f"input swipe 540 {y1} 540 {y2 + 400} 150")
    elif kind == "repeat":
        sh(f"input swipe 540 {y1} 540 {y2} 90; sleep 0.26; input swipe 540 {y1} 540 {y2} 90")
    elif kind == "slow":
        # slow drag: 20 moves x 20px, hold 260ms, up
        steps = " ".join(f"input motionevent MOVE 540 {y1 - 20 * i}; sleep 0.04;" for i in range(1, 21))
        sh(f"input motionevent DOWN 540 {y1}; {steps} sleep 0.26; input motionevent UP 540 {y1 - 400}")
    else:
        raise SystemExit("unknown scenario " + kind)


def main():
    global SER
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default=SER)
    ap.add_argument("--tag", default="run")
    ap.add_argument("--scenarios", default="single,medium,repeat")
    ap.add_argument("--reps", type=int, default=1)
    ap.add_argument("--y1", type=int, default=1900)
    ap.add_argument("--y2", type=int, default=900)
    ap.add_argument("--out", default="")
    ap.add_argument("--wait-load", type=float, default=2.8)
    ap.add_argument("--wait-settle", type=float, default=6.0)
    ap.add_argument("--no-carry-log", action="store_true")
    ap.add_argument("--app", default="limes", choices=list(APPS))
    ap.add_argument("--ui-url", action="store_true", help="navigate via address-bar tap+type (Firefox Tecno: intent doesn't navigate)")
    a = ap.parse_args()
    SER = a.serial
    cmp, is_limes = APPS[a.app]
    out = a.out or f"/mnt/e/Workspace/_work/release-032/release-058/scroll-{a.tag}.jsonl"
    rows = []
    for kind in a.scenarios.split(","):
        for rep in range(a.reps):
            q = f"{int(time.time() * 1000)}"
            sh("logcat -c")
            if a.ui_url:
                # Firefox on Tecno: VIEW-intent не навигирует (восстанавливает старую вкладку) → адресная строка.
                sh("input tap 540 200")
                time.sleep(1.0)
                sh(f"input text '{URL}?r={q}'")
                time.sleep(0.7)
                sh("input keyevent 66")
                time.sleep(a.wait_load)
            else:
                sh(f"am start -a android.intent.action.VIEW -d '{URL}?r={q}' -n {cmp}")
                time.sleep(a.wait_load)
            off = log_size()
            gesture(kind, a.y1, a.y2)
            time.sleep(a.wait_settle)
            chunk = read_new(off)
            rec = None
            for line in chunk.splitlines():
                line = line.strip()
                if not line.startswith("{"):
                    continue
                try:
                    o = json.loads(line)
                except Exception:
                    continue
                rec = o
            lc = "" if (a.no_carry_log or not is_limes) else adb("logcat", "-d", "-s", "LadybirdScroll:I")
            carries = [l.split("SCROLL-PHYS: ")[-1].strip() for l in lc.splitlines() if "SCROLL-PHYS:" in l]
            if rec:
                row = dict(kind=kind, rep=rep + 1, dist=rec.get("dist"), y0=rec.get("y0"), yEnd=rec.get("yEnd"),
                           dur=rec.get("dur"), t90=rec.get("t90"), vmax=rec.get("vmax"), tPeak=rec.get("tPeak"),
                           tail=rec.get("tail"), frames=rec.get("frames"), dtAvg=rec.get("dtAvg"), dtMax=rec.get("dtMax"),
                           over20=rec.get("over20"), peaks=[p.get("v") for p in (rec.get("peaks") or [])], carry=carries)
            else:
                row = dict(kind=kind, rep=rep + 1, error="no probe log", carry=carries)
            rows.append(row)
            print(f"[{a.tag}] {kind} #{rep + 1}:", {k: row.get(k) for k in ["dist", "dur", "t90", "vmax", "tPeak", "tail", "frames", "dtAvg", "over20", "peaks", "carry", "error"] if row.get(k) is not None})
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print("saved", out)


if __name__ == "__main__":
    main()
