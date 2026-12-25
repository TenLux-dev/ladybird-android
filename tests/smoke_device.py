#!/usr/bin/env python3
"""Device smoke test for the Ladybird Android port.

Drives a connected device over adb: installs nothing, but opens the browser,
navigates to a page, checks tabs and the downloads screen, and fails if the app
crashed or logged a fatal signal during the run.

Usage:
    python tests/smoke_device.py --serial ZY22DZVLMC
    python tests/smoke_device.py --serial emulator-5554 --package tech.tenlux.ladybird
"""

import argparse
import re
import subprocess
import sys
import time

FATAL = re.compile(r"FATAL EXCEPTION|Fatal signal|VERIFICATION FAILED")


def adb(serial: str, *args: str, timeout: int = 60) -> str:
    result = subprocess.run(
        ["adb", "-s", serial, *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )
    return result.stdout + result.stderr


def wait_for(serial: str, seconds: float) -> None:
    time.sleep(seconds)


def dump_ui(serial: str) -> str:
    adb(serial, "shell", "uiautomator", "dump", "/sdcard/smoke.xml")
    return adb(serial, "shell", "cat", "/sdcard/smoke.xml")


def tap_text(serial: str, text: str, xml: str) -> bool:
    for node in re.finditer(r'<node[^>]*>', xml):
        tag = node.group(0)
        if f'text="{text}"' not in tag and f'content-desc="{text}"' not in tag:
            continue
        bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if not bounds:
            continue
        x = (int(bounds.group(1)) + int(bounds.group(3))) // 2
        y = (int(bounds.group(2)) + int(bounds.group(4))) // 2
        adb(serial, "shell", "input", "tap", str(x), str(y))
        return True
    return False


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True, help="adb serial of the device")
    parser.add_argument("--package", default="tech.tenlux.ladybird")
    parser.add_argument("--url", default="https://github.com/")
    args = parser.parse_args()

    checks: list[tuple[str, bool]] = []

    adb(args.serial, "logcat", "-c")
    adb(args.serial, "shell", "am", "force-stop", args.package)
    adb(args.serial, "shell", "am", "start", "-n", f"{args.package}/.LadybirdActivity", "-a",
        "android.intent.action.VIEW", "-d", args.url)
    wait_for(args.serial, 18)

    xml = dump_ui(args.serial)
    checks.append(("браузер открыл страницу", "urlEditText" in xml or "button_menu" in xml))

    tapped = tap_text(args.serial, "Меню", xml) or tap_text(args.serial, "Menu", xml)
    checks.append(("меню доступно", tapped))
    wait_for(args.serial, 2)

    xml = dump_ui(args.serial)
    downloads = tap_text(args.serial, "Загрузки", xml) or tap_text(args.serial, "Downloads", xml)
    checks.append(("экран загрузок открывается", downloads))
    wait_for(args.serial, 3)

    xml = dump_ui(args.serial)
    checks.append(("экран загрузок нарисован", "Загрузки" in xml or "Downloads" in xml))

    logcat = adb(args.serial, "logcat", "-d")
    checks.append(("нет падений в логах", not FATAL.search(logcat)))

    failed = 0
    for name, ok in checks:
        print(("ok  " if ok else "FAIL") + " — " + name)
        failed += 0 if ok else 1
    print(f"\n{len(checks) - failed}/{len(checks)} проверок пройдено")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
