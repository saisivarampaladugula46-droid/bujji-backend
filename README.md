# Bujji Family Companion

This FastAPI service powers Bujji’s mobile-friendly voice website and Android
companion API. One Gemini call understands a Telugu voice message and prepares a
reply; a second call generates Telugu speech. The website at `/` records voice,
shows the transcript and reply, and plays the spoken response.

## Run on Windows PowerShell

```powershell
cd outputs/BujjiBackend
py -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
```

Create `.env` beside `main.py` with your Gemini API key:

```text
GEMINI_API_KEY=your_key_here
```

Do not put the key in ESP32 firmware or share it. Start the backend:

```powershell
python -m uvicorn main:app --host 127.0.0.1 --port 8000
```

Open `http://127.0.0.1:8000` in Chrome to talk to Bujji. Save the Bujji access
token once in the website settings; it stays in that browser on that device and
is sent automatically with later voice requests. The API docs are at
`http://127.0.0.1:8000/docs` and health check at
`http://127.0.0.1:8000/health`.

## Notes

- Gemini free-tier access, supported models, and usage quotas depend on the
  account and can change. This app does not enable paid billing on your behalf.
- Uploaded audio is sent to Google's API for transcription; do not upload private
  recordings unless the account holder is comfortable with that.
- Conversation text stays in server RAM only and is cleared when the server stops.
- This development server runs on the computer where it is started. A future
  ESP32 build will need a reachable hosted backend or an always-on home computer.
- For cloud hosting, set `BUJJI_ACCESS_TOKEN` so requests need that secret.
- Render provides HTTPS for the deployed service. Open the Render URL directly
  in mobile Chrome; Chrome can also add the installable website to the home
  screen. No Android APK is needed for the website.
- The access token is stored in browser local storage. Use the gear button and
  “Forget saved token” on shared devices. Never enter your Gemini API key there.
- The website source files (`index.html`, `manifest.webmanifest`, `sw.js`, and
  `icon.svg`) sit beside `main.py` in the project root.

## Free Render prototype

`render.yaml` is a starter blueprint for a free Render web service. Create a
private GitHub repository containing this folder, then use Render's Blueprint
flow to connect it. When Render asks for secret values, enter `GEMINI_API_KEY`
and a fresh, long `BUJJI_ACCESS_TOKEN`; do not commit `.env` or either secret.

Free Render services sleep after 15 minutes without traffic and take about a
minute to wake on the next request, so the first reply after idle may be slow.
Keep in mind that this free plan is intended for prototypes, not always-on use.
