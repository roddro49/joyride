# DeepSeek JARVIS — separate prototype APK

This is a distinct debug application (inc.fun.joyride.deepseek) with a launcher named DeepSeek JARVIS.
It is built on the JARVIS v9 Accessibility, app/tab navigation, keyboard and V8 multigesture code.
The separate DeepSeekAgentService calls https://api.deepseek.com/chat/completions using deepseek-flash (or optional deepseek-v4-pro) with validated function tool calls, a foreground notification with Stop, transient in-memory user-supplied DeepSeek API key, and bounded tool chains.
Bangla voice input uses the Android device's SpeechRecognizer with bn-BD. Bengali read-aloud uses the Android TextToSpeech engine if a Bengali voice is installed. DeepSeek's own ASR/TTS APIs did not list Bengali as supported on 2026-12-23; no DeepSeek realtime audio/full-duplex claim is made.
SpeechRecognizer is not officially intended for uninterrupted long-hour recognition, and the optional auto-relisten experimental mode may stop due to Android OS restrictions. It is not a cloud microphone stream and cannot guarantee zero-latency conversation or continuous operation when locked.
Unlike the prior OpenAI Joyride App, the DeepSeek APK does not expose the upstream OpenAI-powered Joyride launcher, but retains its Accessibility code. It does not bypass Android permissions.
A debug APK can have a different signing key on each GitHub Actions runner. It may not update in-place if re-signed; uninstalling clears stored macros/permissions. No hardware E2E testing yet.
