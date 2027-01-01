package lk.saralanka.desktop.data;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Only one request works on the records at a time. While a request waits for the server it gives the lock up,
 * so entering bills never waits for the internet.
 */
public class DataLock {

    private final ReentrantLock lock = new ReentrantLock(true);

    public <T> T locked(Supplier<T> work) {
        lock.lock();
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    /** Runs something slow without the lock. */
    public <T> T unlocked(Supplier<T> slowWork) {
        int holds = lock.getHoldCount();
        for (int i = 0; i < holds; i++) {
            lock.unlock();
        }
        try {
            return slowWork.get();
        } finally {
            for (int i = 0; i < holds; i++) {
                lock.lock();
            }
        }
    }
}
