package client;

import core.instrumentation.CorpseHooks;
import core.instrumentation.CorpseMutation;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;

/*
 * Loads corpse classes.
 *
 * When JVM Instrumentation is available, Core's instrumentation transformer
 * applies CorpseTransformers during class definition.
 *
 * Without Instrumentation, this loader applies the same transformation chain
 * directly before defineClass().
 *
 * Only one path performs the transformation for a given class definition.
 */
public class CorpseClassLoader extends URLClassLoader implements TargetSystem.Owner {

    private final TargetSystem system = new TargetSystem(System.getProperties());

    @Override public TargetSystem targetSystem() { return system; }

    public CorpseClassLoader(
            URL[] urls,
            ClassLoader parent) {

        super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        // A nested Zombie can sit outside the corpse loader's parent chain.
        if (name.equals("bigbrother.ExitTrace")) return bigbrother.ExitTrace.class;
        if (name.equals(TargetSystem.Owner.class.getName())) return TargetSystem.Owner.class;
        if (name.equals(TargetSystem.class.getName())) return TargetSystem.class;
        if (name.equals(TargetLocale.class.getName())) return TargetLocale.class;
        if (name.equals(TargetConsole.class.getName())) return TargetConsole.class;
        if (name.equals(CorpseHooks.class.getName())) return CorpseHooks.class;
        return super.loadClass(name, resolve);
    }

    @Override
    protected Class<?> findClass(String name)
            throws ClassNotFoundException {

        /*
         * Instrumentation owns the transformation path when available.
         * Using super here prevents the same CorpseTransformers chain from
         * being applied once here and again by the JVM transformer.
         */
        if (CorpseMutation.available()) {
            // Core's System isolation must run even without an optional transformer.
            CorpseMutation.ensureJvmTransformer();
            return observed(super.findClass(name));
        }

        String path =
                name.replace('.', '/') + ".class";

        URL resource =
                findResource(path);

        if (resource == null) {
            throw new ClassNotFoundException(name);
        }

        try {

            byte[] bytes =
                    read(resource);

            bytes =
                    CorpseTransformers.transform(
                            this,
                            name,
                            bytes
                    );

            return observed(defineClass(
                    name,
                    bytes,
                    0,
                    bytes.length
            ));

        } catch (Exception ex) {

            throw new ClassNotFoundException(
                    name,
                    ex
            );
        }
    }

    private Class<?> observed(Class<?> type) {
        bigbrother.ExitTrace.classDefined(type);
        return type;
    }

    private byte[] read(URL resource)
            throws IOException {

        try (InputStream input =
                resource.openStream()) {

            return input.readAllBytes();
        }
    }
}