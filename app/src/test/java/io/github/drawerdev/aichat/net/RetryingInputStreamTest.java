package io.github.drawerdev.aichat.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;

import org.junit.Test;

public class RetryingInputStreamTest {

    private static final String AGAIN = "Read error: ssl=0x1: Resource temporarily unavailable";

    private static class FakeClock implements RetryingInputStream.Clock {
        long now = 0;
        int sleeps = 0;

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public void sleepMs(long ms) throws InterruptedException {
            sleeps++;
            now += ms;
        }
    }

    /** Fails the first {@code failures} reads with the given exception, then returns data. */
    private static class FlakyStream extends InputStream {
        final IOException error;
        final int failures;
        final FakeClock clock;
        final long failCostMs;
        int calls = 0;

        FlakyStream(IOException error, int failures, FakeClock clock, long failCostMs) {
            this.error = error;
            this.failures = failures;
            this.clock = clock;
            this.failCostMs = failCostMs;
        }

        @Override
        public int read() throws IOException {
            if (calls++ < failures) {
                clock.now += failCostMs;
                throw error;
            }
            return 42;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (calls++ < failures) {
                clock.now += failCostMs;
                throw error;
            }
            b[off] = 7;
            return 1;
        }
    }

    @Test
    public void retriesOnceThenSucceeds() throws IOException {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new IOException(AGAIN), 1, clock, 3);
        RetryingInputStream in = new RetryingInputStream(src, clock);
        byte[] buf = new byte[4];
        assertEquals(1, in.read(buf, 0, 4));
        assertEquals(7, buf[0]);
        assertEquals(1, clock.sleeps);
    }

    @Test
    public void singleByteReadAlsoRetries() throws IOException {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new IOException("Try again"), 2, clock, 3);
        RetryingInputStream in = new RetryingInputStream(src, clock);
        assertEquals(42, in.read());
        assertEquals(2, clock.sleeps);
    }

    @Test
    public void givesUpAfterThreeRetries() {
        FakeClock clock = new FakeClock();
        IOException err = new IOException(AGAIN);
        FlakyStream src = new FlakyStream(err, 10, clock, 3);
        RetryingInputStream in = new RetryingInputStream(src, clock);
        try {
            in.read();
            fail();
        } catch (IOException e) {
            assertSame(err, e);
        }
        assertEquals(3, clock.sleeps);
        assertEquals(4, src.calls);
    }

    @Test
    public void otherMessageThrowsAtOnce() {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new IOException("Connection reset"), 1, clock, 3);
        try {
            new RetryingInputStream(src, clock).read();
            fail();
        } catch (IOException e) {
            assertEquals(0, clock.sleeps);
        }
    }

    @Test
    public void nullMessageThrowsAtOnce() {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new IOException(), 1, clock, 3);
        try {
            new RetryingInputStream(src, clock).read();
            fail();
        } catch (IOException e) {
            assertEquals(0, clock.sleeps);
        }
    }

    @Test
    public void socketTimeoutThrowsAtOnce() {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new SocketTimeoutException(AGAIN), 1, clock, 3);
        try {
            new RetryingInputStream(src, clock).read();
            fail();
        } catch (IOException e) {
            assertTrue(e instanceof SocketTimeoutException);
            assertEquals(0, clock.sleeps);
        }
    }

    @Test
    public void slowFailureThrowsAtOnce() {
        FakeClock clock = new FakeClock();
        FlakyStream src = new FlakyStream(new IOException(AGAIN), 1, clock, 1000);
        try {
            new RetryingInputStream(src, clock).read();
            fail();
        } catch (IOException e) {
            assertEquals(0, clock.sleeps);
        }
    }

    @Test
    public void interruptRestoresFlagAndThrowsOriginal() {
        FakeClock clock = new FakeClock() {
            @Override
            public void sleepMs(long ms) throws InterruptedException {
                throw new InterruptedException();
            }
        };
        IOException err = new IOException(AGAIN);
        FlakyStream src = new FlakyStream(err, 1, clock, 3);
        try {
            new RetryingInputStream(src, clock).read();
            fail();
        } catch (IOException e) {
            assertSame(err, e);
            assertTrue(Thread.interrupted());
        }
    }
}
