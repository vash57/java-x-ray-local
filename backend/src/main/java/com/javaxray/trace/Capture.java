package com.javaxray.trace;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/** Reads one output stream of the traced program on its own thread, keeping at most maxChars. */
final class Capture {
    private final StringBuilder text = new StringBuilder();
    private final Thread thread;
    private boolean truncated;

    Capture(InputStream in, int maxChars) {
        thread = new Thread(() -> {
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                char[] buffer = new char[2048];
                int n;
                while ((n = reader.read(buffer)) >= 0) {
                    synchronized (text) {
                        int room = maxChars - text.length();
                        text.append(buffer, 0, Math.max(0, Math.min(n, room)));
                        truncated |= n > room;
                    }
                }
            } catch (IOException closed) {
                // the program ended
            }
        }, "xray-output");
        thread.setDaemon(true);
        thread.start();
    }

    int length() {
        synchronized (text) {
            return text.length();
        }
    }

    String finish() throws InterruptedException {
        thread.join(2000);
        synchronized (text) {
            return truncated ? text + "\n... (output cut off)" : text.toString();
        }
    }
}
