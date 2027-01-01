package block.proteus;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.NativeJavaObject;

public class ProteusMethod {

    public Method method;
    public boolean isStatic;

    public ProteusMethod(Method method) {
        this.method = method;
        this.isStatic =
        Modifier.isStatic(method.getModifiers());
    }

    public Object call(Object... args) throws Exception {

        Object instance = null;
        int offset = 0;

        if (!isStatic) {

            if (args.length == 0) {
                throw new IllegalArgumentException(
                    "Instance method requires an object: "
                        + method.getName()
                );
            }

            instance = unwrap(args[0]);
            offset = 1;
        }

        Object[] parameters =
        new Object[args.length - offset];

        for (int i = 0; i < parameters.length; i++) {

            Class<?> expected =
            method.getParameterTypes()[i];

            parameters[i] = Context.jsToJava(
                args[i + offset],
                expected
            );
        }

        return method.invoke(
            instance,
            parameters
        );
    }

    public Object unwrap(Object object) {

        if (object instanceof NativeJavaObject wrapped) {
            return wrapped.unwrap();
        }

        return object;
    }

    @Override
    public String toString() {
        return method.toString();
    }
}
