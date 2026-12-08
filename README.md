# OmniGPT

[![MIT License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

OmniGPT is a browser-based AI assistant backed by a FastAPI service and Groq's
`openai/gpt-oss-20b` model. The web app includes signed-token authentication,
streaming chat, browser-based conversation history, rolling context summaries,
image and voice input, multiple themes, and an admin panel for usage and
session settings.

## Screenshots

### Sign-in page

![OmniGPT editorial sign-in page](docs/screenshots/web-login.png)

### Chat dashboard

![OmniGPT chat dashboard](docs/screenshots/web-dashboard.png)

## Features

- Stream assistant responses from the server-configured Groq model.
- Sign in with a user access key or an administrator username and password.
- Start and revisit named conversations; recent messages and rolling summaries
  help manage chat context.
- Attach images, use voice input, and copy or export responses as Markdown.
- Open substantial code and document responses as interactive artifacts.
- Choose from ten themes and use built-in prompt suggestions and chat controls.
- Review usage statistics and adjust session limits and assistant settings as
  an administrator.
- Use the companion Android app in `android/`.

The model and upstream API endpoint are fixed by the server, not selectable in
the browser. Fast and Deep response modes request 450 and 900 output tokens,
respectively, subject to server and session limits. Usage metrics, session
enforcement counters, and server-side session sync are held in memory and reset
when the service restarts; browser history is stored client-side. Administrators
bypass user session caps.

## Recent UI upgrades

### Web app (`static/index.html`)

- Editorial sign-in hero with a glassmorphic workspace badge, responsive
  “Welcome back” hierarchy, and an animated cyan-to-amber aurora name treatment.
- Tonal dark surfaces, a centered 70-character reading measure, and an
  editorial serif / sans-serif / monospace type hierarchy.
- Inline artifact cards open a responsive split-screen drawer with Preview and
  Code views, copy and download actions, and version selection. HTML previews
  run in a sandboxed iframe; Markdown and flowchart artifacts use safe local
  renderers.
- Collapsible response-status pills, a floating composer with Fast / Deep mode
  and Send / Stop control, plus a collapsible history and Projects sidebar with
  pinned project instructions.

### Android client (`MainActivity.kt`)

- Transparent, animated dotted 3D plasma mesh orb in cyan, blue, and violet,
  with a contained ambient glow and touch / response reactivity.
- Tonal chat surfaces, collapsible response-status pills, image attachments, and
  a bottom-sheet artifact viewer with Preview and Code views.
- Existing authentication, session synchronization, theme switching, and
  streaming chat endpoints remain in use.

## Run locally

You'll need Python 3.12 or newer and a Groq API key.

1. Create and activate a virtual environment, then install the dependencies:

   ```sh
   python -m venv .venv
   source .venv/bin/activate
   python -m pip install -r requirements.txt
   ```

2. Set the required environment variables before starting the server:

   ```sh
   export LLM_API_KEY="your-groq-api-key"
   export AUTH_SECRET="use-a-long-random-secret"
   export USER_ACCESS_KEY="choose-a-user-access-key"
   ```

   To enable administrator sign-in, set `ADMIN_USERNAME` and `ADMIN_PASSWORD`.
   Set at least one sign-in method: `USER_ACCESS_KEY` or both administrator
   credentials. Keep all secrets out of source control.

3. Start the app:

   ```sh
   uvicorn app:app --host 0.0.0.0 --port 8000
   ```

   Open [http://localhost:8000](http://localhost:8000). The health endpoint is
   available at `/health`.

## Configuration

Set these values in the server environment. The app does not load a `.env` file
automatically.

| Variable | Required | Description |
| --- | --- | --- |
| `LLM_API_KEY` | Yes | Groq API key used for assistant requests. |
| `AUTH_SECRET` | Yes | Secret used to sign authentication tokens. |
| `USER_ACCESS_KEY` | One sign-in method | Shared access key for user accounts. |
| `ADMIN_USERNAME` | Optional | Administrator username; configure with `ADMIN_PASSWORD`. |
| `ADMIN_PASSWORD` | Optional | Administrator password; configure with `ADMIN_USERNAME`. |

Optional settings:

| Variable | Default | Description |
| --- | --- | --- |
| `DEFAULT_MAX_TOKENS` | `450` | Default response token setting. |
| `RECENT_WINDOW_MESSAGES` | `4` | Recent messages retained as full chat context. |
| `SUMMARY_TRIGGER_MESSAGES` | `8` | Message threshold for refreshing rolling summaries. |
| `REQUEST_TIMEOUT_SECONDS` | `180` | Timeout for upstream requests. |
| `SESSION_MESSAGE_CAP` | `50` | User message limit per chat session. |
| `SESSION_TOKEN_CAP` | `20000` | Approximate token limit per user chat session. |

Administrators can change the default response and session settings from the
admin panel. Session limits can also be set there; administrators are exempt
from user session caps.

## Deploy on Render

Create a Render Blueprint from this repository. [`render.yaml`](render.yaml)
defines the Python web service and its install and start commands. Add the
required secrets in the Render dashboard, optionally configure the settings
above, and deploy. Render supplies the `PORT` value used by the start command.

## Development checks

The Python CI workflow runs Ruff and the test suite with an 80% coverage
threshold:

```sh
python -m pip install -r requirements.txt ruff pytest-cov
ruff check .
pytest --cov=app --cov-fail-under=80
```

The separate secret-hygiene workflow scans repository changes and history for
accidentally committed credentials. The fork/contribution alert workflow
records repository forks and newly opened issues or pull requests in the GitHub
Actions run summary; it does not execute contribution code or expose issue
contents.

## Android companion app

The Android client is in [`android/`](android/). See the
[Android README](android/README.md) for server configuration, build, and install
instructions.

### CI and release APK

The [Android debug APK workflow](.github/workflows/android-apk.yml) runs on
Android changes or manual dispatch. It runs Android lint and unit tests, builds
`app-debug.apk`, and uploads it as the `omnigpt-android-debug-apk` Actions
artifact (retained for 14 days). The workflow uploads an Actions artifact; it
does not publish GitHub releases automatically.

The existing [`v1.0` release](https://github.com/KishanGollamudi/OmniGPT/releases/tag/v1.0)
separately includes the downloadable [`app-debug.apk`](https://github.com/KishanGollamudi/OmniGPT/releases/download/v1.0/app-debug.apk).

## Repository layout

| Path | Purpose |
| --- | --- |
| `app.py` | FastAPI service, authentication, chat, and admin endpoints. |
| `static/` | Browser app and static assets. |
| `tests/` | Python service tests. |
| `android/` | Android companion app. |
| `docs/screenshots/` | README screenshots of the sign-in and chat pages. |
| `render.yaml` | Render deployment Blueprint. |
| `SECURITY.md` | Vulnerability reporting and secret-handling policy. |

## License

This project is distributed under the standard [MIT License](LICENSE).

If you fork or copy this project, please consider crediting Kishan Gollamudi
and reach out at [gnmskishan@gmail.com](mailto:gnmskishan@gmail.com) to share
what you build. This is a community and attribution request, not an additional
condition of, or change to, the MIT License.
