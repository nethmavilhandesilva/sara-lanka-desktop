package lk.saralanka.desktop.data;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Work the cashier does not wait for. Every job holds the {@link DataLock} while it uses the records. */
public class BackgroundJobs implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(BackgroundJobs.class.getName());

    private final DataLock lock;
    private final AtomicInteger running = new AtomicInteger();
    private final ExecutorService threads = Executors.newCachedThreadPool(job -> {
        Thread thread = new Thread(job, "background");
        thread.setDaemon(true);
        return thread;
    });

    public BackgroundJobs(DataLock lock) {
        this.lock = lock;
    }

    public void start(Runnable job) {
        running.incrementAndGet();
        threads.execute(() -> {
            try {
                lock.locked(() -> {
                    job.run();
                    return null;
                });
            } catch (ApiException e) {
                LOG.log(Level.FINE, "Tried again later", e);
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, "Background job failed", e);
            } finally {
                running.decrementAndGet();
            }
        });
    }

    /** True when nothing is running. */
    public boolean isIdle() {
        return running.get() == 0;
    }

    @Override
    public void close() {
        threads.shutdownNow();
    }
}
