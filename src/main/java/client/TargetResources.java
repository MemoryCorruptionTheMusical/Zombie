package client;

import core.instrumentation.Instructions;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import org.objectweb.asm.*;
import static org.objectweb.asm.Opcodes.*;

/** Resources constructed by isolated target code. Never adopt borrowed executors or sockets. */
final class TargetResources {
    private final List<WeakReference<Object>> owned = new ArrayList<>();
    private boolean closing;

    // A JDK Cleaner can hold a single-thread pool past shutdown. Keep its
    // custom factory alive until close, then drop the target-defined delegate.
    private static final class DetachableFactory implements ThreadFactory {
        private volatile ThreadFactory delegate;

        DetachableFactory(ThreadFactory factory) {
            delegate = Objects.requireNonNull(factory);
        }

        @Override public Thread newThread(Runnable task) {
            var factory = delegate;
            return factory == null ? null : factory.newThread(task);
        }
    }

    ThreadFactory wrap(ThreadFactory factory) {
        var wrapper = new DetachableFactory(factory);
        track(wrapper);
        return wrapper;
    }

    void track(Object resource) {
        synchronized (this) {
            if (!closing) {
                if (owned.size() % 128 == 127) owned.removeIf(ref -> ref.get() == null);
                owned.add(new WeakReference<>(resource));
                return;
            }
        }
        stop(resource);
    }

    void close() {
        List<WeakReference<Object>> snapshot;
        synchronized (this) {
            closing = true;
            snapshot = List.copyOf(owned);
            owned.clear();
        }
        for (var ref : snapshot) stop(ref.get());
    }

    private static void stop(Object resource) {
        try {
            if (resource instanceof ExecutorService pool) pool.shutdownNow();
            else if (resource instanceof DetachableFactory factory) factory.delegate = null;
            else if (resource instanceof Socket socket) socket.close();
        } catch (IOException | RuntimeException ex) {
            System.err.println("Target cleanup failed: " + ex);
        }
    }

    static boolean supported(String owner, String name, String descriptor) {
        return switch (owner) {
            case "java/util/concurrent/Executors" -> name.startsWith("new") &&
                    (descriptor.endsWith(")Ljava/util/concurrent/ExecutorService;")
                    || descriptor.endsWith(")Ljava/util/concurrent/ScheduledExecutorService;"));
            case "javax/net/SocketFactory", "javax/net/ssl/SSLSocketFactory" ->
                    name.equals("createSocket") && descriptor.endsWith(")Ljava/net/Socket;");
            case "java/net/Socket", "java/util/concurrent/ThreadPoolExecutor",
                 "java/util/concurrent/ScheduledThreadPoolExecutor" -> name.equals("<init>");
            default -> false;
        };
    }

    // Reserve scratch slots after all existing locals, including wide arguments.
    static int scratch(ClassReader reader) {
        class Locals extends ClassVisitor {
            int limit;
            Locals() { super(ASM9); }
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                                                       String signature, String[] exceptions) {
                return new MethodVisitor(ASM9) {
                    @Override public void visitMaxs(int stack, int locals) { limit = Math.max(limit, locals); }
                };
            }
        }
        var locals = new Locals();
        reader.accept(locals, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return locals.limit;
    }

    static void emit(Instructions.Site site, MethodVisitor out, Runnable original, int base) {
        if (site.opcode() == INVOKESPECIAL) {
            // Preserve a copy of the receiver across initialization, even if
            // the compiler did not leave a duplicate on the operand stack.
            var args = Type.getArgumentTypes(site.descriptor());
            int slot = base;
            for (int i = args.length - 1; i >= 0; i--) {
                out.visitVarInsn(args[i].getOpcode(ISTORE), slot);
                slot += args[i].getSize();
            }
            out.visitInsn(DUP);
            for (var arg : args) {
                slot -= arg.getSize();
                out.visitVarInsn(arg.getOpcode(ILOAD), slot);
            }
            original.run();
        } else {
            if (site.owner().equals("java/util/concurrent/Executors")
                    && site.name().equals("newSingleThreadExecutor")
                    && site.descriptor().startsWith("(Ljava/util/concurrent/ThreadFactory;)")) {
                out.visitLdcInsn(Type.getObjectType(site.caller()));
                out.visitMethodInsn(INVOKESTATIC, "client/TargetSystem", "detachableFactory",
                        "(Ljava/util/concurrent/ThreadFactory;Ljava/lang/Class;)Ljava/util/concurrent/ThreadFactory;", false);
            }
            original.run();
            out.visitInsn(DUP);
        }
        out.visitLdcInsn(Type.getObjectType(site.caller()));
        out.visitMethodInsn(INVOKESTATIC, "client/TargetSystem", "track",
                "(Ljava/lang/Object;Ljava/lang/Class;)V", false);
    }
}
