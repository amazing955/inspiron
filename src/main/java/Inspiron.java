import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.*;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public class Inspiron {

    private final BlockingQueue<String> recognizedQueue = new LinkedBlockingQueue<>();

    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean awaitingCommand = new AtomicBoolean(false);

    // 🔥 NEW: prevents AI voice from being recognized
    private final AtomicBoolean isSpeaking = new AtomicBoolean(false);

    private final String WAKE_WORD = "clinton";

    private final String VOSK_MODEL_PATH;

    private final String OLLAMA_URL = "http://localhost:11434/api/generate";
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public Inspiron() {
        String path = System.getProperty("vosk.model.path");
        if (path == null || path.isBlank())
            path = System.getenv("VOSK_MODEL_PATH");

        if (path == null || path.isBlank()) {
            File libDir = new File("lib");
            if (libDir.exists()) {
                File[] children = libDir.listFiles();
                if (children != null) {
                    for (File f : children) {
                        if (f.isDirectory() && f.getName().toLowerCase().startsWith("vosk-model")) {
                            path = f.getAbsolutePath();
                            break;
                        }
                    }
                }
            }
        }

        if (path == null || path.isBlank())
            path = "model";

        VOSK_MODEL_PATH = path;
    }

    public static void main(String[] args) {
        new Inspiron().start();
    }

    public void start() {
        Thread micThread = new Thread(this::listenForSpeech);
        micThread.setDaemon(true);
        micThread.start();

        System.out.println("Assistant started. Say 'clinton' to wake me.");

        try {
            while (running.get()) {

                String utterance = recognizedQueue.take();
                if (utterance == null || utterance.isBlank()) continue;

                System.out.println("Heard: " + utterance);

                if (!awaitingCommand.get()) {

                    if (detectWakeWord(utterance)) {
                        awaitingCommand.set(true);
                        speak("Yes?");
                    }

                } else {

                    if (utterance.equalsIgnoreCase("exit")) {
                        speak("Goodbye");
                        running.set(false);
                        break;
                    }

                    String response = sendToOllama(utterance);
                    System.out.println("AI: " + response);
                    speak(response);

                    awaitingCommand.set(false);
                }
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        System.out.println("Assistant stopped.");
    }

    public void listenForSpeech() {

        Model model = null;
        TargetDataLine line = null;
        Recognizer recognizer = null;

        try {

            System.out.println("Loading model: " + VOSK_MODEL_PATH);
            model = new Model(VOSK_MODEL_PATH);

            float sampleRate = 16000f;
            recognizer = new Recognizer(model, sampleRate);

            AudioFormat format = new AudioFormat(sampleRate, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);

            line = (TargetDataLine) AudioSystem.getLine(info);
            line.open(format);
            line.start();

            byte[] buffer = new byte[4096];

            while (running.get()) {

                // 🔥 IMPORTANT FIX
                if (isSpeaking.get()) {
                    Thread.sleep(100);
                    continue;
                }

                int bytesRead = line.read(buffer, 0, buffer.length);
                if (bytesRead <= 0) continue;

                if (recognizer.acceptWaveForm(buffer, bytesRead)) {
                    String result = recognizer.getResult();
                    String text = extractText(result);
                    if (text != null && !text.isBlank()) {
                        recognizedQueue.offer(text);
                    }
                }
            }

        } catch (Exception e) {
            System.err.println("Microphone error: " + e.getMessage());
        } finally {
            if (recognizer != null) recognizer.close();
            if (model != null) model.close();
            if (line != null) {
                line.stop();
                line.close();
            }
        }
    }

    public String sendToOllama(String prompt) {
        try {

            String json = "{"
                    + "\"model\":\"llama3\","
                    + "\"prompt\":\"" + escape(prompt) + "\","
                    + "\"stream\":false"
                    + "}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(OLLAMA_URL))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200)
                return "AI unavailable.";

            return response.body();

        } catch (Exception e) {
            return "Error contacting AI.";
        }
    }

    // 🔥 UPDATED SPEAK METHOD
    public void speak(String text) {

        if (text == null || text.isBlank()) return;

        try {
            isSpeaking.set(true); // stop listening

            String safe = text.replace("'", "''");

            String ps =
                    "Add-Type -AssemblyName System.Speech; " +
                    "(New-Object System.Speech.Synthesis.SpeechSynthesizer).Speak('" +
                    safe + "')";

            Runtime.getRuntime().exec(
                    new String[]{"powershell", "-Command", ps}
            );

            Thread.sleep(800);

        } catch (Exception ignored) {
        } finally {
            isSpeaking.set(false); // resume listening
        }
    }

    public boolean detectWakeWord(String text) {
        return text.toLowerCase().contains(WAKE_WORD);
    }

    private String extractText(String json) {
        int idx = json.indexOf("\"text\"");
        if (idx < 0) return null;
        int start = json.indexOf("\"", idx + 7);
        int end = json.indexOf("\"", start + 1);
        if (start < 0 || end < 0) return null;
        return json.substring(start + 1, end);
    }

    private String escape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n");
    }
}