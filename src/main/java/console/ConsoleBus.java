package console;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class ConsoleBus {

    public List<Consumer<ConsoleMessage>> listeners = new CopyOnWriteArrayList<>();

    public void listen(Consumer<ConsoleMessage> listener) { listeners.add(listener); }
    public void remove(Consumer<ConsoleMessage> listener) { listeners.remove(listener); }

    public void post(String source, ConsoleLevel level, String text) {
        post(null, source, level, text);
    }

    public void post(String instance, String source, ConsoleLevel level, String text) {
        post(instance, source, level, text, false);
    }

    public void capturedStdout(String text) {
        post(null, "system", ConsoleLevel.INFO, text, true);
    }

    private void post(String instance, String source, ConsoleLevel level, String text, boolean stdout) {
        ConsoleMessage message =
        new ConsoleMessage(instance, source, level, text);

        bigbrother.ExitTrace.consoleMessage(message.instance, message.source, message.level.name(), message.text, stdout);
        for (Consumer<ConsoleMessage> listener : listeners) {
            listener.accept(message);
        }
    }

    public void trace(String source, String text) {
        post(source, ConsoleLevel.TRACE, text);
    }

    public void info(String source, String text) {
        post(source, ConsoleLevel.INFO, text);
    }

    public void success(String source, String text) {
        post(source, ConsoleLevel.SUCCESS, text);
    }

    public void warn(String source, String text) {
        post(source, ConsoleLevel.WARN, text);
    }

    public void error(String source, String text) {
        post(source, ConsoleLevel.ERROR, text);
    }

    public void script(String text) {
        post("script", ConsoleLevel.SCRIPT, text);
    }

    // Instance-aware versions

    public void trace(String instance, String source, String text) {
        post(instance, source, ConsoleLevel.TRACE, text);
    }

    public void info(String instance, String source, String text) {
        post(instance, source, ConsoleLevel.INFO, text);
    }

    public void success(String instance, String source, String text) {
        post(instance, source, ConsoleLevel.SUCCESS, text);
    }

    public void warn(String instance, String source, String text) {
        post(instance, source, ConsoleLevel.WARN, text);
    }

    public void error(String instance, String source, String text) {
        post(instance, source, ConsoleLevel.ERROR, text);
    }

    public void script(String instance, String text) {
        post(instance, "script", ConsoleLevel.SCRIPT, text);
    }

}
