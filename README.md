# FAYROOZ MOTARJEM – فيروز مترجم

Native Android application (Kotlin + Jetpack Compose) for internal-media audio capture, live speech translation, translated audio playback, and a floating subtitle/controller overlay. Kotlin is used because Android MediaProjection, AudioPlaybackCapture, foreground audio services, and system overlay windows require native Android APIs and tight audio timing.

## Build

The repository is built by GitHub Actions. Push the source or run **Actions → FAYROOZ MOTARJEM Android APK → Run workflow**. The workflow installs Java 17 and Gradle 8.9 and uploads `app-debug.apk` as the `FAYROOZ-MOTARJEM-APK` artifact. No Gradle wrapper or signing key is required for the debug APK.

## Live translation engine

The live stream uses OpenAI GPT-Live 1.1 over the supported WebSocket transport, not Gemini. OpenAI recommends WebRTC for mobile clients; this build uses WebSocket for direct PCM streaming, so end-to-end latency must be measured on a physical device. The app instructs the model to act only as a simultaneous interpreter into the user-selected Arabic dialect. Manual text and subtitle-file translation use `gpt-6-luna` through Chat Completions, with an explicit fidelity prompt and Arabic dialect selection. The app captures 16 kHz mono PCM internally, resamples it to 24 kHz PCM16, batches it into 100 ms frames, and streams those frames to the translation session. The engine returns translated text deltas and translated audio deltas; the session also emits source transcript deltas.

An OpenAI API key is required in Settings. This service is usage-billed; it is not advertised as permanently free. GPT-Live 1.1 currently lists USD 0.05 per active minute. Manual translation uses GPT-6 Luna, currently listed at USD 0.10 per million input tokens and USD 0.50 per million output tokens. Prompt-generated voice creation is free; speech use remains billed at normal GPT-Live rates. Prices can change; check the provider's live pricing before use:
- [GPT-Live WebSocket guide](https://developers.openai.com/api/docs/guides/voice-websockets)
- [GPT-Live 1.1 model and pricing](https://developers.openai.com/api/docs/models/gpt-live-1.1)
- [Custom prompt-generated voices](https://developers.openai.com/api/docs/guides/custom-voices)
- [GPT-6 Luna model and pricing](https://developers.openai.com/api/docs/models/gpt-6-luna)

Live translation requires the user to choose an Arabic dialect before starting; the selected dialect is included in the GPT-Live session instructions. The Settings screen can create two original prompt-generated Iraqi voices (feminine and masculine) and select one for the whole session. Voice creation is free, but GPT-Live speech use is billed. The app does not automatically diarize speakers or switch voice per character; one selected voice is used throughout a session. Manual text and SRT/VTT translation also supports dialect selection and asks GPT-6 Luna to preserve meaning, profanity, and genuine repetitions.

## Android capture limitations

Internal playback capture uses Android `MediaProjection` and `AudioPlaybackCaptureConfiguration`. Android only exposes eligible playback streams. Some apps disable playback capture, and DRM-protected media may not be capturable. The app cannot promise capture from every app or every protected stream. The user must approve the system capture prompt and grant overlay permission for floating UI.

## Current implementation status

| Area | State |
|---|---|
| FAYROOZ branding, dark navy/neon theme, F icon | Implemented in source |
| Internal playback capture and foreground service | Present in source; requires device testing |
| OpenAI GPT-Live 1.1 audio translation WebSocket | Implemented in source; requires a valid API key and live-device verification |
| Prompt-generated Iraqi female/male voice creation and selection | Implemented in source; requires a valid API key and API verification |
| 16 kHz → 24 kHz PCM conversion and 100 ms framing | Implemented in source |
| Live translated audio and transcript deltas | Implemented in source; requires live API verification |
| Persistent mixer and overlay preferences | Present in source; requires device testing |
| API-key encryption with Android Keystore | Implemented in source |
| Automatic speaker diarization and a separate stable voice per character | Not implemented in this build |
| Manual text translation and SRT/VTT import/translation/export | Implemented in source; requires valid API key and live verification |
| Image OCR | GPT-6 Luna vision OCR supports text in uploaded images and captured camera frames across scripts; continuous camera preview uses ML Kit Latin recognition |
| PDF files | Text PDFs are extracted directly; scanned PDFs use GPT-6 Luna vision page-by-page (up to 30 pages); output is TXT, not layout-preserving PDF |
| Website translation | Public HTML page text extraction and translation are implemented; JavaScript-only, login-protected pages and layout-preserving translation are not included |
| DOCX text extraction and translation | Implemented; original Word layout is not preserved |
| Other document formats and live multi-party chat translation | Not implemented in this build |

Do not interpret the source checklist as a claim that every item has passed device testing. The current build must be run on a physical Android device with an API key to validate capture, networking, audio playback, overlay behavior, and billing.

## Privacy and keys

The API key is encrypted at rest using an AES-GCM key held in Android Keystore. It is still present in app memory and sent from the phone to OpenAI; this client-side key arrangement is intended for personal use, not a public APK distributed to strangers. Use a restricted project key, never share the APK with the embedded key, and rotate the key if the device or APK is exposed. Audio is streamed to OpenAI while live translation is active. Never commit API keys or signing credentials to the repository.
