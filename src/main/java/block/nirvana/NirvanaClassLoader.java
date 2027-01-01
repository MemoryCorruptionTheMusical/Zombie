package block.nirvana;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import java.net.URL;
import java.net.URLClassLoader;

public class NirvanaClassLoader
        extends URLClassLoader {

    private final NirvanaMapper mapper;

    public NirvanaClassLoader(
            URL[] urls,
            ClassLoader parent,
            NirvanaMappings mappings) {

        super(
                urls,
                parent
        );

        mapper =
                new NirvanaMapper(
                        mappings
                );
    }

    @Override
    protected Class<?> findClass(
            String name)
            throws ClassNotFoundException {

        String resourceName =
                name.replace(
                        '.',
                        '/'
                )
                + ".class";

        URL resource =
                findResource(
                        resourceName
                );

        if (resource == null) {

            throw new ClassNotFoundException(
                    name
            );
        }

        byte[] original;

        try (InputStream input =
                resource.openStream()) {

            original =
                    readAll(input);

        } catch (IOException ex) {

            throw new ClassNotFoundException(
                    "Could not read Block class: "
                    + name,
                    ex
            );
        }

        byte[] mapped;

        try {

            mapped =
                    mapper.map(
                            original
                    );

        } catch (IOException ex) {

            throw new ClassNotFoundException(
                    "Nirvana could not map Block class: "
                    + name,
                    ex
            );
        }

        try {

            return defineClass(
                    name,
                    mapped,
                    0,
                    mapped.length
            );

        } catch (LinkageError ex) {

            throw new ClassNotFoundException(
                    "Nirvana produced an invalid class definition for: "
                    + name,
                    ex
            );
        }
    }

    private static byte[] readAll(
            InputStream input)
            throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        byte[] buffer =
                new byte[8192];

        int read;

        while ((read = input.read(buffer))
                != -1) {

            output.write(
                    buffer,
                    0,
                    read
            );
        }

        return output.toByteArray();
    }
}