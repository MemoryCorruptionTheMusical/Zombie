package block.proteus;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

public class ProteusField {

    public Field field;
    public boolean isStatic;

    public ProteusField(Field field) {
        this.field = field;
        this.isStatic =
        Modifier.isStatic(field.getModifiers());
    }

    public Object get() throws Exception {

        if (!isStatic) {
            throw new IllegalStateException(
                "Instance field requires an object: "
                    + field.getName()
            );
        }

        return field.get(null);
    }

    public Object get(Object instance) throws Exception {
        return field.get(instance);
    }

    public void set(Object value) throws Exception {

        if (!isStatic) {
            throw new IllegalStateException(
                "Instance field requires an object: "
                    + field.getName()
            );
        }

        field.set(null, value);
    }

    public void set(Object instance, Object value)
    throws Exception {

        field.set(instance, value);
    }

    @Override
    public String toString() {
        return field.toString();
    }
}
