package com.kgjr.mobcam.helpers;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.ImageProxy;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * TCP server the desktop connects to over adb forward.
 *
 * Message layout: [1 byte type][4 bytes big-endian length][payload]
 *
 * Handshake: the phone sends HELLO (all settings) and BACKGROUND (the selected
 * image) as soon as a client connects, then waits for the desktop's ACK before
 * any frame is sent. If no ACK arrives within ACK_TIMEOUT_MS the stream starts
 * anyway, so an older desktop build still works.
 */
public class FrameStreamer {

    private static final String TAG = "FrameStreamer";
    private static final int PORT = 4343;
    private static final int JPEG_QUALITY = 100;
    private static final long ACK_TIMEOUT_MS = 4000L;

    public static final int PROTOCOL_VERSION = 1;

    public static final byte TYPE_HELLO = 0x01;
    public static final byte TYPE_BACKGROUND = 0x02;
    public static final byte TYPE_ACK = 0x03;
    public static final byte TYPE_FRAME = 0x04;
    public static final byte TYPE_SETTINGS = 0x05;
    public static final byte TYPE_BYE = 0x06;

    /** Reports handshake progress so the UI can show whether the PC took over. */
    public interface Listener {
        void onClientConnected(String address);

        void onReady(String mode, int outputWidth, int outputHeight, String aiStatus);

        void onHandshakeTimeout();

        void onClientDisconnected();
    }

    private final ExecutorService serverExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService readerExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService teardownExecutor = Executors.newSingleThreadExecutor();

    private ServerSocket serverSocket;
    private Socket clientSocket;
    private DataOutputStream outputStream;
    private DataInputStream inputStream;

    private volatile boolean running = false;
    private volatile boolean readyToSend = false;
    private volatile boolean released = false;
    private volatile ConfigPayload config;
    private volatile Listener listener;

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /** True once the desktop has acknowledged the handshake. */
    public boolean isReady() {
        return running && readyToSend && outputStream != null;
    }

    /** True once release() has run; the streamer cannot serve again after that. */
    public boolean isReleased() {
        return released;
    }

    /**
     * Starts the server and serves clients until stop() is called. A released
     * streamer ignores this instead of throwing, so a stale reference held past
     * a view teardown cannot crash the caller.
     */
    public void start(@Nullable ConfigPayload payload) {
        if (running || released) {
            return;
        }
        running = true;
        config = payload;

        try {
            serveAsync();
        } catch (RejectedExecutionException e) {
            running = false;
            Log.w(TAG, "Streamer already shut down, not starting", e);
        }
    }

