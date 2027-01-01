package ui;

import block.block.ApiBlock;
import block.block.BlockAdmission;
import block.block.BlockFingerprint;
import block.block.BlockLoader;
import block.block.BlockPackage;
import block.block.BlockStatus;
import block.block.BlockType;
import client.AppInstance;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Manages disk packages for the instance selected when the dialog opened. */
final class BlocksDialog extends JDialog {
    private record Row(File directory, BlockPackage disk, ApiBlock attached, String error) {}
    private final java.util.List<Row> rows = new java.util.ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Package", "Type", "Status", "Target map", "Exports"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JTextArea details = new JTextArea(7, 72);
    private final JButton load = new JButton("Load / Reload");
    private final MainFrame owner;
    private final AppInstance instance;

    BlocksDialog(MainFrame owner, AppInstance instance) {
        super(owner, "Blocks - " + instance.name, true);
        this.owner = owner;
        this.instance = instance;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> showSelection());
        details.setEditable(false);
        var list = new JScrollPane(table);
        list.setPreferredSize(new Dimension(755, 260));
        add(list, BorderLayout.CENTER);
        var lower = new JPanel(new BorderLayout());
        lower.add(new JScrollPane(details), BorderLayout.CENTER);
        var buttons = new JPanel();
        var refresh = new JButton("Rescan blocks folder");
        refresh.addActionListener(e -> refresh(null));
        load.addActionListener(e -> apply());
        buttons.add(refresh);
        buttons.add(load);
        lower.add(buttons, BorderLayout.SOUTH);
        add(lower, BorderLayout.SOUTH);
        refresh(null);
        pack();
        setLocationRelativeTo(owner);
    }

    private void refresh(File selected) {
        table.clearSelection();
        rows.clear();
        model.setRowCount(0);
        var attached = new java.util.LinkedHashMap<File,ApiBlock>();
        for (ApiBlock block : instance.blocks.values()) {
            if (block.sourcePackage != null && block.sourcePackage.type != BlockType.GRAVE)
                attached.put(block.sourcePackage.directory.getAbsoluteFile(), block);
        }
        var folders = new File("blocks").listFiles(file ->
                file.isDirectory() && new File(file, "block.json").isFile());
        if (folders != null) {
            Arrays.sort(folders, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File folder : folders) {
                File path = folder.getAbsoluteFile();
                ApiBlock running = attached.remove(path);
                try {
                    var pkg = new BlockLoader().discoverDirectory(path);
                    if (pkg.type != BlockType.GRAVE) rows.add(new Row(path, pkg, running, null));
                    else if (running != null)
                        rows.add(new Row(path, null, running, "Disk package is now a Grave. Restart required."));
                } catch (Exception ex) {
                    rows.add(new Row(path, null, running, ex.toString()));
                }
            }
        }
        attached.forEach((path, block) -> rows.add(new Row(path, null, block, "Package files are missing.")));
        for (Row row : rows) {
            var context = row.attached == null ? null : instance.blockContexts.get(row.attached.name);
            var pkg = row.disk != null ? row.disk : row.attached == null ? null : row.attached.sourcePackage;
            String status = row.attached != null ? row.attached.status.name() : row.error == null ? "On disk" : "Invalid";
            model.addRow(new Object[]{pkg == null ? row.directory.getName() : pkg.name(),
                    pkg == null ? "" : pkg.type, status, context == null ? "" : context.selectedTarget,
                    context == null || row.attached.status != BlockStatus.ACTIVE ? "" :
                            String.join(", ", context.exports.keySet())});
        }
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(rows.get(i).directory, selected)) {
                table.setRowSelectionInterval(i,i);
                return;
            }
        }
        showSelection();
    }

    private void showSelection() {
        int index = table.getSelectedRow();
        if (index < 0 || index >= rows.size()) {
            details.setText("Install a regular Block as blocks/<folder>/block.json, then rescan. "
                    + "Load and reload apply to " + instance.name + ".");
            load.setEnabled(false);
            return;
        }
        Row row = rows.get(index);
        String text = row.directory.toString();
        if (row.error != null) text += "\n" + row.error;
        if (row.attached != null && row.attached.failure != null)
            text += "\nAttach error: " + row.attached.failure;
        if (row.disk != null && !row.disk.dependencies().isEmpty())
            text += "\nRequires: " + String.join(", ", row.disk.dependencies());
        details.setText(text);
        load.setEnabled(row.disk != null);
        load.setText(row.attached == null ? "Load" : "Reload");
    }

    private void apply() {
        int index = table.getSelectedRow();
        if (index < 0) return;
        Row row = rows.get(index);
        if (owner.scripts.running) {
            JOptionPane.showMessageDialog(this, "Stop the running script before changing Blocks.");
            return;
        }
        if (owner.api.blockTrust == null || instance.isClosing()) return;
        try {
            var loader = new BlockLoader();
            var pkg = loader.discoverDirectory(row.directory);
            if (pkg.type == BlockType.GRAVE) throw new IllegalArgumentException("Graves require startup.");
            var names = new HashSet<>(owner.api.loadedGraves);
            for (ApiBlock block : instance.blocks.values()) {
                if (block == row.attached || block.sourcePackage == null) continue;
                if (pkg.name().equals(block.sourcePackage.name()))
                    throw new IllegalStateException("A package with this name is already attached.");
                if (block.status == BlockStatus.ACTIVE) names.add(block.sourcePackage.name());
            }
            for (String required : pkg.dependencies()) {
                if (!names.contains(required)) throw new IllegalStateException("Load dependency first: " + required);
            }
            String fingerprint = BlockFingerprint.fingerprint(pkg);
            if (!new BlockAdmission(owner.api.blockTrust, this).admit(pkg)) return;
            if (!owner.api.blockTrust.trusts(pkg.name(), fingerprint))
                throw new IllegalStateException("Package changed during approval. Try again.");

            var previous = row.attached == null ? null : instance.blockContexts.get(row.attached.name);
            String target = previous == null ? null : previous.selectedTarget;
            // Prepare and validate the new package before disturbing the old attachment.
            ApiBlock replacement = loader.loadPackage(pkg, fingerprint);
            try {
                if (target != null) replacement.targetFile(target);
                ApiBlock conflict = instance.blocks.get(replacement.name);
                if (conflict != null && conflict != row.attached)
                    throw new IllegalStateException("Block ID already attached: " + replacement.name);
            } catch (Exception ex) {
                replacement.closePackage();
                throw ex;
            }
            if (row.attached != null) instance.removeBlock(row.attached.name);
            instance.addBlock(replacement, target);
            if (replacement.failure != null)
                throw new IllegalStateException("Attach failed: " + replacement.failure, replacement.failure);
        } catch (Exception | LinkageError ex) {
            if (owner.console != null) owner.console.error(instance.name, "Blocks", ex.toString());
            JOptionPane.showMessageDialog(this, ex.toString(), "Block load failed", JOptionPane.ERROR_MESSAGE);
        } finally {
            owner.refreshBlockControls();
            refresh(row.directory);
        }
    }
}
