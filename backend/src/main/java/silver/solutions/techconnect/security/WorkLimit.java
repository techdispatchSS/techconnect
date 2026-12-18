package silver.solutions.techconnect.security;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import silver.solutions.techconnect.exception.ApiException;

/**
 * How much of one kind of heavy work may run at once, so a rush of it can't take the memory or
 * processor everyone else needs. The rest wait their turn, first come first served, and are told
 * to try again (503) if it doesn't come in time. Take it before opening a transaction: waiting
 * with a database connection in hand would only move the queue there.
 */
public final class WorkLimit {

    private final Semaphore permits;
    private final int capacity;
    private final Duration patience;
    private final String busyMessage;

    public WorkLimit(int capacity, Duration patience, String busyMessage) {
        this.capacity = capacity;
        this.permits = new Semaphore(capacity, true);
        this.patience = patience;
        this.busyMessage = busyMessage;
    }

    public <T> T run(Supplier<T> work) {
        int taken = acquire(1);
        try {
            return work.get();
        } finally {
            release(taken);
        }
    }

    /** Returns what was taken, to give back to {@link #release}: never more than there is. */
    public int acquire(int weight) {
        int wanted = Math.clamp(weight, 1, capacity);
        try {
            if (permits.tryAcquire(wanted, patience.toMillis(), TimeUnit.MILLISECONDS)) {
                return wanted;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, busyMessage);
    }

    public void release(int taken) {
        permits.release(taken);
    }
}