    private void serveAsync() {
        serverExecutor.execute(() -> {
            try {
                ServerSocket server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(PORT));
                serverSocket = server;
                Log.d(TAG, "Waiting for desktop client on port " + PORT);

                while (running) {
                    Socket socket = serverSocket.accept();
                    Log.d(TAG, "Client connected: " + socket.getInetAddress());
                    openClient(socket);
                }
            } catch (IOException e) {
                if (running) {
                    Log.e(TAG, "Server error", e);
                }
            }
        });
    }

    /** Replaces the handshake payload used for the next client connection. */
    public void setConfig(@Nullable ConfigPayload payload) {
        config = payload;
    }

    /**
     * Stores a new payload and, when a client is already connected, pushes the
     * changed settings and background image without dropping the stream.
     */
    public void updateConfig(@Nullable ConfigPayload payload) {
        config = payload;
        if (payload == null || outputStream == null) {
            return;
        }
        try {
            writeMessage(TYPE_SETTINGS, payload.helloJson.getBytes(StandardCharsets.UTF_8));
            if (payload.backgroundJpeg != null) {
                writeMessage(TYPE_BACKGROUND, payload.backgroundJpeg);
            }
        } catch (IOException e) {
            Log.w(TAG, "Config update failed", e);
            closeClient();
        }
    }

    private void openClient(Socket socket) throws IOException {
        closeClient();
        synchronized (this) {
            clientSocket = socket;
            outputStream = new DataOutputStream(socket.getOutputStream());
            inputStream = new DataInputStream(socket.getInputStream());
            readyToSend = false;
        }

        Listener current = listener;
        if (current != null) {
            current.onClientConnected(String.valueOf(socket.getInetAddress()));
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
        ConfigPayload payload = config;
        if (payload == null) {
            readyToSend = true;
            return;
        }
        try {
            writeMessage(TYPE_HELLO, payload.helloJson.getBytes(StandardCharsets.UTF_8));
            if (payload.backgroundJpeg != null) {
                writeMessage(TYPE_BACKGROUND, payload.backgroundJpeg);
            }
        } catch (IOException e) {
            Log.w(TAG, "Handshake write failed", e);
            closeClient();
        }
    }

    /** Starts sending frames anyway if the desktop never acknowledges. */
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
                Listener current = listener;
                if (current != null) {
                    current.onHandshakeTimeout();
                }
            }
        }, "mobcam-ack-timeout").start();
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
                if (length < 0 || length > 32 * 1024 * 1024) {
                    return;
                }
                byte[] payload = new byte[length];
                in.readFully(payload);

                if (type == TYPE_ACK) {
                    handleAck(new String(payload, StandardCharsets.UTF_8));
                }
            }
        } catch (EOFException ignored) {
        } catch (IOException e) {
            if (running) {
                Log.w(TAG, "Reader stopped", e);
            }
        } finally {
            closeClient();
        }
    }

    private void handleAck(String json) {
        readyToSend = true;
        Listener current = listener;
        if (current == null) {
            return;
        }
        try {
            JSONObject obj = new JSONObject(json);
            current.onReady(
                    obj.optString("mode", "phone"),
                    obj.optInt("outputWidth", 0),
                    obj.optInt("outputHeight", 0),
                    obj.optString("ai", ""));
        } catch (Exception e) {
            current.onReady("phone", 0, 0, "");
        }
    }

    /** Sends a JPEG frame, dropping it while the handshake is still pending. */
    public void sendFrame(@NonNull byte[] jpegBytes) {
        if (!isReady()) {
            return;
        }
        try {
            writeMessage(TYPE_FRAME, jpegBytes);
        } catch (IOException e) {
            Log.w(TAG, "Client disconnected or write failed, dropping frame", e);
            closeClient();
        }
    }

    /** Converts and sends a raw camera frame; kept for direct ImageProxy callers. */
    public void sendFrame(@NonNull ImageProxy imageProxy) {
        if (!isReady()) {
            imageProxy.close();
            return;
        }
        try {
            writeMessage(TYPE_FRAME, imageProxyToJpeg(imageProxy));
        } catch (IOException e) {
            Log.w(TAG, "Client disconnected or write failed, dropping frame", e);
            closeClient();
        } finally {
            imageProxy.close();
        }
    }

    /** Pushes a live settings change to the desktop mid-stream. */
    public void sendSettings(@NonNull String json) {
        if (outputStream == null) {
            return;
        }
        try {
            writeMessage(TYPE_SETTINGS, json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "Settings write failed", e);
            closeClient();
        }
    }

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

    private byte[] imageProxyToJpeg(ImageProxy imageProxy) {
        ImageProxy.PlaneProxy[] planes = imageProxy.getPlanes();

        ByteBuffer yBuffer = planes[0].getBuffer();
        ByteBuffer uBuffer = planes[1].getBuffer();
        ByteBuffer vBuffer = planes[2].getBuffer();

        int ySize = yBuffer.remaining();
        int uSize = uBuffer.remaining();
        int vSize = vBuffer.remaining();

        byte[] nv21 = new byte[ySize + uSize + vSize];
        yBuffer.get(nv21, 0, ySize);
        vBuffer.get(nv21, ySize, vSize);
        uBuffer.get(nv21, ySize + vSize, uSize);

        YuvImage yuvImage = new YuvImage(nv21, ImageFormat.NV21,
                imageProxy.getWidth(), imageProxy.getHeight(), null);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuvImage.compressToJpeg(
                new Rect(0, 0, imageProxy.getWidth(), imageProxy.getHeight()),
                JPEG_QUALITY, out);
        return out.toByteArray();
    }

    private void closeClient() {
        Listener current = listener;
        boolean had;
        synchronized (this) {
            had = clientSocket != null;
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
        if (had && current != null) {
            current.onClientDisconnected();
        }
    }

    /**
     * Stops serving. Safe to call from the main thread: writing the goodbye byte
     * and closing the sockets are network operations, so they run on a worker.
     */
    public void stop() {
        running = false;
        final ServerSocket server = serverSocket;
        serverSocket = null;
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

    /**
     * Runs teardown off the caller's thread. Falls back to a plain thread if the
     * executor is already shut down, so a second stop() after release() still
     * closes its sockets instead of throwing RejectedExecutionException.
     */
    private void submitTeardown(Runnable task) {
        try {
            teardownExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            new Thread(task, "mobcam-teardown").start();
        }
    }

    /**
     * Final teardown for onDestroyView; the streamer cannot be restarted after
     * this. Safe to call more than once, which a re-entrant fragment destroy does.
     */
    public void release() {
        if (released) {
            return;
        }
        released = true;
        stop();
        // shutdown, not shutdownNow: the teardown task queued above must still run
        teardownExecutor.shutdown();
        serverExecutor.shutdownNow();
        readerExecutor.shutdownNow();
    }
}