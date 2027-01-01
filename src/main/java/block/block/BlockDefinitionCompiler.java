package block.block;

import block.resolver.ReflectionTarget;
import block.resolver.TargetType;
import java.util.LinkedHashMap;
import java.util.Map;

public class BlockDefinitionCompiler {

    public Map<String, ReflectionTarget> compile(
        BlockDefinition definition) {

        Map<String, ReflectionTarget> targets =
        new LinkedHashMap<>();

        for (Map.Entry<String, BlockDefinition.ClassDefinition> classEntry
                : definition.classes.entrySet()) {

            String classKey =
            classEntry.getKey();

            BlockDefinition.ClassDefinition classDefinition =
            classEntry.getValue();

            ReflectionTarget classTarget =
            new ReflectionTarget(
                classKey,
                TargetType.CLASS,
                classDefinition.name,
                null
            );

            add(targets, classTarget);

            for (Map.Entry<String, BlockDefinition.FieldDefinition> fieldEntry
                    : classDefinition.fields.entrySet()) {

                String fieldKey =
                classKey + "." + fieldEntry.getKey();

                BlockDefinition.FieldDefinition fieldDefinition =
                fieldEntry.getValue();

                ReflectionTarget fieldTarget =
                new ReflectionTarget(
                    fieldKey,
                    TargetType.FIELD,
                    classDefinition.name,
                    fieldDefinition.name
                );
                fieldTarget.isStatic =
                fieldDefinition.isStatic;
                fieldTarget.returnType =
                fieldDefinition.type;

                add(targets, fieldTarget);
            }

            for (Map.Entry<String, BlockDefinition.MethodDefinition> methodEntry
                    : classDefinition.methods.entrySet()) {

                String methodKey =
                classKey + "." + methodEntry.getKey();

                BlockDefinition.MethodDefinition methodDefinition =
                methodEntry.getValue();

                ReflectionTarget methodTarget =
                new ReflectionTarget(
                    methodKey,
                    TargetType.METHOD,
                    classDefinition.name,
                    methodDefinition.name
                );
                methodTarget.isStatic =
                methodDefinition.isStatic;
                methodTarget.returnType =
                methodDefinition.returns;

                methodTarget.parameterTypes =
                methodDefinition.parameters;

                add(targets, methodTarget);
            }
        }

        return targets;
    }

    public void add(
        Map<String, ReflectionTarget> targets,
        ReflectionTarget target) {

        if (targets.containsKey(target.key)) {
            throw new IllegalArgumentException(
                "Duplicate compiled target: "
                    + target.key
            );
        }

        targets.put(
            target.key,
            target
        );
    }
}
