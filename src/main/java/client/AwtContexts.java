package client;

/** Optional JDK-specific backend. Only called on the first target launch thread. */
final class AwtContexts {
    private AwtContexts() {}

    static AutoCloseable open() throws ReflectiveOperationException {
        java.lang.reflect.Method create, dispose;
        try {
            create = Class.forName("sun.awt.SunToolkit").getMethod("createNewAppContext");
            dispose = Class.forName("sun.awt.AppContext").getMethod("dispose");
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) {
            return null;
        }
        if (!create.canAccess(null)
                || !dispose.getDeclaringClass().getModule().isExported("sun.awt", AwtContexts.class.getModule()))
            return null;
        // Never retry or assume sharing after a partially completed creation.
        Object context = create.invoke(null);
        return () -> dispose.invoke(context);
    }
}
