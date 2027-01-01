package block.block;

import block.resolver.ObfuscationMap;
import block.resolver.ObfuscationMapLoader;
import block.resolver.ReflectionTarget;
import block.resolver.TargetResolver;
import block.resolver.TargetValidator;
import client.AppInstance;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import reflection.ReflectionUtil;

public class BlockContext {

    private final List<Runnable> cleanup = new ArrayList<>();

    public ApiBlock block;
    public ObfuscationMap obfuscationMap;
    public String selectedTarget;

    public AppInstance instance;
    public ReflectionUtil reflection;
    public TargetResolver resolver;
    public TargetValidator validator;

    /*
     * Exports are staged here during attachment.
     * Zombie doesn't publish them until the entire
     * block has attached successfully.
     */
    public Map<String, Object> exports =
            new LinkedHashMap<>();

    /*
     * These remain canonical forever.
     *
     * Changing the selected target changes how the resolver
     * interprets them. It does not rewrite them.
     */
    public Map<String, ReflectionTarget> targets =
            new LinkedHashMap<>();

    public BlockContext(
            AppInstance instance,
            ApiBlock block) {

        this.instance = instance;
        this.block = block;
        this.reflection = instance.reflection;

        this.resolver =
                new TargetResolver(instance);

        this.validator =
                new TargetValidator(resolver);
    }

    /*
     * Retained for code constructing contexts manually.
     * Such a context simply has no manifest-backed mappings.
     */
    public BlockContext(AppInstance instance) {
        this(instance, null);
    }

    public void onClose(Runnable action) {
        cleanup.add(action);
    }

    public void close() {
        var actions = List.copyOf(cleanup);
        cleanup.clear();
        for (Runnable action : actions.reversed()) {
            try {
                action.run();
            } catch (Throwable ex) {
                ex.printStackTrace();
            }
        }
    }

    public void export(String name, Object value) {
        if (exports.containsKey(name)) {
            throw new IllegalArgumentException(
                    "Block attempted to export duplicate name: "
                    + name
            );
        }

        exports.put(name, value);
    }

    public void target(ReflectionTarget target) {

        if (targets.containsKey(target.key)) {
            throw new IllegalArgumentException(
                    "Duplicate reflection target: "
                    + target.key
            );
        }

        targets.put(
                target.key,
                target
        );
    }

    public ReflectionTarget reflectionTarget(String key) {

        ReflectionTarget target =
                targets.get(key);

        if (target == null) {
            throw new IllegalArgumentException(
                    "Unknown reflection target: "
                    + key
            );
        }

        return target;
    }

    public Object resolve(String key)
            throws Exception {

        ReflectionTarget target =
                reflectionTarget(key);

        Object resolved =
                resolver.resolve(target);

        validator.validate(
                target,
                resolved
        );

        return resolved;
    }

    public void obfuscationMap(
            ObfuscationMap obfuscationMap) {

        this.obfuscationMap =
                obfuscationMap;

        resolver.obfuscationMap =
                obfuscationMap;
    }

    /*
     * Select one of the mappings declared by this Block.
     *
     * Nothing is invalidated.
     * Nothing previously resolved is revoked.
     * Future resolution simply uses the new map.
     */
    public void target(String name)
            throws Exception {

        if (block == null) {
            throw new IllegalStateException(
                    "BlockContext has no owning Block"
            );
        }

        if (!block.hasTarget(name)) {
            throw new IllegalArgumentException(
                    "Block '" + block.name
                    + "' does not declare target '"
                    + name + "'"
            );
        }

        ObfuscationMap map =
                new ObfuscationMapLoader().load(
                        block.targetFile(name)
                );

        /*
         * The file's target property is descriptive.
         * We deliberately do not require it to equal the
         * manifest alias. Zombie is not here to stop you
         * from doing weird shit.
         */
        obfuscationMap(map);

        selectedTarget = name;
    }

    public void targets(
            Map<String, ReflectionTarget> targets) {

        for (ReflectionTarget target
                : targets.values()) {

            target(target);
        }
    }
}