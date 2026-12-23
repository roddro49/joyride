# JARVIS stability experiment (v1)

This branch targets the report that Joyride Controls remain enabled while touch actions sometimes stop working on Xiaomi Android devices.

- Gesture callbacks have a bounded deadline and are delivered once. Missing callbacks end the session; uncertain actions are never blindly replayed.
- A periodic check refreshes the focused target if control is blocked and detects loss of the Accessibility binding.
- Activity startup polls for a rebind for up to 12 seconds.
- Service destruction clears only its own binding.

This is not a Shizuku fallback, privilege escalation, or a guarantee of re-enabling Accessibility. Existing protected-window, screen-lock, user-consent and session-limit behavior is retained. No automatic restart of screen sharing.

The debug APK uses the upstream debug application ID and should coexist with the upstream release app. It uses a debug signing key, not the official release signing key. A fresh CI runner may produce a different key; do not assume future debug APKs can update it in place.

Device acceptance checks (not yet run): install debug APK, enable its own Joyride Controls, sign in with an eligible account, start a session with consent, test taps/scroll/typing in Calculator and Settings, switch apps, rotate, check voice, lock screen (session must stop), and compare repeated sessions with stock Joyride. Record device/OS version and failure symptoms. Do not share account tokens or sensitive screenshots.

Build and unit tests run through the JARVIS stability debug APK workflow when Actions is enabled.

## Independent JARVIS Live (API) prototype
The launcher includes a second entry, JARVIS Live (API). It is independent of Skydive, Work and Codex. OpenAI Realtime API billing is separate; this is not a consumer ChatGPT subscription workaround. Enter your own API key locally (not stored in preferences or logs). The app keeps a foreground microphone notification with Stop; the session stops on screen lock. Voice is currently half duplex to avoid echo. Typed messages work within the live session. Opt-in phone tools use accessible node labels, app discovery, app launch, validated node click/scroll, focused text entry and back/home. They do not provide full system access, arbitrary shell, protected screens or a virtual display. No root or Shizuku fallback is included. The owner must enable Accessibility and approve microphone/notification permissions. Phone tools may fail on custom UI, and actual phone compatibility has not yet been validated. An API model/account capable of Realtime is required. For a distributed production app, replace direct personal-key entry with short-lived client credentials issued by a trusted backend.

## JARVIS v3 optional integrations
The activity remembers the phone-control preference and checks the current Android grant each session. If Accessibility remains enabled but Android has not rebound it yet, voice can start and the existing recovery monitor reattaches when Android restores the service. A revoked permission is never re-enabled automatically. The Shizuku UI uses the official API for opt-in connection and privilege-mode diagnostics; it does not execute shell commands, change secure settings, or grant permissions. The Termux button opens the installed terminal for the owner. It does not request RUN_COMMAND or expose an unrestricted terminal to the model. Shizuku may need manual startup after reboot on non-rooted devices.

## JARVIS v4 continuity
While the user-started API voice foreground service remains active, transient transport failures and response/handshake timeouts trigger up to five retries with exponential backoff. Previous WebSocket events are discarded and actions are never replayed. A fresh Realtime session does not inherit the old server conversation; the local transcript remains visible. Authentication, quota, policy and normal server closure still end the session. Screen lock, Android force stop, permission revocation and the Stop button are respected. The key remains only in memory for this active service. No restart after process death or reboot. A battery-settings shortcut and read-only battery/network diagnostics were added. Test airplane mode briefly, restore connectivity, observe automatic recovery, and verify Stop cancels all reconnect attempts. Actual device tests are still required.

## Joyride original Start / Xiaomi controls fixes (v5)
The reported screenshot is from the original Joyride Start screen, not the separate JARVIS Live launcher. The original accessibility onInterrupt callback previously ended the active session unconditionally; now it invalidates pending gestures and refreshes state without terminating voice. A transient WebRTC DISCONNECTED state receives a ten-second grace period and an explicit status update; FAILED/CLOSED or a lasting disconnect still ends the session. The original Start flow now allows up to thirty seconds for Android to rebind an already enabled Accessibility service. System Settings must restore a revoked service; the app cannot secretly toggle permissions, re-use expired MediaProjection consent, or override the upstream server's session limits. No phone runtime validation has been performed. On Xiaomi disable battery restrictions/autostart limits for the **debug** package if testing the JARVIS APK; original release and debug have distinct Accessibility toggles.

## JARVIS v6 fast owner shortcuts
Users can save up to 20 named, 1–5-step routines in local app preferences (home, back, open package, exact-label tap, first visible scroll, bounded wait). The user must author them explicitly in the JARVIS Live screen. An explicit voice invocation uses a single model function call then performs the steps on-device without per-step LLM round trips; the UI offers a direct local Run shortcut button. The engine checks live Accessibility/lock state before every step, aborts on failed actions, never replays unknown actions, and stops if the owner ends the voice service. Macros are a prototype, not a generic arbitrary-application planner. Voice VAD silence 450ms and PCM packet size 50ms aim to reduce latency; no measured phone latency benchmark yet.
