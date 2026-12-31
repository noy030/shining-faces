package io.github.noy030.shiningfaces;

import android.annotation.SuppressLint;
import android.content.*;
import android.content.pm.*;
import android.media.*;
import android.os.*;
import android.speech.*;
import android.util.Log;
import java.io.*;
import java.util.*;
import org.json.*;

/**
 * The phone's speech recognition, for the page's word mode. A recogniser stops after each pause, so this
 * starts it again and again until the page says stop. From Android 13 the app records by itself and hands
 * the sound over: nothing said between two rounds is lost, there are no beeps, and it works when locked.
 */
class Speech implements RecognitionListener {
  private static final int RATE = 16000, CHUNK = RATE / 10;   // a tenth of a second
  private final MainActivity app;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final List<ComponentName> engines = new ArrayList<>();
  private SpeechRecognizer engine;
  private int which = 0, round = 0, strikes = 0, offline = 0, deaf = 0;
  private boolean on, busy, gotText, everText, own = Build.VERSION.SDK_INT >= 33;
  private List<String> last = new ArrayList<>();
  private long began, changed;
  private String lang, problem = "";
  private Recorder recorder;

  Speech(MainActivity app) { this.app = app; }

  void start(String language) {
    stop();
    lang = language;
    on = true;
    strikes = offline = deaf = which = 0;
    findEngines();
    if (engines.isEmpty() && !SpeechRecognizer.isRecognitionAvailable(app)) { over("אין בטלפון שירות זיהוי דיבור. התקינו את אפליקציית Google"); return; }
    if (own) openRecorder();
    tell("start", null, false, null);
    begin();
  }

  void stop() {
    on = false;
    main.removeCallbacksAndMessages(null);
    if (recorder != null) { recorder.close(); recorder = null; }
    dropEngine();
  }

  /** Google's own recogniser first: the default one on some phones, such as Samsung's, may not know Hebrew. */
  private void findEngines() {
    engines.clear();
    String[] order = {"com.google.android.tts", "com.google.android.googlequicksearchbox"};
    List<ResolveInfo> all = app.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
    for (String p : order) for (ResolveInfo r : all) if (r.serviceInfo.packageName.equals(p)) engines.add(new ComponentName(p, r.serviceInfo.name));
    for (ResolveInfo r : all) Log.i("Shining", "speech engine " + r.serviceInfo.packageName + "/" + r.serviceInfo.name);
  }

  private void openRecorder() {
    try { recorder = new Recorder(); recorder.start(); }
    catch (IOException | RuntimeException e) { Log.w("Shining", "own recording", e); recorder = null; own = false; }
  }

  private final Runnable begin = this::begin;
  private final Runnable stuck = () -> { problem = "לא ענה"; Log.w("Shining", "speech engine does not answer"); strike(); dropEngine(); again(300); };

  /** With handed-over sound the recogniser never decides that a sentence is over, so this does. */
  private final Runnable watch = this::watch;
  private void watch() {
    if (!on || !busy) return;
    long now = SystemClock.elapsedRealtime();
    if (recorder != null && (gotText ? now - changed > (recorder.quietTime() > 700 ? 1200 : 3000) || now - began > 40000 : now - began > 20000 && recorder.loudTime() > 3000)) {
      if (!gotText) { strike(); roundOver(); dropEngine(); again(100); return; }
      recorder.disconnect();
      engine.stopListening();
      main.postDelayed(closeRound, 1200);
      return;
    }
    main.postDelayed(watch, 100);
  }
  private final Runnable closeRound = this::closeRound;
  private void closeRound() {   // no final answer came: the latest guess is the answer
    if (!on || !busy) return;
    if (!last.isEmpty()) tell("result", last, true, null);
    roundOver();
    if (engine != null) engine.cancel();
    again(50);
  }

  private void again(int ms) { main.removeCallbacks(begin); if (on) main.postDelayed(begin, ms); }

