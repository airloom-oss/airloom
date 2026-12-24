# Airloom Desktop

The desktop client is a PySide6 application for Windows, macOS, and Linux. It uses
Bleak as a BLE GATT central and connects to Airloom's advertised Android GATT service.
Packet headers, ADPCM frames, HKDF-SHA256/AES-256-GCM envelopes, and ATT chunk framing
match `AndroidApp` and `AirloomCore`; the Swift core remains unchanged.
Enter the session code manually: the Android GATT service does not publish that
secret through its discovery characteristic.

Bleak provides a cross-platform GATT client, not a portable BLE peripheral API. For
this beta, desktop installations can discover/connect to Android hosts and relay
Airloom packets between connected Android peers, but do not advertise a desktop-only
mesh service.

Run from this directory with Python 3.11 or newer:

```sh
python -m venv .venv
. .venv/bin/activate
python -m pip install -e .
airloom-desktop
```

On Windows, activate the environment with `.venv\Scripts\activate` before
installing and launching the package.

The application requests microphone permission from the operating system when
push-to-talk is started. BLE encryption uses the same six-character session-code key
derivation as Android for interoperability; these short codes are beta pairing
secrets, not a substitute for high-entropy end-to-end key exchange. Recorded traffic
can be tested against the small code space, so do not treat this beta encryption as
protection against a determined offline attacker. Linux systems may also need the
`libportaudio2` system package for microphone and speaker access.
