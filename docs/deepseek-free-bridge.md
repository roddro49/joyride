# DeepSeek Free JARVIS — no API key

Separate debug Android APK package: inc.fun.joyride.deepseekfree.
Starts official free https://chat.deepseek.com in Chrome, where the user signs in normally with their own consumer chat account. No token/API calls or credits. Includes Android on-device speech recognition to fill a task, prompt templates with installed app packages, clipboard copying, explicit preview of model-generated JSON, and bounded 1–10-step execution using user-enabled Accessibility. A foreground shortService executes UI actions after user presses Run; it never secretly starts on reboot, unlocks the phone, or auto-approves sensitive actions. A Stop action is provided.

**This is a manual bridge, not an unattended free-chat phone agent.** The official consumer chat has no documented external tool-calling interface. The user manually pastes the question to DeepSeek, copies the reply, returns to this app and approves Run. Chrome cookies/credentials are not extracted or imported. UI labels can vary and actions may fail. No live screen feed or end-to-end phone hardware testing has been completed.

The APK retains original Joyride/JARVIS code as separate unexposed activities for code compatibility; the only exported launcher is DeepSeek Free JARVIS. The DeepSeek Free Bridge itself makes no OpenAI or DeepSeek API request and asks for no API key. Free chat availability and any limits are set by DeepSeek's official consumer chat.
