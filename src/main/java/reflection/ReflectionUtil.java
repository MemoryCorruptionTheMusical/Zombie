package reflection;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public class ReflectionUtil {

    public ClassLoader loader;
    public List<String> classNames;

    public ReflectionUtil(
        ClassLoader loader,
        List<String> classNames) {

        this.loader = loader;
        this.classNames = classNames;
    }
    private static <T extends AccessibleObject & Member> void access(T member, String operation) {
        try {
            member.setAccessible(true);
        } catch (InaccessibleObjectException denied) {
            client.TargetSystem.reflectionDenied(operation, member);
            throw denied;
        }
    }

    public Object call(
        Object target,
        String name,
        Object... args) throws Exception {

        Method method = findMethod(
            target,
            name,
            args
        );

        Object[] converted =
        convertArgs(
            method.getParameterTypes(),
            args
        );

        access(method, "call");

        Object instance =
        target instanceof Class<?>
            ? null
            : target;

        bigbrother.ExitTrace.reflected(loader, "call", method);
        return method.invoke(
            instance,
            converted
        );
    }
    public Method findMethod(
        Object target,
        String name,
        Object... args) throws Exception {

        Class<?> type =
        target instanceof Class<?>
            ? (Class<?>) target
            : target.getClass();

        List<Method> matches =
        new ArrayList<>();

        Class<?> current = type;

        while (current != null) {

            for (Method method :
                current.getDeclaredMethods()) {

                if (!method.getName().equals(name)) {
                    continue;
                }

                if (method.getParameterCount()
                    != args.length) {
                    continue;
                }

                if (target instanceof Class<?>
                        && !Modifier.isStatic(
                    method.getModifiers())) {
                    continue;
                }

                if (canConvert(
                    method.getParameterTypes(),
                    args)) {

                    matches.add(method);
                }
            }

            current = current.getSuperclass();
        }

        /*
         * Interfaces matter because live targets often
         * expose their APIs through interface types.
         */
        findInterfaceMethods(
            type,
            name,
            args,
            matches
        );

        if (matches.isEmpty()) {
            throw new NoSuchMethodException(
                describeCall(
                type,
                name,
                args
            )
            );
        }

        /*
         * Exact match gets priority.
         */
        for (Method method : matches) {
            if (isExactMatch(
                method.getParameterTypes(),
                args)) {

                return method;
            }
        }

        if (matches.size() == 1) {
            return matches.get(0);
        }

        StringBuilder message =
        new StringBuilder();

        message.append(
            "Ambiguous method: "
        );

        message.append(
            describeCall(
            type,
            name,
            args
        )
        );

        message.append(
            "\nCandidates:"
        );

        for (Method method : matches) {
            message.append("\n  ");
            message.append(method);
        }

        message.append(
            "\nUse callAs() to select an overload."
        );

        throw new IllegalArgumentException(
            message.toString()
        );
    }
    public void findInterfaceMethods(
        Class<?> type,
        String name,
        Object[] args,
        List<Method> matches) {

        for (Class<?> iface :
            type.getInterfaces()) {

            for (Method method :
                iface.getDeclaredMethods()) {

                if (!method.getName().equals(name)) {
                    continue;
                }

                if (method.getParameterCount()
                    != args.length) {
                    continue;
                }

                if (canConvert(
                    method.getParameterTypes(),
                    args)) {

                    if (!matches.contains(method)) {
                        matches.add(method);
                    }
                }
            }

            findInterfaceMethods(
                iface,
                name,
                args,
                matches
            );
        }

        Class<?> parent =
        type.getSuperclass();

        if (parent != null) {
            findInterfaceMethods(
                parent,
                name,
                args,
                matches
            );
        }
    }
    public boolean canConvert(
        Class<?>[] types,
        Object[] args) {

        if (types.length != args.length) {
            return false;
        }

        for (int i = 0;
            i < types.length;
            i++) {

            Object arg =
            unwrap(args[i]);

            Class<?> target =
            types[i];

            if (arg == null) {
                if (target.isPrimitive()) {
                    return false;
                }

                continue;
            }

            Class<?> source =
            arg.getClass();

            if (target.isAssignableFrom(source)) {
                continue;
            }

            if (target.isPrimitive()) {
                target = wrapper(target);
            }

            if (target.isAssignableFrom(source)) {
                continue;
            }

            if (Number.class.isAssignableFrom(target)
                    && arg instanceof Number) {
                continue;
            }

            if (target == Character.class
                    && arg instanceof String
                    && ((String) arg).length() == 1) {
                continue;
            }

            return false;
        }

        return true;
    }
    public Object[] convertArgs(
        Class<?>[] types,
        Object[] args) {

        Object[] result =
        new Object[args.length];

        for (int i = 0;
            i < args.length;
            i++) {

            Object arg =
            unwrap(args[i]);

            if (arg == null) {
                result[i] = null;
                continue;
            }

            Class<?> target =
            types[i];

            if (target.isPrimitive()) {
                target = wrapper(target);
            }

            if (target.isInstance(arg)) {
                result[i] = arg;
                continue;
            }

            if (arg instanceof Number) {

                Number number =
                (Number) arg;

                if (target == Byte.class) {
                    result[i] =
                    number.byteValue();

                } else if (target == Short.class) {
                    result[i] =
                    number.shortValue();

                } else if (target == Integer.class) {
                    result[i] =
                    number.intValue();

                } else if (target == Long.class) {
                    result[i] =
                    number.longValue();

                } else if (target == Float.class) {
                    result[i] =
                    number.floatValue();

                } else if (target == Double.class) {
                    result[i] =
                    number.doubleValue();

                } else {
                    result[i] = arg;
                }

                continue;
            }

            if (target == Character.class
                    && arg instanceof String
                    && ((String) arg).length() == 1) {

                result[i] =
                ((String) arg).charAt(0);

                continue;
            }

            result[i] = arg;
        }

        return result;
    }
    public Class<?> wrapper(
        Class<?> type) {

        if (type == byte.class) {
            return Byte.class;
        }

        if (type == short.class) {
            return Short.class;
        }

        if (type == int.class) {
            return Integer.class;
        }

        if (type == long.class) {
            return Long.class;
        }

        if (type == float.class) {
            return Float.class;
        }

        if (type == double.class) {
            return Double.class;
        }

        if (type == boolean.class) {
            return Boolean.class;
        }

        if (type == char.class) {
            return Character.class;
        }

        if (type == void.class) {
            return Void.class;
        }

        return type;
    }
    public Object unwrap(Object object) {

        if (object instanceof
            org.mozilla.javascript.Wrapper) {

            return ((org.mozilla.javascript.Wrapper)
                object).unwrap();
        }

        return object;
    }
    public boolean isExactMatch(
        Class<?>[] types,
        Object[] args) {

        for (int i = 0;
            i < types.length;
            i++) {

            Object arg =
            unwrap(args[i]);

            if (arg == null) {
                return false;
            }

            Class<?> target =
            types[i];

            if (target.isPrimitive()) {
                target = wrapper(target);
            }

            if (target != arg.getClass()) {
                return false;
            }
        }

        return true;
    }
    public String describeCall(
        Class<?> type,
        String name,
        Object[] args) {

        StringBuilder s =
        new StringBuilder();

        s.append(type.getName());
        s.append(".");
        s.append(name);
        s.append("(");

        for (int i = 0;
            i < args.length;
            i++) {

            if (i != 0) {
                s.append(", ");
            }

            Object arg =
            unwrap(args[i]);

            if (arg == null) {
                s.append("null");
            } else {
                s.append(
                    arg.getClass().getName()
                );
            }
        }

        s.append(")");

        return s.toString();
    }
    public Class<?> clazz(String name) throws Exception {
        return Class.forName(name, false, loader);
    }

    public Object get(Object target, String name) throws Exception {
        Field field = findField(target, name);
        access(field, "get");
        bigbrother.ExitTrace.reflected(loader, "get", field);

        if (target instanceof Class<?>) {
            return field.get(null);
        }

        return field.get(target);
    }

    public void set(Object target, String name, Object value) throws Exception {
        Field field = findField(target, name);
        bigbrother.ExitTrace.reflected(loader, "set", field);
        access(field, "set");

        if (target instanceof Class<?>) {
            field.set(null, value);
        } else {
            field.set(target, value);
        }
    }

    public Field findField(Object target, String name) throws Exception {
        Class<?> type;

        if (target instanceof Class<?>) {
            type = (Class<?>) target;
        } else {
            type = target.getClass();
        }

        while (type != null) {
            try {
                return type.getDeclaredField(name);
            } catch (NoSuchFieldException ex) {
                type = type.getSuperclass();
            }
        }

        throw new NoSuchFieldException(name);
    }

    public Field[] fields(Object target) {
        Class<?> type;

        if (target instanceof Class<?>) {
            type = (Class<?>) target;
        } else {
            type = target.getClass();
        }

        List<Field> result = new ArrayList<>();

        while (type != null) {
            for (Field field : type.getDeclaredFields()) {
                result.add(field);
            }

            type = type.getSuperclass();
        }

        return result.toArray(new Field[0]);
    }

    public Method[] methods(Object target) {
        Class<?> type;

        if (target instanceof Class<?>) {
            type = (Class<?>) target;
        } else {
            type = target.getClass();
        }

        List<Method> result = new ArrayList<>();

        while (type != null) {
            for (Method method : type.getDeclaredMethods()) {
                result.add(method);
            }

            type = type.getSuperclass();
        }

        return result.toArray(new Method[0]);
    }
   
    public Object callAs(
        Object target,
        String name,
        Object[] typeNames,
        Object... args) throws Exception {

        if (typeNames.length != args.length) {
            throw new IllegalArgumentException(
                "Type count does not match argument count."
            );
        }

        Class<?>[] types =
        new Class<?>[typeNames.length];

        for (int i = 0;
            i < typeNames.length;
            i++) {

            types[i] =
            type(typeNames[i]);
        }

        Class<?> current =
        target instanceof Class<?>
            ? (Class<?>) target
            : target.getClass();

        while (current != null) {

            try {
                Method method =
                current.getDeclaredMethod(
                    name,
                    types
                );

                access(method, "call");

                Object[] converted =
                convertArgs(
                    types,
                    args
                );

                bigbrother.ExitTrace.reflected(loader, "callAs", method);
                return method.invoke(
                    target instanceof Class<?>
                        ? null
                        : target,
                    converted
                );

            } catch (NoSuchMethodException ex) {
                current =
                current.getSuperclass();
            }
        }

        throw new NoSuchMethodException(
            name
        );
    }
    public Class<?> type(Object spec) throws Exception {
        Object value = unwrap(spec);

        if (value instanceof Class<?> clazz) {
            return clazz;
        }

        if (value instanceof String name) {
            return type(name);
        }

        throw new IllegalArgumentException(
            "Expected Class or class name, got: "
            + (value == null ? "null" : value.getClass().getName())
        );
    }
    public Class<?> type(
        String name) throws Exception {

        switch (name) {

            case "byte":
                return byte.class;

            case "short":
                return short.class;

            case "int":
                return int.class;

            case "long":
                return long.class;

            case "float":
                return float.class;

            case "double":
                return double.class;

            case "boolean":
                return boolean.class;

            case "char":
                return char.class;

            case "void":
                return void.class;

            default:
                return clazz(name);
        }
    }
    public Object call(
        Object target,
        String name) throws Exception {

        Class<?> type;

        if (target instanceof Class<?>) {
            type = (Class<?>) target;
        } else {
            type = target.getClass();
        }

        while (type != null) {
            try {
                Method method =
                type.getDeclaredMethod(name);

                access(method, "call");

                bigbrother.ExitTrace.reflected(loader, "call", method);
                if (target instanceof Class<?>) {
                    return method.invoke(null);
                }

                return method.invoke(target);

            } catch (NoSuchMethodException ex) {
                type = type.getSuperclass();
            }
        }

        throw new NoSuchMethodException(name);
    }
    public void unlockAll(IntConsumer progress) {
        int total = classNames.size();
        int current = 0;

        long totalStart = System.nanoTime();

        File logFile = new File("reflection-unlock.tsv");

        try (PrintWriter log = new PrintWriter(
            new BufferedWriter(
            new FileWriter(logFile)
        )
        )) {
            log.println(
                "index\ttotal\tmilliseconds\tclass\tfields\tmethods\tconstructors\tfailures\tstatus"
            );

            for (String name : classNames) {
                current++;

                if (progress != null) {
                    progress.accept(current);
                }

                long start = System.nanoTime();

                int fields = 0;
                int methods = 0;
                int constructors = 0;
                int failures = 0;

                boolean skipped = !shouldUnlock(name);

                if (!skipped) {
                    try {
                        Class<?> clazz = Class.forName(
                            name,
                            false,
                            loader
                        );

                        Field[] declaredFields =
                        clazz.getDeclaredFields();

                        Method[] declaredMethods =
                        clazz.getDeclaredMethods();

                        Constructor<?>[] declaredConstructors =
                        clazz.getDeclaredConstructors();

                        for (Field field : declaredFields) {
                            try {
                                field.setAccessible(true);
                                fields++;
                            } catch (Throwable ignored) {
                                failures++;
                            }
                        }

                        for (Method method : declaredMethods) {
                            try {
                                method.setAccessible(true);
                                methods++;
                            } catch (Throwable ignored) {
                                failures++;
                            }
                        }

                        for (Constructor<?> constructor :
                            declaredConstructors) {

                            try {
                                constructor.setAccessible(true);
                                constructors++;
                            } catch (Throwable ignored) {
                                failures++;
                            }
                        }

                    } catch (Throwable ignored) {
                        failures++;
                    }
                }

                double ms =
                (System.nanoTime() - start)
                / 1_000_000.0;

                log.printf(
                    "%d\t%d\t%.3f\t%s\t%d\t%d\t%d\t%d\t%s%n",
                    current,
                    total,
                    ms,
                    name,
                    fields,
                    methods,
                    constructors,
                    failures,
                    skipped ? "SKIPPED" : "UNLOCKED"
                );

                log.flush();
            }

            double totalMs =
            (System.nanoTime() - totalStart)
            / 1_000_000.0;

            log.println();

            log.printf(
                "TOTAL\t%d\t%.3f%n",
                total,
                totalMs
            );

            log.flush();

            System.out.printf(
                "Reflection unlock complete: %,d classes in %.3f ms%n",
                total,
                totalMs
            );

            System.out.println(
                "Profile written to: " +
                logFile.getAbsolutePath()
            );

        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    public boolean shouldUnlock(String name) {
        //For now let's just kick down every door,
        //we'll expand this later if it becomes reveneant
        return true;
    }
    public void unlock(Class<?> clazz) {
        for (Field field : clazz.getDeclaredFields()) {
            try {
                field.setAccessible(true);
            } catch (Throwable ignored) {
            }
        }

        for (Method method : clazz.getDeclaredMethods()) {
            try {
                method.setAccessible(true);
            } catch (Throwable ignored) {
            }
        }

        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            try {
                constructor.setAccessible(true);
            } catch (Throwable ignored) {
            }
        }
    }

}
