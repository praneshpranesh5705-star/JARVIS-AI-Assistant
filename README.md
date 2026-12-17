# JARVIS — Personal AI Assistant

Mobile-first installable web app foundation for Android.

## Phase 1
- Futuristic mobile dashboard
- Chat interface with local conversation storage
- Browser speech recognition where supported
- Speech synthesis
- Camera/image selection preview
- PWA manifest and basic service worker

## Current limitations
The AI brain and image analysis are not connected yet. Chat currently displays a setup placeholder. No Gemini API key is included in the frontend. Voice recognition varies by browser and requires microphone permission. Background wake-word listening and unrestricted phone control are not available to a normal web app.

## Deploy
Import this repository into Vercel and deploy as a static site. No build command is required; output directory is the repository root.

## Next phases
1. Connect Gemini securely through a server-side API route.
2. Add AI vision analysis.
3. Improve voice conversation.
4. Add opt-in persistent memory.
5. Add Android automation integration.
