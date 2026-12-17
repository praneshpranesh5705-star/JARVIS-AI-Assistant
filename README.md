# JARVIS — Personal AI Assistant

Mobile-first installable web app foundation for Android.

## Phase 1
- Futuristic mobile dashboard
- Chat interface with local conversation storage
- Browser speech recognition where supported
- Spoken Gemini replies with automatic voice toggle and stop control
- Voice input status feedback and manual tap-to-talk
- Camera/image selection preview
- PWA manifest and basic service worker

## Current limitations
The AI brain and image analysis are not connected yet. Chat currently displays a setup placeholder. No Gemini API key is included in the frontend. Voice recognition varies by browser and requires microphone permission. Background wake-word listening and unrestricted phone control are not available to a normal web app.

## Deploy
Import this repository into Vercel and deploy as a static site. No build command is required; output directory is the repository root.

## Next phases
1. Connect Gemini securely through a server-side API route.
2. Add AI vision analysis.
3. Add spoken AI replies, auto-voice toggle, stop control, and clearer voice-input feedback (Phase 3 foundation).
4. Add opt-in persistent memory.
5. Add Android automation integration.


## Native Android app (Phase 4 foundation)

A native Kotlin Android app is in the `android/` folder. It includes:
- On-device Android TextToSpeech for spoken JARVIS replies.
- Android speech-recognition prompt for tap-to-talk input.
- Local command routing for WhatsApp, YouTube, Chrome, Maps, Messages, Camera, Settings, Wi-Fi settings, and the phone dialer.
- Gemini chat through the existing secure Vercel `/api/chat` endpoint. The Gemini API key remains on the server.

### Build an APK with GitHub Actions
1. Open the repository's **Actions** tab.
2. Select **Build JARVIS Android APK**.
3. Tap **Run workflow** on the main branch.
4. When the run completes successfully, open the run and download the `JARVIS-Android-debug-APK` artifact.
5. Extract the ZIP on the phone and install `app-debug.apk`. Android may ask you to allow installs from that browser/file manager.

This is a debug APK for personal testing, not a Play Store release. Phone commands are deliberately allow-listed; calls open the dialer for confirmation rather than placing calls automatically. Contact-name lookup, always-listening hotword, SMS reading, and broad system-setting changes are not included yet.
