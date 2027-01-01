package bigbrother;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.concurrent.*;

/** One ordered consumer for retained events. A full queue backpressures the observer. */
final class TimelineWorker implements AutoCloseable {
    private final Timeline timeline;
    private final BlockingQueue<JsonObject> pending;
    private final Thread worker;
    private volatile boolean closing;

    TimelineWorker(Timeline timeline, Policy policy) {
        this.timeline = timeline;
        pending = new ArrayBlockingQueue<>(policy.queueCapacity);
        worker = new Thread(this::run, "BigBrother-human");
        worker.setDaemon(true);
        if (policy.humanLog) worker.start();
    }

    void accept(JsonObject record) throws IOException {
        try {
            while (!closing && worker.isAlive())
                if (pending.offer(record, 50, TimeUnit.MILLISECONDS)) return;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
    }

    private void run() {
        try {
            long last = System.nanoTime();
            while (!closing || !pending.isEmpty()) {
                var item = pending.poll(50, TimeUnit.MILLISECONDS);
                if (item != null) timeline.write(item);
                if (System.nanoTime() - last >= 50_000_000L) {
                    timeline.flushIdle();
                    last = System.nanoTime();
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            System.err.println("BigBrother human log stopped: " + ex);
        }
    }

    @Override public void close() throws InterruptedException {
        closing = true;
        worker.join();
    }
}
