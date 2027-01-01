package bigbrother;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.UIManager;
import static java.nio.file.StandardWatchEventKinds.*;

final class Behavior {
    private static volatile Set<String> categories = Set.of();

    static boolean enabled(String name) { return categories.contains(name); }

    static void start(Policy policy, Path log) {
        categories = Set.copyOf(policy.behavior);
        if (enabled("jvm")) {
            UIManager.addPropertyChangeListener(e -> {
                if (enabled("jvm") && "lookAndFeel".equals(e.getPropertyName()))
                    ExitTrace.activity("jvm-change", null, "key", "lookAndFeel",
                            "from", type(e.getOldValue()), "to", type(e.getNewValue()));
            });
        }
        if (enabled("ui")) {
            Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                if (!(event instanceof WindowEvent window)) return;
                if (event.getID() != WindowEvent.WINDOW_OPENED && event.getID() != WindowEvent.WINDOW_CLOSED) return;
                Window w = window.getWindow();
                ExitTrace.activity(event.getID() == WindowEvent.WINDOW_OPENED ? "window-open" : "window-close",
                        w.getClass().getClassLoader(), "class", type(w), "windowId", System.identityHashCode(w),
                        "ownerId", w.getOwner() == null ? null : System.identityHashCode(w.getOwner()));
            }, AWTEvent.WINDOW_EVENT_MASK);
        }
        if (enabled("jvm")) {
            var previous = snapshot(policy);
            var timer = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "BigBrother-state");
                thread.setDaemon(true);
                return thread;
            });
            timer.scheduleWithFixedDelay(() -> {
                try {
                    snapshot(policy).forEach((key,value) -> {
                        String old = previous.put(key,value);
                        if (!Objects.equals(old,value))
                            ExitTrace.report("jvm-change","key",key,"from",old,"to",value,"sampled",true);
                    });
                } catch (RuntimeException ex) { ExitTrace.report("state-error","error",ex.toString()); }
            }, 200, 200, TimeUnit.MILLISECONDS);
        }
        if (enabled("files") && !policy.watchDirectories.isEmpty()) {
            Thread watcher = new Thread(() -> watch(policy, log), "BigBrother-files");
            watcher.setDaemon(true);
            watcher.start();
        }
    }

    private static String type(Object o) { return o == null ? "(none)" : o.getClass().getName(); }
    private static String identity(Object o) { return type(o) + "@" + Integer.toHexString(System.identityHashCode(o)); }

    private static Map<String,String> snapshot(Policy policy) {
        var state = new HashMap<String,String>();
        state.put("System.out",identity(System.out));
        state.put("System.err",identity(System.err));
        state.put("System.in",identity(System.in));
        state.put("defaultUncaughtExceptionHandler",identity(Thread.getDefaultUncaughtExceptionHandler()));
        state.put("locale",Locale.getDefault().toLanguageTag());
        state.put("timeZone",TimeZone.getDefault().getID());
        for (String key : policy.watchProperties)
            state.put("property." + key,System.getProperty(key,"(unset)"));
        return state;
    }

    private static void watch(Policy policy, Path log) {
        try (var watcher = FileSystems.getDefault().newWatchService()) {
            for (String directory : policy.watchDirectories) {
                Path path = Path.of(directory).toAbsolutePath().normalize();
                if (Files.isSameFile(path, log.getParent())) {
                    ExitTrace.report("file-watch-error","error","Skipping BigBrother output directory","path",path.toString());
                    continue;
                }
                path.register(watcher, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE);
                ExitTrace.report("directory-watched","path",path.toString());
            }
            while (true) {
                var key = watcher.take();
                for (var change : key.pollEvents()) {
                    if (change.kind() == OVERFLOW) ExitTrace.report("file-watch-overflow");
                    else ExitTrace.report("file-change","operation",change.kind().name(),
                            "path",((Path)key.watchable()).resolve((Path)change.context()).toString());
                }
                if (!key.reset()) ExitTrace.report("directory-lost","path",key.watchable().toString());
            }
        } catch (Exception ex) { ExitTrace.report("file-watch-error","error",ex.toString()); }
    }
}
