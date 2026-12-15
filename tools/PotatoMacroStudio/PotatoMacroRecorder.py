from __future__ import annotations

import ctypes
from ctypes import wintypes
import json
import math
import os
import platform
import queue
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk
from typing import Any

from pynput import keyboard, mouse


APP_NAME = "Potato Macro Studio"
APP_VERSION = "1.0.0"
FORMAT_NAME = "potato-macro"
FORMAT_VERSION = 1
FILE_EXTENSION = ".pmacro"
MAX_EVENTS = 250_000
VISIBLE_EVENTS = 800

COLORS = {
    "bg": "#0B1020",
    "panel": "#111A2D",
    "panel_alt": "#172238",
    "hover": "#202E48",
    "border": "#263650",
    "text": "#E8EEF8",
    "muted": "#91A1BA",
    "green": "#72E0B1",
    "green_bg": "#173F3A",
    "blue": "#75A7FF",
    "blue_bg": "#1B3154",
    "red": "#FF7385",
    "red_bg": "#4A2634",
    "yellow": "#F4C66A",
}


def app_data_directory() -> Path:
    """Return and create the per-user application data directory."""
    local_app_data = os.environ.get("LOCALAPPDATA")
    base = Path(local_app_data) if local_app_data else Path.home() / ".local" / "share"
    target = base / "PotatoMacroStudio"
    target.mkdir(parents=True, exist_ok=True)
    return target


def format_time(milliseconds: float) -> str:
    """Format milliseconds as MM:SS.mmm."""
    value = max(0, int(milliseconds))
    minutes, remainder = divmod(value, 60_000)
    seconds, millis = divmod(remainder, 1_000)
    return f"{minutes:02}:{seconds:02}.{millis:03}"


def event_description(event: dict[str, Any]) -> tuple[str, str, str]:
    """Return the action, detail and visual category for a timeline row."""
    event_type = event.get("type", "")

    if event_type in {"key_down", "key_up"}:
        key_data = event.get("key", {})
        if "char" in key_data:
            detail = repr(str(key_data["char"]))
        elif "vk" in key_data:
            detail = f"Virtual key 0x{int(key_data['vk']):02X}"
        else:
            detail = str(key_data.get("name", "Unknown key")).replace("_", " ").title()
        action = "Key pressed" if event_type == "key_down" else "Key released"
        return action, detail, "key"

    if event_type == "mouse_move":
        return "Pointer moved", f"X {event['x']}   /   Y {event['y']}", "move"

    if event_type == "mouse_click":
        button = str(event.get("button", "unknown")).upper()
        state = "DOWN" if event.get("pressed") else "UP"
        return "Mouse button", f"{button}   /   {state}   /   ({event['x']}, {event['y']})", "click"

    if event_type == "mouse_scroll":
        return "Mouse wheel", f"Horizontal {event['dx']}   /   Vertical {event['dy']}", "scroll"

    return "Unknown event", "", "other"


def validate_macro(payload: Any) -> list[dict[str, Any]]:
    """Validate a macro file before any of its input events can be replayed."""
    if not isinstance(payload, dict) or payload.get("format") != FORMAT_NAME:
        raise ValueError("This is not a Potato Macro Studio recording.")
    if payload.get("version") != FORMAT_VERSION:
        raise ValueError("This macro uses an unsupported file format version.")

    events = payload.get("events")
    if not isinstance(events, list):
        raise ValueError("The macro file does not contain a valid event list.")
    if len(events) > MAX_EVENTS:
        raise ValueError(f"The macro exceeds the {MAX_EVENTS:,} event safety limit.")

    allowed_types = {"key_down", "key_up", "mouse_move", "mouse_click", "mouse_scroll"}
    allowed_buttons = {"left", "right", "middle", "x1", "x2"}
    validated: list[dict[str, Any]] = []
    previous_time = -1.0

    for index, event in enumerate(events):
        if not isinstance(event, dict) or event.get("type") not in allowed_types:
            raise ValueError(f"Event {index + 1} has an unsupported event type.")

        timestamp = float(event.get("t", -1))
        if not math.isfinite(timestamp) or timestamp < 0 or timestamp < previous_time:
            raise ValueError(f"Event {index + 1} has invalid timing.")
        previous_time = timestamp

        event_type = event["type"]
        clean: dict[str, Any] = {"t": timestamp, "type": event_type}

        if event_type in {"key_down", "key_up"}:
            key_data = event.get("key")
            if not isinstance(key_data, dict):
                raise ValueError(f"Event {index + 1} has invalid key data.")
            if "char" in key_data:
                character = key_data["char"]
                if not isinstance(character, str) or len(character) != 1:
                    raise ValueError(f"Event {index + 1} has invalid character data.")
                clean["key"] = {"char": character}
            elif "vk" in key_data:
                virtual_key = int(key_data["vk"])
                if not 0 <= virtual_key <= 255:
                    raise ValueError(f"Event {index + 1} has an invalid virtual key.")
                clean["key"] = {"vk": virtual_key}
            elif "name" in key_data:
                name = key_data["name"]
                if not isinstance(name, str) or len(name) > 48:
                    raise ValueError(f"Event {index + 1} has invalid key data.")
                clean["key"] = {"name": name}
            else:
                raise ValueError(f"Event {index + 1} has unsupported key data.")

        elif event_type == "mouse_move":
            clean["x"] = int(event["x"])
            clean["y"] = int(event["y"])

        elif event_type == "mouse_click":
            button = str(event.get("button", ""))
            if button not in allowed_buttons:
                raise ValueError(f"Event {index + 1} has an unsupported mouse button.")
            pressed = event.get("pressed")
            if not isinstance(pressed, bool):
                raise ValueError(f"Event {index + 1} has invalid mouse button state.")
            clean.update({
                "button": button,
                "pressed": pressed,
                "x": int(event["x"]),
                "y": int(event["y"]),
            })

        elif event_type == "mouse_scroll":
            clean.update({
                "dx": max(-100, min(100, int(event.get("dx", 0)))),
                "dy": max(-100, min(100, int(event.get("dy", 0)))),
                "x": int(event.get("x", 0)),
                "y": int(event.get("y", 0)),
            })

        validated.append(clean)

    return validated


class MacroRecorderApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title(f"{APP_NAME}  |  {APP_VERSION}")
        self.root.geometry("1180x860")
        self.root.minsize(980, 760)
        self.root.configure(bg=COLORS["bg"])

        self.events: list[dict[str, Any]] = []
        self.events_lock = threading.RLock()
        self.command_queue: queue.Queue[tuple[str, Any]] = queue.Queue()
        self.keyboard_listener: Any | None = None
        self.mouse_listener: Any | None = None
        self.hotkey_listener: Any | None = None

        self.record_state = "idle"
        self.play_state = "idle"
        self.record_started_at = 0.0
        self.record_paused_at = 0.0
        self.record_paused_total = 0.0
        self.last_mouse_position: tuple[int, int] | None = None
        self.last_mouse_event_at = 0.0
        self.main_window_handle = 0
        self.user32 = None
        self.held_record_keys: dict[str, dict[str, Any]] = {}
        self.held_record_buttons: dict[str, tuple[int, int]] = {}
        self.event_limit_notified = False

        self.play_stop = threading.Event()
        self.play_pause = threading.Event()
        self.play_thread: threading.Thread | None = None

        self.file_path: Path | None = None
        self.rendered_count = 0
        self.filter_text = tk.StringVar()
        self.status_text = tk.StringVar(value="READY")
        self.events_text = tk.StringVar(value="0")
        self.duration_text = tk.StringVar(value="00:00.000")
        self.file_text = tk.StringVar(value="New recording")
        self.speed_text = tk.StringVar(value="1.00")
        self.loop_enabled = tk.BooleanVar(value=False)
        self.minimize_on_play = tk.BooleanVar(value=True)

        self.capture_options = {
            "keyboard": tk.BooleanVar(value=True),
            "clicks": tk.BooleanVar(value=True),
            "movement": tk.BooleanVar(value=True),
            "scroll": tk.BooleanVar(value=True),
        }
        self.capture_flags = {name: True for name in self.capture_options}
        self.playback_confirmed = False
        self.recovery_path = app_data_directory() / "recovery.pmacro"

        self._configure_styles()
        self._build_menu()
        self._build_interface()
        self._initialize_native_window_hooks()
        self._start_input_listeners()
        self._update_controls()

        self.root.protocol("WM_DELETE_WINDOW", self.close)
        self.root.after(120, self._poll_commands)
        self.root.after(250, self._update_stats)
        self.root.after(300, self._update_record_clock)

        self._offer_recovery()

    # ------------------------------------------------------------------
    # Window and visual design
    # ------------------------------------------------------------------

    def _configure_styles(self) -> None:
        style = ttk.Style(self.root)
        style.theme_use("clam")
        style.configure(
            "Treeview",
            background=COLORS["panel"],
            fieldbackground=COLORS["panel"],
            foreground=COLORS["text"],
            rowheight=30,
            borderwidth=0,
            font=("Segoe UI", 9),
        )
        style.configure(
            "Treeview.Heading",
            background=COLORS["panel_alt"],
            foreground=COLORS["muted"],
            relief="flat",
            borderwidth=0,
            font=("Segoe UI Semibold", 8),
            padding=(9, 9),
        )
        style.map(
            "Treeview",
            background=[("selected", "#244A52")],
            foreground=[("selected", "#FFFFFF")],
        )
        style.configure(
            "Vertical.TScrollbar",
            background=COLORS["panel_alt"],
            troughcolor=COLORS["panel"],
            bordercolor=COLORS["panel"],
            arrowcolor=COLORS["muted"],
        )

    def _build_menu(self) -> None:
        menu = tk.Menu(
            self.root, tearoff=False, bg=COLORS["panel"], fg=COLORS["text"],
            activebackground=COLORS["hover"], activeforeground=COLORS["text"], bd=0
        )

        file_menu = tk.Menu(
            menu, tearoff=False, bg=COLORS["panel"], fg=COLORS["text"],
            activebackground=COLORS["hover"], activeforeground=COLORS["text"], bd=0
        )
        file_menu.add_command(label="New recording", command=self.new_recording, accelerator="Ctrl+N")
        file_menu.add_command(label="Open macro…", command=self.open_macro, accelerator="Ctrl+O")
        file_menu.add_command(label="Save macro", command=self.save_macro, accelerator="Ctrl+S")
        file_menu.add_command(label="Save macro as…", command=self.save_macro_as)
        file_menu.add_separator()
        file_menu.add_command(label="Exit", command=self.close)
        menu.add_cascade(label="File", menu=file_menu)

        edit_menu = tk.Menu(
            menu, tearoff=False, bg=COLORS["panel"], fg=COLORS["text"],
            activebackground=COLORS["hover"], activeforeground=COLORS["text"], bd=0
        )
        edit_menu.add_command(label="Delete selected events", command=self.delete_selected_events, accelerator="Delete")
        edit_menu.add_command(label="Clear timeline", command=self.clear_events)
        menu.add_cascade(label="Edit", menu=edit_menu)

        help_menu = tk.Menu(
            menu, tearoff=False, bg=COLORS["panel"], fg=COLORS["text"],
            activebackground=COLORS["hover"], activeforeground=COLORS["text"], bd=0
        )
        help_menu.add_command(label="Keyboard shortcuts", command=self.show_shortcuts)
        help_menu.add_command(label="About", command=self.show_about)
        menu.add_cascade(label="Help", menu=help_menu)
        self.root.configure(menu=menu)

    def _build_interface(self) -> None:
        shell = tk.Frame(self.root, bg=COLORS["bg"])
        shell.pack(fill="both", expand=True, padx=22, pady=18)

        header = tk.Frame(shell, bg=COLORS["bg"])
        header.pack(fill="x", pady=(0, 16))

        brand = tk.Frame(header, bg=COLORS["bg"])
        brand.pack(side="left", fill="x", expand=True)
        tk.Label(
            brand, text="P", bg=COLORS["green"], fg="#071510",
            font=("Segoe UI Black", 18), width=2, height=1
        ).pack(side="left", padx=(0, 12), pady=2)

        titles = tk.Frame(brand, bg=COLORS["bg"])
        titles.pack(side="left", anchor="w")
        tk.Label(
            titles, text="POTATO MACRO STUDIO", bg=COLORS["bg"],
            fg=COLORS["text"], font=("Segoe UI Semibold", 18)
        ).pack(anchor="w")
        tk.Label(
            titles, text="DESKTOP INPUT RECORDER   /   CAPTURE  ·  EDIT  ·  REPLAY",
            bg=COLORS["bg"], fg=COLORS["muted"], font=("Segoe UI", 8, "bold")
        ).pack(anchor="w", pady=(1, 0))

        status_box = tk.Frame(
            header, bg=COLORS["panel_alt"],
            highlightbackground=COLORS["border"], highlightthickness=1
        )
        status_box.pack(side="right", padx=(12, 0))
        self.status_dot = tk.Label(
            status_box, text="●", bg=COLORS["panel_alt"],
            fg=COLORS["green"], font=("Segoe UI", 10)
        )
        self.status_dot.pack(side="left", padx=(12, 5), pady=9)
        self.status_label = tk.Label(
            status_box, textvariable=self.status_text, bg=COLORS["panel_alt"],
            fg=COLORS["green"], font=("Segoe UI Semibold", 9)
        )
        self.status_label.pack(side="left", padx=(0, 12), pady=9)

        hotkeys = tk.Frame(
            shell, bg=COLORS["panel_alt"],
            highlightbackground=COLORS["border"], highlightthickness=1
        )
        hotkeys.pack(fill="x", pady=(0, 16))
        for index, (key, action) in enumerate([
            ("F6", "RECORD"), ("F7", "STOP & SAVE"),
            ("F8", "PLAY"), ("F9", "EMERGENCY STOP"),
        ]):
            group = tk.Frame(hotkeys, bg=COLORS["panel_alt"])
            group.pack(side="left", padx=(12 if index == 0 else 18, 4), pady=8)
            tk.Label(
                group, text=key, bg="#283A55", fg=COLORS["text"],
                font=("Segoe UI Semibold", 9), padx=7, pady=3
            ).pack(side="left")
            tk.Label(
                group, text=action, bg=COLORS["panel_alt"],
                fg=COLORS["muted"], font=("Segoe UI Semibold", 8)
            ).pack(side="left", padx=(7, 0))

        body = tk.Frame(shell, bg=COLORS["bg"])
        body.pack(fill="both", expand=True)
        left = tk.Frame(body, bg=COLORS["bg"], width=330)
        left.pack(side="left", fill="y", padx=(0, 16))
        left.pack_propagate(False)
        right = tk.Frame(
            body, bg=COLORS["panel"],
            highlightbackground=COLORS["border"], highlightthickness=1
        )
        right.pack(side="left", fill="both", expand=True)

        self._build_capture_panel(left)
        self._build_playback_panel(left)
        self._build_session_panel(left)
        self._build_timeline_panel(right)

        footer = tk.Frame(shell, bg=COLORS["bg"])
        footer.pack(fill="x", pady=(12, 0))
        tk.Label(
            footer,
            text="F6 Record   ·   F7 Stop   ·   F8 Play   ·   F9 Emergency stop",
            bg=COLORS["bg"], fg=COLORS["muted"], font=("Segoe UI", 8)
        ).pack(side="left")
        tk.Label(
            footer,
            text="LOCAL FILES ONLY   •   NO CLOUD   •   NO ADMIN REQUIRED",
            bg=COLORS["bg"], fg="#60718B", font=("Segoe UI", 8, "bold")
        ).pack(side="right")

        self.root.bind_all("<Control-n>", lambda _event: self.new_recording())
        self.root.bind_all("<Control-o>", lambda _event: self.open_macro())
        self.root.bind_all("<Control-s>", lambda _event: self.save_macro())
        self.root.bind_all("<Delete>", lambda _event: self.delete_selected_events())

    def _card(self, parent: tk.Widget, heading: str, subtitle: str | None = None) -> tk.Frame:
        card = tk.Frame(
            parent, bg=COLORS["panel"],
            highlightbackground=COLORS["border"], highlightthickness=1
        )
        card.pack(fill="x", pady=(0, 13))
        title_area = tk.Frame(card, bg=COLORS["panel"])
        title_area.pack(fill="x", padx=15, pady=(13, 10))
        tk.Label(
            title_area, text=heading.upper(), bg=COLORS["panel"],
            fg=COLORS["text"], font=("Segoe UI Semibold", 10)
        ).pack(anchor="w")
        if subtitle:
            tk.Label(
                title_area, text=subtitle, bg=COLORS["panel"],
                fg=COLORS["muted"], font=("Segoe UI", 8)
            ).pack(anchor="w", pady=(3, 0))
        return card

    def _button(
        self, parent: tk.Widget, text: str, command: Any,
        background: str | None = None, foreground: str | None = None,
        hover: str | None = None
    ) -> tk.Button:
        base = background or COLORS["panel_alt"]
        foreground = foreground or COLORS["text"]
        hover = hover or COLORS["hover"]
        button = tk.Button(
            parent, text=text, command=command,
            bg=base, fg=foreground, activebackground=hover,
            activeforeground=foreground, disabledforeground="#65748C",
            relief="flat", bd=0, highlightthickness=1,
            highlightbackground=COLORS["border"],
            font=("Segoe UI Semibold", 9), cursor="hand2",
            padx=10, pady=9,
        )
        button.bind(
            "<Enter>",
            lambda _event: button.configure(bg=hover)
            if str(button["state"]) == "normal" else None
        )
        button.bind(
            "<Leave>",
            lambda _event: button.configure(bg=base)
            if str(button["state"]) == "normal" else None
        )
        return button

    def _build_capture_panel(self, parent: tk.Widget) -> None:
        card = self._card(parent, "01  /  Capture", "Choose what the recorder watches.")
        row = tk.Frame(card, bg=COLORS["panel"])
        row.pack(fill="x", padx=13, pady=(0, 8))
        self.record_button = self._button(
            row, "●   RECORD", self.start_recording,
            COLORS["green_bg"], COLORS["green"], "#20554A"
        )
        self.record_button.pack(side="left", fill="x", expand=True, padx=(0, 5))
        self.stop_record_button = self._button(
            row, "■   STOP", self.stop_recording,
            COLORS["red_bg"], COLORS["red"], "#63303E"
        )
        self.stop_record_button.pack(side="left", fill="x", expand=True, padx=(5, 0))
        self.pause_record_button = self._button(
            card, "Ⅱ   PAUSE RECORDING", self.toggle_record_pause
        )
        self.pause_record_button.pack(fill="x", padx=13, pady=(0, 10))

        options = tk.Frame(card, bg=COLORS["panel"])
        options.pack(fill="x", padx=15, pady=(0, 13))
        for name, label in [
            ("keyboard", "Keyboard"),
            ("clicks", "Mouse clicks"),
            ("movement", "Pointer movement"),
            ("scroll", "Mouse wheel"),
        ]:
            tk.Checkbutton(
                options, text=label, variable=self.capture_options[name],
                command=self._sync_capture_flags,
                bg=COLORS["panel"], fg=COLORS["muted"],
                activebackground=COLORS["panel"], activeforeground=COLORS["text"],
                selectcolor=COLORS["panel_alt"], highlightthickness=0, bd=0,
                font=("Segoe UI", 9),
            ).pack(anchor="w", pady=1)

    def _build_playback_panel(self, parent: tk.Widget) -> None:
        card = self._card(parent, "02  /  Playback", "Replay the sequence with its timing.")
        row = tk.Frame(card, bg=COLORS["panel"])
        row.pack(fill="x", padx=13, pady=(0, 8))
        self.play_button = self._button(
            row, "▶   PLAY", self.play_macro,
            COLORS["blue_bg"], COLORS["blue"], "#263F6B"
        )
        self.play_button.pack(side="left", fill="x", expand=True, padx=(0, 5))
        self.stop_play_button = self._button(
            row, "■   STOP", self.stop_playback,
            COLORS["red_bg"], COLORS["red"], "#63303E"
        )
        self.stop_play_button.pack(side="left", fill="x", expand=True, padx=(5, 0))
        self.pause_play_button = self._button(
            card, "Ⅱ   PAUSE PLAYBACK", self.toggle_play_pause
        )
        self.pause_play_button.pack(fill="x", padx=13, pady=(0, 10))

        settings = tk.Frame(card, bg=COLORS["panel"])
        settings.pack(fill="x", padx=15, pady=(0, 12))
        tk.Label(
            settings, text="Playback speed", bg=COLORS["panel"],
            fg=COLORS["muted"], font=("Segoe UI", 9)
        ).grid(row=0, column=0, sticky="w")
        tk.Spinbox(
            settings, from_=0.10, to=5.00, increment=0.10,
            textvariable=self.speed_text, width=7, justify="center",
            bg=COLORS["panel_alt"], fg=COLORS["text"],
            insertbackground=COLORS["text"], buttonbackground=COLORS["hover"],
            relief="flat", highlightthickness=1,
            highlightbackground=COLORS["border"],
            font=("Segoe UI Semibold", 9)
        ).grid(row=0, column=1, padx=(10, 4), sticky="w")
        tk.Label(
            settings, text="×", bg=COLORS["panel"],
            fg=COLORS["muted"], font=("Segoe UI", 10)
        ).grid(row=0, column=2, sticky="w")
        tk.Checkbutton(
            settings, text="Loop continuously", variable=self.loop_enabled,
            bg=COLORS["panel"], fg=COLORS["muted"],
            activebackground=COLORS["panel"], activeforeground=COLORS["text"],
            selectcolor=COLORS["panel_alt"], highlightthickness=0, bd=0,
            font=("Segoe UI", 9),
        ).grid(row=1, column=0, columnspan=3, sticky="w", pady=(7, 0))
        tk.Checkbutton(
            settings, text="Minimize during playback", variable=self.minimize_on_play,
            bg=COLORS["panel"], fg=COLORS["muted"],
            activebackground=COLORS["panel"], activeforeground=COLORS["text"],
            selectcolor=COLORS["panel_alt"], highlightthickness=0, bd=0,
            font=("Segoe UI", 9),
        ).grid(row=2, column=0, columnspan=3, sticky="w", pady=(3, 0))

    def _build_session_panel(self, parent: tk.Widget) -> None:
        card = self._card(parent, "03  /  Session", "Macros are stored locally on this PC.")
        metrics = tk.Frame(card, bg=COLORS["panel"])
        metrics.pack(fill="x", padx=15, pady=(0, 9))
        self._metric(metrics, "EVENTS", self.events_text, 0)
        self._metric(metrics, "DURATION", self.duration_text, 1)

        tk.Label(
            card, textvariable=self.file_text, bg=COLORS["panel"],
            fg=COLORS["muted"], font=("Segoe UI", 8),
            wraplength=286, justify="left"
        ).pack(fill="x", padx=15, pady=(0, 10))

        actions = tk.Frame(card, bg=COLORS["panel"])
        actions.pack(fill="x", padx=13, pady=(0, 8))
        self._button(actions, "＋  NEW", self.new_recording).pack(
            side="left", fill="x", expand=True, padx=(0, 4)
        )
        self._button(actions, "OPEN", self.open_macro).pack(
            side="left", fill="x", expand=True, padx=4
        )
        self._button(actions, "SAVE", self.save_macro).pack(
            side="left", fill="x", expand=True, padx=(4, 0)
        )
        self.recovery_button = self._button(
            card, "↻   RECOVER LAST SESSION", self.recover_last_session
        )
        self.recovery_button.pack(fill="x", padx=13, pady=(0, 13))
        if not self.recovery_path.exists():
            self.recovery_button.configure(state="disabled")

    def _metric(
        self, parent: tk.Widget, label: str,
        value: tk.StringVar, column: int
    ) -> None:
        box = tk.Frame(parent, bg=COLORS["panel_alt"], padx=10, pady=8)
        box.grid(
            row=0, column=column, sticky="ew",
            padx=(0, 6) if column == 0 else (6, 0)
        )
        parent.grid_columnconfigure(column, weight=1)
        tk.Label(
            box, text=label, bg=COLORS["panel_alt"],
            fg=COLORS["muted"], font=("Segoe UI Semibold", 7)
        ).pack(anchor="w")
        tk.Label(
            box, textvariable=value, bg=COLORS["panel_alt"],
            fg=COLORS["text"], font=("Segoe UI Semibold", 13)
        ).pack(anchor="w", pady=(2, 0))

    def _build_timeline_panel(self, parent: tk.Widget) -> None:
        header = tk.Frame(parent, bg=COLORS["panel"])
        header.pack(fill="x", padx=18, pady=(17, 10))
        title_group = tk.Frame(header, bg=COLORS["panel"])
        title_group.pack(side="left")
        tk.Label(
            title_group, text="EVENT TIMELINE", bg=COLORS["panel"],
            fg=COLORS["text"], font=("Segoe UI Semibold", 11)
        ).pack(anchor="w")
        tk.Label(
            title_group, text="Captured actions in chronological order",
            bg=COLORS["panel"], fg=COLORS["muted"], font=("Segoe UI", 8)
        ).pack(anchor="w", pady=(3, 0))
        self.entry_badge = tk.Label(
            header, text="0 ENTRIES", bg=COLORS["panel_alt"],
            fg=COLORS["green"], font=("Segoe UI Semibold", 8),
            padx=9, pady=5
        )
        self.entry_badge.pack(side="right")

        toolbar = tk.Frame(parent, bg=COLORS["panel"])
        toolbar.pack(fill="x", padx=14, pady=(0, 9))
        tk.Label(
            toolbar, text="FILTER", bg=COLORS["panel"],
            fg=COLORS["muted"], font=("Segoe UI Semibold", 8)
        ).pack(side="left", padx=(2, 8))
        search = tk.Entry(
            toolbar, textvariable=self.filter_text,
            bg=COLORS["panel_alt"], fg=COLORS["text"],
            insertbackground=COLORS["text"], relief="flat",
            highlightthickness=1, highlightbackground=COLORS["border"],
            font=("Segoe UI", 9)
        )
        search.pack(side="left", fill="x", expand=True, ipady=6)
        self.filter_text.trace_add("write", lambda *_args: self._refresh_timeline(force=True))

        tree_wrap = tk.Frame(parent, bg=COLORS["panel"])
        tree_wrap.pack(fill="both", expand=True, padx=13, pady=(0, 10))
        self.timeline = ttk.Treeview(
            tree_wrap,
            columns=("number", "timestamp", "action", "details"),
            show="headings",
            selectmode="extended",
        )
        for column, label in [
            ("number", "#"), ("timestamp", "TIME"),
            ("action", "ACTION"), ("details", "DETAILS")
        ]:
            self.timeline.heading(column, text=label)
        self.timeline.column("number", width=58, minwidth=48, stretch=False, anchor="center")
        self.timeline.column("timestamp", width=120, minwidth=110, stretch=False)
        self.timeline.column("action", width=145, minwidth=120, stretch=False)
        self.timeline.column("details", width=370, minwidth=160, stretch=True)

        scrollbar = ttk.Scrollbar(tree_wrap, orient="vertical", command=self.timeline.yview)
        self.timeline.configure(yscrollcommand=scrollbar.set)
        self.timeline.pack(side="left", fill="both", expand=True)
        scrollbar.pack(side="right", fill="y")

        self.timeline.tag_configure("key", foreground="#B7CAFF")
        self.timeline.tag_configure("move", foreground="#8D9DB8")
        self.timeline.tag_configure("click", foreground="#A6E8D0")
        self.timeline.tag_configure("scroll", foreground="#F2CD83")

        bottom = tk.Frame(parent, bg=COLORS["panel"])
        bottom.pack(fill="x", padx=15, pady=(0, 14))
        self._button(bottom, "DELETE SELECTED", self.delete_selected_events).pack(side="left")
        self._button(
            bottom, "CLEAR ALL", self.clear_events,
            COLORS["red_bg"], COLORS["red"], "#63303E"
        ).pack(side="left", padx=(8, 0))
        tk.Label(
            bottom, text="Select rows and press Delete",
            bg=COLORS["panel"], fg=COLORS["muted"], font=("Segoe UI", 8)
        ).pack(side="right", padx=4)

    # ------------------------------------------------------------------
    # Global input capture
    # ------------------------------------------------------------------

    def _start_input_listeners(self) -> None:
        try:
            self.keyboard_listener = keyboard.Listener(
                on_press=self._on_key_press,
                on_release=self._on_key_release,
            )
            self.mouse_listener = mouse.Listener(
                on_move=self._on_mouse_move,
                on_click=self._on_mouse_click,
                on_scroll=self._on_mouse_scroll,
            )
            self.hotkey_listener = keyboard.GlobalHotKeys({
                "<f6>": lambda: self.command_queue.put(("record", None)),
                "<f7>": lambda: self.command_queue.put(("stop_record", None)),
                "<f8>": lambda: self.command_queue.put(("play", None)),
                "<f9>": lambda: self.command_queue.put(("stop_play", None)),
            })
            self.keyboard_listener.start()
            self.mouse_listener.start()
            self.hotkey_listener.start()
        except Exception as exc:
            for listener in (self.keyboard_listener, self.mouse_listener, self.hotkey_listener):
                self._stop_listener(listener)
            self.keyboard_listener = None
            self.mouse_listener = None
            self.hotkey_listener = None
            self._set_status("INPUT HOOK ERROR", COLORS["red"])
            messagebox.showerror(
                "Input listener error",
                "The global input listeners could not start.\n\n"
                f"{exc}\n\nClose other macro tools and try again."
            )

    @staticmethod
    def _stop_listener(listener: Any | None) -> None:
        """Stop and join a partially or fully started global input listener."""
        if listener is None:
            return

        try:
            listener.stop()
        except Exception:
            pass

        try:
            if listener.is_alive():
                listener.join(timeout=0.5)
        except Exception:
            pass

    @staticmethod
    def _is_reserved_hotkey(key: Any) -> bool:
        return getattr(key, "name", None) in {"f6", "f7", "f8", "f9"}

    @staticmethod
    def _serialize_key(key: Any) -> dict[str, Any] | None:
        virtual_key = getattr(key, "vk", None)
        if virtual_key is not None:
            return {"vk": int(virtual_key)}
        character = getattr(key, "char", None)
        if character and str(character).isprintable():
            return {"char": str(character)}
        name = getattr(key, "name", None)
        if name:
            return {"name": str(name)}
        return None

    def _on_key_press(self, key: Any, injected: bool = False) -> None:
        if injected or self._is_reserved_hotkey(key):
            return
        if not self.capture_flags["keyboard"] or self._is_app_foreground():
            return

        key_data = self._serialize_key(key)
        if key_data is None:
            return
        key_id = json.dumps(key_data, sort_keys=True)

        with self.events_lock:
            if self.record_state != "recording" or key_id in self.held_record_keys:
                return
            self.held_record_keys[key_id] = key_data
            self._append_event_locked({"type": "key_down", "key": key_data})

    def _on_key_release(self, key: Any, injected: bool = False) -> None:
        if injected or self._is_reserved_hotkey(key):
            return
        key_data = self._serialize_key(key)
        if key_data is None:
            return
        key_id = json.dumps(key_data, sort_keys=True)

        with self.events_lock:
            if key_id not in self.held_record_keys:
                return
            self.held_record_keys.pop(key_id, None)
            self._append_event_locked(
                {"type": "key_up", "key": key_data},
                allow_paused=True,
            )

    def _on_mouse_move(self, x: int, y: int, injected: bool = False) -> None:
        if injected or not self.capture_flags["movement"] or self._point_inside_app(x, y):
            return
        if self.record_state != "recording":
            return

        now = time.perf_counter()
        position = (int(x), int(y))
        previous = self.last_mouse_position
        if now - self.last_mouse_event_at < 0.020:
            return

        self.last_mouse_position = position
        self.last_mouse_event_at = now
        self._append_event({"type": "mouse_move", "x": position[0], "y": position[1]})

    def _on_mouse_click(
        self, x: int, y: int, button: Any,
        pressed: bool, injected: bool = False
    ) -> None:
        if injected:
            return
        button_name = str(getattr(button, "name", "")).lower()
        if button_name not in {"left", "right", "middle", "x1", "x2"}:
            return

        with self.events_lock:
            if pressed:
                if not self.capture_flags["clicks"] or self.record_state != "recording":
                    return
                if self._point_inside_app(x, y):
                    return
                self.held_record_buttons[button_name] = (int(x), int(y))
                self._append_event_locked({
                    "type": "mouse_click", "button": button_name,
                    "pressed": True, "x": int(x), "y": int(y),
                })
            elif button_name in self.held_record_buttons:
                self.held_record_buttons.pop(button_name, None)
                self._append_event_locked({
                    "type": "mouse_click", "button": button_name,
                    "pressed": False, "x": int(x), "y": int(y),
                }, allow_paused=True)

    def _on_mouse_scroll(
        self, x: int, y: int, dx: int, dy: int, injected: bool = False
    ) -> None:
        if injected or not self.capture_flags["scroll"] or self._point_inside_app(x, y):
            return
        self._append_event({
            "type": "mouse_scroll", "dx": int(dx), "dy": int(dy),
            "x": int(x), "y": int(y),
        })

    def _is_app_foreground(self) -> bool:
        if platform.system() != "Windows":
            return False
        try:
            if self.user32 is None:
                return False
            foreground = self.user32.GetForegroundWindow()
            process_id = wintypes.DWORD()
            self.user32.GetWindowThreadProcessId(foreground, ctypes.byref(process_id))
            return process_id.value == os.getpid()
        except Exception:
            return False

    def _initialize_native_window_hooks(self) -> None:
        """Cache native handles so input callbacks never call Tk from worker threads."""
        if platform.system() != "Windows":
            return

        try:
            self.user32 = ctypes.WinDLL("user32", use_last_error=True)
            self.user32.WindowFromPoint.argtypes = [wintypes.POINT]
            self.user32.WindowFromPoint.restype = wintypes.HWND
            self.user32.GetAncestor.argtypes = [wintypes.HWND, wintypes.UINT]
            self.user32.GetAncestor.restype = wintypes.HWND
            self.user32.GetForegroundWindow.restype = wintypes.HWND
            self.user32.GetWindowThreadProcessId.argtypes = [
                wintypes.HWND, ctypes.POINTER(wintypes.DWORD)
            ]
            self.user32.GetWindowThreadProcessId.restype = wintypes.DWORD

            client_handle = wintypes.HWND(self.root.winfo_id())
            root_handle = self.user32.GetAncestor(client_handle, 2)
            self.main_window_handle = int(root_handle or client_handle)
        except Exception:
            self.user32 = None
            self.main_window_handle = 0

    def _point_inside_app(self, x: int, y: int) -> bool:
        """Use Win32 hit testing without touching Tkinter from pynput threads."""
        if self.user32 is None or not self.main_window_handle:
            return False

        try:
            point = wintypes.POINT(int(x), int(y))
            child_handle = self.user32.WindowFromPoint(point)
            if not child_handle:
                return False

            root_handle = self.user32.GetAncestor(child_handle, 2)
            return int(root_handle or child_handle) == self.main_window_handle
        except Exception:
            return False

    # ------------------------------------------------------------------
    # Recording controls
    # ------------------------------------------------------------------

    def _sync_capture_flags(self) -> None:
        self.capture_flags = {
            name: variable.get() for name, variable in self.capture_options.items()
        }

    def _append_event_locked(
        self, payload: dict[str, Any], allow_paused: bool = False
    ) -> None:
        if self.record_state == "recording":
            elapsed = (
                time.perf_counter() - self.record_started_at - self.record_paused_total
            ) * 1000
        elif allow_paused and self.record_state == "paused":
            elapsed = (
                self.record_paused_at - self.record_started_at - self.record_paused_total
            ) * 1000
        else:
            return

        if len(self.events) >= MAX_EVENTS:
            if not self.event_limit_notified:
                self.event_limit_notified = True
                self.command_queue.put(("event_limit", None))
            return

        self.events.append({"t": round(max(0.0, elapsed), 2), **payload})

    def _append_event(self, payload: dict[str, Any]) -> None:
        with self.events_lock:
            self._append_event_locked(payload)

    def start_recording(self) -> None:
        if self.record_state != "idle":
            return
        if self.play_state != "idle":
            self.stop_playback()
            messagebox.showinfo(
                "Playback stopping",
                "Playback is stopping. Press Record again after the status returns to READY."
            )
            return
        if self.events and not messagebox.askyesno(
            "Start a new recording",
            "Starting a recording clears the current timeline. Save the current macro first if you need it.\n\nContinue?"
        ):
            return

        with self.events_lock:
            self.events.clear()
            self.event_limit_notified = False
            self.held_record_keys.clear()
            self.held_record_buttons.clear()
            self.record_started_at = time.perf_counter()
            self.record_paused_at = 0.0
            self.record_paused_total = 0.0
            self.last_mouse_position = None
            self.last_mouse_event_at = 0.0
            self.record_state = "recording"

        self.file_path = None
        self.file_text.set("New recording · not saved yet")
        self._clear_timeline()
        self._set_status("●  RECORDING", COLORS["green"])
        self._update_controls()
        self._update_stats()

    def toggle_record_pause(self) -> None:
        if self.record_state == "recording":
            self.record_state = "paused"
            self.record_paused_at = time.perf_counter()
            self._set_status("Ⅱ  RECORDING PAUSED", COLORS["yellow"])
        elif self.record_state == "paused":
            self.record_paused_total += time.perf_counter() - self.record_paused_at
            self.record_paused_at = 0.0
            self.record_state = "recording"
            self._set_status("●  RECORDING", COLORS["green"])
        else:
            return
        self._update_controls()

    def stop_recording(self) -> None:
        if self.record_state == "idle":
            return

        with self.events_lock:
            if self.record_state == "paused":
                self.record_paused_total += time.perf_counter() - self.record_paused_at
                self.record_paused_at = 0.0

            # Synthesize matching release events before switching recording off.
            self.record_state = "recording"
            for key_data in self.held_record_keys.values():
                self._append_event_locked({"type": "key_up", "key": key_data})
            for button_name, position in self.held_record_buttons.items():
                self._append_event_locked({
                    "type": "mouse_click", "button": button_name,
                    "pressed": False, "x": position[0], "y": position[1],
                })

            self.held_record_keys.clear()
            self.held_record_buttons.clear()
            self.record_state = "idle"

        self._set_status("READY", COLORS["green"])
        self._update_controls()
        self._update_stats()
        self._save_recovery()
        if self.events:
            self._set_status("RECOVERY COPY SAVED", COLORS["green"])
            self.recovery_button.configure(state="normal")

    def new_recording(self) -> None:
        if self.record_state != "idle" or self.play_state != "idle":
            messagebox.showwarning(
                "Session active", "Stop recording or playback before creating a new macro."
            )
            return
        if self.events and not messagebox.askyesno(
            "New recording", "Discard the current timeline and start a fresh macro?"
        ):
            return

        with self.events_lock:
            self.events.clear()
        self.file_path = None
        self.file_text.set("New recording")
        self._clear_timeline()
        self._set_status("READY", COLORS["green"])
        self._update_stats()

    # ------------------------------------------------------------------
    # Playback
    # ------------------------------------------------------------------

    def _get_speed(self) -> float:
        try:
            speed = float(self.speed_text.get())
        except (TypeError, ValueError) as exc:
            raise ValueError("Enter a valid playback speed.") from exc
        if not math.isfinite(speed) or not 0.1 <= speed <= 5.0:
            raise ValueError("Playback speed must be between 0.10× and 5.00×.")
        return speed

    def play_macro(self) -> None:
        if self.record_state != "idle":
            messagebox.showwarning("Recording active", "Stop recording before playback.")
            return
        if self.play_state != "idle":
            return

        with self.events_lock:
            events = list(self.events)
        if not events:
            messagebox.showinfo("Nothing to play", "Record or open a macro before pressing Play.")
            return

        try:
            speed = self._get_speed()
        except ValueError as exc:
            messagebox.showerror("Invalid playback speed", str(exc))
            return

        if not self.playback_confirmed:
            confirmed = messagebox.askyesno(
                "Before playback",
                "This macro sends keyboard and mouse input to Windows globally.\n\n"
                "It can click, type and move the pointer in other applications.\n"
                "Save your work and test with a short recording first.\n\n"
                "Start playback?"
            )
            if not confirmed:
                return
            self.playback_confirmed = True

        self.play_stop.clear()
        self.play_pause.clear()
        self.play_state = "playing"
        self.play_thread = threading.Thread(
            target=self._play_worker,
            args=(events, speed, self.loop_enabled.get()),
            daemon=True,
            name="PotatoMacroPlayback",
        )
        self.play_thread.start()
        self._set_status("▶  PLAYING", COLORS["blue"])
        self._update_controls()

        if self.minimize_on_play.get():
            self.root.after(200, self.root.iconify)

    def _play_worker(
        self, events: list[dict[str, Any]], speed: float, loop: bool
    ) -> None:
        key_controller = keyboard.Controller()
        mouse_controller = mouse.Controller()
        held_keys: dict[str, Any] = {}
        held_buttons: dict[str, Any] = {}

        try:
            while not self.play_stop.is_set():
                previous_time = 0.0
                for event in events:
                    target_time = float(event["t"])
                    delay = max(0.0, (target_time - previous_time) / 1000 / speed)
                    if not self._wait_for_playback(delay):
                        return
                    if self.play_stop.is_set():
                        return
                    self._execute_event(
                        event, key_controller, mouse_controller,
                        held_keys, held_buttons
                    )
                    previous_time = target_time
                if not loop:
                    break
        except Exception as exc:
            self.command_queue.put(("playback_error", str(exc)))
        finally:
            for key in list(held_keys.values()):
                try:
                    key_controller.release(key)
                except Exception:
                    pass
            for button in list(held_buttons.values()):
                try:
                    mouse_controller.release(button)
                except Exception:
                    pass
            self.command_queue.put(("playback_finished", None))

    def _wait_for_playback(self, delay: float) -> bool:
        deadline = time.perf_counter() + delay
        while not self.play_stop.is_set():
            if self.play_pause.is_set():
                paused_at = time.perf_counter()
                while self.play_pause.is_set() and not self.play_stop.wait(0.025):
                    pass
                deadline += time.perf_counter() - paused_at
                continue

            remaining = deadline - time.perf_counter()
            if remaining <= 0:
                return True
            self.play_stop.wait(min(remaining, 0.025))
        return False

    @staticmethod
    def _resolve_key(key_data: dict[str, Any]) -> Any:
        if "char" in key_data:
            return keyboard.KeyCode.from_char(str(key_data["char"]))
        if "vk" in key_data:
            return keyboard.KeyCode.from_vk(int(key_data["vk"]))
        if "name" in key_data:
            name = str(key_data["name"])
            key = getattr(keyboard.Key, name, None)
            if key is None:
                raise ValueError(f"Unsupported key: {name}")
            return key
        raise ValueError("Macro contains an invalid key event.")

    @staticmethod
    def _resolve_button(button_name: str) -> Any:
        button = getattr(mouse.Button, button_name, None)
        if button is None:
            raise ValueError(f"Unsupported mouse button: {button_name}")
        return button

    def _execute_event(
        self, event: dict[str, Any],
        key_controller: Any, mouse_controller: Any,
        held_keys: dict[str, Any], held_buttons: dict[str, Any]
    ) -> None:
        event_type = event["type"]

        if event_type in {"key_down", "key_up"}:
            key_data = event["key"]
            key_id = json.dumps(key_data, sort_keys=True)
            key = held_keys.get(key_id) or self._resolve_key(key_data)
            if event_type == "key_down":
                key_controller.press(key)
                held_keys[key_id] = key
            else:
                key_controller.release(key)
                held_keys.pop(key_id, None)

        elif event_type == "mouse_move":
            mouse_controller.position = (event["x"], event["y"])

        elif event_type == "mouse_click":
            button_name = event["button"]
            button = self._resolve_button(button_name)
            if event["pressed"]:
                mouse_controller.position = (event["x"], event["y"])
                mouse_controller.press(button)
                held_buttons[button_name] = button
            else:
                mouse_controller.release(button)
                held_buttons.pop(button_name, None)

        elif event_type == "mouse_scroll":
            mouse_controller.position = (event["x"], event["y"])
            mouse_controller.scroll(event["dx"], event["dy"])

    def toggle_play_pause(self) -> None:
        if self.play_state == "playing":
            self.play_pause.set()
            self.play_state = "paused"
            self._set_status("Ⅱ  PLAYBACK PAUSED", COLORS["yellow"])
        elif self.play_state == "paused":
            self.play_pause.clear()
            self.play_state = "playing"
            self._set_status("▶  PLAYING", COLORS["blue"])
        else:
            return
        self._update_controls()

    def stop_playback(self) -> None:
        if self.play_state == "idle":
            return
        self.play_stop.set()
        self.play_pause.clear()
        self.play_state = "stopping"
        self._set_status("STOPPING…", COLORS["red"])
        self._update_controls()

    # ------------------------------------------------------------------
    # Macro files and recovery
    # ------------------------------------------------------------------

    def _macro_payload(self) -> dict[str, Any]:
        with self.events_lock:
            events = list(self.events)
        duration = max((float(item["t"]) for item in events), default=0.0)
        return {
            "format": FORMAT_NAME,
            "version": FORMAT_VERSION,
            "app_version": APP_VERSION,
            "created_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "duration_ms": round(duration, 2),
            "event_count": len(events),
            "events": events,
        }

    def save_macro(self) -> None:
        if self.record_state != "idle" or self.play_state != "idle":
            messagebox.showwarning("Session active", "Stop recording or playback before saving.")
            return
        if self.file_path is None:
            self.save_macro_as()
            return
        self._write_macro(self.file_path)

    def save_macro_as(self) -> None:
        if self.record_state != "idle" or self.play_state != "idle":
            messagebox.showwarning("Session active", "Stop recording or playback before saving.")
            return
        selected = filedialog.asksaveasfilename(
            title="Save macro",
            defaultextension=FILE_EXTENSION,
            filetypes=[
                ("Potato Macro", f"*{FILE_EXTENSION}"),
                ("JSON files", "*.json"),
                ("All files", "*.*"),
            ],
            initialfile="MyMacro.pmacro",
        )
        if selected:
            self._write_macro(Path(selected))

    def _write_macro(self, target: Path) -> None:
        try:
            target.parent.mkdir(parents=True, exist_ok=True)
            temporary = target.with_suffix(target.suffix + ".tmp")
            temporary.write_text(
                json.dumps(self._macro_payload(), indent=2, ensure_ascii=False),
                encoding="utf-8",
            )
            temporary.replace(target)
            self.file_path = target
            self.file_text.set(str(target))
            self._set_status("MACRO SAVED", COLORS["green"])
        except Exception as exc:
            messagebox.showerror("Save failed", f"Could not save the macro:\n\n{exc}")

    def open_macro(self) -> None:
        if self.record_state != "idle" or self.play_state != "idle":
            messagebox.showwarning("Session active", "Stop recording or playback before opening a macro.")
            return
        selected = filedialog.askopenfilename(
            title="Open macro",
            filetypes=[
                ("Potato Macro", f"*{FILE_EXTENSION}"),
                ("JSON files", "*.json"),
                ("All files", "*.*"),
            ],
        )
        if selected:
            if self.events and not messagebox.askyesno(
                "Replace current macro",
                "Opening a macro replaces the current timeline. Continue?"
            ):
                return
            self._load_macro(Path(selected))

    def _load_macro(self, target: Path) -> None:
        try:
            payload = json.loads(target.read_text(encoding="utf-8"))
            events = validate_macro(payload)
            with self.events_lock:
                self.events = events
            self.file_path = target
            self.file_text.set(str(target))
            self._refresh_timeline(force=True)
            self._update_stats()
            self._set_status("MACRO LOADED", COLORS["green"])
        except Exception as exc:
            messagebox.showerror("Open failed", f"Could not open this macro:\n\n{exc}")

    def _save_recovery(self) -> None:
        try:
            temporary = self.recovery_path.with_suffix(".tmp")
            temporary.write_text(
                json.dumps(self._macro_payload(), indent=2, ensure_ascii=False),
                encoding="utf-8",
            )
            temporary.replace(self.recovery_path)
        except Exception:
            pass

    def _offer_recovery(self) -> None:
        if self.recovery_path.exists():
            self.recovery_button.configure(state="normal")
            self._set_status("RECOVERY AVAILABLE", COLORS["yellow"])

    def recover_last_session(self) -> None:
        if self.record_state != "idle" or self.play_state != "idle":
            return
        if not messagebox.askyesno(
            "Recover last session",
            "Load the last automatically saved recording? This replaces the current timeline."
        ):
            return
        self._load_macro(self.recovery_path)

    # ------------------------------------------------------------------
    # Timeline editing and UI updates
    # ------------------------------------------------------------------

    def _refresh_timeline(self, force: bool = False) -> None:
        filter_value = self.filter_text.get().strip().casefold()

        with self.events_lock:
            total_events = len(self.events)
            if filter_value and not force and total_events == self.rendered_count:
                return

            start = max(0, total_events - VISIBLE_EVENTS)

            if force or filter_value:
                snapshot = list(enumerate(self.events[start:total_events], start))
            elif total_events > self.rendered_count:
                snapshot = list(enumerate(
                    self.events[self.rendered_count:total_events],
                    self.rendered_count,
                ))
            else:
                snapshot = []

        if force or filter_value:
            for row in self.timeline.get_children():
                self.timeline.delete(row)

            for index, event in snapshot:
                action, details, tag = event_description(event)
                if filter_value and filter_value not in (action + " " + details).casefold():
                    continue
                self._insert_timeline_row(index, event, action, details, tag)

            self.rendered_count = total_events
        elif total_events > self.rendered_count:
            for index, event in snapshot:
                self._insert_timeline_row(index, event)

            rows = self.timeline.get_children()
            excess = len(rows) - VISIBLE_EVENTS
            if excess > 0:
                self.timeline.delete(*rows[:excess])

            self.rendered_count = total_events
        elif total_events < self.rendered_count:
            self._refresh_timeline(force=True)
            return
        else:
            return

        self.entry_badge.configure(text=f"{total_events:,} ENTRIES")
        rows = self.timeline.get_children()
        if rows:
            self.timeline.see(rows[-1])

    def _insert_timeline_row(
        self, index: int, event: dict[str, Any],
        action: str | None = None, details: str | None = None,
        tag: str | None = None,
    ) -> None:
        if action is None or details is None or tag is None:
            action, details, tag = event_description(event)

        self.timeline.insert(
            "", "end", iid=f"event_{index}",
            values=(
                f"{index + 1:,}", format_time(float(event["t"])),
                action, details,
            ),
            tags=(tag,),
        )

    def _clear_timeline(self) -> None:
        for row in self.timeline.get_children():
            self.timeline.delete(row)
        self.rendered_count = 0
        self.entry_badge.configure(text="0 ENTRIES")

    def delete_selected_events(self) -> None:
        selected = self.timeline.selection()
        indexes = sorted(
            (
                int(row_id.split("_", 1)[1])
                for row_id in selected
                if row_id.startswith("event_")
            ),
            reverse=True,
        )
        if not indexes:
            return

        with self.events_lock:
            for index in indexes:
                if 0 <= index < len(self.events):
                    self.events.pop(index)
        self._refresh_timeline(force=True)
        self._update_stats()
        self._save_recovery()

    def clear_events(self) -> None:
        if not self.events:
            return
        if not messagebox.askyesno("Clear timeline", "Delete every event in this macro?"):
            return
        with self.events_lock:
            self.events.clear()
        self.file_path = None
        self.file_text.set("New recording")
        self._clear_timeline()
        self._update_stats()

    def _poll_commands(self) -> None:
        try:
            while True:
                command, payload = self.command_queue.get_nowait()
                if command == "record":
                    self.start_recording()
                elif command == "stop_record":
                    self.stop_recording()
                elif command == "play":
                    self.play_macro()
                elif command == "stop_play":
                    self.stop_playback()
                elif command == "event_limit":
                    self.stop_recording()
                    messagebox.showwarning(
                        "Recording limit reached",
                        f"The session reached {MAX_EVENTS:,} events and was stopped."
                    )
                elif command == "playback_finished":
                    self.play_state = "idle"
                    self._set_status("READY", COLORS["green"])
                    self._update_controls()
                    self.root.deiconify()
                    self.root.lift()
                elif command == "playback_error":
                    self.play_state = "idle"
                    self._set_status("PLAYBACK ERROR", COLORS["red"])
                    self._update_controls()
                    self.root.deiconify()
                    messagebox.showerror("Playback error", str(payload))
        except queue.Empty:
            pass

        self._refresh_timeline()
        self.root.after(120, self._poll_commands)

    def _update_stats(self) -> None:
        with self.events_lock:
            total = len(self.events)
            duration = float(self.events[-1]["t"]) if self.events else 0.0
        self.events_text.set(f"{total:,}")
        self.duration_text.set(format_time(duration))
        self.root.after(250, self._update_stats)

    def _update_record_clock(self) -> None:
        if self.record_state == "recording":
            elapsed = (
                time.perf_counter() - self.record_started_at - self.record_paused_total
            ) * 1000
            self.duration_text.set(format_time(elapsed))
        self.root.after(300, self._update_record_clock)

    def _set_status(self, text: str, color: str) -> None:
        self.status_text.set(text)
        self.status_label.configure(fg=color)
        self.status_dot.configure(fg=color)

    def _update_controls(self) -> None:
        self.record_button.configure(
            state="disabled" if self.record_state == "recording" else "normal"
        )
        self.stop_record_button.configure(
            state="normal" if self.record_state in {"recording", "paused"} else "disabled"
        )
        self.pause_record_button.configure(
            state="normal" if self.record_state in {"recording", "paused"} else "disabled",
            text="▶   RESUME RECORDING" if self.record_state == "paused" else "Ⅱ   PAUSE RECORDING",
        )
        self.play_button.configure(state="normal" if self.play_state == "idle" else "disabled")
        self.stop_play_button.configure(state="normal" if self.play_state != "idle" else "disabled")
        self.pause_play_button.configure(
            state="normal" if self.play_state in {"playing", "paused"} else "disabled",
            text="▶   RESUME PLAYBACK" if self.play_state == "paused" else "Ⅱ   PAUSE PLAYBACK",
        )

    # ------------------------------------------------------------------
    # Help and shutdown
    # ------------------------------------------------------------------

    def show_shortcuts(self) -> None:
        messagebox.showinfo(
            "Keyboard shortcuts",
            "F6    Start recording\n"
            "F7    Stop recording\n"
            "F8    Play current macro\n"
            "F9    Emergency stop playback\n\n"
            "Ctrl+N    New recording\n"
            "Ctrl+O    Open macro\n"
            "Ctrl+S    Save macro\n"
            "Delete    Delete selected timeline events"
        )

    def show_about(self) -> None:
        messagebox.showinfo(
            f"About {APP_NAME}",
            f"{APP_NAME} {APP_VERSION}\n\n"
            "A standalone Windows desktop macro recorder.\n"
            "Built with Python, Tkinter and pynput.\n"
            "Macro files are local JSON-based .pmacro files."
        )

    def close(self) -> None:
        if self.record_state != "idle":
            self.stop_recording()
        if self.play_state != "idle":
            self.play_stop.set()
            self.play_pause.clear()
            if self.play_thread and self.play_thread.is_alive():
                self.play_thread.join(timeout=0.75)
        for listener in (self.keyboard_listener, self.mouse_listener, self.hotkey_listener):
            self._stop_listener(listener)
        self.root.destroy()


def set_windows_dpi_awareness() -> None:
    """Keep screen coordinates consistent on scaled Windows displays."""
    if platform.system() != "Windows":
        return
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(2)
    except Exception:
        try:
            ctypes.windll.user32.SetProcessDPIAware()
        except Exception:
            pass


def main() -> None:
    if platform.system() != "Windows":
        raise SystemExit("Potato Macro Studio is currently packaged for Windows 10/11.")
    set_windows_dpi_awareness()
    root = tk.Tk()
    MacroRecorderApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
