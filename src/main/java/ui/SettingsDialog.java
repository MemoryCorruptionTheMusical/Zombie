package ui;

import config.ZombieConfig;
import java.awt.Frame;
import java.awt.GridLayout;
import javax.swing.*;
import javax.swing.text.StyledDocument;

public class SettingsDialog extends JDialog {
    public ZombieConfig config;
    public MainFrame mainFrame; //importing a reference to this saves us many headaches in the future.
    public JTextField jar = new JTextField();
    public JButton browseJar = new JButton("Browse...");
    public JTextField autorun = new JTextField();
    public JTextField font = new JTextField();
    public JSpinner size = new JSpinner(new SpinnerNumberModel(14, 8, 40, 1));
    public JCheckBox highlighting = new JCheckBox();
    public JCheckBox timestamps = new JCheckBox();
    public JCheckBox autoScroll = new JCheckBox();
    public JCheckBox loadAutorun = new JCheckBox();
    public JTextField instanceName = new JTextField();

    public SettingsDialog(MainFrame mainFrame, ZombieConfig config) {
        super(mainFrame, true);

        this.mainFrame = mainFrame;
        this.config = config;

        JTabbedPane tabs = new JTabbedPane();

        /*
         * General
         */
        JPanel general = settingsPanel();

        JPanel jarPanel = new JPanel(new java.awt.BorderLayout(6, 0));
        jarPanel.add(jar, java.awt.BorderLayout.CENTER);
        jarPanel.add(browseJar, java.awt.BorderLayout.EAST);

        browseJar.addActionListener(e -> browseClientJar());

        addSetting(general, "Default JAR", jarPanel);
        addSetting(general, "Default instance name", instanceName);

        tabs.addTab("General", general);

        /*
         * Scripting
         */
        JPanel scripting = settingsPanel();

        addSetting(scripting, "Autorun script", autorun);
        addSetting(scripting, "Load autorun on startup", loadAutorun);

        tabs.addTab("Scripting", scripting);

        /*
         * Editor
         */
        JPanel editor = settingsPanel();

        addSetting(editor, "Font", font);
        addSetting(editor, "Font size", size);
        addSetting(editor, "Syntax highlighting", highlighting);

        tabs.addTab("Editor", editor);

        /*
         * Console
         */
        JPanel console = settingsPanel();

        addSetting(console, "Show timestamps", timestamps);
        addSetting(console, "Auto-scroll", autoScroll);

        tabs.addTab("Console", console);

        /*
         * Buttons
         */
        JButton save = new JButton("Save");
        save.addActionListener(e -> processSaveButtonClick());

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(
            new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT)
        );

        buttons.add(cancel);
        buttons.add(save);

        setLayout(new java.awt.BorderLayout());
        add(tabs, java.awt.BorderLayout.CENTER);
        add(buttons, java.awt.BorderLayout.SOUTH);

        load();

        setTitle("Zombie Settings");
        setSize(600, 300);
        setLocationRelativeTo(mainFrame);
    }
    public void load() {
        jar.setText(config.clientTarget); autorun.setText(config.autorunScript); font.setText(config.editorFont);
        size.setValue(config.editorFontSize); highlighting.setSelected(config.syntaxHighlighting);
        timestamps.setSelected(config.showTimestamps); autoScroll.setSelected(config.autoScrollConsole);
        loadAutorun.setSelected(config.loadAutorunOnStartup);
        instanceName.setText(config.defaultInstanceName);
    }

    public void save() {
        config.clientTarget = jar.getText().trim(); config.autorunScript = autorun.getText().trim();
        config.editorFont = font.getText().trim(); config.editorFontSize = (Integer) size.getValue();
        config.syntaxHighlighting = highlighting.isSelected(); config.showTimestamps = timestamps.isSelected();
        config.autoScrollConsole = autoScroll.isSelected();
        config.loadAutorunOnStartup = loadAutorun.isSelected();
        config.defaultInstanceName = instanceName.getText().trim();
        try { config.save(); }
        catch (Exception ex) { JOptionPane.showMessageDialog(this, ex.toString(), "Could not save settings", JOptionPane.ERROR_MESSAGE); }
    }

    public void processSaveButtonClick() {
        save();
        mainFrame.applySettingsChanges();
    }
    public void browseClientJar() {
        JFileChooser chooser = new JFileChooser();

        chooser.setDialogTitle("Choose default JAR");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        chooser.setFileFilter(
            new javax.swing.filechooser.FileNameExtensionFilter(
            "Java Archives (*.jar)",
            "jar"
        )
        );

        String current = jar.getText().trim();

        if (!current.isEmpty()) {
            java.io.File file = new java.io.File(current);

            if (file.isFile()) {
                chooser.setSelectedFile(file);
            } else if (file.getParentFile() != null) {
                chooser.setCurrentDirectory(file.getParentFile());
            }
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            jar.setText(
                chooser.getSelectedFile().getAbsolutePath()
            );
        }
    }
    public JPanel settingsPanel() {
        JPanel panel = new JPanel(new java.awt.GridBagLayout());

        panel.setBorder(
            BorderFactory.createEmptyBorder(20, 20, 20, 20)
        );

        /*
         * Invisible filler consumes all remaining vertical space,
         * keeping the actual settings pinned to the top.
         */
        java.awt.GridBagConstraints filler =
        new java.awt.GridBagConstraints();

        filler.gridx = 0;
        filler.gridy = 1000;
        filler.gridwidth = 2;
        filler.weighty = 1.0;
        filler.fill = java.awt.GridBagConstraints.VERTICAL;

        panel.add(Box.createVerticalGlue(), filler);

        return panel;
    }

    public void addSetting(
        JPanel panel,
        String label,
        JComponent component) {

        int row = panel.getComponentCount() - 1;

        java.awt.GridBagConstraints left =
        new java.awt.GridBagConstraints();

        left.gridx = 0;
        left.gridy = row;
        left.weightx = 0.0;
        left.anchor = java.awt.GridBagConstraints.WEST;
        left.insets = new java.awt.Insets(5, 0, 5, 16);

        java.awt.GridBagConstraints right =
        new java.awt.GridBagConstraints();

        right.gridx = 1;
        right.gridy = row;
        right.weightx = 1.0;
        right.fill = java.awt.GridBagConstraints.HORIZONTAL;
        right.anchor = java.awt.GridBagConstraints.WEST;
        right.insets = new java.awt.Insets(5, 0, 5, 0);

        panel.add(new JLabel(label), left);
        panel.add(component, right);
    }
}
