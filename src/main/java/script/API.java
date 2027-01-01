package script;

import client.ClientLoader;
import client.AppInstance;
import block.block.ApiBlock;
import console.ConsoleBus;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.io.File;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.mozilla.javascript.Context;

public class API {

    public RhinoUtil rhino;

    public Map<String, AppInstance> instances =
            new LinkedHashMap<>();

    public volatile AppInstance active;
    public ConsoleBus console;
    public Supplier<List<ApiBlock>> runtimeBlocks = List::of;
    public block.block.BlockTrustStore blockTrust;
    public java.util.Set<String> loadedGraves = java.util.Set.of();
    public final List<Runnable> activeListeners = new CopyOnWriteArrayList<>();

    public API(RhinoUtil rhino) {
        this.rhino = rhino;
    }

    public AppInstance add(
            String name,
            ClientLoader loader) {

        validateName(name);

        if (instances.containsKey(name)) {
            throw new IllegalArgumentException(
                    "Instance already exists: "
                    + name
            );
        }

        AppInstance instance =
                new AppInstance(
                        name,
                        loader,
                        rhino
                );

        instance.console = console;
        bigbrother.ExitTrace.targetCreated(name, loader.loader());
        for (ApiBlock block : runtimeBlocks.get()) {
            instance.addBlock(block);
            System.out.println(block);
            if (block.failure != null) block.failure.printStackTrace();
        }

        instances.put(
                name,
                instance
        );

        /*
         * Convenience global for JS-safe names.
         * instance("name") remains the canonical access method.
         */
        if (validIdentifier(name)
                && !reservedName(name)) {

            rhino.put(
                    name,
                    instance
            );
        }

        if (active == null) {
            active(name);
        }

        return instance;
    }

    public boolean validIdentifier(String name) {
        return name != null
                && name.matches(
                        "[A-Za-z_$][A-Za-z0-9_$]*"
                );
    }

    public boolean reservedName(String name) {

        return switch (name) {

            case "api",
                 "client",
                 "player",
                 "scene",
                 "instance",
                 "target",
                 "clazz",
                 "get",
                 "set",
                 "call",
                 "callAs",
                 "fields",
                 "methods",
                 "gui",
                 "waitUntil",
                 "sleep",
                 "running" -> true;

            default -> false;
        };
    }

    public AppInstance add(
            String name,
            File jar)
            throws Exception {

        return add(
                name,
                new ClientLoader(jar)
        );
    }

    /** Called by the owning UI when retiring an isolated instance. */
    public void detach(AppInstance instance) {
        if (!instances.remove(instance.name, instance)) return;
        if (validIdentifier(instance.name) && !reservedName(instance.name)) {
            var value = rhino.scope.get(instance.name, rhino.scope);
            if (value instanceof org.mozilla.javascript.Wrapper wrapper && wrapper.unwrap() == instance)
                rhino.scope.delete(instance.name);
        }
        if (active == instance) {
            active = instances.values().stream().findFirst().orElse(null);
            for (var listener : activeListeners) listener.run();
        }
    }

    public AppInstance instance(String name) {
        return instances.get(name);
    }

    public Collection<AppInstance> instances() {
        return instances.values();
    }

    public AppInstance active() {
        return active;
    }

    public AppInstance requireActive() {

        if (active == null) {
            throw new IllegalStateException(
                    "No active instance. "
                    + "Create or select an instance first."
            );
        }

        return active;
    }

    public void active(String name) {

        AppInstance instance =
                instances.get(name);

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Unknown instance: "
                    + name
            );
        }

        active = instance;
        for (Runnable listener : activeListeners) listener.run();
    }

    public ScriptBuffer buffer() { return new ScriptBuffer(); }

    public Object export(String name) {

        AppInstance instance =
                requireActive();

        if (!instance.exports.containsKey(name)) {
            throw new IllegalArgumentException(
                    "Active instance '"
                    + instance.name
                    + "' has no export named '"
                    + name + "'"
            );
        }

        return instance.exports.get(name);
    }

    public int target(String name)
            throws Exception {

        return requireActive().target(name);
    }

    public void validateName(String name) {

        if (name == null
                || name.isBlank()) {

            throw new IllegalArgumentException(
                    "Instance name cannot be empty"
            );
        }
    }

    public void install() {

        rhino.put(
                "api",
                this
        );

        rhino.function(
                "call",
                args -> requireActive()
                        .reflectionAPI
                        .call(args)
        );

        rhino.function(
                "callAs",
                args -> requireActive()
                        .reflectionAPI
                        .callAs(args)
        );

        rhino.function(
                "fields",
                args -> requireActive()
                        .reflectionAPI
                        .fields(args[0])
        );

        rhino.function(
                "methods",
                args -> requireActive()
                        .reflectionAPI
                        .methods(args[0])
        );

        rhino.function(
                "clazz",
                args -> requireActive()
                        .reflectionAPI
                        .clazz(
                                Context.toString(
                                        args[0]
                                )
                        )
        );

        rhino.function(
                "get",
                args -> requireActive()
                        .reflectionAPI
                        .get(
                                args[0],
                                Context.toString(
                                        args[1]
                                )
                        )
        );

        rhino.function(
                "set",
                args -> {
                    requireActive()
                            .reflectionAPI
                            .set(
                                    args[0],
                                    Context.toString(
                                            args[1]
                                    ),
                                    args[2]
                            );

                    return null;
                }
        );

        rhino.function(
                "instance",
                args -> args.length < 1
                        ? active
                        : instance(
                                Context.toString(
                                        args[0]
                                )
                        )
        );

        /*
         * Apply a named Block mapping to the active instance.
         *
         * Explicit AppInstance usage remains available:
         *
         *     instance("worker").target("example")
         */
        rhino.function(
                "target",
                args -> {
                    if (args.length < 1) {
                        throw new IllegalArgumentException(
                                "target() requires a target name"
                        );
                    }

                    return target(
                            Context.toString(
                                    args[0]
                            )
                    );
                }
        );
    }
}
