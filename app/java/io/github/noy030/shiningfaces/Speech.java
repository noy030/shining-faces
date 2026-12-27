package io.github.noy030.shiningfaces;

import android.content.Intent;
import android.os.Bundle;
import android.speech.*;
import java.util.*;
import org.json.*;

/** The phone's speech recognition, for the page's word mode. */
class Speech implements RecognitionListener {
  private final MainActivity app;
  private SpeechRecognizer engine;

  Speech(MainActivity app) { this.app = app; }

  void start(String lang) {
    stop();
    if (!SpeechRecognizer.isRecognitionAvailable(app)) { over("service-not-allowed"); return; }
    engine = SpeechRecognizer.createSpeechRecognizer(app);
    engine.setRecognitionListener(this);
    engine.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
      .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
      .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.getPackageName()));
  }
  void stop() { if (engine != null) { engine.destroy(); engine = null; } }

  void over(String error) {
    stop();
    if (error != null) tell("error", null, false, error);
    tell("end", null, false, null);
  }
  private void tell(String type, List<String> texts, boolean last, String error) {
    try {
      app.event("speech", new JSONObject().put("type", type).put("texts", new JSONArray(texts == null ? new ArrayList<String>() : texts)).put("final", last).put("error", error));
    } catch (JSONException e) { /* not possible */ }
  }
  @Override public void onReadyForSpeech(Bundle b) { tell("start", null, false, null); }
  @Override public void onPartialResults(Bundle b) { tell("result", b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), false, null); }
  @Override public void onResults(Bundle b) { tell("result", b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), true, null); over(null); }
  @Override public void onError(int code) {
    over(code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "not-allowed"
      : code == SpeechRecognizer.ERROR_NETWORK || code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || code == SpeechRecognizer.ERROR_SERVER ? "no-speech"
      : code == 12 || code == 13 ? "language-not-supported" : "no-speech");
  }
  @Override public void onBeginningOfSpeech() {}
  @Override public void onRmsChanged(float v) {}
  @Override public void onBufferReceived(byte[] b) {}
  @Override public void onEndOfSpeech() {}
  @Override public void onEvent(int t, Bundle b) {}
}
