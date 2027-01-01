package client;

import reflection.ReflectionUtil;
import script.RhinoUtil;
import script.api.ReflectionAPI;
import block.block.ApiBlock;
import block.block.BlockContext;
import block.block.BlockStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import block.ui.BlockUI;
import console.ConsoleBus;
import java.util.List;

public class AppInstance {

    public String name;

    public ClientLoader loader;
    public ReflectionAPI reflectionAPI;
    public ReflectionUtil reflection;
    public RhinoUtil rhino;
    public final BlockUI ui = new BlockUI();
    public ConsoleBus console;
    public Map<String, ApiBlock> blocks =
            new LinkedHashMap<>();

    /*
     * Target state belongs to the relationship between
     * a Block and this AppInstance.
     */
    public Map<String, BlockContext> blockContexts =
            new LinkedHashMap<>();

    public Map<String, Object> exports =
            new LinkedHashMap<>();

    public AppInstance(
            String name,
            ClientLoader loader,
            RhinoUtil rhino) {

        this.name = name;
        this.loader = loader;
        this.rhino = rhino;
        this.reflection = new ReflectionUtil(
                loader.loader(),
                loader.classNames()
        );

        this.reflectionAPI = new ReflectionAPI(
                reflection,
                rhino
        );
    }

    @Override
    public String toString() {
        return "AppInstance[" + name + "]";
    }

    public void addBlock(ApiBlock block) {
        addBlock(block, null);
    }

    public void addBlock(ApiBlock block, String selectedTarget) {
        if (blocks.containsKey(block.name)) {
            block.closePackage();
            throw new IllegalArgumentException(
                    "Block already loaded: "
                    + block.name
            );
        }

        BlockContext context =
                new BlockContext(
                        this,
                        block
                );

        try {
            if (selectedTarget != null) context.target(selectedTarget);
            block.attach(context);

            /*
             * Validate the entire transaction before publishing
             * a single export.
             */
            for (String name : context.exports.keySet()) {
                if (exports.containsKey(name)) {
                    throw new IllegalArgumentException(
                            "Export collision: " + name
                    );
                }
            }

            exports.putAll(
                    context.exports
            );

            blockContexts.put(
                    block.name,
                    context
            );

            block.status =
                    BlockStatus.ACTIVE;

            blocks.put(
                    block.name,
                    block
            );

        } catch (Throwable ex) {
            context.close();
            block.closePackage();
            block.status =
                    BlockStatus.FAILED;

            block.failure =
                    ex;

            /*
             * Keep the context too.
             *
             * Alpha observability matters, and a failed Block's
             * canonical targets and mapping state are useful
             * diagnostic material.
             */
            blockContexts.put(
                    block.name,
                    context
            );

            /*
             * Keep failed blocks for diagnostics.
             * None of their staged exports were published.
             */
            blocks.put(
                    block.name,
                    block
            );
        }
        bigbrother.ExitTrace.blockAttached("block-attach", "instance", name, "block", block.name,
                "status", block.status.name(), "disposition", block.failure == null ? null : "caught", "exceptionType", block.failure == null ? null : block.failure.getClass().getName());
    }

    public void removeBlock(String name) {
        ApiBlock block = blocks.remove(name);
        BlockContext context = blockContexts.remove(name);
        if (block == null || context == null) return;
        if (block.status == BlockStatus.ACTIVE) {
            context.exports.forEach((key, value) -> exports.remove(key, value));
        }
        context.close();
        block.closePackage();
    }

    private boolean closing;

    public boolean isClosing() { return closing; }

    /** Let Blocks distinguish instance retirement from a normal Block unload. */
    public java.util.concurrent.CompletableFuture<List<String>> shutdown() {
        if (!loader.isolatedSwing()) throw new IllegalStateException("Requires an isolated Swing instance");
        closing = true;
        closeBlocks();
        return loader.shutdown();
    }

    public void closeBlocks() {
        for (String block : List.copyOf(blocks.keySet()).reversed()) {
            removeBlock(block);
        }
    }

    /*
     * Select this target on every attached Block that declares it.
     *
     * Blocks that do not know the target are irrelevant and are
     * left untouched.
     *
     * Returns the number of BlockContexts changed.
     */
    public int target(String name)
            throws Exception {

        int changed = 0;

        for (Map.Entry<String, BlockContext> entry
                : blockContexts.entrySet()) {

            BlockContext context =
                    entry.getValue();

            ApiBlock block =
                    context.block;

            if (block == null
                    || !block.hasTarget(name)) {

                continue;
            }

            context.target(name);
            changed++;
        }

        if (changed == 0) {
            throw new IllegalArgumentException(
                    "No Block attached to instance '"
                    + this.name
                    + "' declares target '"
                    + name + "'"
            );
        }

        return changed;
    }
}