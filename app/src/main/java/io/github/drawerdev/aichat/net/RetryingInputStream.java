package io.github.drawerdev.aichat.net;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;

/**
 * Re-reads the same connection when a read fails at once with a transient
 * "Resource temporarily unavailable" / "Try again" error (seen on the very first
 * read after app start on some TLS stacks). Real timeouts are passed through.
 */
final class RetryingInputStream extends FilterInputStream {

    interface Clock {
        long nowMs();

        void sleepMs(long ms) throws InterruptedException;
    }

    static final int MAX_RETRIES = 3;
    static final long RETRY_WAIT_MS = 100L;
    static final long QUICK_FAIL_LIMIT_MS = 1000L;

    private static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long nowMs() {
            return System.currentTimeMillis();
        }

        @Override
        public void sleepMs(long ms) throws InterruptedException {
            Thread.sleep(ms);
        }
    };

    private final Clock clock;

    RetryingInputStream(InputStream in) {
        this(in, SYSTEM_CLOCK);
    }

    RetryingInputStream(InputStream in, Clock clock) {
        super(in);
        this.clock = clock;
    }

    @Override
    public int read() throws IOException {
        int retries = 0;
        while (true) {
            long start = clock.nowMs();
            try {
                return in.read();
            } catch (IOException e) {
                retries = checkRetry(e, start, retries);
            }
        }
    }

    @Override
    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int retries = 0;
        while (true) {
            long start = clock.nowMs();
            try {
                return in.read(b, off, len);
            } catch (IOException e) {
                retries = checkRetry(e, start, retries);
            }
        }
    }

    /** Returns the new retry count after waiting, or throws the original exception. */
    private int checkRetry(IOException e, long start, int retries) throws IOException {
        if (retries >= MAX_RETRIES || !isTransient(e) || clock.nowMs() - start >= QUICK_FAIL_LIMIT_MS) {
            throw e;
        }
        try {
            clock.sleepMs(RETRY_WAIT_MS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw e;
        }
        return retries + 1;
    }

    static boolean isTransient(IOException e) {
        if (e instanceof SocketTimeoutException) {
            return false;
        }
        String msg = e.getMessage();
        if (msg == null) {
            return false;
        }
        return msg.contains("Resource temporarily unavailable") || msg.contains("Try again");
    }
}
