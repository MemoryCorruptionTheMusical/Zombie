import java.awt.*;
import java.net.URI;
import java.util.Locale;
import java.nio.file.*;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Separate manual sender. The running target never needs upload credentials. */
public final class SubmitLogs {
    private static final String TITLE = "BigBrother - Submit a session";

    public static void main(String[] args) {
        if (args.length == 3 && args[0].equals("--auto")) {
            System.exit(AutoSubmit.run(args[1], args[2]));
        }
        SwingUtilities.invokeLater(() -> {
            try { start(); }
            catch (Exception error) { JOptionPane.showMessageDialog(null, error.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE); }
        });
    }

    private static void start() throws java.io.IOException {
        Path settings = Path.of("delivery.json");
        Delivery shared = Files.notExists(settings) ? null : Delivery.read(settings);
        var picker = new JFileChooser(Path.of("bigbrother-logs").toFile());
        picker.setDialogTitle("Select a completed BigBrother session");
        picker.setFileFilter(new FileNameExtensionFilter("Session events (*.jsonl)", "jsonl"));
        if (picker.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return;
        Path file = picker.getSelectedFile().toPath();
        var endpoint = new JTextField(32);
        var key = new JPasswordField(32);
        var token = new JPasswordField(32);
        var build = new JTextField(32);
        var readable = new JCheckBox("Include matching human log if present");
        var summary = new JCheckBox("Include matching session report if present");
        var individual = new JCheckBox("Use an individual upload token");
        boolean personal = shared != null && shared.personal();
        if (shared != null) {
            endpoint.setText(shared.endpoint.toString());
            endpoint.setCaretPosition(0);
            endpoint.setEditable(false);
            build.setText(shared.build);
            token.setEnabled(false);
            individual.addActionListener(e -> {
                token.setEnabled(individual.isSelected());
                if (!individual.isSelected()) token.setText("");
            });
        }
        if (personal) {
            individual.setEnabled(false);
            key.setEnabled(false);
            token.setEnabled(false);
        }
        Object[] form = personal
                ? new Object[]{"Personal delivery for " + (shared.label.isEmpty() ? "enrolled tester" : shared.label), endpoint,
                        "Build: " + (shared.build.isEmpty() ? "(unspecified)" : shared.build), readable, summary,
                        "This console-issued configuration is already linked to your tester account. Nothing is sent yet."}
                : shared == null
                ? new Object[]{"Console URL (https://your-console/api/submit)", endpoint,
                        "Upload token", token, "Alpha key (optional)", key,
                        "Build label (optional)", build, readable, summary,
                        "Without a key you can choose a local alias. Nothing is sent yet."}
                : new Object[]{"Shared delivery to", endpoint,
                        "Alpha key (optional, keep it private)", key,
                        "Leave blank to choose a local alias.", individual, token, readable, summary};
        URI uri;
        String credential, alpha, label;
        while (true) {
            if (JOptionPane.showConfirmDialog(null, form, TITLE, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            try {
                uri = shared == null ? Submission.endpoint(endpoint.getText()) : shared.endpoint;
                credential = personal ? shared.token : shared != null && !individual.isSelected()
                        ? shared.token : new String(token.getPassword()).strip();
                alpha = personal ? shared.alphaKey : new String(key.getPassword()).strip();
                label = personal ? shared.build : build.getText().strip();
                Submission.validate(alpha, credential, label);
                break;
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(null, "Check the endpoint, upload token and Alpha key format.",
                        TITLE, JOptionPane.ERROR_MESSAGE);
            }
        }
        token.setText("");
        key.setText("");
        boolean board = false;
        if (alpha.isEmpty()) {
            int choice = JOptionPane.showOptionDialog(null,
                    "No Alpha key. Use this PC's motherboard serial to derive a private alias for this console?\n"
                    + "Only the alias is submitted. If the serial is unavailable, a local ID is used.\n"
                    + "Both options store a random seed under your Windows user profile.",
                    TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                    new String[]{"Use board alias", "Use local ID only", "Cancel"}, "Use local ID only");
            if (choice != 0 && choice != 1) return;
            board = choice == 0;
        }
        prepare(file, uri, credential, alpha, label, board, readable.isSelected(), summary.isSelected(), personal);
    }

    private static void prepare(Path file, URI uri, String token, String key, String build,
                                boolean useBoard, boolean log, boolean report, boolean enrolled) {
        var busy = new JDialog((Frame)null, TITLE, false);
        busy.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var progress = new JLabel("Preparing the selected session...");
        progress.setBorder(BorderFactory.createEmptyBorder(20, 32, 20, 32));
        busy.add(progress);
        busy.pack();
        busy.setLocationRelativeTo(null);
        busy.setVisible(true);
        Thread.startVirtualThread(() -> {
            try (var session = Submission.read(file, log, report)) {
                String identity = key.isEmpty()
                        ? Submission.alias(uri, useBoard ? Submission.board() : "", Submission.seed()) : key;
                String review = "Destination: " + uri + "\nSession: " + file + "\n"
                        + "Events: " + session.events() + " bytes"
                        + (session.text() < 0 ? "" : "\nHuman log: " + session.text() + " bytes")
                        + (session.report() < 0 ? "" : "\nReport: " + session.report() + " bytes")
                        + String.format(Locale.ROOT, "\nOriginal files: %.2f MiB   |   Daily quota charge: %.2f MiB",
                                session.size() / 1048576.0, Submission.payload(identity, build, session).contentLength() / 1048576.0)
                        + "\nBuild: " + (build.isEmpty() ? "(unspecified)" : build)
                        + "\nIdentity: " + (enrolled ? "Personal enrolled tester" : key.isEmpty() ? (identity.startsWith("board_") ? "Board alias" : "Local ID") : "Provided Alpha key")
                        + "\n\nThe selected files are sent in full. Check them for secrets before sharing.";
                var approved = new java.util.concurrent.atomic.AtomicBoolean();
                SwingUtilities.invokeAndWait(() -> {
                    var text = new JTextArea(review, 13, 58);
                    text.setLineWrap(true);
                    text.setWrapStyleWord(true);
                    text.setEditable(false);
                    text.setCaretPosition(0);
                    Object preview = new JScrollPane(text);
                    if (key.isEmpty()) {
                        var alias = new JPasswordField(identity, 40);
                        alias.setEditable(false);
                        char mask = alias.getEchoChar();
                        var reveal = new JCheckBox("Show private Alpha key for portal registration");
                        reveal.addActionListener(e -> alias.setEchoChar(reveal.isSelected() ? (char)0 : mask));
                        preview = new Object[]{preview, reveal, alias, "Keep this key private. Save it before submitting."};
                    }
                    approved.set(JOptionPane.showOptionDialog(busy, preview, TITLE,
                            JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                            new String[]{"Submit session", "Cancel"}, "Cancel") == 0);
                    if (approved.get()) progress.setText("Submitting session...");
                });
                if (!approved.get()) return;
                var result = Submission.send(uri, token, identity, build, session, true);
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
                        (result.duplicate() ? "Already submitted. " : "Accepted. ") + "Receipt " + result.number(),
                        TITLE, JOptionPane.INFORMATION_MESSAGE));
            } catch (Exception ex) {
                String message = ex instanceof java.io.IOException && ex.getMessage() != null
                        ? ex.getMessage() : "Check the connection and session files.";
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
                        "Submission failed. " + message, TITLE, JOptionPane.ERROR_MESSAGE));
            } finally { SwingUtilities.invokeLater(busy::dispose); }
        });
    }
}
