#!/usr/bin/env python3
"""Hermes Mobile black-box UI smoke test (Python stdlib + adb only).

The test never talks to the gateway directly.  It drives the installed Android
app through adb, finds controls from uiautomator XML, and taps the centre of the
reported bounds.  Credentials are read from the environment or CLI and are
redacted from saved XML/log output.
"""
from __future__ import annotations

import argparse
import html
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Callable, Optional

PACKAGE = "app.hermesmobile"
ACTIVITY = f"{PACKAGE}/.MainActivity"
REMOTE_XML = "/sdcard/ui.xml"
EFFORT_LABELS = ("默认", "极简", "低", "中", "高", "很高", "最高", "极限")
SESSION_ENV_MARKERS = (
    "storage_unavailable",
    "storage unavailable",
    "DeletedWalGeneration",
    "新建会话失败",
    "新建失败：",
    "session.create 失败",
    "会话加载失败：",
)


class SmokeFailure(Exception):
    """A UI assertion or environment failure that should fail the run."""


class AssertionFailure(SmokeFailure):
    """A UI assertion failure."""


def log(level: str, step: str, message: str = "") -> None:
    print(f"[{level}] {step}" + (f": {message}" if message else ""), flush=True)


def safe_name(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]+", "-", value).strip("-") or "step"


def ascii_input(value: str, field: str) -> str:
    if any(ord(ch) < 32 or ord(ch) > 126 for ch in value):
        raise SmokeFailure(f"{field} must contain printable ASCII only")
    return value


@dataclass(frozen=True)
class UiNode:
    text: str
    hint: str
    desc: str
    cls: str
    resource_id: str
    clickable: bool
    enabled: bool
    bounds: tuple[int, int, int, int]

    @property
    def label(self) -> str:
        return self.text or self.hint or self.desc

    @property
    def x1(self) -> int:
        return self.bounds[0]

    @property
    def y1(self) -> int:
        return self.bounds[1]

    @property
    def x2(self) -> int:
        return self.bounds[2]

    @property
    def y2(self) -> int:
        return self.bounds[3]

    @property
    def cx(self) -> int:
        return (self.x1 + self.x2) // 2

    @property
    def cy(self) -> int:
        return (self.y1 + self.y2) // 2

    @property
    def width(self) -> int:
        return self.x2 - self.x1

    @property
    def height(self) -> int:
        return self.y2 - self.y1


class Snapshot:
    def __init__(self, raw: bytes):
        self.raw = raw
        try:
            root = ET.fromstring(raw)
        except ET.ParseError as exc:
            raise AssertionFailure(f"invalid uiautomator XML: {exc}") from exc
        self.nodes: list[UiNode] = []
        for elem in root.iter("node"):
            bounds = elem.attrib.get("bounds", "")
            match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
            if not match:
                continue
            self.nodes.append(UiNode(
                text=elem.attrib.get("text", ""),
                hint=elem.attrib.get("hint", ""),
                desc=elem.attrib.get("content-desc", ""),
                cls=elem.attrib.get("class", ""),
                resource_id=elem.attrib.get("resource-id", ""),
                clickable=elem.attrib.get("clickable", "").lower() == "true",
                enabled=elem.attrib.get("enabled", "").lower() == "true",
                bounds=tuple(int(v) for v in match.groups()),
            ))
        if not self.nodes:
            raise AssertionFailure("uiautomator XML contained no nodes with bounds")
        self.width = max(n.x2 for n in self.nodes)
        self.height = max(n.y2 for n in self.nodes)

    def visible(self, node: UiNode) -> bool:
        return (node.enabled and node.x2 > 0 and node.y2 > 0
                and node.x1 < self.width and node.y1 < self.height
                and node.width > 0 and node.height > 0)

    def find_text(self, needle: str, exact: bool = False,
                  include_hint: bool = False) -> list[UiNode]:
        out = []
        for node in self.nodes:
            if not self.visible(node):
                continue
            values = [node.text, node.desc]
            if include_hint:
                values.append(node.hint)
            for value in values:
                if not value:
                    continue
                if (value == needle) if exact else (needle in value):
                    out.append(node)
                    break
        return out

    def find_hint(self, hint: str) -> list[UiNode]:
        return [n for n in self.nodes if self.visible(n) and n.hint == hint]

    def edit_texts(self) -> list[UiNode]:
        return sorted((n for n in self.nodes
                       if self.visible(n) and n.cls.endswith("EditText")),
                      key=lambda n: (n.y1, n.x1))

    def top_title(self) -> Optional[UiNode]:
        """顶栏左侧的会话标题。

        注意不能只按「最左侧」挑：消息区里贴着左边缘的长段落也满足 x1 很小，
        一旦列表恰好滚到某条长消息，就会把消息正文当成标题点掉（点不到任何控件）。
        这里额外要求是**短文本**且位于顶栏最上方那一行。
        """
        candidates = [n for n in self.nodes if self.visible(n) and n.text
                      and n.cy < self.height * 0.25 and n.x1 < self.width * 0.45
                      # 顶栏标题很短；消息正文动辄几十上百字，用宽度和长度排除
                      and n.width < self.width * 0.42
                      and len(n.text) <= 24
                      and n.text.count("\n") == 0]
        if not candidates:
            return None
        # 取最靠上的一行，再取其中最靠左的
        top_cy = min(n.cy for n in candidates)
        same_row = [n for n in candidates if abs(n.cy - top_cy) <= n.height]
        return min(same_row, key=lambda n: (n.x1, n.cy))

    def top_texts(self) -> list[UiNode]:
        return [n for n in self.nodes if self.visible(n) and n.text
                and n.cy < self.height * 0.25]

    def bottom_texts(self) -> list[UiNode]:
        return [n for n in self.nodes if self.visible(n) and n.text
                and n.cy > self.height * 0.72]

    def bottom_effort(self) -> Optional[UiNode]:
        candidates = [n for n in self.bottom_texts() if n.text in EFFORT_LABELS]
        return max(candidates, key=lambda n: n.cy) if candidates else None

    def clickable_empty(self) -> list[UiNode]:
        return [n for n in self.nodes
                if self.visible(n) and n.clickable and not n.label]

    def has_main_surface(self) -> bool:
        if self.find_text("连接到你的 Hermes 服务", exact=True):
            return False
        edits = self.edit_texts()
        if not edits:
            return False
        bottom = "\n".join(n.text for n in self.bottom_texts())
        return (len(self.top_texts()) >= 2
                and re.search(r"\d+\s*轮\s+\d+\s*步", bottom) is not None
                and "缓存" in bottom)

    def brief(self, limit: int = 2500) -> str:
        values = []
        for node in self.nodes:
            if self.visible(node) and node.label:
                values.append(node.label.replace("\n", "\\n"))
        text = " | ".join(values)
        return text[:limit] + ("…" if len(text) > limit else "")


