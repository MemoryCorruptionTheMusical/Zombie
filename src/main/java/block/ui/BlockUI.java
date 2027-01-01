package block.ui;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class BlockUI {
    public interface Host extends java.util.concurrent.Executor {
        void openDraft(String text);
        void closeInstance();
    }
    public volatile Host host;


    private final List<BlockUIContribution> contributions =
            new CopyOnWriteArrayList<>();

    private final List<Consumer<BlockUIContribution>> addedListeners =
            new CopyOnWriteArrayList<>();

    private final List<Consumer<BlockUIContribution>> removedListeners =
            new CopyOnWriteArrayList<>();

    public BlockUIRegistration addToolbarAction(
            String owner,
            String label,
            Runnable action) {

        return addToolbarAction(
                owner,
                label,
                null,
                action
        );
    }

    public BlockUIRegistration addToolbarAction(
            String owner,
            String label,
            String tooltip,
            Runnable action) {

        return add(
                new BlockUIContribution(
                        BlockUIContribution.Type.TOOLBAR_ACTION,
                        owner,
                        label,
                        tooltip,
                        action
                )
        );
    }

    public BlockUIRegistration addToolsMenuItem(
            String owner,
            String label,
            Runnable action) {

        return add(
                new BlockUIContribution(
                        BlockUIContribution.Type.TOOLS_MENU_ACTION,
                        owner,
                        label,
                        null,
                        action
                )
        );
    }

    private synchronized BlockUIRegistration add(
            BlockUIContribution contribution) {

        for (BlockUIContribution existing : contributions) {
            if (existing.type == contribution.type
                    && Objects.equals(existing.owner, contribution.owner)
                    && Objects.equals(existing.label, contribution.label)) {
                throw new IllegalArgumentException("Duplicate UI contribution: " + contribution.label);
            }
        }
        contributions.add(contribution);

        for (Consumer<BlockUIContribution> listener
                : addedListeners) {

            try {
                listener.accept(contribution);
            } catch (RuntimeException ex) {
                ex.printStackTrace();
            }
        }

        return () -> remove(contribution);
    }

    private void remove(
            BlockUIContribution contribution) {

        if (!contributions.remove(contribution)) {
            return;
        }

        for (Consumer<BlockUIContribution> listener
                : removedListeners) {

            try {
                listener.accept(contribution);
            } catch (RuntimeException ex) {
                ex.printStackTrace();
            }
        }
    }

    public List<BlockUIContribution> contributions() {
        return List.copyOf(contributions);
    }

    public BlockUIRegistration onAdded(
            Consumer<BlockUIContribution> listener) {

        addedListeners.add(listener);
        return () -> addedListeners.remove(listener);
    }

    public BlockUIRegistration onRemoved(
            Consumer<BlockUIContribution> listener) {

        removedListeners.add(listener);
        return () -> removedListeners.remove(listener);
    }
}