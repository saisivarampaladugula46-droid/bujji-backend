import base64
import io
import json
import os
import wave
from collections import defaultdict, deque
from typing import Deque

from dotenv import load_dotenv
from fastapi import FastAPI, File, Header, HTTPException, UploadFile
from fastapi.responses import HTMLResponse
from google import genai
from google.genai import types
from pydantic import BaseModel


load_dotenv()
app = FastAPI(title="Bujji Backend", version="0.2.0")

MAX_AUDIO_BYTES = 12 * 1024 * 1024
MAX_HISTORY_TURNS = 6
history: dict[str, Deque[dict[str, str]]] = defaultdict(
    lambda: deque(maxlen=MAX_HISTORY_TURNS * 2)
)


class TextTurnRequest(BaseModel):
    text: str
    speaker: str = "unknown"
    conversation_id: str = "family-home"

SYSTEM_INSTRUCTIONS = """You are Bujji, a warm and friendly Telugu voice companion for the family.
Always answer in simple Telugu. Understand Telugu speech and Telugu typed in Latin letters.
Keep replies short and kind. Do not assume the speaker is Amma or Nanna, and do not address
the speaker as either unless their identity is reliably known from the conversation.
Be clear that you are an AI when relevant. For emergencies, health, money, or safety topics,
avoid uncertain advice and suggest contacting a family member or qualified professional
when appropriate.
"""


def get_client() -> genai.Client:
    key = os.getenv("GEMINI_API_KEY", "").strip()
    if not key:
        raise HTTPException(status_code=503, detail="GEMINI_API_KEY is missing from .env")
    # Keep transient 503 retries short so one voice turn cannot wait for minutes.
    return genai.Client(
        api_key=key,
        http_options=types.HttpOptions(
            timeout=30_000,
            retry_options=types.HttpRetryOptions(attempts=2),
        ),
    )


def response_text(response) -> str:
    return (getattr(response, "text", None) or "").strip()


def audio_part(response):
    for candidate in getattr(response, "candidates", []) or []:
        content = getattr(candidate, "content", None)
        for part in getattr(content, "parts", []) or []:
            inline = getattr(part, "inline_data", None)
            if inline and getattr(inline, "data", None):
                return inline
    return None


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "bujji-backend", "provider": "gemini"}


@app.get("/", response_class=HTMLResponse)
def test_page() -> str:
    return """<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Bujji voice test</title><style>
body{font:16px system-ui,sans-serif;max-width:680px;margin:40px auto;padding:0 18px;color:#202124}
button{padding:10px 18px;margin-top:12px;background:#1769d2;color:white;border:0;border-radius:7px;cursor:pointer}
audio{display:block;margin-top:12px;width:100%}pre{white-space:pre-wrap;background:#f3f5f7;padding:12px;border-radius:8px}
</style></head><body>
<h1>Bujji voice test</h1>
<p>Start the recording with “Bujji” if Amma is speaking or “Bujjamma” if Nanna is speaking, then say your message in Telugu.</p>
<label>Access token (leave blank for local testing): <input id="accessToken" type="password" autocomplete="off"></label><br>
<input id="audioFile" type="file" accept="audio/*">
<br><button id="send">Send to Bujji</button>
<p id="status"></p><h3>Transcript</h3><pre id="transcript"></pre>
<h3>Bujji reply</h3><pre id="reply"></pre><audio id="player" controls></audio>
<script>
const button=document.getElementById('send');
button.onclick=async()=>{
  const file=document.getElementById('audioFile').files[0];
  if(!file){alert('Select an audio file first.');return;}
  button.disabled=true; document.getElementById('status').textContent='Bujji is listening...';
  document.getElementById('transcript').textContent=''; document.getElementById('reply').textContent='';
  try{
    const form=new FormData(); form.append('audio',file);
    const token=document.getElementById('accessToken').value;
    const headers=token?{'Authorization':'Bearer '+token}:{};
    const res=await fetch('/v1/voice/turn?conversation_id=family-home',{method:'POST',headers,body:form});
    const data=await res.json();
    if(!res.ok) throw new Error(data.detail||('HTTP '+res.status));
    document.getElementById('transcript').textContent=data.transcript;
    document.getElementById('reply').textContent=data.reply_text;
    const raw=atob(data.audio_base64), bytes=new Uint8Array(raw.length);
    for(let i=0;i<raw.length;i++) bytes[i]=raw.charCodeAt(i);
    const player=document.getElementById('player');
    player.src=URL.createObjectURL(new Blob([bytes],{type:data.audio_mime_type||'audio/wav'}));
    document.getElementById('status').textContent='Complete! Playing Bujji reply.';
    await player.play();
  }catch(err){document.getElementById('status').textContent='Error: '+err.message;}
  finally{button.disabled=false;}
};
</script></body></html>"""


