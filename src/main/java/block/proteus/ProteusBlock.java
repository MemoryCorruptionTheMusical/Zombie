package block.proteus;

import block.block.ApiBlock;
import block.block.BlockContext;
import block.block.BlockDefinition;
import block.block.BlockDefinitionCompiler;
import block.block.BlockDefinitionLoader;
import block.resolver.ReflectionTarget;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import org.mozilla.javascript.Scriptable;

public class ProteusBlock extends ApiBlock {

    public String definitionFile;

    public ProteusBlock(
        String name,
        String definitionFile) {

        super(name);

        this.definitionFile = definitionFile;
    }

    @Override
    public void attach(BlockContext context) throws Exception {

        File file = file(definitionFile);

        BlockDefinitionLoader loader =
        new BlockDefinitionLoader();

        BlockDefinitionCompiler compiler =
        new BlockDefinitionCompiler();

        BlockDefinition definition =
        loader.load(file);

        Map<String, ReflectionTarget> targets =
        compiler.compile(definition);

        context.targets(targets);

        /*
         * Resolve everything first.
         *
         * Do not begin building the public export until we know
         * the entire Proteus definition is valid.
         */
        Map<String, Object> resolved =
        new LinkedHashMap<>();

        for (Map.Entry<String, ReflectionTarget> entry
                : targets.entrySet()) {

            resolved.put(
                entry.getKey(),
                context.resolve(entry.getKey())
            );
        }

        Scriptable export =
        context.instance.rhino.object();

        for (Map.Entry<String, BlockDefinition.ClassDefinition>
            classEntry
                : definition.classes.entrySet()) {

            String classKey =
            classEntry.getKey();

            BlockDefinition.ClassDefinition classDefinition =
            classEntry.getValue();

            Scriptable classExport =
            context.instance.rhino.object();

            Object resolvedClass =
            resolved.get(classKey);

            context.instance.rhino.property(
                classExport,
                "clazz",
                resolvedClass
            );

            for (String fieldKey
                    : classDefinition.fields.keySet()) {

                Object object =
                resolved.get(
                    classKey + "." + fieldKey
                );

                Field field =
                (Field) object;

                context.instance.rhino.property(
                    classExport,
                    fieldKey,
                    new ProteusField(field)
                );
            }

            for (String methodKey
                    : classDefinition.methods.keySet()) {

                Object object =
                resolved.get(
                    classKey + "." + methodKey
                );

                Method method =
                (Method) object;

                context.instance.rhino.property(
                    classExport,
                    methodKey,
                    new ProteusMethod(method)
                );
            }

            context.instance.rhino.property(
                export,
                classKey,
                classExport
            );
        }

        context.export(
            name,
            export
        );
    }
}
