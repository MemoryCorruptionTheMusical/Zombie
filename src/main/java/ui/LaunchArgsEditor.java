package ui;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import config.LaunchProfile;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.file.*;
import java.util.Objects;
import javax.swing.*;

final class LaunchArgsEditor {
    private final DefaultListModel<String> args = new DefaultListModel<>();
    private final JList<String> list = new JList<>(args);
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));

    static void open(SplashUI owner) {
        var selector = owner.launchProfile;
        try {
            if (selector.selected == null && owner.jarPath().isBlank())
                throw new IOException("Choose a target JAR first.");
            Path file = selector.selected != null ? selector.selected
                    : LaunchProfile.sidecar(Path.of(owner.jarPath()).toAbsolutePath());
            if (Files.exists(file)) file = file.toRealPath();
            String original = Files.notExists(file) ? null : Files.readString(file);
            JsonObject json = original == null ? new JsonObject() : JsonParser.parseString(original).getAsJsonObject();
            var editor = new LaunchArgsEditor(file, selector.disabled);
            if (original != null) {
                for (String value : LaunchProfile.load(file).args()) editor.args.addElement(value);
            }
            int choice = JOptionPane.showOptionDialog(owner, editor.panel, "Target arguments",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null,
                    new Object[]{selector.disabled ? "Save and enable Auto" : "Save", "Cancel"}, null);
            if (choice != 0) return;
            JsonArray values = new JsonArray();
            for (int i = 0; i < editor.args.size(); i++) values.add(editor.args.get(i));
            json.add("args", values);
            save(file, original, json);
            if (selector.disabled) {
                selector.disabled = false;
                selector.button.setText("Launch profile: Auto");
            }
        } catch (IOException | RuntimeException ex) {
            JOptionPane.showMessageDialog(owner, ex.getMessage(), "Launch arguments", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static void save(Path file, String original, JsonObject json) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), ".launch-", ".tmp");
        try {
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping()
                    .create().toJson(json) + System.lineSeparator());
            LaunchProfile.load(temporary);
            if (original == null) {
                Files.move(temporary, file);
            } else {
                if (!Objects.equals(original, Files.readString(file)))
                    throw new IOException("The profile changed while editing. Reopen Args before saving.");
                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private LaunchArgsEditor(Path file, boolean disabled) {
        JPanel header = new JPanel(new BorderLayout(0, 4));
        JTextField path = new JTextField(file.toString(), 36);
        path.setEditable(false);
        path.setToolTipText(file.toString());
        header.add(path, BorderLayout.NORTH);
        header.add(new JLabel("One row per argument. Spaces stay together. No shell quotes needed."));
        if (disabled) header.add(new JLabel("Saving enables the entire profile, including any JVM patches."), BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(JList<?> source, Object value,
                    int index, boolean selected, boolean focused) {
                String text = (String) value;
                return super.getListCellRendererComponent(source, (index + 1) + "    " +
                        (text.isEmpty() ? "(empty argument)" : text.replace("\n", "\\n")), index, selected, focused);
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(480, 205));
        panel.add(scroll);
        JPanel tools = new JPanel();
        for (String name : new String[]{"Add", "Edit", "Remove", "Up", "Down"}) {
            JButton button = new JButton(name);
            button.addActionListener(event -> change(name));
            tools.add(button);
        }
        panel.add(tools, BorderLayout.SOUTH);
    }

    private void change(String action) {
        int i = list.getSelectedIndex();
        if (i < 0 && !action.equals("Add")) return;
        switch (action) {
            case "Add", "Edit" -> {
                boolean add = action.equals("Add");
                JTextArea value = new JTextArea(add ? "" : args.get(i), 3, 34);
                if (JOptionPane.showConfirmDialog(panel, new JScrollPane(value), action + " argument",
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
                if (add) { i = args.size(); args.addElement(value.getText()); }
                else args.set(i, value.getText());
            }
            case "Remove" -> { args.remove(i); i = Math.min(i, args.size() - 1); }
            case "Up", "Down" -> {
                int to = i + (action.equals("Up") ? -1 : 1);
                if (to < 0 || to >= args.size()) return;
                args.add(to, args.remove(i));
                i = to;
            }
        }
        if (i >= 0) { list.setSelectedIndex(i); list.ensureIndexIsVisible(i); }
    }
}
