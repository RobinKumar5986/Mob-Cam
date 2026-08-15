package com.kgjr.mobcam.helpers;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Audio counterpart of FrameStreamer: a second TCP server the desktop connects
 * to over its own adb forward, carrying raw PCM from the microphone.
 *
 * A separate socket rather than a new message type on 4343 is deliberate. A
 * JPEG frame is tens of kilobytes and a 20 ms audio chunk is hundreds of bytes;
 * sharing one stream would park every chunk behind the frame currently in
 * flight and the audio would lag the video by exactly one frame time.
 *
 * Message layout matches the video stream: [1 byte type][4 bytes BE length][payload]
 *
 * Handshake: AUDIO_HELLO (format JSON) -> ACK -> AUDIO chunks. Capture starts
 * anyway after ACK_TIMEOUT_MS so an older desktop build still gets sound.
 *
 * Chunks are dropped, never queued, whenever the socket is not ready. Late
 * audio is worse than missing audio.
 */
public class AudioStreamer {

    private static final String TAG = "AudioStreamer";
    private static final int PORT = 4344;
    private static final long ACK_TIMEOUT_MS = 3000L;
    private static final int BUFFER_CHUNKS = 4;

    public static final int PROTOCOL_VERSION = 1;

    public static final byte TYPE_AUDIO_HELLO = 0x01;
    public static final byte TYPE_ACK = 0x03;
    public static final byte TYPE_AUDIO = 0x07;
    public static final byte TYPE_BYE = 0x06;

    /** Reports capture and connection state so the UI can show what the mic is doing. */
    public interface Listener {
        void onStatus(String message);

        void onError(String message);
    }

    private final ExecutorService serverExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService readerExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService captureExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService teardownExecutor = Executors.newSingleThreadExecutor();

    private ServerSocket serverSocket;
    private Socket clientSocket;
    private DataOutputStream outputStream;
    private DataInputStream inputStream;

    private volatile boolean running = false;
    private volatile boolean readyToSend = false;
    private volatile boolean released = false;
    private volatile boolean capturing = false;
    private volatile AudioFormatOption format = AudioFormatOption.VOICE_16K;
    private volatile Listener listener;

    private AudioRecord recorder;
    private AcousticEchoCanceler echoCanceler;
    private NoiseSuppressor noiseSuppressor;
    private AutomaticGainControl gainControl;

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /**
     * Sets the capture format. Ignored while streaming, because the desktop
     * opens its output device to match the format announced in the handshake
     * and cannot change it mid-stream.
     */
    public void setFormat(AudioFormatOption option) {
        if (option != null && !running) {
            format = option;
        }
    }

    public AudioFormatOption getFormat() {
        return format;
    }

    public boolean isRunning() {
        return running;
    }

    /** True while the microphone is actually being read. */
    public boolean isCapturing() {
        return capturing;
    }

    public boolean isReleased() {
        return released;
    }

    /** True once the desktop has acknowledged the audio handshake. */
    public boolean isReady() {
        return running && readyToSend && outputStream != null;
    }

    /**
     * Opens the audio port and starts capturing. A released streamer ignores
     * this rather than throwing, matching FrameStreamer.
     */
    public void start() {
        if (running || released) {
            return;
        }
        running = true;
        emitStatus("Mic on, waiting for the desktop...");

        try {
            serveAsync();
            captureAsync();
        } catch (RejectedExecutionException e) {
            running = false;
            Log.w(TAG, "Audio streamer already shut down, not starting", e);
        }
    }