  private void begin() {
    if (!on || busy) return;
    if (engine == null) {
      engine = which < engines.size() ? SpeechRecognizer.createSpeechRecognizer(app, engines.get(which)) : SpeechRecognizer.createSpeechRecognizer(app);
      engine.setRecognitionListener(this);
    }
    Intent ask = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
      .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
      .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.getPackageName());
    if (recorder != null) {
      try {
        ask.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, recorder.connect())
          .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
          .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
          .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE);
      } catch (IOException e) { ownFailed(); }
    } else quiet();
    busy = true;
    gotText = false;
    last = new ArrayList<>();
    began = changed = SystemClock.elapsedRealtime();
    main.removeCallbacks(watch);
    main.postDelayed(watch, 200);
    round++;
    engine.startListening(ask);
    main.postDelayed(stuck, 6000);
    String name = which < engines.size() ? engines.get(which).getPackageName() : "ברירת מחדל";
    tell("info", null, false, "מנוע: " + name.substring(name.lastIndexOf('.') + 1) + " · הקלטה: " + (recorder != null ? "רציפה" : "רגילה") + (problem.isEmpty() ? "" : " · " + problem));
  }

  /** Hides the start beep, unless music is playing on the phone. */
  private void quiet() {
    AudioManager a = app.getSystemService(AudioManager.class);
    if (a.isMusicActive() || a.isStreamMute(AudioManager.STREAM_MUSIC)) return;
    a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
    new Handler(Looper.getMainLooper()).postDelayed(() -> a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0), 700);
  }

  private void ownFailed() {
    Log.w("Shining", "handing over the sound does not work here; the recogniser records instead");
    own = false;
    if (recorder != null) { recorder.close(); recorder = null; }
    dropEngine();
  }
  // Two rounds with sound and no text: try the next engine, and after the last one let it record by itself.
  private void strike() {
    if (recorder == null || everText || ++strikes < 2) return;
    strikes = 0;
    if (which + 1 < engines.size()) { which++; dropEngine(); } else { which = 0; ownFailed(); }
  }

  private void dropEngine() {
    main.removeCallbacks(stuck);
    main.removeCallbacks(watch);
    main.removeCallbacks(closeRound);
    busy = false;
    if (engine != null) { engine.destroy(); engine = null; }
  }
  private void roundOver() {
    main.removeCallbacks(stuck);
    main.removeCallbacks(watch);
    main.removeCallbacks(closeRound);
    busy = false;
    if (recorder != null) recorder.disconnect();
  }

  void over(String error) {
    stop();
    if (error != null) tell("error", null, false, error);
    tell("end", null, false, null);
  }

  private void tell(String type, List<String> texts, boolean last, String error) {
    try {
      app.event("speech", new JSONObject().put("type", type).put("texts", new JSONArray(texts == null ? new ArrayList<String>() : texts))
        .put("final", last).put("error", error).put("round", round));
    } catch (JSONException e) { /* not possible */ }
  }
  private void words(Bundle b, boolean ended) {
    if (!on || !busy) return;
    List<String> texts = new ArrayList<>();
    List<String> given = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
    if (given != null) for (String t : given) if (t != null && !t.trim().isEmpty()) texts.add(t);
    if (texts.isEmpty()) return;
    gotText = everText = true;
    offline = deaf = 0;
    problem = "";
    if (!ended && !last.isEmpty() && texts.get(0).equals(last.get(0))) return;
    changed = SystemClock.elapsedRealtime();
    last = texts;
    tell("result", texts, ended, null);
  }

  @Override public void onReadyForSpeech(Bundle b) { main.removeCallbacks(stuck); }
  @Override public void onPartialResults(Bundle b) { words(b, false); }
  @Override public void onResults(Bundle b) {
    List<String> t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
    if (t == null || t.isEmpty() || t.get(0) == null || t.get(0).trim().isEmpty()) { closeRound(); return; }   // it sometimes ends with nothing new
    words(b, true);
    roundOver();
    again(20);
  }

  @Override public void onError(int code) {
    if (!on || !busy) return;
    boolean loud = recorder != null && recorder.loudTime() > 1500;
    roundOver();
    Log.i("Shining", "speech round " + round + " ended, code " + code + (loud ? ", there was sound" : ""));
    switch (code) {
      case SpeechRecognizer.ERROR_NO_MATCH: case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
        if (gotText) tell("result", last, true, null); else if (loud) strike();
        again(20);
        break;
      case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: over("not-allowed"); break;
      case SpeechRecognizer.ERROR_NETWORK: case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: case SpeechRecognizer.ERROR_SERVER: case 11:
        problem = "אין קשר לשרת (" + code + ")";
        if (++offline == 3) tell("trouble", null, false, "זיהוי המילים לא מצליח להתחבר לאינטרנט. ממשיך לנסות…");
        dropEngine();
        again(offline > 3 ? 3000 : 500);
        break;
      case 12: case 13:   // this engine has no Hebrew: try the next one
        problem = "אין עברית (" + code + ")";
        dropEngine();
        if (++which > engines.size()) over("language-not-supported"); else again(100);
        break;
      default:            // busy, recording or client trouble
        problem = "שגיאה " + code;
        if (++deaf > 12) { over("מנוע הדיבור של הטלפון מחזיר שגיאה " + code); return; }
        strike();
        dropEngine();
        again(400);
    }
  }
  @Override public void onBeginningOfSpeech() {}
  @Override public void onRmsChanged(float v) { if (recorder == null) app.event("level", String.valueOf(Math.max(0, Math.min(1, (v + 2) / 12)))); }
  @Override public void onBufferReceived(byte[] b) {}
  @Override public void onEndOfSpeech() {}
  @Override public void onEvent(int t, Bundle b) {}

  /** Records all the time. What is said while no round is open waits, up to four seconds, for the next one. */
  private class Recorder {
    private final ArrayDeque<byte[]> waiting = new ArrayDeque<>();
    private volatile boolean open = true;
    private AudioRecord mic;
    private InputStream sample;
    private ParcelFileDescriptor read;
    private OutputStream sink;
    private int loud;
    private float gain = 2;
    private double recent = .02;       // how loud it was lately
    private volatile long spoke = 0;

    @SuppressLint("MissingPermission") void start() throws IOException {
      File test = new File(app.getFilesDir(), "speech.pcm");   // only the test build on the emulator has this
      if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && test.exists()) sample = new BufferedInputStream(new FileInputStream(test));
      else {
        mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, RATE * 2);
        if (mic.getState() != AudioRecord.STATE_INITIALIZED) { mic.release(); throw new IOException("no microphone"); }
        mic.startRecording();
      }
      new Thread(this::record, "record").start();
      new Thread(this::hand, "hand over").start();
    }

    private void record() {
      short[] in = new short[CHUNK];
      byte[] raw = new byte[CHUNK * 2];
      while (open) {
        if (sample != null) {
          SystemClock.sleep(100);
          Arrays.fill(in, (short) 0);
          try { int n = sample.read(raw); for (int i = 0; i + 1 < n; i += 2) in[i / 2] = (short) ((raw[i] & 255) | raw[i + 1] << 8); } catch (IOException e) { /* silence */ }
        } else {
          int n = 0;
          while (open && n < CHUNK) { int k = mic.read(in, n, CHUNK - n); if (k <= 0) { SystemClock.sleep(50); break; } n += k; }
          if (n < CHUNK) continue;
        }
        int peak = 1;
        double sum = 0;
        for (short v : in) { peak = Math.max(peak, Math.abs(v)); sum += (double) v * v; }
        double level = Math.sqrt(sum / CHUNK) / 32768;
        // Lifts quiet voices, slowly up and quickly down, and never enough to distort.
        gain = Math.min(gain * 1.02f, Math.min(6, 20000f / peak));
        byte[] out = new byte[CHUNK * 2];
        for (int i = 0; i < CHUNK; i++) { int v = (int) (in[i] * Math.max(1, gain)); v = Math.max(-32768, Math.min(32767, v)); out[2 * i] = (byte) v; out[2 * i + 1] = (byte) (v >> 8); }
        synchronized (waiting) {
          recent = Math.max(level, recent * .96);
          if (level > .008) loud += 100;
          if (level > Math.max(.006, recent * .3)) spoke = SystemClock.elapsedRealtime();
          waiting.add(out);
          if (waiting.size() > 40) waiting.poll();
          waiting.notifyAll();
        }
        String text = String.valueOf(level * 5);
        main.post(() -> { if (on) app.event("level", text); });
      }
      if (mic != null) { mic.stop(); mic.release(); }
    }

    private void hand() {
      while (open) {
        byte[] next;
        OutputStream to;
        synchronized (waiting) {
          while (open && (sink == null || waiting.isEmpty())) try { waiting.wait(500); } catch (InterruptedException e) { return; }
          if (!open) return;
          next = waiting.poll();
          to = sink;
        }
        try { to.write(next); }
        catch (IOException e) { synchronized (waiting) { waiting.addFirst(next); if (sink == to) sink = null; } }
      }
    }

    /** Opens a new round and returns the end that the recogniser reads. */
    ParcelFileDescriptor connect() throws IOException {
      disconnect();
      ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
      read = pipe[0];
      synchronized (waiting) { loud = 0; sink = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]); waiting.notifyAll(); }
      return read;
    }
    void disconnect() {
      try { if (read != null) read.close(); } catch (IOException e) { /* closed already */ }
      read = null;
      OutputStream old;
      synchronized (waiting) { old = sink; sink = null; }
      try { if (old != null) old.close(); } catch (IOException e) { /* closed already */ }
    }
    long quietTime() { return SystemClock.elapsedRealtime() - spoke; }
    int loudTime() { synchronized (waiting) { return loud; } }
    void close() { open = false; synchronized (waiting) { waiting.notifyAll(); } disconnect(); }
  }
}
