package client;

import core.instrumentation.Instructions;
import java.lang.Thread.UncaughtExceptionHandler;
import java.lang.ref.WeakReference;
import java.util.concurrent.ThreadFactory;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.util.Properties;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;

import static org.objectweb.asm.Opcodes.*;

/** Direct accesses to supported JVM defaults follow the defining loader, even on borrowed threads. */
public final class TargetSystem {
    // A nested Zombie defines its own CorpseClassLoader but shares this contract.
    public interface Owner {
        TargetSystem targetSystem();
    }

    private volatile TargetResources resources;

    public void isolateResources() { resources = new TargetResources(); }
    public boolean trackingResources() { return resources != null; }
    public void closeResources() { if (resources != null) resources.close(); }

    public static void track(Object resource, Class<?> caller) {
        var registry = of(caller).resources;
        if (registry != null) registry.track(resource);
    }

    public static ThreadFactory detachableFactory(ThreadFactory factory, Class<?> caller) {
        var registry = of(caller).resources;
        return registry == null ? factory : registry.wrap(factory);
    }

    final TargetLocale locale = new TargetLocale();
    final TargetConsole console = new TargetConsole();
    private final Properties initial = new Properties();
    private volatile Properties current;
    private volatile UncaughtExceptionHandler handler;

    // Unset follows the host. An explicit null means direct connections.
    private record ProxyChoice(ProxySelector selector) {}
    private volatile ProxyChoice proxy;

    public static ProxySelector getDefault(Class<?> caller) {
        var choice = of(caller).proxy;
        return choice == null ? ProxySelector.getDefault() : choice.selector();
    }

    public static void setDefault(ProxySelector selector, Class<?> caller) {
        of(caller).proxy = new ProxyChoice(selector);
    }

    // JDK internals still see the process default. Apply a local choice when
    // creating a builder so an explicit builder.proxy(...) can still win.
    public static HttpClient.Builder newBuilder(Class<?> caller) {
        var builder = HttpClient.newBuilder();
        var choice = of(caller).proxy;
        if (choice == null) return builder;
        return builder.proxy(choice.selector() == null ? HttpClient.Builder.NO_PROXY : choice.selector());
    }

    public static HttpClient newHttpClient(Class<?> caller) {
        return newBuilder(caller).build();
    }

    // Ordinary platform workers inherit this group. JVM dispatch still gives
    // explicit per-thread handlers priority. Never replace the JVM default.
    private final ThreadGroup threads = new TargetThreads(this);

    // AWT can retain the group after disposal. The loader owns the system.
    private static final class TargetThreads extends ThreadGroup {
        private final WeakReference<TargetSystem> owner;

        TargetThreads(TargetSystem system) {
            super("Zombie-target");
            owner = new WeakReference<>(system);
        }

        @Override public void uncaughtException(Thread thread, Throwable failure) {
            var system = owner.get();
            var local = system == null ? null : system.handler;
            if (local == null) super.uncaughtException(thread, failure);
            else local.uncaughtException(thread, failure);
        }
    }

    public ThreadGroup threads() { return threads; }

    // A target can enumerate host and sibling AWT threads. Thread names and
    // context class loaders do not establish ownership.
    private boolean owns(ThreadGroup group) {
        for (; group != null; group = group.getParent()) {
            if (group instanceof TargetThreads) return group == threads;
        }
        return false;
    }

    public record Denial(String operation, String destination, String thread,
                         String location, String stack, boolean ownedWorker) {}

    private volatile java.util.function.Consumer<Denial> denied;

    public synchronized Runnable onDenied(java.util.function.Consumer<Denial> listener) {
        if (denied != null) throw new IllegalStateException("Access listener already installed");
        denied = java.util.Objects.requireNonNull(listener);
        return () -> {
            synchronized (this) { if (denied == listener) denied = null; }
        };
    }

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    // Stop at the first caller outside the exact helper class. A host callback may
    // sit above a real target frame and may even be borrowing the target's loader.
    public static void reflectionDenied(String operation, java.lang.reflect.Member member) {
        var destination = member.getDeclaringClass();
        var loader = destination.getClassLoader();
        if (loader == null || loader == ClassLoader.getPlatformClassLoader()) return;
        var helper = WALKER.getCallerClass();
        if (!helper.getName().equals("reflection.ReflectionUtil")) return;
        var frames = callerFrames(helper);
        if (frames.isEmpty()) return;
        var origin = frames.getFirst().getDeclaringClass().getClassLoader();
        if (!(origin instanceof Owner owner) || origin == loader) return;
        owner.targetSystem().reportDenial(origin, operation, destination.getName() + "." + member.getName(), frames);
    }

