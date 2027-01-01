package block.resolver;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public class TargetValidator {

    public TargetResolver resolver;

    public TargetValidator(TargetResolver resolver) {
        this.resolver = resolver;
    }

    public void validate(
        ReflectionTarget target,
        Object resolved)
    throws Exception {

        switch (target.type) {

            case CLASS:
                return;

            case FIELD:
                validateField(
                    target,
                    (Field) resolved
                );
                return;

            case METHOD:
                validateMethod(
                    target,
                    (Method) resolved
                );
                return;

            default:
                throw new IllegalArgumentException(
                    "Unsupported target type: "
                        + target.type
                );
        }
    }

    public void validateField(
        ReflectionTarget target,
        Field field)
    throws Exception {

        if (target.returnType != null) {
            Class<?> expected =
            resolver.resolveType(
                target.returnType
            );

            if (!field.getType().equals(expected)) {
                throw new IllegalStateException(
                    "Target " + target.key
                        + " expected field type "
                        + expected.getTypeName()
                        + " but resolved "
                        + field.getType().getTypeName()
                );
            }
        }
        if (target.isStatic != null) {

            boolean actual =
            Modifier.isStatic(
                field.getModifiers()
            );

            if (actual != target.isStatic) {
                throw new IllegalStateException(
                    "Target " + target.key
                        + " expected static="
                        + target.isStatic
                        + " but resolved static="
                        + actual
                );
            }
        }
    }

    public void validateMethod(
        ReflectionTarget target,
        Method method)
    throws Exception {

        if (target.returnType != null) {
            Class<?> expected =
            resolver.resolveType(
                target.returnType
            );

            if (!method.getReturnType().equals(expected)) {
                throw new IllegalStateException(
                    "Target " + target.key
                        + " expected return type "
                        + expected.getTypeName()
                        + " but resolved "
                        + method.getReturnType().getTypeName()
                );
            }
        }
        if (target.isStatic != null) {

            boolean actual =
            Modifier.isStatic(
                method.getModifiers()
            );

            if (actual != target.isStatic) {
                throw new IllegalStateException(
                    "Target " + target.key
                        + " expected static="
                        + target.isStatic
                        + " but resolved static="
                        + actual
                );
            }
        }
    }
}
