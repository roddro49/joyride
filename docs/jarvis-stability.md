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