    private static java.util.List<StackWalker.StackFrame> callerFrames(Class<?> helper) {
        return WALKER.walk(stream -> stream.dropWhile(f -> f.getDeclaringClass() == TargetSystem.class)
                .dropWhile(f -> f.getDeclaringClass() == helper).limit(48).toList());
    }

    private void deny(Class<?> caller, String operation, String destination) {
        if (denied == null && !bigbrother.ExitTrace.connected()) return;
        var frames = callerFrames(null);
        // A supplied class token alone cannot establish who made the call.
        if (frames.isEmpty() || frames.getFirst().getDeclaringClass() != caller) return;
        reportDenial(caller.getClassLoader(), operation, destination, frames);
    }

    private void reportDenial(ClassLoader origin, String operation, String destination,
                              java.util.List<StackWalker.StackFrame> frames) {
        var listener = denied;
        if (listener == null && !bigbrother.ExitTrace.connected()) return;
        var thread = Thread.currentThread();
        var location = frames.getFirst();
        String site = location.toStackTraceElement() + " " + location.getDescriptor()
                + " bci=" + location.getByteCodeIndex();
        String stack = frames.stream().map(f -> f.toStackTraceElement().toString())
                .collect(java.util.stream.Collectors.joining("\n"));
        bigbrother.ExitTrace.activity("access-denied", origin, "operation", operation,
                "destination", destination, "location", site, "stack", stack);
        if (listener != null) listener.accept(new Denial(operation, destination, thread.getName(),
                site, stack, owns(thread.getThreadGroup()) && !java.awt.EventQueue.isDispatchThread()));
    }

    private boolean allowThread(Thread thread, Class<?> caller, String operation) {
        var group = thread.getThreadGroup();
        if (owns(group)) return true;
        if (group != null) deny(caller, operation, "thread #" + thread.threadId());
        return false;
    }

    public static void setName(Thread thread, String name, Class<?> caller) {
        if (of(caller).allowThread(thread, caller, "Thread.setName")) thread.setName(name);
    }

    public static void setContextClassLoader(Thread thread, ClassLoader loader, Class<?> caller) {
        if (of(caller).allowThread(thread, caller, "Thread.setContextClassLoader")) thread.setContextClassLoader(loader);
    }

    public static void setUncaughtExceptionHandler(Thread thread, UncaughtExceptionHandler handler, Class<?> caller) {
        if (of(caller).allowThread(thread, caller, "Thread.setUncaughtExceptionHandler")) thread.setUncaughtExceptionHandler(handler);
    }

    public static void interrupt(Thread thread, Class<?> caller) {
        if (of(caller).allowThread(thread, caller, "Thread.interrupt")) thread.interrupt();
    }

    public static void interrupt(ThreadGroup group, Class<?> caller) {
        var system = of(caller);
        if (!system.owns(java.util.Objects.requireNonNull(group))) {
            system.deny(caller, "ThreadGroup.interrupt", "foreign thread group");
            return;
        }
        // ThreadGroup.interrupt recurses into nested Zombie instances too.
        Thread[] workers = new Thread[Math.max(16, group.activeCount() * 2)];
        int count;
        while ((count = group.enumerate(workers)) == workers.length)
            workers = new Thread[workers.length * 2];
        for (int i = 0; i < count; i++) interrupt(workers[i], caller);
    }

    public static void setPriority(Thread thread, int priority, Class<?> caller) {
        var group = thread.getThreadGroup();
        if (priority < Thread.MIN_PRIORITY || priority > Thread.MAX_PRIORITY)
            throw new IllegalArgumentException("Invalid thread priority");
        if (of(caller).owns(group)) thread.setPriority(priority);
    }

    public static void setMaxPriority(ThreadGroup group, int priority, Class<?> caller) {
        if (of(caller).owns(java.util.Objects.requireNonNull(group)))
            group.setMaxPriority(priority);
    }

    public static UncaughtExceptionHandler getDefaultUncaughtExceptionHandler(Class<?> caller) {
        return of(caller).handler;
    }

    public static void setDefaultUncaughtExceptionHandler(UncaughtExceptionHandler handler, Class<?> caller) {
        of(caller).handler = handler;
    }

