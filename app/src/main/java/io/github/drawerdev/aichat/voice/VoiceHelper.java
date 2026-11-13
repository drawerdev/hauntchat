package io.github.drawerdev.aichat.voice;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;

import io.github.drawerdev.aichat.markdown.NativeMarkdownRenderer;
import io.github.drawerdev.aichat.util.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TextToSpeech (API 4+) and RecognizerIntent (API 3+) helper with safe fallbacks
 * for devices lacking TTS engines or speech recognition services.
 */
public final class VoiceHelper {
    public interface TtsStatusListener {
        void onTtsAvailabilityChanged(boolean available);
    }

    private final Context appContext;
    private TextToSpeech tts;
    private boolean initializing = false;
    private boolean ttsReady = false;
    private boolean ttsUnavailable = false;
    private String pendingText = null;
    private TtsStatusListener statusListener;

    public VoiceHelper(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public synchronized void setTtsStatusListener(TtsStatusListener listener) {
        this.statusListener = listener;
    }

    public void initTts() {
        synchronized (this) {
            if (ttsReady || initializing || ttsUnavailable) {
                return;
            }
            initializing = true;
            try {
                tts = new TextToSpeech(appContext, new TextToSpeech.OnInitListener() {
                    @Override
                    public void onInit(int status) {
                        onTtsInitialized(status);
                    }
                });
                return;
            } catch (Throwable t) {
                initializing = false;
                ttsReady = false;
                ttsUnavailable = true;
                tts = null;
                pendingText = null;
            }
        }
        notifyStatus(false);
    }

    private void onTtsInitialized(int status) {
        boolean readyNow = false;
        String queued = null;
        synchronized (this) {
            initializing = false;
            if (status != TextToSpeech.SUCCESS || tts == null) {
                ttsReady = false;
                ttsUnavailable = true;
                pendingText = null;
            } else {
                try {
                    applyTtsLanguage();
                    ttsReady = true;
                    readyNow = true;
                    if (pendingText != null) {
                        queued = pendingText;
                        pendingText = null;
                    }
                } catch (Throwable t) {
                    ttsReady = false;
                    ttsUnavailable = true;
                    pendingText = null;
                }
            }
        }
        if (queued != null) {
            speak(queued);
        }
        notifyStatus(readyNow);
    }

    private void notifyStatus(boolean available) {
        TtsStatusListener l;
        synchronized (this) {
            l = statusListener;
        }
        if (l != null) {
            l.onTtsAvailabilityChanged(available);
        }
    }

    public synchronized void refreshLanguage() {
        if (tts != null && ttsReady) {
            try {
                applyTtsLanguage();
            } catch (Throwable ignored) {
            }
        }
    }

    private void applyTtsLanguage() {
        if (tts == null) {
            return;
        }
        Locale targetLocale = I18n.getSpeechLocale();
        int res = tts.setLanguage(targetLocale);
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US);
        }
    }

    public synchronized boolean isTtsReady() {
        return ttsReady && !ttsUnavailable;
    }

    public synchronized boolean isTtsUnavailable() {
        return ttsUnavailable;
    }

    public boolean speakMarkdown(String markdown) {
        String plain = NativeMarkdownRenderer.toPlainTextForTts(markdown);
        return speak(plain);
    }

    public synchronized boolean speak(String text) {
        if (ttsUnavailable || text == null) {
            return false;
        }
        String trimmed = text.trim();
        if (trimmed.length() == 0) {
            return false;
        }
        if (!ttsReady) {
            pendingText = trimmed;
            if (!initializing) {
                initTts();
            }
            return !ttsUnavailable;
        }
        return speakInternal(trimmed);
    }

    @SuppressWarnings("deprecation")
    private boolean speakInternal(String text) {
        if (tts == null || !ttsReady) {
            return false;
        }
        try {
            int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null);
            return result == TextToSpeech.SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    public synchronized boolean isSpeaking() {
        if (tts == null || !ttsReady) {
            return false;
        }
        try {
            return tts.isSpeaking();
        } catch (Throwable t) {
            return false;
        }
    }

    public synchronized void stop() {
        pendingText = null;
        if (tts != null) {
            try {
                tts.stop();
            } catch (Throwable ignored) {
            }
        }
    }

    public synchronized void shutdown() {
        pendingText = null;
        ttsReady = false;
        initializing = false;
        if (tts != null) {
            try {
                tts.stop();
            } catch (Throwable ignored) {
            }
            try {
                tts.shutdown();
            } catch (Throwable ignored) {
            }
            tts = null;
        }
    }

    public static boolean isSpeechRecognitionAvailable(Context context) {
        if (context == null) {
            return false;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            List<ResolveInfo> activities = pm.queryIntentActivities(intent, 0);
            return activities != null && !activities.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    public static Intent createSpeechRecognitionIntent(String promptText) {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        if (!I18n.LANG_AUTO.equals(I18n.getLanguageMode())) {
            Locale loc = I18n.getSpeechLocale();
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, loc.getLanguage() + "-" + loc.getCountry());
        }
        if (promptText != null && promptText.length() > 0) {
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, promptText);
        }
        return intent;
    }

    public static String extractRecognizedText(Intent data) {
        if (data == null) {
            return null;
        }
        try {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String first = results.get(0);
                if (first != null && first.trim().length() > 0) {
                    return first.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
