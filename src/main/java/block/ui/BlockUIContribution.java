package block.ui;

public final class BlockUIContribution {

    public enum Type {
        TOOLBAR_ACTION,
        TOOLS_MENU_ACTION
    }

    public final Type type;
    public final String owner;
    public final String label;
    public final String tooltip;
    public final Runnable action;

    public BlockUIContribution(
            Type type,
            String owner,
            String label,
            String tooltip,
            Runnable action) {

        this.type = type;
        this.owner = owner;
        this.label = label;
        this.tooltip = tooltip;
        this.action = action;
    }
}