    public TargetSystem(Properties parent) {
        // Flatten defaults and avoid sharing arbitrary mutable objects with the host.
        synchronized (parent) {
            for (String key : parent.stringPropertyNames()) {
                initial.setProperty(key, parent.getProperty(key));
            }
        }
        current = (Properties) initial.clone();
    }

    static TargetSystem of(Class<?> caller) {
        return ((Owner) caller.getClassLoader()).targetSystem();
    }

    public static Properties getProperties(Class<?> caller) {
        return of(caller).current;
    }

    public static void setProperties(Properties properties, Class<?> caller) {
        TargetSystem target = of(caller);
        target.current = properties == null ? (Properties) target.initial.clone() : properties;
    }

    private static String checkKey(String key) {
        if (key.isEmpty()) throw new IllegalArgumentException("key can't be empty");
        return key;
    }

    public static String getProperty(String key, Class<?> caller) {
        return getProperties(caller).getProperty(checkKey(key));
    }

    public static String getProperty(String key, String fallback, Class<?> caller) {
        return getProperties(caller).getProperty(checkKey(key), fallback);
    }

    public static String setProperty(String key, String value, Class<?> caller) {
        return (String) getProperties(caller).setProperty(checkKey(key), value);
    }

    public static String clearProperty(String key, Class<?> caller) {
        return (String) getProperties(caller).remove(checkKey(key));
    }

    private static final String STREAM = "Ljava/io/PrintStream;";
    private static final Set<String> PROPERTIES = Set.of(
            "getProperty", "setProperty", "clearProperty", "getProperties", "setProperties");

    private static final Set<String> HANDLERS = Set.of(
            "getDefaultUncaughtExceptionHandler", "setDefaultUncaughtExceptionHandler");
    private static final Set<String> CONSOLE = Set.of("out", "err", "setOut", "setErr");

    private static final Set<String> DISPLAY_NAMES = Set.of("getDisplayName", "getDisplayLanguage",
            "getDisplayCountry", "getDisplayScript", "getDisplayVariant");
    private static final Set<String> NUMBER_FACTORIES = Set.of("getInstance", "getNumberInstance",
            "getIntegerInstance", "getCurrencyInstance", "getPercentInstance");
    private static final Set<String> SOURCES = Set.of("java/lang/System", "java/lang/Thread",
            "java/net/ProxySelector", "java/net/http/HttpClient", "java/util/Locale",
            "java/lang/String", "java/text/NumberFormat", "java/lang/ThreadGroup");

    private static boolean supported(String source, String name, String descriptor) {
        return switch (source) {
            case "java/lang/System" -> PROPERTIES.contains(name) || switch (name) {
                case "out", "err" -> STREAM.equals(descriptor);
                case "setOut", "setErr" -> ("(" + STREAM + ")V").equals(descriptor);
                default -> false;
            };
            case "java/lang/Thread" -> HANDLERS.contains(name)
                    || name.equals("setPriority") && descriptor.equals("(I)V");
            case "java/lang/ThreadGroup" -> name.equals("setMaxPriority") && descriptor.equals("(I)V");
            case "java/util/Locale" -> switch (name) {
                case "getDefault" -> descriptor.equals("()Ljava/util/Locale;")
                        || descriptor.equals("(Ljava/util/Locale$Category;)Ljava/util/Locale;");
                case "setDefault" -> descriptor.equals("(Ljava/util/Locale;)V")
                        || descriptor.equals("(Ljava/util/Locale$Category;Ljava/util/Locale;)V");
                default -> DISPLAY_NAMES.contains(name) && descriptor.equals("()Ljava/lang/String;");
            };
            case "java/text/NumberFormat" -> NUMBER_FACTORIES.contains(name)
                    && descriptor.equals("()Ljava/text/NumberFormat;");
            case "java/lang/String" -> name.equals("format")
                    && descriptor.equals("(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;");
            case "java/net/ProxySelector" -> switch (name) {
                case "getDefault" -> descriptor.equals("()Ljava/net/ProxySelector;");
                case "setDefault" -> descriptor.equals("(Ljava/net/ProxySelector;)V");
                default -> false;
            };
            case "java/net/http/HttpClient" -> switch (name) {
                case "newBuilder" -> descriptor.equals("()Ljava/net/http/HttpClient$Builder;");
                case "newHttpClient" -> descriptor.equals("()Ljava/net/http/HttpClient;");
                default -> false;
            };
            default -> false;
        };
    }