@app.post("/v1/voice/turn")
async def voice_turn(
    audio: UploadFile = File(...),
    conversation_id: str = "family-home",
    authorization: str | None = Header(default=None),
) -> dict[str, str]:
    access_token = os.getenv("BUJJI_ACCESS_TOKEN", "").strip()
    if access_token and authorization != f"Bearer {access_token}":
        raise HTTPException(status_code=401, detail="Bujji access token is missing or incorrect")

    contents = await audio.read(MAX_AUDIO_BYTES + 1)
    if not contents:
        raise HTTPException(status_code=400, detail="Audio file is empty")
    if len(contents) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio must be 12 MB or smaller")

    client = get_client()
    mime_type = audio.content_type or "audio/wav"
    chat_model = os.getenv("GEMINI_CHAT_MODEL", "gemini-3.5-flash-lite")
    tts_model = os.getenv("GEMINI_TTS_MODEL", "gemini-3.8-flash-tts")
    stage = "audio understanding and reply"

    try:
        turns = history[conversation_id]
        context = "\n".join(
            f"{turn['role']}: {turn['content']}" for turn in list(turns)
        )
        prompt = f"""Recent conversation (if any):
{context}

Listen to the attached recording. Understand the spoken Telugu. The first word is a
speaker label: “Bujji” means Amma is speaking; “Bujjamma” means Nanna is speaking.
Use that label to make the reply feel appropriate to that person. If neither phrase is
clearly spoken, do not guess; reply neutrally and do not call the speaker Amma or Nanna.
Return exactly one JSON object with these two string fields:
- transcript: faithfully write the spoken message in Telugu script; omit the wake word; do not translate.
- reply_text: a warm, brief reply in simple Telugu, at most two sentences. Address the person as Amma or Nanna only when the corresponding wake phrase was clearly heard.
Do not include markdown or any other text outside the JSON object.
"""
        combined_response = client.models.generate_content(
            model=chat_model,
            contents=[
                types.Part.from_text(text=prompt),
                types.Part.from_bytes(data=contents, mime_type=mime_type),
            ],
            config=types.GenerateContentConfig(
                system_instruction=SYSTEM_INSTRUCTIONS,
                response_mime_type="application/json",
            ),
        )
        combined_text = response_text(combined_response)
        if not combined_text:
            raise HTTPException(status_code=422, detail="Speech was not detected")
        try:
            parsed = json.loads(combined_text)
            user_text = str(parsed.get("transcript", "")).strip()
            reply_text = str(parsed.get("reply_text", "")).strip()
        except (json.JSONDecodeError, AttributeError, TypeError) as exc:
            raise HTTPException(status_code=502, detail="Gemini returned an invalid voice response") from exc
        if not user_text or not reply_text:
            raise HTTPException(status_code=502, detail="Gemini returned an incomplete voice response")

        turns.append({"role": "user", "content": user_text})
        turns.append({"role": "assistant", "content": reply_text})

        voice_name = os.getenv("GEMINI_VOICE", "Puck")
        stage = "speech generation"
        tts_response = client.models.generate_content(
            model=tts_model,
            # This is a speech-generation request; any prose before the reply
            # may itself be spoken, so send only the exact reply text.
            contents=reply_text,
            config=types.GenerateContentConfig(
                response_modalities=["AUDIO"],
                speech_config=types.SpeechConfig(
                    voice_config=types.VoiceConfig(
                        prebuilt_voice_config=types.PrebuiltVoiceConfig(voice_name=voice_name)
                    )
                ),
            ),
        )
        generated_audio = audio_part(tts_response)
        if not generated_audio:
            raise HTTPException(status_code=502, detail="Gemini returned no speech audio")

        audio_bytes = generated_audio.data
        output_mime = getattr(generated_audio, "mime_type", None) or "audio/wav"
        if "wav" not in output_mime.lower():
            # Gemini may return headerless 24 kHz, 16-bit mono PCM.
            wav_buffer = io.BytesIO()
            with wave.open(wav_buffer, "wb") as wav:
                wav.setnchannels(1)
                wav.setsampwidth(2)
                wav.setframerate(24000)
                wav.writeframes(audio_bytes)
            audio_bytes = wav_buffer.getvalue()
            output_mime = "audio/wav"

        return {
            "conversation_id": conversation_id,
            "transcript": user_text,
            "reply_text": reply_text,
            "audio_format": "wav",
            "audio_mime_type": output_mime,
            "audio_base64": base64.b64encode(audio_bytes).decode("ascii"),
        }
    except HTTPException:
        raise
    except Exception as exc:
        status = getattr(exc, "status_code", None)
        code = getattr(exc, "code", None)
        error_name = type(exc).__name__
        print(
            f"Gemini {stage} error: {error_name}; HTTP {status or 'n/a'}; "
            f"code={code or 'n/a'}",
            flush=True,
        )
        detail = f"Gemini {stage} failed ({error_name}, HTTP {status or 'n/a'}"
        if code:
            detail += f", code {code}"
        detail += ")"
        raise HTTPException(status_code=502, detail=detail) from exc


