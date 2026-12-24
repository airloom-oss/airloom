# Airloom

Airloom is an experimental, Bluetooth LE voice intercom with a shared packet
format across Android, desktop, and the Swift mesh core. This repository also
contains the static website and a small account service for beta access.

## Project layout

| Path | Purpose |
| --- | --- |
| `AirloomCore/` | Swift packet, routing, and transport core |
| `AndroidApp/` | Android app, BLE transport, audio codec, and native core bridge |
| `DesktopApp/` | Python desktop client for Windows, macOS, and Linux |
| `AuthServer/` | FastAPI account and access-code API |
| `docs/` | Static website, sign-up page, and account dashboard |
| `legal/` | Project legal documents |

The beta Android and desktop implementations use the packet format defined by
`AirloomCore`; the Swift core itself is unchanged by those integrations.

## Quick start

### Desktop app

Requires Python 3.11 or newer. From the repository root:

```sh
python -m venv DesktopApp/.venv
. DesktopApp/.venv/bin/activate
python -m pip install -e DesktopApp
airloom-desktop
```

On Windows, activate with `DesktopApp\.venv\Scripts\activate`. See
[`DesktopApp/README.md`](DesktopApp/README.md) for platform-specific BLE and
audio notes.

The desktop app is a BLE GATT central. It can connect to Android BLE hosts, but
does not advertise a desktop-only BLE mesh.

### Auth API and website

Requires Python 3.11 or newer. From the repository root:

```sh
cd AuthServer
python -m venv .venv
. .venv/bin/activate
python -m pip install -e '.[test]'
airloom-auth-server
```

The API listens on `127.0.0.1:8000` by default and stores its SQLite database
in the working directory's `data/` folder. Configure deployment settings with
`AIRLOOM_AUTH_DATABASE`, `AIRLOOM_AUTH_HOST`, `AIRLOOM_AUTH_PORT`, and
`AIRLOOM_AUTH_CORS_ORIGINS`. For production, use HTTPS and an explicit CORS
allowlist. See [`AuthServer/README.md`](AuthServer/README.md) for local website
setup and API details.

### Android app

Open `AndroidApp/` in Android Studio with JDK 17 and Android SDK Platform 35
installed, then build or run the `app` configuration. From the command line,
run `./gradlew :app:assembleDebug` or `./gradlew :app:testDebugUnitTest` inside
`AndroidApp/`; the wrapper provisions Gradle 8.10.2. The packaged native
libraries currently target `arm64-v8a` only. Android Studio keeps the local SDK
path in the ignored `AndroidApp/local.properties` file.

## Development checks

After installing each project's dependencies, run the Python tests from the
repository root:

```sh
DesktopApp/.venv/bin/python -m unittest discover -s DesktopApp/tests -v
AuthServer/.venv/bin/python -m unittest discover -s AuthServer/tests -v
```

Android unit tests are under `AndroidApp/app/src/test/` and can be run from
Android Studio or with a configured Gradle installation.

## Beta security notes

BLE pairing currently derives its encryption key from a six-character session
code. This is intended for beta interoperability, not strong protection against
recorded-traffic brute force; do not use it to protect sensitive conversations.
The AuthServer uses scrypt password hashes and stores only digests of opaque
session tokens, but production deployments still need HTTPS, secure hosting,
and an appropriately restricted CORS configuration.
