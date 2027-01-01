package core.instrumentation;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Dispatches a callback from transformed code in the caller's corpse loader. */
public final class CorpseHooks {
    private static final StackWalker WALKER =
            StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Map<ClassLoader, Map<String, Consumer<String>>> callbacks =
            new ConcurrentHashMap<>();

    private static final Map<ClassLoader, Map<String, Consumer<Payload>>> structured =
            new ConcurrentHashMap<>();

    /** In-process values retain identity. The receiver may be null for static sites. */
    public record Payload(String site, Object receiver, Object value) {}

    public static String registerStructured(ClassLoader loader, Consumer<Payload> callback) {
        java.util.Objects.requireNonNull(callback);
        String channel = UUID.randomUUID().toString();
        structured.compute(loader, (key, handlers) -> {
            if (handlers == null) handlers = new ConcurrentHashMap<>();
            handlers.put(channel, callback);
            return handlers;
        });
        return channel;
    }

    /** Called directly by target code. Keep the descriptor independent of nested Core types. */
    public static void emit(String channel, String site, Object receiver, Object value) {
        ClassLoader loader = WALKER.getCallerClass().getClassLoader();
        if (loader == null || channel == null) return;
        var handlers = structured.get(loader);
        if (handlers == null) return;
        var handler = handlers.get(channel);
        if (handler == null) return;
        try {
            handler.accept(new Payload(site, receiver, value));
        } catch (VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            failure.printStackTrace();
        }
    }

    private CorpseHooks() {}

    public static String register(ClassLoader loader, Consumer<String> callback) {
        String channel = UUID.randomUUID().toString();
        callbacks.compute(loader, (ignored, current) -> {
            Map<String, Consumer<String>> handlers =
                    current == null ? new ConcurrentHashMap<>() : current;
            handlers.put(channel, callback);
            return handlers;
        });
        return channel;
    }

    public static void unregister(ClassLoader loader, String channel) {
        structured.computeIfPresent(loader, (ignored, handlers) -> {
            handlers.remove(channel);
            return handlers.isEmpty() ? null : handlers;
        });
        callbacks.computeIfPresent(loader, (ignored, handlers) -> {
            handlers.remove(channel);
            return handlers.isEmpty() ? null : handlers;
        });
    }

    // Invoked directly from a transformed method.
    public static void enter(String message) {
        int separator = message.indexOf(':');
        ClassLoader loader = WALKER.getCallerClass().getClassLoader();
        if (loader == null || separator < 0) return;
        Map<String, Consumer<String>> handlers = callbacks.get(loader);
        if (handlers == null) return;
        Consumer<String> callback = handlers.get(message.substring(0, separator));
        if (callback == null) return;
        try {
            callback.accept(message.substring(separator + 1));
        } catch (Throwable ex) {
            ex.printStackTrace();
        }
    }
}
