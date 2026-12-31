# Bujji Companion Android prototype

This first Android prototype supports live speech turns and announces incoming calls/message notifications on the phone itself. It says only the sender name and source/type; it does not read message text.

Expected announcements:

- Amma Ravi nunchi normal call vastundi.
- Amma Ravi nunchi WhatsApp call vastundi.
- Amma Ravi nunchi normal SMS vachindi.
- Amma Ravi nunchi WhatsApp message vachindi.

## Live voice

Open the app and tap **Start listening**. It listens while the app is open and the screen is active. Say “Bujji” for Amma or “Bujjamma” for Nanna and continue with the question. The app uses Android speech recognition, sends only the recognized text to the hosted Bujji backend, and speaks the reply with Android Telugu text-to-speech. Fill in the Bujji access token if the hosted backend requires it; do not enter the Gemini API key in the app.

The app does not yet keep an always-on microphone listener in the background. Android may stop speech recognition when the app is backgrounded or the screen is locked.

## Build/install

To build without Android Studio, put this whole folder in the root of the existing backend GitHub repository as `BujjiAndroid/`, and put `outputs/BujjiBackend/.github/workflows/build-android.yml` at the repository path `.github/workflows/build-android.yml`. First update and deploy the backend `main.py` so `/v1/text/turn` exists. Then on GitHub open **Actions → Build Bujji Android APK → Run workflow**. When it finishes, open that run on the phone, download the `bujji-companion-debug-apk` artifact, unzip it, and install `app-debug.apk`. Android may ask to allow installs from the browser/files app.

Open Bujji Companion, tap **Call/message announcements enable cheyyi**, and enable Bujji in Android's Notification access settings. Then tap **Notification voice test** to check Telugu text-to-speech.

To test real notifications, allow notifications for Phone, Messages, and WhatsApp. Send a test SMS/WhatsApp message or place a test call from another phone. Android vendors may label or package call notifications differently, so exact call detection needs a real-device check.

The current prototype speaks from the phone, not the ESP robot. Telugu speech recognition and the Telugu system TTS voice must be available on the phone. Speech recognition can use the phone's internet-connected recognition service.
