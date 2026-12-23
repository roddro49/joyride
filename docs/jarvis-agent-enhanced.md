# JARVIS AI Agent Enhanced (Android, ChatGPT Joyride track)

Independent branch **jarvis/agent-enhanced-v1**, based on ChatGPT JARVIS agent, with distinct debug package suffix `.jarvisplus`. This branch never changes DeepSeek or the other existing working Joyride branches.

The main original Joyride Chrome ChatGPT login, onboarding, voice Start/Stop, and Accessibility mechanism remain. A new app label + native vector icon identify JARVIS, and the Home footer opens Workflows & Memory instead of a Discord invite.

## Local named multi-step workflows
Use the Workflows & Memory screen to select an installed app, name a shortcut, and author up to 16 lines:
```
খুলো
ট্যাপ Reels
অপেক্ষা 2
সোয়াইপ উপরে
ব্যাক
```
Save a shortcut and start it by tapping its name or speaking the exact saved name. Profiles, names, speed, script, elapsed session deadline, active index, cycle counts and recent status are kept on-device in private SharedPreferences. Repeat every 10 s/30 s/1 min/5 min/10 min for up to 1–6 hours, or until the owner presses Stop. Speed profiles adjust the local UI action pacing and gesture duration. The foreground service makes best efforts to restore the checkpoint when Android restarts the service, but OS restrictions may stop it. It pauses when the phone is locked or when the remote live session is active.

**Skydive quota is remote**: the recorded error `Skydive usage limit reached` originates from the online service; renaming the APK, using local memory, or increasing polling speed cannot remove the server-side limit. The local deterministic workflow system needs no model API but is not an unlimited ChatGPT conversation and cannot independently make new AI decisions. No testing on the owner's physical device has been completed. User-specified automations must be tested in the target app; screen labels can vary.
