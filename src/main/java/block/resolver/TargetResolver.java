package block.resolver;

import block.resolver.ObfuscationMap;
import block.resolver.ReflectionTarget;
import client.AppInstance;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class TargetResolver {

    public AppInstance instance;
    public ObfuscationMap obfuscationMap;

    public TargetResolver(AppInstance instance) {
        this.instance = instance;
    }

    public Object resolve(ReflectionTarget target)
            throws Exception {

        switch (target.type) {

            case CLASS:
                return resolveClass(target);

            case FIELD:
                return resolveField(target);

            case METHOD:
                return resolveMethod(target);

            default:
                throw new IllegalArgumentException(
                        "Unsupported target type: "
                        + target.type
                );
        }
    }

    public Class<?> resolveClass(
            ReflectionTarget target)
            throws Exception {

        return instance.loader.clazz(
                physicalClass(
                        target.className
                )
        );
    }

    public Field resolveField(
            ReflectionTarget target)
            throws Exception {

        Class<?> owner =
                instance.loader.clazz(
                        physicalClass(
                                target.className
                        )
                );

        Field field =
                owner.getDeclaredField(
                        physicalField(
                                target.className,
                                target.memberName
                        )
                );

        field.setAccessible(true);

        return field;
    }

    public Method resolveMethod(
            ReflectionTarget target)
            throws Exception {

        Class<?> owner =
                instance.loader.clazz(
                        physicalClass(
                                target.className
                        )
                );

        Class<?>[] parameters =
                new Class<?>[
                        target.parameterTypes == null
                                ? 0
                                : target.parameterTypes.length
                ];

        for (int i = 0; i < parameters.length; i++) {
            parameters[i] =
                    resolveType(
                            target.parameterTypes[i]
                    );
        }

        Method method =
                findMethod(
                        owner,
                        physicalMethod(target),
                        parameters
                );

        method.setAccessible(true);

        return method;
    }

    public Class<?> resolveType(String name)
            throws Exception {

        switch (name) {

            case "boolean":
                return boolean.class;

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

            case "char":
                return char.class;

            case "void":
                return void.class;

            default:
                break;
        }

        /*
         * JVM descriptor arrays used by the Block definition
         * format, e.g.
         *
         *     [Lexample.Widget;
         *     [[Lexample.Widget;
         *
         * Map the component class, then construct the actual
         * array Class from the mapped component.
         */
        if (name.startsWith("[")) {
            return resolveArrayType(name);
        }

        return instance.loader.clazz(
                physicalClass(name)
        );
    }

    public Class<?> resolveArrayType(String descriptor)
            throws Exception {

        int dimensions = 0;

        while (dimensions < descriptor.length()
                && descriptor.charAt(dimensions) == '[') {

            dimensions++;
        }

        if (dimensions == 0) {
            return resolveType(descriptor);
        }

        String componentDescriptor =
                descriptor.substring(dimensions);

        Class<?> component;

        switch (componentDescriptor) {

            case "Z":
                component = boolean.class;
                break;

            case "B":
                component = byte.class;
                break;

            case "S":
                component = short.class;
                break;

            case "I":
                component = int.class;
                break;

            case "J":
                component = long.class;
                break;

            case "F":
                component = float.class;
                break;

            case "D":
                component = double.class;
                break;

            case "C":
                component = char.class;
                break;

            default:
                if (!componentDescriptor.startsWith("L")
                        || !componentDescriptor.endsWith(";")) {

                    throw new IllegalArgumentException(
                            "Invalid array type descriptor: "
                            + descriptor
                    );
                }

                String canonical =
                        componentDescriptor.substring(
                                1,
                                componentDescriptor.length() - 1
                        );

                component =
                        instance.loader.clazz(
                                physicalClass(canonical)
                        );
                break;
        }

        int[] lengths =
                new int[dimensions];

        return Array.newInstance(
                component,
                lengths
        ).getClass();
    }

    public String physicalClass(String canonical) {

        if (obfuscationMap == null) {
            return canonical;
        }

        return obfuscationMap.classes.getOrDefault(
                canonical,
                canonical
        );
    }

    public String physicalField(
            String canonicalClass,
            String canonicalField) {

        if (obfuscationMap == null) {
            return canonicalField;
        }

        String identity =
                canonicalClass
                + "."
                + canonicalField;

        return obfuscationMap.fields.getOrDefault(
                identity,
                canonicalField
        );
    }

    public String physicalMethod(
            ReflectionTarget target) {

        if (obfuscationMap == null) {
            return target.memberName;
        }

        String parameters =
                target.parameterTypes == null
                        ? ""
                        : String.join(
                                ",",
                                target.parameterTypes
                        );

        String identity =
                target.className
                + "."
                + target.memberName
                + "("
                + parameters
                + ")";

        return obfuscationMap.methods.getOrDefault(
                identity,
                target.memberName
        );
    }

    public Method findMethod(
            Class<?> owner,
            String name,
            Class<?>[] parameters)
            throws Exception {

        Class<?> current =
                owner;

        while (current != null) {
            try {
                return current.getDeclaredMethod(
                        name,
                        parameters
                );
            } catch (NoSuchMethodException ignored) {
                current =
                        current.getSuperclass();
            }
        }

        /*
         * Interfaces aren't covered by walking the
         * superclass chain. getMethod() handles inherited
         * public interface methods for us.
         */
        return owner.getMethod(
                name,
                parameters
        );
    }
}
