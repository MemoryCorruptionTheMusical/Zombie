package script;

import console.ConsoleBus;
import client.SwingRoute;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Undefined;
import script.API;

public class ScriptRunner {
    private final SwingRoute owner = SwingRoute.current();
    public RhinoUtil rhino;
    public ConsoleBus console;
    public Thread thread;
    public volatile boolean running;
    public volatile boolean stopRequested;
    public List<ScriptGUI> windows = new CopyOnWriteArrayList<>();
    public API api;

    public ScriptRunner(RhinoUtil rhino, ConsoleBus console, API api) {
        this.rhino = rhino;
        this.console = console;
        this.api = api;
        install();
    }

    private static long millis(Object value, long minimum) {
        double n = Context.toNumber(value);
        if (!Double.isFinite(n) || n < minimum || n != Math.floor(n) || n > Long.MAX_VALUE)
            throw Context.reportRuntimeError("Invalid duration in milliseconds");
        return (long) n;
    }

    public void install() {
        rhino.function("running", args -> running && !stopRequested);
        rhino.function("waitUntil", args -> {
            if (args.length < 1 || args.length > 3 || !(args[0] instanceof org.mozilla.javascript.Function fn))
                throw Context.reportRuntimeError("Expected waitUntil(predicate[, timeoutMs[, pollMs]])");
            long timeout = args.length > 1 ? millis(args[1], 0) : 10000;
            long poll = args.length > 2 ? millis(args[2], 1) : 100;
            Context cx = Context.getCurrentContext();
            try {
                return Waits.until(() -> {
                    if (stopRequested) throw new ScriptStoppedException();
                    Object result = fn.call(cx, rhino.scope, rhino.scope, new Object[0]);
                    if (result instanceof org.mozilla.javascript.Wrapper wrapper) result = wrapper.unwrap();
                    return Context.toBoolean(result);
                }, timeout, poll);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new ScriptStoppedException();
            }
        });
        rhino.function("sleep", args -> {
                long ms = args.length == 0 ? 0 : (long) Context.toNumber(args[0]);
                if (ms < 0) ms = 0;
                try { Thread.sleep(ms); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                if (stopRequested) throw new ScriptStoppedException();
                return null;
        });
        rhino.function("gui", args -> {
                String title = args.length == 0 ? "Zombie Script" : Context.toString(args[0]);
                ScriptGUI gui = new ScriptGUI(title, owner);
                windows.add(gui);
                return gui;
        });

    }

    public void run(String source) {
        run(source, "<console>");
    }

    public synchronized void run(String source, String sourceName) {
        String instanceName =
        api.active() == null
            ? null
            : api.active().name;

        if (running) {
            console.error(
                instanceName,
                "script",
                "A script is already running"
            );
            return;
        }

        stopRequested = false;

        running = true;
        thread = new Thread(() -> {
                bigbrother.ExitTrace.scriptStarted(instanceName, sourceName, source, ScriptRunner::scriptLocation);
                Throwable failure = null;
                boolean stopped = false;

                console.info(
                instanceName,
                "script",
                "Script started"
            );

                rhino.setPrintOutput(
                text -> console.script(instanceName, text)
            );

                try {
                    Object result = rhino.eval(source, sourceName);

                    if (result != null && result != Undefined.instance) {
                        console.script(
                        instanceName,
                        "=> " + Context.toString(result)
                    );
                }

                    if (!stopRequested) {
                    console.success(
                        instanceName,
                        "script",
                        "Script finished"
                    );
                }

            } catch (ScriptStoppedException ex) {
                    stopped = true;
                    console.warn(
                    instanceName,
                    "script",
                    "Script stopped"
                );

            } catch (Throwable ex) {
                    if (stopRequested || Thread.currentThread().isInterrupted()) {
                        stopped = true;
                        console.warn(
                        instanceName,
                        "script",
                        "Script stopped"
                    );
                } else {
                        failure = ex;
                        console.error(
                        instanceName,
                        "script",
                        ex.toString()
                    );
                }

            } finally {
                    synchronized (ScriptRunner.this) {
                        String outcome = (stopped || stopRequested) ? "stopped" : failure == null ? "returned" : "threw";
                        var error = failure instanceof org.mozilla.javascript.RhinoException ex ? ex : null;
                        bigbrother.ExitTrace.scriptEnded(instanceName, sourceName, outcome, failure,
                                error == null ? null : error.sourceName(), error == null ? 0 : error.lineNumber());
                        try { closeWindows(); }
                        finally { running = false; stopRequested = false; }
                    }
            }
        }, "Zombie-Script");

        thread.start();
    }
    // Read the Rhino context belonging to this runner's defining loader.
    private static StackTraceElement scriptLocation() {
        var frames = new org.mozilla.javascript.EvaluatorException("exit trace").getScriptStack();
        if (frames.length == 0) return null;
        var frame = frames[0];
        return new StackTraceElement("Rhino", "script", frame.fileName, frame.lineNumber);
    }

    public synchronized void stop() {
        if (!running) return;
        stopRequested = true;
        if (thread != null) thread.interrupt();
    }

    public void closeWindows() {
        for (ScriptGUI gui : windows) gui.close();
        windows.clear();
    }

    public static class ScriptStoppedException extends RuntimeException {}
}
