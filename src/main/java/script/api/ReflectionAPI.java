package script.api;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import reflection.ReflectionUtil;
import script.RhinoUtil;

public class ReflectionAPI {

    public ReflectionUtil util;
    public RhinoUtil rhino;

    public ReflectionAPI(
        ReflectionUtil util,
        RhinoUtil rhino) {

        this.util = util;
        this.rhino = rhino;
    }
    public Class<?> clazz(String name) throws Exception {
        return util.clazz(name);
    }

    public Object get(Object target, String name) throws Exception {
        return util.get(
            util.unwrap(target),
            name
        );
    }

    public void set(
        Object target,
        String name,
        Object value) throws Exception {

        util.set(
            util.unwrap(target),
            name,
            util.unwrap(value)
        );
    }

    public Field[] fields(Object target) {
        return util.fields(
            util.unwrap(target)
        );
    }
    public String[] classes() {
        return util.classNames.toArray(new String[0]);
    }

    public Field[] tryFields(String className) {
        try {
            Class<?> clazz = util.clazz(className);
            return util.fields(clazz);
        } catch (Throwable t) {
            return null;
        }
    }
    public Method[] methods(Object target) {
        return util.methods(
            util.unwrap(target)
        );
    }

    public Object call(Object[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                "call(target, method, ...args)"
            );
        }

        Object target = util.unwrap(args[0]);
        String name = Context.toString(args[1]);

        Object[] methodArgs =
        new Object[args.length - 2];

        System.arraycopy(
            args, 2,
            methodArgs, 0,
            methodArgs.length
        );

        return util.call(
            target,
            name,
            methodArgs
        );
    }

    public Object callAs(Object[] args) throws Exception {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                "callAs(target, method, types, ...args)"
            );
        }

        Object target = util.unwrap(args[0]);
        String name = Context.toString(args[1]);

        Scriptable typeArray =
        (Scriptable) args[2];

        int length =
        (int) Context.toNumber(
            ScriptableObject.getProperty(
            typeArray,
            "length"
        )
        );

        Object[] types = new Object[length];
        
        for (int i = 0; i < length; i++) {
            types[i] = util.unwrap(
                ScriptableObject.getProperty(
                    typeArray,
                    i
                )
            );
        }

        Object[] methodArgs =
        new Object[args.length - 3];

        System.arraycopy(
            args, 3,
            methodArgs, 0,
            methodArgs.length
        );

        return util.callAs(
            target,
            name,
            types,
            methodArgs
        );
    }

}
