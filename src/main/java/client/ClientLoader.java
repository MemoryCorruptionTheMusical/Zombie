package client;

import java.io.*;
import java.lang.reflect.Method;
import java.net.*;
import java.util.*;
import java.util.jar.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

public final class ClientLoader {
    private final File target;
    private final CorpseClassLoader loader;
    private List<String> classNames = new ArrayList<>();

    private final SwingRoute swingParent;
    private final CompletableFuture<Void> desktopReady;
    private volatile SwingRoute swing;
    private boolean swingAttempted;
    private CompletableFuture<List<String>> shutdown;
    private final List<AutoCloseable> cleanup = new ArrayList<>();
    private final CompletableFuture<List<String>> settled = new CompletableFuture<>();

    private final List<String> launchArgs;

    public List<String> launchArgs() { return launchArgs; }

    public static ClientLoader forSession(File target, List<String> args) throws Exception {
        return new ClientLoader(target, defaultRoute(), args);
    }

    private static SwingRoute defaultRoute() {
        return Boolean.getBoolean("zombie.swing.isolated") ? SwingRoute.current() : null;
    }

    public ClientLoader(File target) throws Exception {
        this(target, defaultRoute());
    }

    /** A supplied host route opts into a separate Swing context when supported. */
    public ClientLoader(File target, SwingRoute swingParent) throws Exception {
        this(target, swingParent, List.of());
    }

    private ClientLoader(File target, SwingRoute swingParent, List<String> args) throws Exception {
        this.launchArgs = List.copyOf(args);
        this.swingParent = swingParent;
        desktopReady = swingParent == null ? null : swingParent.prepareDesktop();
        this.target = target;

        URL source = classSource(target);

        /*
         * Corpse classes go through CorpseClassLoader so breakpoints can be
         * inserted as those classes are defined.
         */
        loader = new CorpseClassLoader(
            new URL[]{source},
            ClassLoader.getSystemClassLoader()
        );

        enumerateClasses(target);
    }

    public URL classSource(File target) throws Exception {
        if (!target.exists()) {
            throw new IllegalArgumentException(
                "Target does not exist: " + target
            );
        }

        if (target.isDirectory()) {
            return target.toURI().toURL();
        }

        if (target.isFile()
                && target.getName().toLowerCase().endsWith(".jar")) {

            return target.toURI().toURL();
        }

        throw new IllegalArgumentException(
            "Target must be a JAR or class directory: " + target
        );
    }
    public ClientLoader(String path) throws Exception {
        this(new File(path));
    }

    public File target() {
        return target;
    }

    /** Read only the selected target's manifest, never one inherited from the host. */
    public String manifestMainClass() throws IOException {
        Manifest manifest;
        if (target.isDirectory()) {
            File file = new File(target, JarFile.MANIFEST_NAME);
            if (!file.isFile()) return null;
            try (var input = new FileInputStream(file)) {
                manifest = new Manifest(input);
            }
        } else {
            try (var jar = new JarFile(target)) {
                manifest = jar.getManifest();
            }
        }
        if (manifest == null) return null;
        String name = manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
        return name == null || name.isBlank() ? null : name.strip().replace('/', '.');
    }

    public ClassLoader loader() {
        return loader;
    }

    public List<String> classNames() {
        return Collections.unmodifiableList(classNames);
    }

    public Class<?> clazz(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }
    public void enumerateClasses(File target) throws Exception {
        classNames.clear();

        if (target.isDirectory()) {
            enumerateDirectory(target, target);
        } else {
            enumerateJar(target);
        }
    }