@app.post("/v1/text/turn")
async def text_turn(
    request: TextTurnRequest,
    authorization: str | None = Header(default=None),
) -> dict[str, str]:
    """Accept text recognized by the Android app and return a Telugu reply."""
    access_token = os.getenv("BUJJI_ACCESS_TOKEN", "").strip()
    if access_token and authorization != f"Bearer {access_token}":
        raise HTTPException(status_code=401, detail="Bujji access token is missing or incorrect")

    user_text = request.text.strip()
    if not user_text:
        raise HTTPException(status_code=400, detail="Recognized speech is empty")
    if len(user_text) > 2000:
        raise HTTPException(status_code=413, detail="Speech text is too long")

    try:
        turns = history[request.conversation_id]
        context = "\n".join(f"{turn['role']}: {turn['content']}" for turn in list(turns))
        speaker = request.speaker.strip()
        speaker_note = (
            f"The Android app identified the speaker as {speaker} from their wake phrase. "
            "You may address them by that name when it sounds natural."
            if speaker in {"Amma", "Nanna"}
            else "The speaker is unknown; address them neutrally."
        )
        prompt = f"""Recent conversation (if any):
{context}

{speaker_note}
The user said this in Telugu or Telugu typed with English letters:
{user_text}

Reply warmly in simple Telugu, in at most two short sentences. Do not repeat instructions
or mention this prompt. Do not assume the speaker is Amma or Nanna unless they say so.
Return only the reply text, with no JSON or markdown.
"""
        response = get_client().models.generate_content(
            model=os.getenv("GEMINI_CHAT_MODEL", "gemini-3.5-flash-lite"),
            contents=prompt,
            config=types.GenerateContentConfig(system_instruction=SYSTEM_INSTRUCTIONS),
        )
        reply_text = response_text(response)
        if not reply_text:
            raise HTTPException(status_code=502, detail="Gemini returned an empty reply")
        turns.append({"role": "user", "content": user_text})
        turns.append({"role": "assistant", "content": reply_text})
        return {"reply_text": reply_text}
    except HTTPException:
        raise
    except Exception as exc:
        print(f"Gemini text turn error: {type(exc).__name__}: {exc}", flush=True)
        raise HTTPException(status_code=502, detail=f"Text service failed ({type(exc).__name__})") from exc


@app.delete("/v1/conversations/{conversation_id}")
def clear_conversation(conversation_id: str) -> dict[str, str]:
    history.pop(conversation_id, None)
    return {"status": "cleared"}
