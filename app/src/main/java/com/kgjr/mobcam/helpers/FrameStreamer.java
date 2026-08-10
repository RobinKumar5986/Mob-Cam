package com.kgjr.mobcam.helpers;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.camera.core.ImageProxy;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FrameStreamer {

    private static final String TAG = "FrameStreamer";
    private static final int PORT = 4343;
    private static final int JPEG_QUALITY = 100;

    private final ExecutorService serverExecutor = Executors.newSingleThreadExecutor();

    private ServerSocket serverSocket;
    private Socket clientSocket;
    private DataOutputStream outputStream;

    private volatile boolean running = false;

    public void start() {
        if (running) return;
        running = true;

        serverExecutor.execute(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                Log.d(TAG, "Waiting for desktop client on port " + PORT);

                while (running) {
                    Socket socket = serverSocket.accept();
                    Log.d(TAG, "Client connected: " + socket.getInetAddress());
                    clientSocket = socket;
                    outputStream = new DataOutputStream(socket.getOutputStream());
                }
            } catch (IOException e) {
                if (running) {
                    Log.e(TAG, "Server error", e);
                }
            }
        });
    }

    /** Kept for callers that still hand over a raw camera ImageProxy directly. */
    public void sendFrame(@NonNull ImageProxy imageProxy) {
        if (!running || outputStream == null) {
            imageProxy.close();
            return;
        }

        try {
            byte[] jpegBytes = imageProxyToJpeg(imageProxy);
            writeFrame(jpegBytes);
        } catch (IOException e) {
            Log.w(TAG, "Client disconnected or write failed, dropping frame", e);
            closeClient();
        } finally {
            imageProxy.close();
        }
    }

    /** Used by the ImageProcessor pipeline, which already produces JPEG bytes from a Bitmap. */
    public void sendFrame(@NonNull byte[] jpegBytes) {
        if (!running || outputStream == null) {
            return;
        }

        try {
            writeFrame(jpegBytes);
        } catch (IOException e) {
            Log.w(TAG, "Client disconnected or write failed, dropping frame", e);
            closeClient();
        }
    }

    private void writeFrame(byte[] jpegBytes) throws IOException {
        synchronized (this) {
            if (outputStream != null) {
                outputStream.writeInt(jpegBytes.length);
                outputStream.write(jpegBytes);
                outputStream.flush();
            }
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

        YuvImage yuvImage = new YuvImage(
                nv21,
                ImageFormat.NV21,
                imageProxy.getWidth(),
                imageProxy.getHeight(),
                null
        );

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuvImage.compressToJpeg(
                new Rect(0, 0, imageProxy.getWidth(), imageProxy.getHeight()),
                JPEG_QUALITY,
                out
        );

        return out.toByteArray();
    }

    private void closeClient() {
        synchronized (this) {
            try {
                if (outputStream != null) outputStream.close();
            } catch (IOException ignored) {}
            try {
                if (clientSocket != null) clientSocket.close();
            } catch (IOException ignored) {}
            outputStream = null;
            clientSocket = null;
        }
    }

    public void stop() {
        running = false;
        closeClient();
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {}
        serverSocket = null;
    }
}