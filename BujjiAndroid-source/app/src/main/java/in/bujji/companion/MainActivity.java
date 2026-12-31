package in.bujji.companion;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int REQUEST_MIC = 10;
    private static final String DEFAULT_BACKEND = "https://bujji-backend-4e0e.onrender.com";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean listening;
    private boolean waitingForCommand;
    private String pendingSpeaker = "unknown";
    private EditText backendUrl;
    private EditText accessToken;
    private TextView status;
    private TextView heard;
    private TextView reply;
    private Button listenButton;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildScreen();
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("te", "IN"));
        });
        setupRecognizer();
    }

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(28, 28, 28, 24);
        page.setGravity(Gravity.TOP);

        TextView title = new TextView(this);
        title.setText("Bujji Companion");
        title.setTextSize(28);
        title.setTextColor(0xff172554);
        page.addView(title);

        TextView intro = new TextView(this);
        intro.setText("Live voice test: Start listening okasari tap chesi, ‘Bujji’ (Amma) leda ‘Bujjamma’ (Nanna) ani pilichi mee maata cheppandi. Bujji reply ni Telugu voice lo cheptundi.");
        intro.setTextSize(16);
        intro.setPadding(0, 12, 0, 14);
        page.addView(intro);

        backendUrl = new EditText(this);
        backendUrl.setSingleLine(true);
        backendUrl.setHint("Bujji backend URL");
        backendUrl.setText(getPreferences(MODE_PRIVATE).getString("backend", DEFAULT_BACKEND));
        page.addView(backendUrl);

        accessToken = new EditText(this);
        accessToken.setSingleLine(true);
        accessToken.setHint("Bujji access token (Gemini key kaadu)");
        accessToken.setInputType(0x81);
        accessToken.setText(getPreferences(MODE_PRIVATE).getString("access_token", ""));
        page.addView(accessToken);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, 12, 0, 6);
        status.setText("Ready. Internet/Wi-Fi on undali.");
        page.addView(status);

        listenButton = new Button(this);
        listenButton.setText("Start listening");
        listenButton.setOnClickListener(v -> toggleListening());
        page.addView(listenButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button notificationAccess = new Button(this);
        notificationAccess.setText("Call/message announcements enable cheyyi");
        notificationAccess.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        page.addView(notificationAccess, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button sample = new Button(this);
        sample.setText("Notification voice test");
        sample.setOnClickListener(v -> BujjiNotificationListener.speakTest(this));
        page.addView(sample, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        heard = new TextView(this);
        heard.setTextSize(16);
        heard.setPadding(0, 12, 0, 4);
        page.addView(heard);
        reply = new TextView(this);
        reply.setTextSize(18);
        reply.setTextColor(0xff14532d);
        page.addView(reply);
        setContentView(page);
    }

    private void setupRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Ee phone lo speech recognition service dorakaledu.");
            return;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { status.setText("Bujji vintundi…"); }
            @Override public void onBeginningOfSpeech() { status.setText("Cheppandi…"); }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { status.setText("Mee maata process chestunna…"); }
            @Override public void onError(int error) {
                if (listening) {
                    status.setText(error == SpeechRecognizer.ERROR_NO_MATCH ? "Wake word vinapadaledu; ‘Bujji’ leda ‘Bujjamma’ ani cheppandi." : "Malli vintunna…");
                    restartListening(700);
                }
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> items = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (items == null || items.isEmpty()) { if (listening) restartListening(400); return; }
                handleSpeech(items.get(0));
            }
            @Override public void onPartialResults(Bundle partialResults) { }
            @Override public void onEvent(int eventType, Bundle params) { }
        });
    }

    private void toggleListening() {
        if (listening) {
            listening = false;
            waitingForCommand = false;
            if (recognizer != null) recognizer.cancel();
            listenButton.setText("Start listening");
            status.setText("Listening aagindi.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        if (recognizer == null) { setupRecognizer(); if (recognizer == null) return; }
        listening = true;
        listenButton.setText("Stop listening");
        restartListening(100);
    }

    private void restartListening(long delayMs) {
        if (!listening || recognizer == null) return;
        status.postDelayed(() -> {
            if (!listening) return;
            try {
                Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "te-IN");
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "te-IN");
                intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
                intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
                recognizer.startListening(intent);
            } catch (RuntimeException ignored) {
                if (listening) restartListening(1000);
            }
        }, delayMs);
    }

    private void handleSpeech(String raw) {
        heard.setText("Meeru annadi: " + raw);
        String command = raw.trim();
        String lower = command.toLowerCase(Locale.ROOT).replaceAll("[,.!?।]", " ").trim();
        String[] ammaWake = {"బుజ్జి", "బుజ్జి ", "bujji", "bujji "};
        String[] nannaWake = {"బుజ్జమ్మ", "బుజ్జమ్మ ", "bujjamma", "bujjamma "};
        String cleaned = null;
        for (String wake : nannaWake) if (lower.startsWith(wake)) { pendingSpeaker = "Nanna"; cleaned = command.substring(Math.min(command.length(), wake.trim().length())).trim(); break; }
        if (cleaned == null) for (String wake : ammaWake) if (lower.startsWith(wake)) { pendingSpeaker = "Amma"; cleaned = command.substring(Math.min(command.length(), wake.trim().length())).trim(); break; }

        if (cleaned == null) {
            if (waitingForCommand) cleaned = command;
            else { status.setText("Modatlo ‘Bujji’ (Amma) leda ‘Bujjamma’ (Nanna) ani pilavandi."); restartListening(400); return; }
        }
        if (cleaned.isEmpty()) {
            waitingForCommand = true;
            status.setText("Cheppandi, nenu vintunna…");
            restartListening(350);
            return;
        }
        waitingForCommand = false;
        sendTextTurn(cleaned, pendingSpeaker);
        pendingSpeaker = "unknown";
    }

    private void sendTextTurn(String text, String speaker) {
        String base = backendUrl.getText().toString().trim().replaceAll("/+$", "");
        String token = accessToken.getText().toString().trim();
        if (base.isEmpty()) { status.setText("Backend URL enter cheyyandi."); restartListening(500); return; }
        getPreferences(MODE_PRIVATE).edit().putString("backend", base).putString("access_token", token).apply();
        status.setText("Bujji alochistundi…");
        network.execute(() -> {
            HttpURLConnection connection = null;
            try {
                JSONObject request = new JSONObject();
                request.put("text", text);
                request.put("speaker", speaker);
                request.put("conversation_id", "mobile-family");
                connection = (HttpURLConnection) new URL(base + "/v1/text/turn").openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(120000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
                try (OutputStream output = connection.getOutputStream()) { output.write(request.toString().getBytes(StandardCharsets.UTF_8)); }
                int code = connection.getResponseCode();
                BufferedReader reader = new BufferedReader(new InputStreamReader(code < 400 ? connection.getInputStream() : connection.getErrorStream(), StandardCharsets.UTF_8));
                StringBuilder body = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
                JSONObject response = new JSONObject(body.toString());
                if (code >= 400) throw new Exception(response.optString("detail", "HTTP " + code));
                String answer = response.getString("reply_text");
                runOnUiThread(() -> {
                    reply.setText("Bujji: " + answer);
                    status.setText("Reply vachindi.");
                    if (tts != null) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "bujji-answer");
                    if (listening) restartListening(1800);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    status.setText("Backend error: " + error.getMessage());
                    if (listening) restartListening(900);
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_MIC && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) toggleListening();
        else if (requestCode == REQUEST_MIC) Toast.makeText(this, "Live voice kosam microphone permission kavali.", Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        listening = false;
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        network.shutdownNow();
        super.onDestroy();
    }
}
