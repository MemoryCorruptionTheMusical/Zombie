package client;

import java.util.Locale;
import java.util.Objects;

/** Untouched defaults follow the host. A general assignment sets both categories. */
public final class TargetLocale {
    private record Defaults(Locale general, Locale display, Locale format) {}
    private volatile Defaults defaults = new Defaults(null, null, null);

    private static TargetLocale of(Class<?> caller) {
        return TargetSystem.of(caller).locale;
    }

    public static Locale getDefault(Class<?> caller) {
        Locale local = of(caller).defaults.general();
        return local == null ? Locale.getDefault() : local;
    }

    public static Locale getDefault(Locale.Category category, Class<?> caller) {
        var current = of(caller).defaults;
        Locale local = switch (category) {
            case DISPLAY -> current.display();
            case FORMAT -> current.format();
        };
        return local == null ? Locale.getDefault(category) : local;
    }

    public static void setDefault(Locale value, Class<?> caller) {
        Objects.requireNonNull(value);
        var target = of(caller);
        synchronized (target) {
            target.defaults = new Defaults(value, value, value);
        }
    }

    public static void setDefault(Locale.Category category, Locale value, Class<?> caller) {
        Objects.requireNonNull(value);
        var target = of(caller);
        synchronized (target) {
            var old = target.defaults;
            target.defaults = switch (category) {
                case DISPLAY -> new Defaults(old.general(), value, old.format());
                case FORMAT -> new Defaults(old.general(), old.display(), value);
            };
        }
    }

    public static Locale displayLocale(Class<?> caller) {
        return getDefault(Locale.Category.DISPLAY, caller);
    }

    public static Locale formatLocale(Class<?> caller) {
        return getDefault(Locale.Category.FORMAT, caller);
    }

    public static String format(String pattern, Object[] args, Class<?> caller) {
        return String.format(formatLocale(caller), pattern, args);
    }
}