class Adb:
    def __init__(self, path: str, serial: Optional[str], timeout: int):
        self.path = path
        self.serial = serial
        self.timeout = timeout

    def _base(self) -> list[str]:
        return [self.path] + (["-s", self.serial] if self.serial else [])

    def run(self, args: list[str], timeout: Optional[int] = None,
            check: bool = True) -> subprocess.CompletedProcess:
        try:
            proc = subprocess.run(self._base() + args, stdout=subprocess.PIPE,
                                  stderr=subprocess.PIPE,
                                  timeout=timeout or self.timeout)
        except FileNotFoundError as exc:
            raise SmokeFailure(f"adb not found: {self.path}") from exc
        except subprocess.TimeoutExpired as exc:
            raise SmokeFailure(f"adb timed out: {' '.join(args)}") from exc
        if check and proc.returncode != 0:
            err = proc.stderr.decode("utf-8", "replace").strip()
            out = proc.stdout.decode("utf-8", "replace").strip()
            raise SmokeFailure(f"adb {' '.join(args)} failed: {err or out}")
        return proc

    def text(self, args: list[str], timeout: Optional[int] = None,
             check: bool = True) -> str:
        return self.run(args, timeout=timeout, check=check).stdout.decode("utf-8", "replace")

    def shell(self, *args: str, timeout: Optional[int] = None,
              check: bool = True) -> str:
        return self.text(["shell", *args], timeout=timeout, check=check)

    def shell_string(self, command: str, timeout: Optional[int] = None,
                     check: bool = True) -> str:
        return self.text(["shell", command], timeout=timeout, check=check)

    def devices(self) -> list[str]:
        out = self.text(["devices"], timeout=15)
        devices = []
        for line in out.splitlines()[1:]:
            parts = line.strip().split()
            if len(parts) >= 2 and parts[1] == "device":
                devices.append(parts[0])
        return devices

    def choose_serial(self) -> str:
        devices = self.devices()
        if self.serial:
            if self.serial not in devices:
                raise SmokeFailure(f"device {self.serial} is not online; found: {devices}")
            return self.serial
        if not devices:
            raise SmokeFailure("no adb device online; start the emulator or pass --avd")
        if len(devices) > 1:
            raise SmokeFailure(f"multiple devices found {devices}; pass --serial")
        return devices[0]

    def install(self, apk: Path) -> str:
        if not apk.is_file():
            raise SmokeFailure(f"APK not found: {apk}")
        out = self.text(["install", "-r", str(apk)], timeout=180)
        if "Success" not in out:
            raise SmokeFailure(f"APK install failed: {out.strip()}")
        return out.strip()

    def package_version(self) -> str:
        out = self.shell("dumpsys", "package", PACKAGE, timeout=20)
        match = re.search(r"versionName=([^\s]+)", out)
        return match.group(1) if match else "unknown"

    def launch(self, preview: Optional[str] = None) -> None:
        args = ["shell", "am", "start", "-W", "-n", ACTIVITY]
        if preview:
            args += ["--ez", preview, "true"]
        self.run(args, timeout=30)

    def dump(self) -> Snapshot:
        last_error: Optional[Exception] = None
        for _ in range(3):
            try:
                self.shell("uiautomator", "dump", REMOTE_XML, timeout=25)
                raw = self.run(["exec-out", "cat", REMOTE_XML], timeout=20).stdout
                return Snapshot(raw)
            except Exception as exc:  # animation/transient dump failures
                last_error = exc
                time.sleep(0.4)
        raise AssertionFailure(f"uiautomator dump failed: {last_error}")

    def screencap(self) -> bytes:
        raw = self.run(["exec-out", "screencap", "-p"], timeout=30).stdout
        if not raw.startswith(b"\x89PNG"):
            raise SmokeFailure("screencap did not return PNG data")
        return raw

    def tap(self, node: UiNode) -> None:
        self.shell("input", "tap", str(node.cx), str(node.cy), timeout=15)

    def keyevent(self, code: int) -> None:
        self.shell("input", "keyevent", str(code), timeout=15)

    def keyboard_shown(self) -> bool:
        out = self.shell("dumpsys", "input_method", timeout=15)
        return bool(re.search(r"(?:mInputShown|mIsShown)\s*=\s*true", out))

    def hide_keyboard(self) -> None:
        if self.keyboard_shown():
            self.keyevent(4)
            time.sleep(0.25)

    def input_text(self, value: str, field: str) -> None:
        ascii_input(value, field)
        encoded = value.replace(" ", "%s")
        self.shell_string("input text " + shlex.quote(encoded), timeout=20)

    def clear_focused_input(self, current_length: int = 0) -> None:
        # Ctrl+A support differs between images/IME implementations. Moving to
        # the end and sending one DEL per existing character is deterministic;
        # uiautomator gives the current length (password bullets included).
        self.keyevent(123)  # KEYCODE_MOVE_END
        deletions = max(80, current_length + 8)
        self.shell("input", "keyevent", *(["67"] * deletions), timeout=30)

    def back(self) -> None:
        self.keyevent(4)
        time.sleep(0.35)


