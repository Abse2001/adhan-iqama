# macOS background and login lifecycle

The macOS package starts as a UI agent (`LSUIElement=true`, via `Agent.plist`). A normal manual launch opens one main window and shows the Dock icon. Red-close hides that window and removes the app's running Dock presence; the status item, live popover, scheduler and normal reminder notifications continue. The existing icon/design and full-screen nonactivating panel configuration are preserved. Open in the popover/right-click menu and Finder reopening show the existing window again, restore it if minimized, and wait for the Dock transition before focusing it. Quit in the menu or popover actually quits. macOS keeps the app alive even when no main window exists.

Login launches do not create a main window. Electron's `wasOpenedAtLogin` selects background startup; `--background` exercises the same path for testing. A redundant background launch does not pull the existing main window forward. Single-instance locking and one shared scheduler remain. Pending Dock-show operations are cancelled logically on close/Quit, preventing delayed window resurrection. The app explicitly selects accessory/regular macOS activation policy because Electron documents that repeated `dock.hide()` calls within one second can be ignored; rapid closes still need to remove the Dock presence. Android files and non-macOS Dock/login behavior are unchanged.

## Start at login

The installed macOS app's Settings contains an opt-in **Start at login** checkbox (EN/AR/Albanian). It saves `launchAtLogin` in the existing settings file and requests Electron 45's `mainAppService` registration. Electron 45 removed `openAsHidden`; no obsolete option, login helper, private LaunchAgent, password, or credential access is used.

The preference and macOS's actual registration are reported separately. macOS can require approval under System Settings → General → Login Items, disable a registration, or refuse an unsigned/unnotarized app. The UI reports these states instead of claiming registration succeeded. Startup does not re-register or override changes made in System Settings. Toggle the preference again to retry registration. The checkbox is hidden outside packaged macOS builds. A Developer ID signed/notarized installed build is required for reliable login-item behavior; an ad-hoc test build may not be accepted by macOS.

## Automated verification

From `macos`:

```sh
node --test tests/timing.test.cjs tests/popover.test.cjs
CHROMIUM=/path/to/chromium node tests/renderer.cjs
CHROMIUM=/path/to/chromium node tests/popover-renderer.cjs
# On an authorized cloud macOS runner, after packaging/signing:
node tests/native-lifecycle.cjs '/path/to/Adhan & Iqama.app'
```

The Node tests execute the real `main.cjs` with Electron/OS doubles and cover manual/login/background startup, Dock hiding on red-close, countdowns and both reminder paths continuing afterward, popover Open, Finder activation, minimized restoration, duplicate instances, close-before-ready and pending-Dock races, explicit Quit, preference persistence, approval/error reporting, and non-macOS isolation. Renderer tests use the actual local UI and real timing code with mocked desktop transport.

The native harness launches the actual signed app matching the cloud Mac runner architecture (currently Intel because hosted Apple Silicon capacity was unavailable) and drives only its Node main-process API over a loopback inspector. It reads native Dock/window visibility, closes/reopens the actual main window, tests duplicate background startup and process termination, and checks packaged `LSUIElement`. It does not control browser UI or the user's Mac. `--background` simulates the login-startup branch: this does not prove registration or a real login/restart.

The branch CI builds and signs both arm64 and x64. It must pass resource/icon/architecture checks for both packages, packaged tests for both resource trees, native Intel lifecycle smoke, native ad-hoc signature verification for both, and ZIP extraction checks before publishing an explicitly unmerged test prerelease. Apple Silicon execution remains a separate manual check; signing and inspecting its package do not prove it was executed. Its tag points to the exact tested branch commit, with provenance, signatures, test results and checksums attached. It does not merge the PR or make a production/notarization claim.

## Remaining manual Mac checks

1. Install the final signed/notarized app and enable Start at login. Check the real OS status/approval. Log out/in and restart/shut down/start: confirm status item only, no main window or transient Dock icon/dot. Disable it and confirm it stays off after the next login. Check changes made directly in System Settings.
2. Test red-close, repeated status-item/Open clicks, Finder reopening, minimize/restore and Quit. A user-pinned Dock shortcut is controlled by macOS; the app removes its own running presence rather than changing the user's pins.
3. Test the popover in another app's native full-screen Space and on each display, without moving the main window or switching Spaces. Recheck after background/foreground transitions.
4. Check real Adhan/Iqama banners, countdown boundaries, sleep/wake, Friday/Fajr settings, keyboard/VoiceOver and EN/AR/Albanian. Cloud API/renderer tests do not prove physical full-screen behavior, accessibility or banner delivery.