    private void serveAsync() {
        serverExecutor.execute(() -> {
            try {
                ServerSocket server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(PORT));
                serverSocket = server;
                Log.d(TAG, "Waiting for desktop audio client on port " + PORT);

                while (running) {
                    Socket socket = server.accept();
                    Log.d(TAG, "Audio client connected: " + socket.getInetAddress());
                    openClient(socket);
                }
            } catch (IOException e) {
                if (running) {
                    Log.e(TAG, "Audio server error", e);
                    emitError("Audio port " + PORT + " unavailable");
                }
            }
        });
    }

    private void openClient(Socket socket) throws IOException {
        closeClient();
        synchronized (this) {
            clientSocket = socket;
            socket.setTcpNoDelay(true);
            outputStream = new DataOutputStream(socket.getOutputStream());
            inputStream = new DataInputStream(socket.getInputStream());
            readyToSend = false;
        }

        sendHandshake();
        try {
            readerExecutor.execute(this::readLoop);
        } catch (RejectedExecutionException e) {
            return;
        }
        scheduleAckTimeout();
    }

    private void sendHandshake() {
        AudioFormatOption option = format;
        JSONObject json = new JSONObject();
        try {
            json.put("protocolVersion", PROTOCOL_VERSION);
            json.put("sampleRate", option.sampleRate);
            json.put("channels", option.channelCount);
            json.put("encoding", "pcm_s16le");
            json.put("chunkBytes", option.chunkBytes());
            json.put("formatName", option.name());
        } catch (JSONException ignored) {
        }

        try {
            writeMessage(TYPE_AUDIO_HELLO, json.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "Audio handshake write failed", e);
            closeClient();
        }
    }

    /** Starts sending anyway if the desktop never acknowledges. */
    private void scheduleAckTimeout() {
        final Socket socket = clientSocket;
        new Thread(() -> {
            try {
                Thread.sleep(ACK_TIMEOUT_MS);
            } catch (InterruptedException ignored) {
                return;
            }
            if (running && !readyToSend && clientSocket == socket) {
                readyToSend = true;
                emitStatus("No audio ACK, sending anyway");
            }
        }, "mobcam-audio-ack").start();
    }

    private void readLoop() {
        DataInputStream in = inputStream;
        if (in == null) {
            return;
        }
        try {
            while (running) {
                int type = in.read();
                if (type < 0) {
                    return;
                }
                int length = in.readInt();
                if (length < 0 || length > 1024 * 1024) {
                    return;
                }
                byte[] payload = new byte[length];
                in.readFully(payload);

                if (type == TYPE_ACK) {
                    readyToSend = true;
                    emitStatus("Mic streaming " + format.label);
                }
            }
        } catch (EOFException ignored) {
        } catch (IOException e) {
            if (running) {
                Log.w(TAG, "Audio reader stopped", e);
            }
        } finally {
            closeClient();
        }
    }

    // ------------------------------------------------------------- capture

    private void captureAsync() {
        captureExecutor.execute(this::captureLoop);
    }

    /**
     * Reads the microphone continuously and writes each chunk straight to the
     * socket. The read stays running even while no client is connected, so the
     * mic is already warm when the desktop attaches; the chunks are simply
     * discarded until the handshake completes.
     */
    @SuppressLint("MissingPermission")
    private void captureLoop() {
        AudioFormatOption option = format;
        int chunkBytes = option.chunkBytes();

        AudioRecord record = openRecorder(option, chunkBytes);
        if (record == null) {
            emitError("Could not open the microphone");
            running = false;
            return;
        }

        synchronized (this) {
            recorder = record;
        }
        attachEffects(record.getAudioSessionId());

        byte[] buffer = new byte[chunkBytes];
        try {
            record.startRecording();
            capturing = true;
            emitStatus("Mic capturing " + option.label);

            while (running) {
                int read = record.read(buffer, 0, buffer.length);
                if (read <= 0) {
                    if (read == AudioRecord.ERROR_INVALID_OPERATION
                            || read == AudioRecord.ERROR_DEAD_OBJECT) {
                        emitError("Microphone stopped unexpectedly");
                        return;
                    }
                    continue;
                }
                if (!isReady()) {
                    continue;
                }
                try {
                    writeMessage(TYPE_AUDIO, read == buffer.length
                            ? buffer : java.util.Arrays.copyOf(buffer, read));
                } catch (IOException e) {
                    Log.w(TAG, "Audio write failed, dropping chunk", e);
                    closeClient();
                }
            }
        } catch (IllegalStateException e) {
            Log.e(TAG, "Recorder failed", e);
            emitError("Microphone unavailable, another app may be using it");
        } finally {
            capturing = false;
            releaseRecorder();
        }
    }

    @SuppressLint("MissingPermission")
    @Nullable
    private AudioRecord openRecorder(AudioFormatOption option, int chunkBytes) {
        int minBuffer = AudioRecord.getMinBufferSize(option.sampleRate, option.channelMask(),
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) {
            minBuffer = chunkBytes * BUFFER_CHUNKS;
        }
        int bufferSize = Math.max(minBuffer, chunkBytes * BUFFER_CHUNKS);

        // VOICE_COMMUNICATION first: it enables the platform echo canceller, which
        // matters because the phone is usually sitting next to the PC speakers.
        AudioRecord record = tryOpen(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                option, bufferSize);
        if (record == null) {
            record = tryOpen(MediaRecorder.AudioSource.MIC, option, bufferSize);
        }
        return record;
    }

    @SuppressLint("MissingPermission")
    @Nullable
    private AudioRecord tryOpen(int source, AudioFormatOption option, int bufferSize) {
        try {
            AudioRecord record = new AudioRecord(source, option.sampleRate,
                    option.channelMask(), AudioFormat.ENCODING_PCM_16BIT, bufferSize);
            if (record.getState() == AudioRecord.STATE_INITIALIZED) {
                return record;
            }
            record.release();
        } catch (IllegalArgumentException | SecurityException e) {
            Log.w(TAG, "AudioRecord source " + source + " unavailable", e);
        }
        return null;
    }

    /** Enables the platform voice effects when the device offers them. */
    private void attachEffects(int sessionId) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId);
                if (echoCanceler != null) {
                    echoCanceler.setEnabled(true);
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId);
                if (noiseSuppressor != null) {
                    noiseSuppressor.setEnabled(true);
                }
            }
            if (AutomaticGainControl.isAvailable()) {
                gainControl = AutomaticGainControl.create(sessionId);
                if (gainControl != null) {
                    gainControl.setEnabled(true);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Voice effects unavailable", e);
        }
    }

    private void releaseRecorder() {
        AudioRecord record;
        synchronized (this) {
            record = recorder;
            recorder = null;
        }
        releaseEffects();
        if (record == null) {
            return;
        }
        try {
            if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop();
            }
        } catch (IllegalStateException ignored) {
        }
        record.release();
    }

    private void releaseEffects() {
        if (echoCanceler != null) {
            echoCanceler.release();
            echoCanceler = null;
        }
        if (noiseSuppressor != null) {
            noiseSuppressor.release();
            noiseSuppressor = null;
        }
        if (gainControl != null) {
            gainControl.release();
            gainControl = null;
        }
    }

    // --------------------------------------------------------------- socket

    private void writeMessage(byte type, byte[] payload) throws IOException {
        synchronized (this) {
            if (outputStream == null) {
                return;
            }
            outputStream.writeByte(type);
            outputStream.writeInt(payload.length);
            outputStream.write(payload);
            outputStream.flush();
        }
    }

    private void closeClient() {
        synchronized (this) {
            try {
                if (outputStream != null) outputStream.close();
            } catch (IOException ignored) {
            }
            try {
                if (inputStream != null) inputStream.close();
            } catch (IOException ignored) {
            }
            try {
                if (clientSocket != null) clientSocket.close();
            } catch (IOException ignored) {
            }
            outputStream = null;
            inputStream = null;
            clientSocket = null;
            readyToSend = false;
        }
    }

    /**
     * Stops capturing and serving. Safe to call from the main thread: the
     * socket work runs on a worker, like FrameStreamer.stop().
     */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        final ServerSocket server = serverSocket;
        serverSocket = null;
        emitStatus("Mic off");

        submitTeardown(() -> {
            try {
                if (outputStream != null) {
                    writeMessage(TYPE_BYE, new byte[0]);
                }
            } catch (IOException ignored) {
            }
            closeClient();
            try {
                if (server != null) server.close();
            } catch (IOException ignored) {
            }
        });
    }

    private void submitTeardown(Runnable task) {
        try {
            teardownExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            new Thread(task, "mobcam-audio-teardown").start();
        }
    }

    /** Final teardown for onDestroyView; cannot be restarted afterwards. */
    public void release() {
        if (released) {
            return;
        }
        released = true;
        stop();
        running = false;
        // shutdown, not shutdownNow: the queued teardown task must still run.
        teardownExecutor.shutdown();
        serverExecutor.shutdownNow();
        readerExecutor.shutdownNow();
        captureExecutor.shutdownNow();
        listener = null;
    }

    private void emitStatus(String message) {
        Listener current = listener;
        if (current != null) {
            current.onStatus(message);
        }
    }

    private void emitError(String message) {
        Listener current = listener;
        if (current != null) {
            current.onError(message);
        }
    }
}
