# Menu-bar countdown popover

Left-click the existing tray icon to toggle the compact countdown panel. Right-click retains the Open, Refresh and Quit menu; those actions are also available inside the panel. Escape, the close button, or clicking outside dismisses it. Opening the full app is an explicit separate action.

The two countdowns use the existing timetable parser, Fajr calculation/settings, mosque timezone and Friday Dhuhr Adhan/Jumu'ah Iqama rules. They always describe the next prayer events, even while the main window displays its existing sunrise view. Each shows the prayer label, local date/time and time remaining. Missing or expired timetables have an explanatory state. EN, AR (RTL), and Albanian follow the app language setting. Timer regions are accessible on demand without announcing every second.

The existing one-second app clock sends snapshots only while the panel is open. Settings, source changes and timetable refreshes also update it immediately. There is one reusable panel, a separate restricted preload/IPC surface, no countdown notifications and no change to normal configured reminder notifications (15 minutes by default).

## Full-screen Spaces

The macOS window uses Electron's documented [`panel` type](https://www.electronjs.org/docs/latest/api/structures/base-window-options#basewindowconstructoroptions-object), which adds the nonactivating panel style and all-Spaces behavior. The panel also requests visibility above full-screen windows and the pop-up-menu window level. Process-type transformation is skipped because this window is already a nonactivating panel; this avoids hiding the Dock/main window. Only the panel is shown on a tray click: there is no parent window, main-window focus, app activation, Dock activation or workspace-switch command in that path.

Positioning uses the tray's fresh bounds and `screen.getDisplayMatching` on each opening, and clamps to that display's work area. Display topology changes reposition an open panel. Repeated clicks toggle even when blur arrives before the tray click, including clicks made while the panel is still loading.

## Verification

Run from `macos`:

```sh
node --test tests/timing.test.cjs tests/popover.test.cjs
# Install playwright-core separately if needed, then point PLAYWRIGHT_CORE at it.
CHROMIUM=/path/to/chromium node tests/popover-renderer.cjs
CHROMIUM=/path/to/chromium node tests/renderer.cjs
```

Cloud Linux verification completed:

- 13 Node test cases passed, including execution of the actual `main.cjs` entry point with Electron/OS doubles. Tests trigger the tray click handler and check the requested panel/Space APIs, display positioning, lifecycle, duplicate prevention, isolated IPC, immediate refresh/settings/source updates, stale data and independent deduplicated reminders.
- Real headless Chromium loaded the local popover HTML/CSS/JS and passed both ticking countdowns, Friday labels, Fajr/sunrise independence, tomorrow rollover, local date/time, EN/AR/Albanian fit, keyboard/action controls, and missing-data checks. Only its desktop transport is mocked; the timetable calculations are real, using a synthetic public fixture.
- The existing main renderer's 13 checks passed, including both notification test buttons, reminder settings, directory selection, Arabic RTL, adhkar and sunrise rendering.

These checks **do not prove native macOS full-screen/Space behavior**. There was no physical Mac, native Electron GUI, VoiceOver, banner-delivery or signing/notarization validation. The following manual checks remain for a developer Mac:

1. Run the app normally. From another app's native full-screen Space, reveal the menu bar and click the tray icon. Confirm the panel appears adjacent to the icon on the same Space, with the full-screen app still behind it and the main app window left where it was. Repeat with the main window hidden and visible on a different desktop.
2. Click the tray icon again, click outside, press Escape and use Close. Repeat quickly during initial load. Confirm there is one panel and no Space switch or main-window activation.
3. Repeat on desktop and with each display's menu bar, including scaled displays, a display left/above the primary display, disconnecting a display, and macOS's separate-Spaces display setting.
4. Watch both timers across an event boundary and after wake. Change mosque, timezone and language; refresh the timetable; confirm the open panel updates. Check Friday and Fajr settings against the selected mosque.
5. Use keyboard navigation and VoiceOver. Enable normal notifications and verify the two configured reminder banners still arrive once, with no pinned/live countdown or repeated per-second Notification Center entries.

## Cloud UI previews

Synthetic fixture; these are HTML renderer previews, not screenshots of a native Mac panel or full-screen Space.

| English | Arabic | Albanian |
| --- | --- | --- |
| ![English popover](popover-en.png) | ![Arabic popover](popover-ar.png) | ![Albanian popover](popover-sq.png) |
