import ctypes.util
import sys
from pathlib import Path

if sys.platform == "linux":
    portaudio = Path(getattr(sys, "_MEIPASS", ".")) / "libportaudio.so.2"
    if portaudio.is_file():
        original_find_library = ctypes.util.find_library

        def find_library(name: str) -> str | None:
            if name == "portaudio":
                return str(portaudio)
            return original_find_library(name)

        ctypes.util.find_library = find_library

from airloom_desktop.app import main


if __name__ == "__main__":
    main()