    private static boolean threadChange(String owner, String name, String descriptor) {
        if ("java/lang/ThreadGroup".equals(owner)) return name.equals("interrupt") && descriptor.equals("()V");
        if (!"java/lang/Thread".equals(owner)) return false;
        return switch (name) {
            case "interrupt" -> descriptor.equals("()V");
            case "setName" -> descriptor.equals("(Ljava/lang/String;)V");
            case "setContextClassLoader" -> descriptor.equals("(Ljava/lang/ClassLoader;)V");
            case "setUncaughtExceptionHandler" -> descriptor.equals("(Ljava/lang/Thread$UncaughtExceptionHandler;)V");
            default -> false;
        };
    }

    private static boolean matches(Instructions.Site site, boolean tracking) {
        return (site.opcode() == GETSTATIC || site.opcode() == INVOKESTATIC
                || (site.opcode() == INVOKEVIRTUAL))
                && (supported(site.owner(), site.name(), site.descriptor())
                    || tracking && site.opcode() == INVOKEVIRTUAL
                    && threadChange(site.owner(), site.name(), site.descriptor()));
    }

    public static byte[] rewrite(byte[] bytes, boolean tracking) {
        // Avoid a complete instruction walk for the majority of classes.
        var reader = new ClassReader(bytes);
        char[] buffer = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int entry = reader.getItem(i);
            if (entry == 0) continue;
            int tag = reader.readByte(entry - 1);
            if (tag != 9 && tag != 10) continue; // Fieldref or Methodref
            String source = reader.readClass(entry, buffer);
            if (!SOURCES.contains(source) && !tracking) continue;
            int member = reader.getItem(reader.readUnsignedShort(entry + 2));
            String name = reader.readUTF8(member, buffer);
            String desc = reader.readUTF8(member + 2, buffer);
            if (!supported(source, name, desc) && !(tracking &&
                    (threadChange(source, name, desc) || TargetResources.supported(source, name, desc)))) continue;
            int[] scratch = {-1};
            return Instructions.rewrite(bytes, site -> matches(site, tracking) || (tracking && site.invokes()
                    && site.owner() != null && TargetResources.supported(site.owner(), site.name(), site.descriptor())),
                    (site, out, original) -> {
                if (tracking && TargetResources.supported(site.owner(), site.name(), site.descriptor())) {
                    if (site.opcode() == INVOKESPECIAL && scratch[0] < 0)
                        scratch[0] = TargetResources.scratch(reader);
                    TargetResources.emit(site, out, original, scratch[0]);
                    return;
                }
                out.visitLdcInsn(Type.getObjectType(site.caller()));
                if (site.opcode() == INVOKEVIRTUAL && (site.owner().equals("java/lang/Thread")
                        || site.owner().equals("java/lang/ThreadGroup"))) {
                    out.visitMethodInsn(INVOKESTATIC, "client/TargetSystem", site.name(),
                            "(L" + site.owner() + ";" + site.descriptor().substring(1).replace(")", "Ljava/lang/Class;)"), false);
                    return;
                }
                // Select the JDK overload taking a locale. Existing explicit
                // locale arguments never match the no-argument signatures.
                if (site.opcode() == INVOKEVIRTUAL || site.owner().equals("java/text/NumberFormat")) {
                    String getter = site.opcode() == INVOKEVIRTUAL ? "displayLocale" : "formatLocale";
                    out.visitMethodInsn(INVOKESTATIC, "client/TargetLocale", getter,
                            "(Ljava/lang/Class;)Ljava/util/Locale;", false);
                    out.visitMethodInsn(site.opcode(), site.owner(), site.name(),
                            site.descriptor().replace("()", "(Ljava/util/Locale;)"), false);
                    return;
                }
                String descriptor = site.opcode() == GETSTATIC
                        ? "(Ljava/lang/Class;)" + STREAM
                        : site.descriptor().replace(")", "Ljava/lang/Class;)");
                String owner = switch (site.owner()) {
                    case "java/util/Locale", "java/lang/String" -> "client/TargetLocale";
                    default -> CONSOLE.contains(site.name()) ? "client/TargetConsole" : "client/TargetSystem";
                };
                out.visitMethodInsn(INVOKESTATIC, owner, site.name(), descriptor, false);
            });
        }
        return bytes;
    }
}
