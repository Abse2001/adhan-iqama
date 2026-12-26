# Adhan & Iqama for Mac source
The app is a local Electron bundle. No external scripting or telemetry is loaded in the window. Electron 45.7.0 packages were checksum-verified, bundled with Electron Packager 20.2.0, and ad-hoc signed with rcodesign 0.29.0. Use your own Developer ID/notarization for redistribution. Public source uses original synthesized notification tones instead of the private test recordings.

On a developer Mac with Node.js 22.12.0 or newer and npm, run from this folder:
```sh
npx --yes --package=@electron/packager@20.2.0 electron-packager app "Adhan & Iqama" --platform=darwin --arch=arm64,x64 --electron-version=45.7.0 --out=build --overwrite --no-asar --app-bundle-id=org.iqamareminder.mac --helper-bundle-id=org.iqamareminder.mac.helper --app-version=1.0.0 --icon=Adhan.icns --extend-info=Agent.plist
```
Sign each output on macOS as needed. Keep the app resources unpacked so that the bundled audio files can be read by the macOS audio player. See Read me.txt for the app setup.

```sh
node --test tests/timing.test.cjs
```
The headless renderer test uses Playwright Core with CHROMIUM pointing at an installed Chromium binary and mocks only the desktop transport, not the timetable. On macOS, test both banner buttons after enabling notifications.

The menu-bar popover regression tests, cloud UI previews and outstanding physical-Mac checks are documented in [docs/TRAY-POPOVER.md](docs/TRAY-POPOVER.md).

For Dock/background/login behavior, use `--extend-info=Agent.plist` as shown above. Omitting it can flash a Dock icon during login startup. See [docs/BACKGROUND-LOGIN.md](docs/BACKGROUND-LOGIN.md) for tests and the remaining real-login/full-screen checks.
