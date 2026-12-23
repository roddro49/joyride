# JARVIS Consumer Chat Bridge (experimental)

A new independent GitHub branch `jarvis/chatgpt-consumer-bridge-v1` based on JARVIS Agent V2. It uses **the owner's ordinary ChatGPT consumer chat in Google Chrome** rather than the old Skydive service, Work, Codex or an OpenAI API key. It never extracts Chrome cookies or logs in on behalf of the user. The original Joyride HomeView (large blue Start/Stop), SetupView, Android Accessibility controls, local JARVIS workflows and saved memory remain.

## Setup and operation
1. Give Android Accessibility permissions.
2. Sign into https://chatgpt.com in Chrome normally. Confirm sign-in in the app (confirmation is manual).
3. Press Start. The Android microphone foreground service starts and Chrome opens the web chat. SpeechRecognizer transcribes Bengali speech; assistant requests are typed into the website through Android Accessibility.
4. The assistant is prompted to produce a nonce-marked JSON response (Bengali voice reply and up to 5 UI operations). The service polls only accessible text in the current Chrome window. An on-device runner executes supported low-impact phone actions, reads visible Android screen text and sends it back through the Chrome chat for another step.
5. Local memory of preferences is stored in private SharedPreferences and included in each submitted request. Independent named local multi-step workflows also remain available.

## Deliberate limits and accuracy
- This is a **best-effort experimental UI bridge**, not a supported ChatGPT tool-calling connection. Chrome web accessibility could hide the message composer, Send control or replies; in this case the session should give an error rather than claim success. Speech recognition in the background may stop on some phones.
- This does **not** bypass account or web-chat usage limits. Model decisions depend on the consumer account's allowances and the site's response times.
- No user phone hardware test yet. CI compilation and unit tests do not test live Chrome/ChatGPT integration.
- Foreground microphone service is user-started. Android power management can suspend it. The phone must be unlocked for UI control. The owner may Stop from the notification or JARVIS UI.
- Previous ChatGPT, local agent and DeepSeek branches are untouched. Separate debug package suffix `.chatbridge` allows side-by-side installation.
