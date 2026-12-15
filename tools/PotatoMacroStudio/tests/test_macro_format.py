from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from PotatoMacroRecorder import MacroRecorderApp, validate_macro


def make_macro(events: list[dict]) -> dict:
    return {
        "format": "potato-macro",
        "version": 1,
        "events": events,
    }


class MacroValidationTests(unittest.TestCase):
    def test_accepts_keyboard_and_mouse_events(self) -> None:
        events = [
            {"t": 0, "type": "key_down", "key": {"char": "a"}},
            {"t": 12, "type": "key_up", "key": {"char": "a"}},
            {"t": 20, "type": "mouse_move", "x": 120, "y": 240},
            {
                "t": 24,
                "type": "mouse_click",
                "button": "left",
                "pressed": True,
                "x": 120,
                "y": 240,
            },
            {
                "t": 50,
                "type": "mouse_click",
                "button": "left",
                "pressed": False,
                "x": 120,
                "y": 240,
            },
        ]

        self.assertEqual(validate_macro(make_macro(events)), events)

    def test_rejects_unknown_format(self) -> None:
        with self.assertRaises(ValueError):
            validate_macro({"format": "other", "version": 1, "events": []})

    def test_rejects_unsupported_version(self) -> None:
        with self.assertRaises(ValueError):
            validate_macro({"format": "potato-macro", "version": 99, "events": []})

    def test_rejects_out_of_order_timestamps(self) -> None:
        events = [
            {"t": 100, "type": "mouse_move", "x": 1, "y": 1},
            {"t": 99, "type": "mouse_move", "x": 2, "y": 2},
        ]
        with self.assertRaises(ValueError):
            validate_macro(make_macro(events))

    def test_rejects_unknown_event_types(self) -> None:
        with self.assertRaises(ValueError):
            validate_macro(make_macro([{"t": 0, "type": "run_command"}]))

    def test_rejects_invalid_mouse_buttons(self) -> None:
        event = {
            "t": 0,
            "type": "mouse_click",
            "button": "launch",
            "pressed": True,
            "x": 0,
            "y": 0,
        }
        with self.assertRaises(ValueError):
            validate_macro(make_macro([event]))

    def test_rejects_non_boolean_mouse_state(self) -> None:
        event = {
            "t": 0,
            "type": "mouse_click",
            "button": "left",
            "pressed": "true",
            "x": 0,
            "y": 0,
        }
        with self.assertRaises(ValueError):
            validate_macro(make_macro([event]))

    def test_clamps_extreme_scroll_values(self) -> None:
        event = {"t": 0, "type": "mouse_scroll", "dx": 999, "dy": -999, "x": 0, "y": 0}
        result = validate_macro(make_macro([event]))
        self.assertEqual(result[0]["dx"], 100)
        self.assertEqual(result[0]["dy"], -100)


    def test_listener_cleanup_stops_and_joins_a_running_listener(self) -> None:
        class FakeListener:
            def __init__(self) -> None:
                self.stopped = False
                self.joined = False
                self.timeout: float | None = None

            def stop(self) -> None:
                self.stopped = True

            def is_alive(self) -> bool:
                return not self.joined

            def join(self, timeout: float) -> None:
                self.joined = True
                self.timeout = timeout

        listener = FakeListener()
        MacroRecorderApp._stop_listener(listener)

        self.assertTrue(listener.stopped)
        self.assertTrue(listener.joined)
        self.assertEqual(listener.timeout, 0.5)

    def test_listener_cleanup_joins_even_when_stop_raises(self) -> None:
        class BrokenListener:
            def __init__(self) -> None:
                self.joined = False

            def stop(self) -> None:
                raise RuntimeError("listener already stopped")

            def is_alive(self) -> bool:
                return True

            def join(self, timeout: float) -> None:
                self.joined = True

        listener = BrokenListener()
        MacroRecorderApp._stop_listener(listener)
        self.assertTrue(listener.joined)

    def test_listener_cleanup_accepts_missing_listener(self) -> None:
        MacroRecorderApp._stop_listener(None)



if __name__ == "__main__":
    unittest.main()
