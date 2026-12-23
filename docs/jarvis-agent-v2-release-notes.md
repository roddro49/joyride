# JARVIS AI Agent V2 — Unlimited Local Workflows

Independent development branch `jarvis/agent-enhanced-v2`. Original `jarvis/stability-v1`, `jarvis/chatgpt-agent-v1`, `jarvis/agent-enhanced-v1`, and all `jarvis/deepseek*` branches remain untouched.

## What changed
- Offline on-device workflows default to **∞ Unlimited — until Stop**, no 6-hour policy cap. 1–6h, 12h, 24h and one-shot are optional; existing saved V1 JSON profiles remain compatible.
- Workflows save profile, active checkpoint, actions completed, cycles and running/paused status in private Android preferences. Up to 40 named macros and 16 steps per macro.
- Pause/Resume, capped backoff for temporarily unavailable text fields, foreground notification Stop control and user-triggered service restore when reopening the app.
- Added an explicit app battery/background settings shortcut. The Android OS may still terminate services, restrict background starts or turn the screen off. This cannot guarantee endless hardware operation.
- Fast/Max speeds adjust local gesture timings only.
- Remote Skydive usage quota is independent of this APK; on a usage-limit message, Joyride provides a direct route to the local offline workflow screen. This project does **not** bypass server rate or subscription limits.
- New standalone Android debug package suffix `.jarvisv2`, avoiding conflicts with the earlier CI-generated debug signatures; the original V1 app can remain installed.
- Kept the original ChatGPT Joyride login and Start/Stop UI. No DeepSeek changes.

## Limits
Local workflow automation only follows user-authored deterministic instructions, not unbounded autonomous ChatGPT reasoning. Screen must be unlocked and Accessibility working. Live Skydive remains subject to its provider quota. Physical Android 14 device testing is pending.
