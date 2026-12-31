package in.bujji.companion;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BujjiNotificationListener extends NotificationListenerService {
    private static TextToSpeech tts;
    private static boolean ttsReady;
    private final Map<String, Long> lastSpoken = new ConcurrentHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        initializeTts(this);
    }

    private static synchronized void initializeTts(Context context) {
        if (tts != null) return;
        tts = new TextToSpeech(context.getApplicationContext(), result -> {
            if (result == TextToSpeech.SUCCESS) {
                int language = tts.setLanguage(new Locale("te", "IN"));
                ttsReady = language != TextToSpeech.LANG_MISSING_DATA
                        && language != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
    }

    public static void speakTest(Context context) {
        initializeTts(context);
        speak("అమ్మ రవి నుంచి వాట్సాప్ మెసేజ్ వచ్చింది.");
    }

    private static synchronized void speak(String sentence) {
        if (ttsReady && tts != null) {
            tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, "bujji-" + System.nanoTime());
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || getPackageName().equals(sbn.getPackageName())) return;
        String packageName = sbn.getPackageName();
        Notification notification = sbn.getNotification();
        Bundle extras = notification.extras;
        if (extras == null) return;

        String title = value(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = value(extras.getCharSequence(Notification.EXTRA_TEXT));
        String subText = value(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String kind = classify(packageName, notification, title, text);
        if (kind == null) return;
        String name = findName(title, subText, text, kind.endsWith("call"));

        long now = System.currentTimeMillis();
        Long previous = lastSpoken.put(sbn.getKey(), now);
        if (previous != null && now - previous < 15_000) return;
        lastSpoken.entrySet().removeIf(entry -> now - entry.getValue() > 60_000);

        String announcement;
        switch (kind) {
            case "normal_call": announcement = "అమ్మ " + name + " నుంచి నార్మల్ కాల్ వస్తోంది."; break;
            case "whatsapp_call": announcement = "అమ్మ " + name + " నుంచి వాట్సాప్ కాల్ వస్తోంది."; break;
            case "sms": announcement = "అమ్మ " + name + " నుంచి నార్మల్ ఎస్ ఎం ఎస్ వచ్చింది."; break;
            default: announcement = "అమ్మ " + name + " నుంచి వాట్సాప్ మెసేజ్ వచ్చింది.";
        }
        speak(announcement);
    }

    private String classify(String pkg, Notification n, String title, String text) {
        String joined = (title + " " + text).toLowerCase(Locale.ROOT);
        boolean call = Notification.CATEGORY_CALL.equals(n.category)
                || (n.flags & Notification.FLAG_ONGOING_EVENT) != 0
                || joined.contains("incoming call")
                || joined.contains("voice call")
                || joined.contains("video call")
                || joined.contains("calling");
        if (pkg.equals("com.whatsapp") || pkg.equals("com.whatsapp.w4b")) {
            return call ? "whatsapp_call" : "whatsapp_message";
        }
        if (pkg.equals("com.google.android.apps.messaging")
                || pkg.equals("com.android.messaging")
                || pkg.equals("com.android.mms")
                || pkg.equals("com.samsung.android.messaging")) return "sms";
        if (pkg.equals("com.google.android.dialer")
                || pkg.equals("com.android.phone")
                || pkg.equals("com.samsung.android.dialer")
                || pkg.equals("com.samsung.android.incallui")) {
            return call ? "normal_call" : null;
        }
        return null;
    }

    private String findName(String title, String subText, String text, boolean isCall) {
        String[] candidates = isCall ? new String[]{title, subText, text} : new String[]{title, subText};
        for (String candidate : candidates) {
            if (candidate.trim().isEmpty()) continue;
            String lower = candidate.toLowerCase(Locale.ROOT);
            if (lower.equals("whatsapp") || lower.equals("messages") || lower.equals("messaging")
                    || lower.equals("new message") || lower.equals("new messages")
                    || lower.contains("incoming call") || lower.contains("ongoing call")
                    || lower.contains("voice call") || lower.contains("video call")
                    || lower.contains("calling")) continue;
            return candidate;
        }
        return "తెలియని వ్యక్తి";
    }

    private String value(CharSequence input) {
        return input == null ? "" : input.toString().trim();
    }
}