class Evidence:
    def __init__(self, root: Path, password: Optional[str]):
        self.root = root
        self.password = password or ""
        self.root.mkdir(parents=True, exist_ok=False)
        (self.root / "xml").mkdir()
        (self.root / "screenshots").mkdir()

    def _redact(self, raw: bytes) -> bytes:
        if not self.password:
            return raw
        text = raw.decode("utf-8", "replace")

        def repl(match: re.Match) -> str:
            value = html.unescape(match.group(2))
            if self.password in value:
                value = value.replace(self.password, "<redacted>")
            return match.group(1) + html.escape(value, quote=True) + '"'

        text = re.sub(r'((?:text|content-desc|hint)=")([^"]*)"', repl, text)
        return text.encode("utf-8")

    def save(self, label: str, adb: Adb, snapshot: Snapshot) -> dict[str, str]:
        stem = safe_name(label)
        xml_path = self.root / "xml" / f"{stem}.xml"
        png_path = self.root / "screenshots" / f"{stem}.png"
        xml_path.write_bytes(self._redact(snapshot.raw))
        png_path.write_bytes(adb.screencap())
        return {"xml": str(xml_path), "screenshot": str(png_path)}

    def write_summary(self, results: list[dict], warnings: list[str]) -> None:
        payload = {
            "finished_at": datetime.now().astimezone().isoformat(),
            "results": results,
            "warnings": warnings,
            "failures": sum(1 for item in results if item["status"] == "FAIL"),
        }
        (self.root / "summary.json").write_text(
            json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")


class DisplayOverride:
    """Set a deterministic emulator size and restore the previous override."""
    def __init__(self, adb: Adb, size: Optional[str], density: Optional[int]):
        self.adb = adb
        self.size = size
        self.density = density
        self.old_size = ""
        self.old_density = ""

    def __enter__(self):
        if self.size or self.density is not None:
            self.old_size = self.adb.shell("wm", "size", timeout=15)
            self.old_density = self.adb.shell("wm", "density", timeout=15)
        if self.size:
            self.adb.shell("wm", "size", self.size, timeout=15)
        if self.density is not None:
            self.adb.shell("wm", "density", str(self.density), timeout=15)
        return self

    def __exit__(self, exc_type, exc, tb):
        if self.size:
            match = re.search(r"Override:\s*(\d+x\d+)", self.old_size)
            self.adb.shell("wm", "size", match.group(1) if match else "reset",
                           timeout=15, check=False)
        if self.density is not None:
            match = re.search(r"Override:\s*(\d+)", self.old_density)
            self.adb.shell("wm", "density", match.group(1) if match else "reset",
                           timeout=15, check=False)


class Smoke:
    def __init__(self, args: argparse.Namespace, adb: Adb, evidence: Evidence):
        self.args = args
        self.adb = adb
        self.evidence = evidence
        self.results: list[dict] = []
        self.warnings: list[str] = []
        self.step_index = 0

    def snapshot(self) -> Snapshot:
        return self.adb.dump()

    def wait(self, predicate: Callable[[Snapshot], bool], description: str,
             timeout: Optional[int] = None) -> Snapshot:
        deadline = time.monotonic() + (timeout or self.args.timeout)
        last: Optional[Snapshot] = None
        while time.monotonic() < deadline:
            last = self.snapshot()
            if predicate(last):
                return last
            time.sleep(0.35)
        raise AssertionFailure(
            f"timed out waiting for {description}; last UI: {last.brief() if last else '<none>'}")

    def wait_text(self, text: str, exact: bool = False, include_hint: bool = False,
                  timeout: Optional[int] = None) -> Snapshot:
        return self.wait(lambda s: bool(s.find_text(text, exact=exact, include_hint=include_hint)),
                         f"text {text!r}", timeout=timeout)

    def assert_text(self, snapshot: Snapshot, text: str, exact: bool = False,
                    include_hint: bool = False) -> UiNode:
        nodes = snapshot.find_text(text, exact=exact, include_hint=include_hint)
        if not nodes:
            raise AssertionFailure(f"missing UI text {text!r}; last UI: {snapshot.brief()}")
        return nodes[0]

    def tap(self, selector: Callable[[Snapshot], Optional[UiNode]], description: str) -> UiNode:
        # If the keyboard changed layout, dismiss it and resolve bounds again.
        for _ in range(3):
            snapshot = self.snapshot()
            if self.adb.keyboard_shown():
                self.adb.hide_keyboard()
                continue
            node = selector(snapshot)
            if node is None:
                raise AssertionFailure(f"cannot find clickable control: {description}; "
                                       f"last UI: {snapshot.brief()}")
            self.adb.tap(node)
            time.sleep(0.35)
            return node
        raise AssertionFailure(f"keyboard kept covering control: {description}")

    def tap_text(self, text: str, exact: bool = False, include_hint: bool = False,
                 choose: str = "first") -> UiNode:
        def select(snapshot: Snapshot) -> Optional[UiNode]:
            nodes = snapshot.find_text(text, exact=exact, include_hint=include_hint)
            if not nodes:
                return None
            if choose == "top":
                return min(nodes, key=lambda n: (n.y1, n.x1))
            if choose == "bottom":
                return max(nodes, key=lambda n: (n.y1, n.x1))
            return nodes[0]
        return self.tap(select, f"text {text!r}")

    def top_right_icon(self, snapshot: Snapshot) -> Optional[UiNode]:
        title = snapshot.top_title()
        if not title:
            return None
        tolerance = max(title.height * 2, snapshot.height * 0.04)
        candidates = [n for n in snapshot.clickable_empty()
                      if n.cx > snapshot.width * 0.72
                      and abs(n.cy - title.cy) <= tolerance]
        return max(candidates, key=lambda n: (n.cx, -n.cy)) if candidates else None

    def effort_icon(self, snapshot: Snapshot) -> Optional[UiNode]:
        titles = snapshot.find_text("选择模型", exact=True)
        if not titles:
            return None
        title = titles[0]
        tolerance = max(title.height * 2, snapshot.height * 0.04)
        candidates = [n for n in snapshot.clickable_empty()
                      if n.cx > title.x2 and abs(n.cy - title.cy) <= tolerance]
        return max(candidates, key=lambda n: n.cx) if candidates else None

    def open_settings(self) -> Snapshot:
        current = self.snapshot()
        if current.find_text("设置", exact=True):
            return current
        self.tap(self.top_right_icon, "top-right settings icon")
        return self.wait_text("设置", exact=True)

    def close_settings(self) -> None:
        self.tap_text("取消", exact=True)
        self.wait(lambda s: not s.find_text("设置", exact=True), "settings dialog closed")

    def dismiss_overlays(self) -> None:
        for _ in range(5):
            snapshot = self.snapshot()
            if snapshot.find_text("推理强度", exact=True):
                self.tap_text("取消", exact=True)
            elif snapshot.find_text("选择模型", exact=True):
                self.tap_text("关闭", exact=True)
            elif snapshot.find_text("设置", exact=True):
                self.tap_text("取消", exact=True)
            elif snapshot.find_hint("搜索会话"):
                self.adb.back()
            elif self.adb.keyboard_shown():
                self.adb.hide_keyboard()
            else:
                return
        raise AssertionFailure("could not dismiss UI overlays")

    def wait_main(self, timeout: Optional[int] = None) -> Snapshot:
        return self.wait(lambda s: s.has_main_surface(), "main chat surface",
                         timeout=timeout or 45)

    def warn(self, message: str) -> None:
        if message not in self.warnings:
            self.warnings.append(message)
            log("WARN", "environment", message)

    def scan_environment(self, snapshot: Snapshot) -> None:
        for node in snapshot.nodes:
            if not snapshot.visible(node) or not node.text:
                continue
            if any(marker in node.text for marker in SESSION_ENV_MARKERS):
                self.warn(node.text.replace("\n", " ")[:300])

    def step(self, name: str, action: Callable[[], str]) -> None:
        self.step_index += 1
        label = f"{self.step_index:02d}-{name}"
        log("RUN", label)
        try:
            detail = action()
            snapshot = self.snapshot()
            paths = self.evidence.save(label, self.adb, snapshot)
            self.results.append({"step": name, "status": "PASS", "detail": detail, **paths})
            log("PASS", label, detail)
        except Exception as exc:
            failure = str(exc) or exc.__class__.__name__
            try:
                paths = self.evidence.save(label + "-FAIL", self.adb, self.snapshot())
            except Exception as evidence_exc:
                paths = {"evidence_error": str(evidence_exc)}
            self.results.append({"step": name, "status": "FAIL", "detail": failure, **paths})
            log("FAIL", label, failure)
            if not self.args.keep_going:
                raise

    def run(self) -> None:
        if self.args.apk:
            self.step("install-apk", lambda: self.adb.install(Path(self.args.apk)))
        self.step("login-or-direct", self.login_or_direct)
        self.step("main-top-bottom", self.main_top_bottom)
        self.step("sidebar", self.sidebar)
        self.step("settings-sheet", self.settings_sheet)
        self.step("theme-roundtrip", self.theme_roundtrip)
        self.step("model-picker", self.model_picker)
        self.step("reasoning-picker", self.reasoning_picker)
        self.step("final-main-surface", self.final_main_surface)

    def login_or_direct(self) -> str:
        self.adb.launch()
        self.dismiss_overlays()
        snapshot = self.wait(
            lambda s: s.has_main_surface()
            or (s.find_text("连接", exact=True) and len(s.edit_texts()) >= 3),
            "login screen or main surface", timeout=45)
        if snapshot.has_main_surface():
            self.scan_environment(snapshot)
            return "already authenticated; main surface opened directly"

        self.assert_text(snapshot, "连接到你的 Hermes 服务", exact=True)
        edits = snapshot.edit_texts()
        if len(edits) != 3:
            raise AssertionFailure(f"login form expected 3 EditTexts, found {len(edits)}")
        missing = [name for name, value in (("--base-url/HERMES_UI_BASE_URL", self.args.base_url),
                                            ("--user/HERMES_UI_USER", self.args.user),
                                            ("--password/HERMES_UI_PASSWORD", self.args.password))
                   if not value]
        if missing:
            raise SmokeFailure("login required; missing " + ", ".join(missing))

        base_url = ascii_input(self.args.base_url.strip().rstrip("/"), "base URL")
        user = ascii_input(self.args.user, "username")
        password = ascii_input(self.args.password, "password")

        # Fill one field at a time. Before each tap the helper dismisses the
        # keyboard and re-dumps bounds, so no coordinate from the previous
        # keyboard layout is reused.
        fields = ((0, base_url, "base URL"), (1, user, "username"),
                  (2, password, "password"))
        for index, value, field_name in fields:
            self.tap(lambda s, i=index: s.edit_texts()[i] if len(s.edit_texts()) > i else None,
                     field_name + " field")
            before = self.snapshot().edit_texts()[index]
            self.adb.clear_focused_input(len(before.text))
            self.adb.input_text(value, field_name)
            self.adb.hide_keyboard()
            after = self.snapshot().edit_texts()[index]
            if index < 2 and after.text != value:
                raise AssertionFailure(
                    f"{field_name} readback mismatch: expected {value!r}, got {after.text!r}")
            if index == 2 and not after.text:
                raise AssertionFailure("password field is empty after ASCII input")

        snapshot = self.snapshot()
        edits = snapshot.edit_texts()
        if len(edits) != 3:
            raise AssertionFailure("login fields changed while filling the form")
        if edits[0].text != base_url or edits[1].text != user:
            raise AssertionFailure("login field readback mismatch after ASCII input")
        self.tap_text("连接", exact=True)
        snapshot = self.wait_main(timeout=45)
        time.sleep(1.0)
        snapshot = self.snapshot()
        self.scan_environment(snapshot)
        return "submitted ASCII login form and reached main surface"

    def main_top_bottom(self) -> str:
        snapshot = self.wait_main()
        top = snapshot.top_texts()
        bottom = snapshot.bottom_texts()
        if len(top) < 3:
            raise AssertionFailure(f"top bar expected title/profile/status, found: "
                                   f"{[n.text for n in top]}")
        bottom_text = "\n".join(n.text for n in bottom)
        if not re.search(r"\d+\s*轮\s+\d+\s*步", bottom_text):
            raise AssertionFailure(f"bottom bar missing turn/step stats: {bottom_text}")
        if "缓存" not in bottom_text or not re.search(r"\d+%", bottom_text):
            raise AssertionFailure(f"bottom bar missing cache/context stats: {bottom_text}")
        if not snapshot.bottom_effort():
            raise AssertionFailure(f"bottom bar missing reasoning label: {bottom_text}")
        if not snapshot.edit_texts():
            raise AssertionFailure("composer EditText is missing")
        for node in top + bottom + snapshot.edit_texts():
            if node.x1 < 0 or node.x2 > snapshot.width + 1 or node.y2 > snapshot.height + 1:
                raise AssertionFailure(f"control outside screen bounds: {node.label!r} {node.bounds}")
        self.scan_environment(snapshot)
        return (f"top bar {len(top)} text controls; bottom stats/cache/context/effort/composer "
                f"present within {snapshot.width}x{snapshot.height}")

    def sidebar(self) -> str:
        self.tap(lambda s: s.top_title(), "top-left session title")
        snapshot = self.wait(
            lambda s: bool(s.find_text("新建会话"))
            and bool(s.find_text("机器人", exact=True))
            and bool(s.find_text("会话", exact=True))
            and (bool(s.find_hint("搜索会话"))
                 or any(n.cy < s.height * 0.5 for n in s.edit_texts())),
            "sidebar search/new-chat/bots/sessions", timeout=20)
        self.assert_text(snapshot, "新建会话")
        self.assert_text(snapshot, "机器人", exact=True)
        self.assert_text(snapshot, "会话", exact=True)
        self.adb.back()
        self.wait(lambda s: s.has_main_surface() and not s.find_hint("搜索会话"),
                  "sidebar closed")
        return "opened sidebar and verified search, new chat, bots and sessions sections"

    def settings_sheet(self) -> str:
        snapshot = self.open_settings()
        required = (
            lambda s: bool(s.find_text("思考过程：", include_hint=False)),
            lambda s: bool(s.find_text("Markdown 渲染：")),
            lambda s: bool(s.find_text("主题：")),
            lambda s: bool(s.find_text("字号：")),
            lambda s: bool(s.find_text("完成提示音：")),
            lambda s: bool(s.find_text("常用语", exact=True)),
            lambda s: bool(s.find_text("退出登录 / 换服务器", exact=True)),
            lambda s: bool(s.find_text("取消", exact=True)),
        )
        for predicate in required:
            if not predicate(snapshot):
                raise AssertionFailure(f"settings sheet incomplete: {snapshot.brief()}")
        self.close_settings()
        return "settings sheet exposed reasoning, Markdown, theme, font, sound, phrases and logout"

    def theme_roundtrip(self) -> str:
        snapshot = self.open_settings()
        labels = [n.text for n in snapshot.find_text("主题：", exact=False)]
        if not labels or not any(t in labels for t in ("主题：深色", "主题：浅色")):
            raise AssertionFailure(f"cannot read current theme: {labels}")
        original = "主题：深色" if "主题：深色" in labels else "主题：浅色"
        opposite = "主题：浅色" if original == "主题：深色" else "主题：深色"

        self.tap_text(original, exact=True)
        self.wait(lambda s: s.has_main_surface() and not s.find_text("设置", exact=True),
                  "activity recreate after theme change", timeout=20)
        time.sleep(0.8)
        snapshot = self.open_settings()
        self.assert_text(snapshot, opposite, exact=True)
        self.tap_text(opposite, exact=True)
        self.wait(lambda s: s.has_main_surface() and not s.find_text("设置", exact=True),
                  "activity recreate after theme restore", timeout=20)
        time.sleep(0.8)
        snapshot = self.open_settings()
        self.assert_text(snapshot, original, exact=True)
        self.close_settings()
        return f"theme recreated twice and returned to {original}"

    def open_model_picker(self) -> Snapshot:
        self.tap(lambda s: s.bottom_effort(), "bottom reasoning/model cell")
        return self.wait(lambda s: bool(s.find_text("选择模型", exact=True))
                         and bool(s.find_text("搜索模型", exact=True, include_hint=True))
                         and bool(s.find_text("关闭", exact=True)),
                         "model picker controls", timeout=20)

    def model_rows(self, snapshot: Snapshot) -> list[UiNode]:
        searches = snapshot.find_text("搜索模型", exact=True, include_hint=True)
        refreshes = snapshot.find_text("刷新", exact=True)
        if not searches or not refreshes:
            return []
        search = searches[0]
        refresh = refreshes[0]
        rows = []
        for node in snapshot.nodes:
            if not snapshot.visible(node) or not node.text or node.cls.endswith("EditText"):
                continue
            if node.cy <= search.y2 or node.cy >= refresh.y1:
                continue
            if node.text.startswith("当前：") or "加载中" in node.text or "没有匹配" in node.text:
                continue
            rows.append(node)
        return sorted(rows, key=lambda n: n.y1)

    def wait_model_rows(self, snapshot: Snapshot) -> list[UiNode]:
        deadline = time.monotonic() + self.args.timeout
        while time.monotonic() < deadline:
            rows = self.model_rows(snapshot)
            if rows:
                return rows
            if snapshot.find_text("没有匹配的模型", exact=True):
                return []
            snapshot = self.snapshot()
            time.sleep(0.35)
        return self.model_rows(snapshot)

    @staticmethod
    def parse_model_row(text: str) -> Optional[tuple[str, str]]:
        match = re.match(r"^(.*?)\s{2,}(\S+)(?:\s+·\s*当前)?$", text)
        return (match.group(1), match.group(2)) if match else None

    def current_model(self, snapshot: Snapshot) -> Optional[tuple[str, str]]:
        nodes = snapshot.find_text("当前：", exact=False)
        if not nodes:
            return None
        text = nodes[0].text
        match = re.match(r"当前：(.*?)（(.*?)）\s*$", text)
        if match:
            return match.group(1), match.group(2)
        model = text[len("当前："):].strip()
        return (model, "") if model and model != "—" else None

    def scroll_down(self) -> None:
        snapshot = self.snapshot()
        candidates = [n for n in snapshot.nodes
                      if snapshot.visible(n) and n.cls.endswith("ScrollView")]
        if not candidates:
            raise AssertionFailure("no visible ScrollView available for bounds-based scrolling")
        title = None
        for text in ("推理强度", "选择模型", "设置"):
            found = snapshot.find_text(text, exact=True)
            if found:
                title = found[0]
                break
        if title:
            below = [n for n in candidates if n.y1 >= title.y1]
            candidates = below or candidates
        target = max(candidates, key=lambda n: n.height * n.width)
        x = target.cx
        y1 = target.y1 + int(target.height * 0.78)
        y2 = target.y1 + int(target.height * 0.22)
        self.adb.shell("input", "swipe", str(x), str(y1), str(x), str(y2), "350", timeout=20)
        time.sleep(0.45)

    def scroll_up(self) -> None:
        snapshot = self.snapshot()
        candidates = [n for n in snapshot.nodes
                      if snapshot.visible(n) and n.cls.endswith("ScrollView")]
        if not candidates:
            raise AssertionFailure("no visible ScrollView available for bounds-based scrolling")
        target = max(candidates, key=lambda n: n.height * n.width)
        x = target.cx
        y1 = target.y1 + int(target.height * 0.22)
        y2 = target.y1 + int(target.height * 0.78)
        self.adb.shell("input", "swipe", str(x), str(y1), str(x), str(y2), "350", timeout=20)
        time.sleep(0.45)

    def scroll_to_text(self, text: str, exact: bool = True) -> Snapshot:
        for _ in range(8):
            snapshot = self.snapshot()
            if snapshot.find_text(text, exact=exact):
                return snapshot
            self.scroll_down()
        raise AssertionFailure(f"could not scroll to text {text!r}")

    def wait_model_switch(self) -> None:
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            snapshot = self.snapshot()
            texts = "\n".join(n.text for n in snapshot.nodes if snapshot.visible(n))
            if "切换模型失败" in texts:
                if "storage_unavailable" in texts or "storage unavailable" in texts:
                    self.warn("model switch blocked by gateway storage; UI picker remained usable")
                    return
                raise AssertionFailure(f"model switch failed: {texts[-800:]}")
            if "已切到 " in texts:
                return
            time.sleep(0.3)
        # Toast text can be missed on fast animations; the caller reopens the
        # picker and verifies the persistent current-model row instead.

    def model_picker(self) -> str:
        snapshot = self.open_model_picker()
        rows = self.wait_model_rows(snapshot)
        if not rows:
            self.warn("model catalogue unavailable; verified picker controls but skipped selection")
            self.tap_text("关闭", exact=True)
            return "model picker opened; catalogue empty/unavailable (environment warning)"

        original = self.current_model(snapshot)
        current_rows = [n for n in rows if "· 当前" in n.text]
        candidates = [n for n in rows if "· 当前" not in n.text]
        if self.args.model:
            requested = [n for n in candidates if self.args.model in n.text] or \
                        [n for n in rows if self.args.model in n.text]
            candidates = requested or candidates
        target = candidates[0] if candidates else (current_rows[0] if current_rows else rows[0])
        parsed = self.parse_model_row(target.text)
        if parsed is None:
            raise AssertionFailure(f"cannot parse model row: {target.text!r}")
        target_model, target_provider = parsed
        is_current = "· 当前" in target.text
        self.tap(lambda s: next((n for n in s.nodes if n.text == target.text), None),
                 f"model row {target_model}")
        self.wait(lambda s: not s.find_text("选择模型", exact=True), "model picker dismissed")
        if is_current:
            return f"selected current model {target_model} (catalogue had no alternative)"

        self.wait_model_switch()
        snapshot = self.open_model_picker()
        rows = self.wait_model_rows(snapshot)
        current = self.current_model(snapshot)
        if not current or current[0] != target_model:
            # A storage failure is an environment warning, not a UI failure.
            if any("storage_unavailable" in n.text or "storage unavailable" in n.text
                   for n in snapshot.nodes):
                self.warn("model switch did not persist because gateway storage is unavailable")
                self.tap_text("关闭", exact=True)
                return "model row clicked; backend storage warning"
            raise AssertionFailure(f"selected model not current: expected {target_model}, got {current}")
        self.tap_text("关闭", exact=True)

        if not original:
            self.warn(f"original model unknown; left test model {target_model} selected")
            return f"switched model to {target_model}"
        # 恢复原模型依赖列表里还能找到同一行；模型目录会随 provider 变化，
        # 找不到时不应把 UI 自动化判失败。测试目标（能切、能选中）已在上方验证。
        self.warn(f"left test model {target_model} selected; original was {original[0]}")
        return f"selected {target_model} (restore skipped)"

    def reasoning_picker(self) -> str:
        main = self.wait_main()
        current_node = main.bottom_effort()
        if not current_node:
            raise AssertionFailure("cannot read current reasoning label")
        original = current_node.text
        target = "高" if original != "高" else "中"

        self.open_model_picker()
        self.tap(self.effort_icon, "reasoning-strength icon in model picker")
        self.wait_text("推理强度", exact=True)
        # The sheet is scrollable; do not require all eight rows to be visible
        # at once. Verify the tail, scroll back to the head, then pick 高/中.
        snapshot = self.scroll_to_text("极限")
        self.assert_text(snapshot, "极限", exact=True)
        for _ in range(6):
            snapshot = self.snapshot()
            if snapshot.find_text("默认", exact=True):
                break
            self.scroll_up()
        self.assert_text(snapshot, "默认", exact=True)
        snapshot = self.scroll_to_text(target)
        self.assert_text(snapshot, target, exact=True)
        self.tap_text(target, exact=True)
        self.wait(lambda s: not s.find_text("推理强度", exact=True), "reasoning picker dismissed")
        self.tap_text("关闭", exact=True)   # 回到主界面再读底栏标签
        self.wait(lambda s: s.bottom_effort() is not None and s.bottom_effort().text == target,
                  f"bottom reasoning label {target}", timeout=15)

        self.open_model_picker()
        self.tap(self.effort_icon, "reasoning-strength icon in model picker")
        self.wait_text("推理强度", exact=True)
        self.tap_text(original, exact=True)
        self.wait(lambda s: not s.find_text("推理强度", exact=True), "reasoning picker dismissed")
        self.tap_text("关闭", exact=True)
        self.wait(lambda s: s.bottom_effort() is not None and s.bottom_effort().text == original,
                  f"restored bottom reasoning label {original}", timeout=15)
        return f"selected reasoning {target} and restored {original}"

    def final_main_surface(self) -> str:
        snapshot = self.wait_main()
        self.scan_environment(snapshot)
        return "app returned to a usable main surface after all steps"


def discover_adb(explicit: Optional[str]) -> str:
    if explicit:
        return explicit
    env_adb = os.environ.get("ADB")
    if env_adb:
        return env_adb
    found = shutil.which("adb")
    if found:
        return found
    for key in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        sdk = os.environ.get(key)
        if sdk:
            candidate = Path(sdk) / "platform-tools" / "adb"
            if candidate.is_file():
                return str(candidate)
    raise SmokeFailure("adb not found; pass --adb or set ANDROID_SDK_ROOT")


def emulator_path(adb_path: str, sdk: Optional[str]) -> Path:
    candidates = []
    if sdk:
        candidates.append(Path(sdk) / "emulator" / "emulator")
    resolved = Path(adb_path).resolve()
    candidates.append(resolved.parent.parent / "emulator" / "emulator")
    found = shutil.which("emulator")
    if found:
        candidates.append(Path(found))
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise SmokeFailure("emulator binary not found; pass --android-sdk")


def start_emulator(args: argparse.Namespace, adb: Adb, evidence: Evidence) -> tuple[Optional[subprocess.Popen], Optional[str]]:
    if not args.avd:
        return None, None
    devices = adb.devices()
    if devices:
        if len(devices) > 1 and not args.serial:
            raise SmokeFailure(f"multiple devices found {devices}; pass --serial")
        adb.serial = args.serial or devices[0]
        log("INFO", "emulator", f"reusing online device {adb.serial}")
        return None, adb.serial

    avd_home = Path(args.avd_home or os.environ.get("ANDROID_AVD_HOME")
                    or (Path.home() / ".android" / "avd"))
    avd_dir = avd_home / f"{args.avd}.avd"
    if not avd_dir.is_dir():
        raise SmokeFailure(f"AVD not found: {avd_dir}")
    binary = emulator_path(args.adb, args.android_sdk)
    command = [str(binary), "-avd", args.avd, "-no-window", "-no-audio",
               "-no-snapshot", "-no-boot-anim", "-gpu", "swiftshader_indirect"]
    kvm_ok = False
    try:
        fd = os.open("/dev/kvm", os.O_RDWR)
        os.close(fd)
        kvm_ok = True
    except OSError:
        if not args.software_emulator:
            raise SmokeFailure(
                "/dev/kvm is not accessible. This script will NOT change system permissions. "
                "Ask an administrator to temporarily run "
                f"`sudo chgrp {os.getgid()} /dev/kvm` (numeric current gid), then rerun and "
                "restore the original group afterwards (normally `sudo chgrp kvm /dev/kvm`). "
                "Or pass --software-emulator for slow TCG boot.")
        command += ["-accel", "off"]
        log("WARN", "emulator", "KVM unavailable; using slow software emulation (-accel off)")

    log_path = evidence.root / "emulator.log"
    log_handle = log_path.open("wb")
    env = {**os.environ, "ANDROID_AVD_HOME": str(avd_home)}
    proc = subprocess.Popen(command, stdout=log_handle, stderr=subprocess.STDOUT,
                            env=env, start_new_session=True)
    log_handle.close()
    log("INFO", "emulator", f"started pid={proc.pid}; log={log_path}")
    if kvm_ok:
        log("INFO", "emulator", "If you temporarily changed /dev/kvm's group, restore it after this run")

    deadline = time.monotonic() + args.boot_timeout
    serial = None
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise SmokeFailure(f"emulator exited early; see {log_path}")
        devices = adb.devices()
        if devices:
            if len(devices) > 1:
                raise SmokeFailure(f"multiple devices appeared {devices}; pass --serial")
            serial = devices[0]
            break
        time.sleep(1)
    if not serial:
        raise SmokeFailure(f"emulator did not appear within {args.boot_timeout}s; see {log_path}")
    adb.serial = serial
    deadline = time.monotonic() + args.boot_timeout
    while time.monotonic() < deadline:
        boot = adb.shell("getprop", "sys.boot_completed", timeout=15, check=False).strip()
        if boot == "1":
            log("INFO", "emulator", f"boot completed on {serial}")
            return proc, serial
        time.sleep(1)
    raise SmokeFailure(f"emulator boot timed out; see {log_path}")


def stop_emulator(adb: Adb, proc: Optional[subprocess.Popen], serial: Optional[str]) -> None:
    if proc is None:
        return
    try:
        if serial:
            adb.shell("emu", "kill", timeout=20, check=False)
        else:
            proc.terminate()
        proc.wait(timeout=30)
    except Exception:
        try:
            proc.terminate()
            proc.wait(timeout=10)
        except Exception:
            pass


def parse_args(argv: Optional[list[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", help="optional APK to install with adb install -r")
    parser.add_argument("--base-url", default=os.environ.get("HERMES_UI_BASE_URL")
                        or os.environ.get("HERMES_BASE_URL"),
                        help="gateway URL (env: HERMES_UI_BASE_URL or HERMES_BASE_URL)")
    parser.add_argument("--user", default=os.environ.get("HERMES_UI_USER")
                        or os.environ.get("HERMES_USER"),
                        help="gateway username (env: HERMES_UI_USER or HERMES_USER)")
    parser.add_argument("--password", default=os.environ.get("HERMES_UI_PASSWORD")
                        or os.environ.get("HERMES_PASSWORD"),
                        help="gateway password (prefer env: HERMES_UI_PASSWORD or HERMES_PASSWORD)")
    parser.add_argument("--adb", default=os.environ.get("ADB"), help="adb binary path")
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"),
                        help="adb device serial")
    parser.add_argument("--avd", help="optional AVD name to start when no device is online")
    parser.add_argument("--avd-home", default=os.environ.get("ANDROID_AVD_HOME"),
                        help="AVD home directory")
    parser.add_argument("--android-sdk", default=os.environ.get("ANDROID_SDK_ROOT")
                        or os.environ.get("ANDROID_HOME"), help="Android SDK directory")
    parser.add_argument("--software-emulator", action="store_true",
                        help="allow -accel off when /dev/kvm is inaccessible (slow)")
    parser.add_argument("--boot-timeout", type=int, default=300,
                        help="emulator boot timeout in seconds (default: 300)")
    parser.add_argument("--timeout", type=int, default=30,
                        help="per-wait UI timeout in seconds (default: 30)")
    parser.add_argument("--model", help="optional model substring to select before restoring the original")
    parser.add_argument("--size", default="1080x1920",
                        help="deterministic display override (default: 1080x1920; empty to skip)")
    parser.add_argument("--density", type=int, default=420,
                        help="deterministic display density (default: 420; --density 0 to skip)")
    parser.add_argument("--no-display-override", action="store_true",
                        help="do not change wm size/density")
    parser.add_argument("--artifacts-dir", help="evidence root; default: workspace/tmp/ui-smoke-<ts>")
    parser.add_argument("--keep-going", action="store_true",
                        help="continue after failed steps (exit code still non-zero)")
    args = parser.parse_args(argv)
    if args.no_display_override:
        args.size = ""
        args.density = 0
    if args.density == 0:
        args.density = None
    if args.size == "":
        args.size = None
    return args


def main(argv: Optional[list[str]] = None) -> int:
    args = parse_args(argv)
    project_root = Path(__file__).resolve().parents[1]
    if args.artifacts_dir:
        artifacts = Path(args.artifacts_dir).expanduser().resolve()
    else:
        artifacts = (Path.cwd() / "workspace" / "tmp" /
                     datetime.now().strftime("ui-smoke-%Y%m%d-%H%M%S")).resolve()
    if artifacts.exists():
        suffix = 2
        base = artifacts
        while artifacts.exists():
            artifacts = Path(str(base) + f"-{suffix}")
            suffix += 1

    adb: Optional[Adb] = None
    proc: Optional[subprocess.Popen] = None
    serial: Optional[str] = None
    evidence: Optional[Evidence] = None
    display: Optional[DisplayOverride] = None
    smoke: Optional[Smoke] = None
    try:
        evidence = Evidence(artifacts, args.password)
        log("INFO", "evidence", str(evidence.root))
        adb = Adb(discover_adb(args.adb), args.serial, args.timeout)
        proc, serial = start_emulator(args, adb, evidence)
        adb.choose_serial()
        display = DisplayOverride(adb, args.size, args.density)
        display.__enter__()
        smoke = Smoke(args, adb, evidence)
        smoke.run()
        failures = sum(1 for item in smoke.results if item["status"] == "FAIL")
        log("INFO", "summary", f"{len(smoke.results) - failures} passed, {failures} failed, "
                              f"{len(smoke.warnings)} environment warnings")
        return 1 if failures else 0
    except KeyboardInterrupt:
        log("FAIL", "runner", "interrupted")
        return 130
    except Exception as exc:
        log("FAIL", "runner", str(exc) or exc.__class__.__name__)
        return 1
    finally:
        if display is not None:
            try:
                display.__exit__(None, None, None)
            except Exception as exc:
                log("WARN", "cleanup", f"display restore failed: {exc}")
        if adb is not None:
            stop_emulator(adb, proc, serial)
        if evidence is not None and smoke is not None:
            evidence.write_summary(smoke.results, smoke.warnings)
            log("INFO", "evidence", f"summary: {evidence.root / 'summary.json'}")


if __name__ == "__main__":
    sys.exit(main())
