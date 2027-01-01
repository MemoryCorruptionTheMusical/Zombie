package client;

import java.awt.EventQueue;
import java.awt.Toolkit;
import java.awt.event.InvocationEvent;
import java.util.Objects;
import java.util.concurrent.*;

/** A captured Swing destination. Never wait on another queue from an EDT. */
public final class SwingRoute implements Executor, AutoCloseable {
    private final SwingRoute parent;
    private final EventQueue queue;
    private final AutoCloseable context;
    private boolean closed;

    private SwingRoute(SwingRoute parent, AutoCloseable context) {
        this.parent = parent;
        this.context = context;
        this.queue = Toolkit.getDefaultToolkit().getSystemEventQueue();
    }

    /** Capture on the owning side, before handing callbacks to another instance. */
    public static SwingRoute current() {
        return new SwingRoute(null, null);
    }

    // These JVM-wide singletons capture the first caller's access context.
    // Initialize them from the owning UI before the first target uses them.
    CompletableFuture<Void> prepareDesktop() {
        if (isDispatchThread()) {
            warmDesktop();
            return CompletableFuture.completedFuture(null);
        }
        return submit(() -> { warmDesktop(); return null; });
    }

    private static void warmDesktop() {
        javax.imageio.ImageIO.getReaderFormatNames();
        new javax.swing.plaf.basic.BasicSpinnerUI();
    }

    static SwingRoute child(SwingRoute parent) throws Exception {
        var context = AwtContexts.open();
        var route = new SwingRoute(parent, context);
        if (route.isolated() == (route.queue == parent.queue))
            throw new IllegalStateException("Unexpected target Swing queue");
        return route;
    }

    public SwingRoute parent() { return parent; }
    public boolean isolated() { return context != null; }

    public boolean isDispatchThread() {
        return EventQueue.isDispatchThread()
                && Toolkit.getDefaultToolkit().getSystemEventQueue() == queue;
    }

    synchronized void requireOpen() {
        if (closed) throw new RejectedExecutionException("Swing route closed");
    }

    @Override public synchronized void execute(Runnable work) {
        requireOpen();
        queue.postEvent(new InvocationEvent(queue, Objects.requireNonNull(work)));
    }

    public <T> CompletableFuture<T> submit(Callable<T> work) {
        Objects.requireNonNull(work);
        var result = new CompletableFuture<T>();
        execute(() -> {
            try { result.complete(work.call()); }
            catch (Throwable failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    /** Call from the host outside Swing, after target work has finished. */
    @Override public void close() throws Exception {
        if (EventQueue.isDispatchThread()) throw new IllegalStateException("Close outside Swing");
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        if (context != null) context.close();
    }
}
