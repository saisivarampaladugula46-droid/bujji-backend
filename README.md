# Bujji Backend (Gemini starter)

This FastAPI service accepts one recorded audio clip. One Gemini call understands
the Telugu audio and prepares a reply; a second call generates Telugu speech.
The browser page at `/` lets you test the round trip and hear the reply.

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

Open `http://127.0.0.1:8000` to upload a Telugu recording and hear Bujji's reply.
The API docs are at `http://127.0.0.1:8000/docs` and health check at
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
- Render provides HTTPS for the deployed service.

## Free Render prototype

`render.yaml` is a starter blueprint for a free Render web service. Create a
private GitHub repository containing this folder, then use Render's Blueprint
flow to connect it. When Render asks for secret values, enter `GEMINI_API_KEY`
and a fresh, long `BUJJI_ACCESS_TOKEN`; do not commit `.env` or either secret.

Free Render services sleep after 15 minutes without traffic and take about a
minute to wake on the next request, so the first reply after idle may be slow.
Keep in mind that this free plan is intended for prototypes, not always-on use.
