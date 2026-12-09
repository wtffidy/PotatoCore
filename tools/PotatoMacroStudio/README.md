# Potato Macro Studio

Potato Macro Studio is a standalone Windows desktop macro recorder stored in this repository as an independent utility.

It is not part of PotatoCraft, is not loaded by Minecraft, and is not included in the Gradle build or PotatoCraft installer.

## Features

- Global keyboard and mouse capture.
- Separate capture switches for keyboard, clicks, pointer movement and wheel scrolling.
- Record, pause, resume and stop.
- Playback pause/resume, emergency stop, speed adjustment and continuous looping.
- Searchable event timeline with multi-select deletion.
- Open and save readable JSON-based .pmacro files.
- Automatic recovery copy after stopping a recording.
- Optional window minimization during playback.
- Global shortcuts: F6 record, F7 stop, F8 play, F9 emergency stop.
- Dark desktop interface built with Tkinter; no web browser or account required.

## Requirements

- Windows 10 or Windows 11.
- Python 3.10 or newer.
- Internet access on first launch to install pynput.

## Run from source

1. Install Python 3.10+ from python.org. Enable the Python launcher or Add Python to PATH.
2. Open this folder.
3. Double-click START.bat.

The launcher creates a private .venv inside this utility folder, installs the pinned dependency, and starts the GUI. It does not install packages globally.

## Build a standalone EXE

Double-click BUILD_EXE.bat. It installs PyInstaller into the same private environment and creates:

    dist\PotatoMacroStudio.exe

The executable is built locally. No binary is downloaded from this repository.

## Controls

| Shortcut | Action |
| --- | --- |
| F6 | Start recording |
| F7 | Stop recording and save a recovery copy |
| F8 | Play the current macro |
| F9 | Emergency stop playback |
| Ctrl+N | New recording |
| Ctrl+O | Open macro |
| Ctrl+S | Save macro |
| Delete | Delete selected timeline events |

The GUI also exposes pause/resume, playback speed, continuous looping, capture filters, event search and editing.

## Files and recovery

Macro files use the .pmacro extension and contain validated JSON data.

Automatic recovery is stored in:

    %LOCALAPPDATA%\PotatoMacroStudio\recovery.pmacro

The recovery copy is only loaded when you explicitly choose Recover Last Session.

## Safety and limitations

Playback sends keyboard and mouse input to the active desktop. A macro can type, click controls, move the pointer or trigger actions in another application. The first playback asks for confirmation. Test with a short macro in a harmless window before using it elsewhere.

The recorder excludes its own window from mouse capture and ignores keyboard input while its window is focused. F9 is reserved as the emergency stop shortcut.

Some games use Raw Input, DirectInput, elevated windows or anti-cheat protections. Normal desktop input injection may not work in every game. The tool does not bypass anti-cheat systems or application restrictions. Do not use macros where an application's rules prohibit them.

Run the recorder normally. Do not elevate it unless a trusted target application explicitly requires matching permissions.

## Dependency

pynput 1.8.2 is installed into the local virtual environment. It is an LGPLv3-licensed third-party library; see its project page at https://pypi.org/project/pynput/.

---

Potato Macro Studio is an independent utility maintained in the PotatoCore repository. Its source, dependencies and release process are separate from the PotatoCraft mod.