    public void enumerateJar(File file) throws Exception {
        try (JarFile jar = new JarFile(file)) {
            Enumeration<JarEntry> entries = jar.entries();

            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();

                if (entry.isDirectory()) {
                    continue;
                }

                String name = entry.getName();

                if (!name.endsWith(".class")
                        || name.equals("module-info.class")) {
                    continue;
                }

                classNames.add(
                    name.substring(0, name.length() - 6)
                        .replace('/', '.')
                );
            }
        }
    }

    public void enumerateDirectory(File root, File directory) {
        File[] files = directory.listFiles();

        if (files == null) {
            return;
        }

        for (File file : files) {
            if (file.isDirectory()) {
                enumerateDirectory(root, file);
                continue;
            }

            if (!file.getName().endsWith(".class")) {
                continue;
            }

            String relative =
            root.toPath()
                .relativize(file.toPath())
                .toString();

            String className =
            relative.substring(0, relative.length() - 6)
                .replace(File.separatorChar, '.');

            if (!className.equals("module-info")) {
                classNames.add(className);
            }
        }
    }
    public SwingRoute swing() {
        var route = swing;
        if (route == null) throw new IllegalStateException("No Swing route initialized");
        return route;
    }

    private synchronized void initializeSwing() throws Exception {
        if (swing != null) {
            swing.requireOpen();
            return;
        }
        if (swingAttempted) throw new IllegalStateException("Swing initialization failed");
        swingAttempted = true;
        swing = SwingRoute.child(swingParent);
        if (swing.isolated()) loader.targetSystem().isolateResources();
        else System.err.println("Separate Swing context unavailable, using host queue");
    }

    public boolean isolatedSwing() {
        var route = swing;
        return route != null && route.isolated();
    }

    /** Target-specific lifecycle work, run in reverse order before tearing down the UI. */
    public synchronized void beforeShutdown(AutoCloseable action) {
        if (shutdown != null) throw new IllegalStateException("Instance closed");
        cleanup.add(Objects.requireNonNull(action));
    }

    /** Final state after giving idle library workers time to exit normally. */
    public CompletableFuture<List<String>> settled() { return settled.copy(); }

    private void runCleanup(ThreadGroup group) throws Exception {
        if (cleanup.isEmpty()) return;
        var actions = List.copyOf(cleanup);
        cleanup.clear();
        var task = new java.util.concurrent.FutureTask<Void>(() -> {
            Exception failure = null;
            for (var action : actions.reversed()) {
                try { action.close(); }
                catch (Exception ex) {
                    if (failure == null) failure = ex;
                    else failure.addSuppressed(ex);
                }
            }
            if (failure != null) throw failure;
            return null;
        });
        var thread = new Thread(group, task, "Zombie-target-cleanup", 0, false);
        thread.setContextClassLoader(loader);
        thread.setDaemon(true);
        thread.start();
        try { task.get(12, TimeUnit.SECONDS); }
        catch (java.util.concurrent.TimeoutException timeout) {
            task.cancel(true);
            throw timeout;
        }
    }

    /** Retire one isolated launch group. Never wait on the host or target EDT. */
    public synchronized CompletableFuture<List<String>> shutdown() {
        if (!isolatedSwing()) throw new IllegalStateException("Requires an isolated Swing instance");
        if (shutdown != null) return shutdown.copy();
        shutdown = new CompletableFuture<>();
        var group = loader.targetSystem().threads();
        var closer = new Thread(group.getParent(), () -> {
            try {
                Exception hookFailure = null;
                try { runCleanup(group); }
                catch (Exception ex) { hookFailure = ex; }
                loader.targetSystem().closeResources();
                swing.close();
                var remaining = drain(group, 3, true);
                if (hookFailure != null) shutdown.completeExceptionally(hookFailure);
                if (!remaining.isEmpty()) {
                    shutdown.complete(remaining);
                    remaining = drain(group, 70, false);
                }
                if (remaining.isEmpty()) loader.close();
                shutdown.complete(remaining);
                settled.complete(remaining);
            } catch (Throwable failure) {
                shutdown.completeExceptionally(failure);
                settled.completeExceptionally(failure);
            }
        }, "Zombie-instance-cleanup", 0, false);
        closer.setDaemon(true);
        closer.setContextClassLoader(ClientLoader.class.getClassLoader());
        closer.start();
        return shutdown.copy();
    }

    private static List<String> drain(ThreadGroup group, int seconds, boolean interrupt) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        var signalled = new HashSet<Thread>();
        while (true) {
            // Include subgroups and workers created while earlier workers exit.
            Thread[] workers = new Thread[Math.max(16, group.activeCount() * 2)];
            int count;
            while ((count = group.enumerate(workers, true)) == workers.length)
                workers = new Thread[workers.length * 2];
            var live = Arrays.stream(workers, 0, count).filter(Thread::isAlive).toList();
            if (live.isEmpty()) return List.of();
            if (System.nanoTime() >= deadline)
                return live.stream().map(t -> t.getName() + "#" + t.threadId()).toList();
            if (interrupt) for (var worker : live) if (signalled.add(worker)) worker.interrupt();
            live.get(0).join(interrupt ? 50 : 500);
        }
    }

    public synchronized Thread launch(String mainClass, String... args) {
        if (shutdown != null) throw new IllegalStateException("Instance closed");
        Thread t = new Thread(loader.targetSystem().threads(), () -> {
                try {
                    if (swingParent != null) {
                        // AppContext captures this thread's loader permanently.
                        // Keep that reference on the host side of AWT's global maps.
                        desktopReady.join();
                        initializeSwing();
                    }
                    Thread.currentThread().setContextClassLoader(loader);

                    Class<?> main = Class.forName(
                    mainClass,
                    true,
                    loader
                );

                    Method m = main.getMethod("main", String[].class);

                    //Challenge the JVM to a fist fight
                    applyBlackMagic();

                    m.invoke(null, (Object) args);

            } catch (Throwable t1) {
                    t1.printStackTrace();
            }
        }, "Zombie-" + mainClass);

        t.setContextClassLoader(swingParent == null ? loader : ClientLoader.class.getClassLoader());
        t.start();

        return t;
    }

    public void applyBlackMagic() throws Exception {
        /*
         * This little bit of code basically prevents an issue where our host
         * program spins up Swing before the target does, so the event dispatcher
         * says:
         *
         *     "Oh yeah okay, my house is blue."
         *
         * Then the target program spins up its own Swing LookAndFeel and says:
         *
         *     "Oh, my house is orange."
         *
         * Then it looks at it, sees that it isn't orange, and dies in a
         * terrible fire.
         *
         * This line of code basically says:
         *
         *     "No, it's a Picasso. Look at it sideways and it'll make sense."
         */

        SwingUtilities.invokeAndWait(() ->
            Thread.currentThread().setContextClassLoader(loader)
        );
    }
}
