# Omni Prompts (Low-Token)

## Rules (All Phases)
- Read `ai.md` first. Read ONLY target functions/lines.
- NO `./gradlew`, `gradle`, `adb`, or local builds.
- Run `git diff --check` after edit. Append 1-line status to `ai.md`. Reply in <=3 lines.

## P1: Android UI & Orb (`MainActivity.kt`)
- Hardcode `https://omnigpt-flqo.onrender.com`; remove `Server URL` login field & `Server` button/dialog.
- Mobbin dark UI: centered `ASK OMNI` title, center animated + touch-reactive Ultron orb (pulse/swirl on tap/drag), glass suggestion cards, clean bottom input clear of insets.

## P2: Android Live Themes & Chat Sync (`app.py`, `MainActivity.kt`)
- Sync sessions/messages between Web and Android via backend API.
- Add live Android theme switcher that updates colors/glass without resetting chat messages or input.

## P3: Web Greeting, Vision & Voice (`app.py`, `static/index.html`)
- Style login greeting `"Welcome !!!, Mr Kishan Gollamudi -- Please Sign in the below to access Omni GPT"` with bold gradient/glow blended into wave bg.
- Switch default system prompt to general-purpose assistant (coding, general Q&A, DevOps/SRE).
- Add image upload + vision chat analysis and free Web Speech API (`SpeechRecognition` + `speechSynthesis`) voice I/O.

## P4: Python CI & Release Notes (`.github/workflows/`, `CHANGELOG.md`)
- Add GitHub Actions quality checks: `ruff check .` and `pytest --cov=app --cov-fail-under=80`, alongside existing Android checks.
- Add minimal unit tests needed to meet the coverage threshold.
- Create a v1.0 changelog entry covering Web and Android UI, orb, chat sync, vision, and voice features.
