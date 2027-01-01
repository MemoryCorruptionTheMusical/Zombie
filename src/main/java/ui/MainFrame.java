package ui;

import client.ClientLoader;
import block.ui.BlockUI;
import block.ui.BlockUIContribution;
import block.ui.BlockUIRegistration;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import client.AppInstance;
import console.ConsoleBus;
import console.ConsoleLevel;
import java.awt.Dimension;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import client.SwingRoute;
import reflection.ReflectionUtil;
import script.API;
import script.RhinoUtil;
import script.ScriptRunner;
import ui.ConsolePane;
import ui.ScriptHighlighter;
import ui.SettingsDialog;
import config.ZombieConfig;
import java.awt.FlowLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentListener;
import javax.swing.event.DocumentEvent;

public class MainFrame extends javax.swing.JFrame {
    private final SwingRoute swingOwner = SwingRoute.current();
    private final javax.swing.UIDefaults hostLookAndFeel = UIManager.getLookAndFeelDefaults();
    public API api;
    public JPanel newTabButton;
    public ScriptRunner scripts;
    public ConsoleBus console;
    public ZombieConfig config;
    public final File sessionTarget;
    private final java.util.List<String> sessionArgs;
    public ConsolePane scriptConsole;
    public ConsolePane allConsole;
    public Map<String, ConsolePane> instanceConsoles = new LinkedHashMap<>();
    public javax.swing.JLabel unlockCat;
    public javax.swing.JLabel unlockStatus;
    public Dimension mainSize;
    public int unlockCurrent;
    public int unlockTotal;
    public int catFrame;
    public javax.swing.Timer unlockTimer;
    public RhinoUtil rhino;
    public java.util.function.Consumer<String> printOutput;
    public javax.swing.JTabbedPane editorTabs;
    public Map<java.awt.Component, ScriptTab> scriptTabs =
    new LinkedHashMap<>();
    public final Map<BlockUIContribution, AbstractButton> blockControls =
            new LinkedHashMap<>();
    public BlockUI observedBlockUI;
    public BlockUIRegistration blockAdded;
    public BlockUIRegistration blockRemoved;
    public final Runnable activeChanged = this::refreshBlockControls;
    public boolean blockUIClosed;

    public void setPrintOutput(
        java.util.function.Consumer<String> printOutput) {
        this.printOutput = printOutput;
    }

    public void print(String value) {
        if (printOutput != null) {
            printOutput.accept(value);
        } else {
            System.out.println(value);
        }
    }
    public MainFrame(
        RhinoUtil rhino,
        API api,
        ConsoleBus console,
        ZombieConfig config
    ) {
        this.rhino = rhino;
        this.api = api;
        this.console = console;
        this.config = config;
        AppInstance initial = api.active();
        this.sessionTarget = initial == null
                ? new File(config.clientTarget) : initial.loader.target();
        this.sessionArgs = initial == null ? java.util.List.of() : initial.loader.launchArgs();
        this.scripts = new ScriptRunner(rhino, console, api);

        initComponents();
        JMenuItem manageBlocks = new JMenuItem("Blocks...");
        manageBlocks.addActionListener(event -> {
            AppInstance instance = api.active();
            if (instance != null) new BlocksDialog(this, instance).setVisible(true);
        });
        mnuTools.add(manageBlocks);
        api.activeListeners.add(activeChanged);
        refreshBlockControls();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                closeBlockUI();
            }
        });

        editorTabs = new javax.swing.JTabbedPane();
        editorScrollPane.setViewportView(editorTabs);
        setupScriptShortcuts();
        setupNewTabButton();

        setupConsoles();
        captureStdout();

        if (config.loadAutorunOnStartup) {
            loadAutorun();
        }

        refreshInstances();

        setSize(1000, 760);
        mainSize = getSize();
        setLocationRelativeTo(null);

        rhino.setClearConsole(() -> swingOwner.execute(this::clearConsoles));
    }

    public void setupDirtyTracking(ScriptTab tab) {
        tab.editor.getDocument().addDocumentListener(
            new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    markScriptDirty(tab);
            }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    markScriptDirty(tab);
            }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    // Attribute changes from syntax highlighting
                    // do not mean the script itself changed.
            }
        }
        );
    }
    public void setupScriptShortcuts() {
        javax.swing.JRootPane root = getRootPane();

        javax.swing.InputMap input =
        root.getInputMap(
            javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        javax.swing.ActionMap actions =
        root.getActionMap();

        input.put(
            javax.swing.KeyStroke.getKeyStroke("control S"),
            "saveScript"
        );

        input.put(
            javax.swing.KeyStroke.getKeyStroke("control W"),
            "closeScript"
        );

        input.put(
            javax.swing.KeyStroke.getKeyStroke("control N"),
            "newScript"
        );

        input.put(
            javax.swing.KeyStroke.getKeyStroke("control O"),
            "openScript"
        );

        actions.put(
            "saveScript",
            new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(
                java.awt.event.ActionEvent e) {
                    saveScript();
            }
        }
        );

        actions.put(
            "closeScript",
            new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(
                java.awt.event.ActionEvent e) {

                    ScriptTab tab = activeScriptTab();

                    if (tab != null) {
                        closeScriptTab(tab);
                }
            }
        }
        );

        actions.put(
            "newScript",
            new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(
                java.awt.event.ActionEvent e) {
                    newScript();
            }
        }
        );

        actions.put(
            "openScript",
            new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(
                java.awt.event.ActionEvent e) {
                    openScript();
            }
        }
        );
    }
    public void markScriptDirty(ScriptTab tab) {
        if (tab.dirty) {
            return;
        }

        tab.dirty = true;
        updateScriptTabHeader(tab);
    }
    public void refreshInstances() {
        Object selected = instanceSelector.getSelectedItem();
        AppInstance active = api.active();

        instanceSelector.removeAllItems();

        for (AppInstance instance : api.instances()) {
            if (instance.ui.host == null) instance.ui.host = new BlockUI.Host() {
                public void execute(Runnable action) { swingOwner.execute(action); }
                public void openDraft(String text) {
                    newScript();
                    var tab = activeScriptTab();
                    tab.editor.setText(text);
                    tab.editor.setCaretPosition(0);
                }
                public void closeInstance() { MainFrame.this.closeInstance(instance); }
            };
            instanceSelector.addItem(instance.name);
            addInstanceConsole(instance.name);
        }

        if (selected != null && api.instance(selected.toString()) != null) {
            instanceSelector.setSelectedItem(selected.toString());
        } else if (active != null) {
            instanceSelector.setSelectedItem(active.name);
        }
    }
    public void setupConsoles() {
        scriptConsole = new ConsolePane(config, "script");
        allConsole = new ConsolePane(config, null);
        outputTabs.addTab("Script", new JScrollPane(scriptConsole));
        outputTabs.addTab("All", new JScrollPane(allConsole));
        console.listen(m -> {
                scriptConsole.append(m);
                allConsole.append(m);

                if (m.instance != null) {
                    ConsolePane pane = instanceConsoles.get(m.instance);

                    if (pane != null) {
                        pane.append(m);
                }
            }
        });
    }
    public void addInstanceConsole(String name) {
        if (instanceConsoles.containsKey(name)) {
            return;
        }

        ConsolePane pane = new ConsolePane(config, null);

        instanceConsoles.put(name, pane);
        outputTabs.addTab(name, new JScrollPane(pane));
    }
    public void refreshConsoles() {
        scriptConsole.reloadMessages();
        allConsole.reloadMessages();

        for (ConsolePane pane : instanceConsoles.values()) {
            pane.reloadMessages();
        }
    }
    public void clearConsoles() {
        scriptConsole.clear();
        allConsole.clear();

        for (ConsolePane pane : instanceConsoles.values()) {
            pane.clear();
        }
    }

    public java.util.concurrent.CompletableFuture<java.util.List<String>> closeSelectedInstance() {
        if (!swingOwner.isDispatchThread()) throw new IllegalStateException("Close on the host queue");
        return closeInstance(api.requireActive());
    }

    private java.util.concurrent.CompletableFuture<java.util.List<String>> closeInstance(AppInstance instance) {
        if (!swingOwner.isDispatchThread() || api.instance(instance.name) != instance)
            throw new IllegalStateException("Instance is no longer attached to this host");
        if (scripts.running) throw new IllegalStateException("Stop the running script first");
        if (!instance.loader.isolatedSwing())
            throw new IllegalStateException("Only launched, isolated instances can be closed independently");
        var result = instance.shutdown();
        instance.ui.host = null;
        api.detach(instance);
        refreshInstances();
        return result.whenCompleteAsync((remaining, error) -> {
            if (error != null) console.error(instance.name, "cleanup", error.toString());
            else if (!remaining.isEmpty()) {
                console.warn(instance.name, "cleanup", "Waiting for: " + remaining);
                instance.loader.settled().whenCompleteAsync((live, failure) -> {
                    if (failure != null) console.error(instance.name, "cleanup", failure.toString());
                    else if (!live.isEmpty()) console.warn(instance.name, "cleanup", "Still running: " + live);
                    else console.info(instance.name, "cleanup", "Remaining workers exited");
                }, swingOwner);
            }
            else console.info(instance.name, "cleanup", "Instance closed");
        }, swingOwner);
    }

    public void createInstance() {
        String name = JOptionPane.showInputDialog(
            this,
            "Instance name:",
            "Create Instance",
            JOptionPane.PLAIN_MESSAGE
        );

        if (name == null) {
            return;
        }

        name = name.trim();

        if (name.isEmpty()) {
            return;
        }

        try {
            ClientLoader loader = ClientLoader.forSession(sessionTarget, sessionArgs);

            AppInstance instance =
            api.add(name, loader);

            api.active(name);

            refreshInstances();
            instanceSelector.setSelectedItem(name);

        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                this,
                ex.getMessage(),
                "Unable to Create Instance",
                JOptionPane.ERROR_MESSAGE
            );

            ex.printStackTrace();
        }
    }

    public void selectInstance() {
        Object value = instanceSelector.getSelectedItem();
        if (value == null) return;
        try { api.active(value.toString()); }
        catch (Exception ex) { console.error("system", ex.toString()); }
    }

    public void launchSelected() {
        Object selected = instanceSelector.getSelectedItem();
        if (selected == null) return;
        api.active(selected.toString());
        launchInstance(api.active());
    }

    private void launchInstance(AppInstance instance) {
        if (instance == null) {
            JOptionPane.showMessageDialog(this, "No active instance.", "Launch Client",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            String main = instance.loader.manifestMainClass();
            if (main == null) {
                main = JOptionPane.showInputDialog(this,
                        "No Main-Class in " + instance.loader.target().getName()
                                + ".\nEnter the fully qualified main class, or cancel to keep inspecting.",
                        "Launch Client", JOptionPane.QUESTION_MESSAGE);
                if (main == null || main.isBlank()) return;
                main = main.strip().replace('/', '.');
            }
            launchButton.setEnabled(false);
            Timer timer = new Timer(500, e -> launchButton.setEnabled(true));
            timer.setRepeats(false);
            timer.start();
            instance.loader.launch(main, instance.loader.launchArgs().toArray(String[]::new));
            console.info(instance.name, "system", "Launching " + main);
        } catch (IOException | IllegalStateException ex) {
            console.error(instance.name, "system", ex.toString());
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Unable to Launch",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    public void runScript() {
        try {
            ScriptTab tab = activeScriptTab();

            if (tab == null) {
                return;
            }

            scripts.run(tab.editor.getText(), tab.file == null ? tab.name() : tab.file.getPath());
        }
        catch (Throwable ex) { console.error("script", ex.toString()); }
    }

    public void stopScript() { scripts.stop(); }

    public void refreshBlockControls() {
        if (swingOwner.isDispatchThread()) refreshBlockControlsOnHost();
        else swingOwner.execute(this::refreshBlockControlsOnHost);
    }

    private void refreshBlockControlsOnHost() {
        if (blockUIClosed) return;

        AppInstance instance = api.active();
        BlockUI current = instance == null ? null : instance.ui;
        if (observedBlockUI != current) {
            stopObservingBlockUI();
            observedBlockUI = current;
            if (current != null) {
                blockAdded = current.onAdded(ignored -> refreshBlockControls());
                blockRemoved = current.onRemoved(ignored -> refreshBlockControls());
            }
        }

        var contributions = current == null
                ? java.util.List.<BlockUIContribution>of() : current.contributions();
        blockControls.entrySet().removeIf(entry -> {
            if (contributions.contains(entry.getKey())) return false;
            AbstractButton button = entry.getValue();
            button.getParent().remove(button);
            return true;
        });

        for (BlockUIContribution contribution : contributions) {
            if (blockControls.containsKey(contribution)) continue;
            boolean toolbar = contribution.type == BlockUIContribution.Type.TOOLBAR_ACTION;
            AbstractButton button = newBlockControl(contribution.label, toolbar);
            button.setToolTipText(contribution.tooltip);
            button.addActionListener(event -> {
                if (api.active() != instance || !current.contributions().contains(contribution)) return;
                try {
                    contribution.action.run();
                } catch (Throwable ex) {
                    console.error(contribution.owner, ex.toString());
                    ex.printStackTrace();
                }
            });
            if (toolbar) toolbarPanel.add(button);
            else mnuTools.add(button);
            blockControls.put(contribution, button);
        }

        toolbarPanel.revalidate();
        toolbarPanel.repaint();
        mnuTools.revalidate();
        mnuTools.repaint();
    }

    private AbstractButton newBlockControl(String label, boolean toolbar) {
        AbstractButton sample = toolbar ? launchButton : mnuSettings;
        AbstractButton button = toolbar ? new JButton(label) : new JMenuItem(label);
        // The target may replace UIManager's defaults in the shared Swing context.
        // Create a delegate for this control from the host's original defaults.
        if (hostLookAndFeel.getUIClass(button.getUIClassID(), MainFrame.class.getClassLoader()) != null
                && hostLookAndFeel.getUI(button) instanceof javax.swing.plaf.ButtonUI delegate) {
            button.setUI(delegate);
        }
        button.setFont(sample.getFont());
        button.setForeground(sample.getForeground());
        button.setBackground(sample.getBackground());
        button.setBorder(sample.getBorder());
        button.setMargin(sample.getMargin());
        button.setOpaque(sample.isOpaque());
        button.setContentAreaFilled(sample.isContentAreaFilled());
        button.setBorderPainted(sample.isBorderPainted());
        button.setFocusPainted(sample.isFocusPainted());
        button.setRolloverEnabled(sample.isRolloverEnabled());
        return button;
    }

    public void stopObservingBlockUI() {
        if (blockAdded != null) blockAdded.remove();
        if (blockRemoved != null) blockRemoved.remove();
        blockAdded = null;
        blockRemoved = null;
        observedBlockUI = null;
    }

    public void closeBlockUI() {
        if (blockUIClosed) return;
        blockUIClosed = true;
        api.activeListeners.remove(activeChanged);
        stopObservingBlockUI();
        for (AppInstance instance : api.instances()) {
            instance.ui.host = null;
            instance.closeBlocks();
        }
    }

    @Override
    public void dispose() {
        closeBlockUI();
        super.dispose();
    }

    public void openScript() {
        JFileChooser chooser =
        new JFileChooser("scripts");

        if (chooser.showOpenDialog(this)
            != JFileChooser.APPROVE_OPTION) {
            return;
        }

        openScript(chooser.getSelectedFile());
    }

    public void openScript(File file) {
        try {
            ScriptTab tab = new ScriptTab(file);

            configureScriptTab(tab);

            tab.editor.setText(
                Files.readString(
                file.toPath(),
                StandardCharsets.UTF_8
            )
            );

            tab.editor.setCaretPosition(0);
            setupDirtyTracking(tab);
            scriptTabs.put(tab.scrollPane, tab);
            int index = editorTabs.indexOfComponent(newTabButton);

            editorTabs.insertTab(
                tab.name(),
                null,
                tab.scrollPane,
                null,
                index
            );
            setupScriptTabHeader(tab);
            editorTabs.setSelectedComponent(
                tab.scrollPane
            );

        } catch (IOException ex) {
            console.error("script", ex.toString());
        }
    }
    public void saveScript() {
        ScriptTab tab = activeScriptTab();

        if (tab != null) {
            saveScript(tab);
        }
    }

    public void saveScript(ScriptTab tab) {
        if (tab.file == null) {
            saveScriptAs(tab);
            return;
        }

        try {
            Files.writeString(
                tab.file.toPath(),
                tab.editor.getText(),
                StandardCharsets.UTF_8
            );

            tab.dirty = false;
            updateScriptTabHeader(tab);

        } catch (IOException ex) {
            console.error("script", ex.toString());
        }
    }
    public void saveScriptAs() {
        ScriptTab tab = activeScriptTab();

        if (tab != null) {
            saveScriptAs(tab);
        }
    }

    public void saveScriptAs(ScriptTab tab) {
        JFileChooser chooser =
        new JFileChooser("scripts");

        if (chooser.showSaveDialog(this)
            != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File oldFile = tab.file;
        tab.file = chooser.getSelectedFile();

        saveScript(tab);

        if (tab.dirty) {
            // Write failed. Don't pretend the tab belongs
            // to the new file.
            tab.file = oldFile;
            updateScriptTabHeader(tab);
        }
    }
    public void loadAutorun() {
        File file = new File(config.autorunScript);

        if (!file.exists()) {
            return;
        }

        openScript(file);

        console.info(
            "system",
            "Loaded " + file.getPath()
        );
    }

    public void showAbout() {
        String message =
        "Zombie\n" +
        "Black Magic for Black Boxes\n\n" +
        "A general-purpose Java dynamic analysis and instrumentation platform.\n\n" +
        "Copyright (c) 2026 Memory Corruption The Musical.\n" +
        "Released under the Zombie MIT License. See LICENSE.\n\n" +
        "Please abuse bugs responsibly.";

        JOptionPane.showMessageDialog(
            this,
            message,
            "About Zombie",
            JOptionPane.INFORMATION_MESSAGE
        );
    }
    public void showSettings() {
        new SettingsDialog(this, config).setVisible(true);
    }
    public void applySettingsChanges() {
        for (ScriptTab tab : scriptTabs.values()) {
            if (config.syntaxHighlighting) {
                tab.highlighter.highlight();
            } else {
                tab.highlighter.clearHighlighting();
            }

            tab.editor.setFont(
                new Font(
                config.editorFont,
                Font.PLAIN,
                config.editorFontSize
            )
            );
        }

        refreshConsoles();
    }
    public void captureStdout() {
        PrintStream original = System.out;
        System.setOut(new PrintStream(new OutputStream() {
                public StringBuilder line = new StringBuilder();
                @Override public synchronized void write(int b) { if (b == '\n') flushLine(); else if (b != '\r') line.append((char)b); }
                @Override public synchronized void flush() { if (!line.isEmpty()) flushLine(); original.flush(); }
                public void flushLine() { String s = line.toString(); line.setLength(0); bigbrother.ExitTrace.forwardStdout(original, s); if (!s.isEmpty()) console.capturedStdout(s); }
        }, true));
    }
    public ScriptTab activeScriptTab() {
        java.awt.Component selected =
        editorTabs.getSelectedComponent();

        return scriptTabs.get(selected);
    }
    public void setupScriptTabHeader(ScriptTab tab) {
        JPanel header = new JPanel(
            new FlowLayout(FlowLayout.LEFT, 4, 0)
        );

        header.setOpaque(false);

        JLabel title = new JLabel(
            tab.name() + (tab.dirty ? " *" : "")
        );

        JButton close = new JButton("×");
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setFocusPainted(false);
        close.setFocusable(false);
        close.setMargin(
            new java.awt.Insets(0, 2, 0, 2)
        );

        close.addActionListener(e -> closeScriptTab(tab));

        header.add(title);
        header.add(close);

        int index =
        editorTabs.indexOfComponent(tab.scrollPane);

        if (index >= 0) {
            editorTabs.setTabComponentAt(index, header);
        }
    }

    public void updateScriptTabHeader(ScriptTab tab) {
        int index =
        editorTabs.indexOfComponent(tab.scrollPane);

        if (index < 0) {
            return;
        }

        editorTabs.setTitleAt(index, tab.name());
        setupScriptTabHeader(tab);
    }

    public void closeScriptTab(ScriptTab tab) {
        if (tab.dirty) {
            int result = JOptionPane.showConfirmDialog(
                this,
                "Save changes to " + tab.name() + "?",
                "Unsaved Changes",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE
            );

            if (result == JOptionPane.CANCEL_OPTION
                    || result == JOptionPane.CLOSED_OPTION) {
                return;
            }

            if (result == JOptionPane.YES_OPTION) {
                saveScript(tab);

                if (tab.dirty) {
                    // Save failed or Save As was cancelled.
                    return;
                }
            }
        }

        scriptTabs.remove(tab.scrollPane);
        editorTabs.remove(tab.scrollPane);
    }

    public void newScript() {
        ScriptTab tab = new ScriptTab(null);

        configureScriptTab(tab);
        setupDirtyTracking(tab);
        scriptTabs.put(tab.scrollPane, tab);

        int index = editorTabs.indexOfComponent(newTabButton);

        editorTabs.insertTab(
            tab.name(),
            null,
            tab.scrollPane,
            null,
            index
        );
        setupScriptTabHeader(tab);
        editorTabs.setSelectedComponent(tab.scrollPane);
    }

    public void configureScriptTab(ScriptTab tab) {
        tab.editor.setFont(
            new Font(
            config.editorFont,
            Font.PLAIN,
            config.editorFontSize
        )
        );

        tab.highlighter.setEnabled(
            config.syntaxHighlighting
        );
    }
    public void setupNewTabButton() {
        newTabButton = new JPanel();

        editorTabs.addTab("+", newTabButton);

        editorTabs.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(java.awt.event.MouseEvent e) {
                    int index = editorTabs.indexAtLocation(
                    e.getX(),
                    e.getY()
                );

                    if (index >= 0
                        && editorTabs.getComponentAt(index) == newTabButton) {
                        newScript();
                }
            }
        });
    }
    public void animateCat() {
        String[] cats = {" /\\_/\\\\\n( o.o )ﾉ\n > ^ <", " /\\_/\\\\\nﾉ( o.o )\n > ^ <", " /\\_/\\\\\n( o.o )ﾉ\n > ^ <", " /\\_/\\\\\n( o.o )\n > ^ <"};
        catFrame = (catFrame + 1) % cats.length;
        unlockCat.setText("<html><pre>" + cats[catFrame].replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</pre></html>");
        unlockStatus.setText("Unlocking client... " + String.format("%,d", unlockCurrent) + " / " + String.format("%,d", unlockTotal));
    }

    public void unlock(ReflectionUtil reflection, String instanceName) {
        setupUnlockIndicator(instanceName);
        unlockTotal = reflection.classNames.size();
        Thread thread = new Thread(() -> {
                reflection.unlockAll(current -> unlockCurrent = current);
                swingOwner.execute(() -> {
                    unlockTimer.stop();
                    unlockCat.setText("<html><pre> /\\_/\\\\\n( ^.^ )\n &gt; ^ &lt;</pre></html>");
                    unlockStatus.setText("Unlocked " + String.format("%,d", unlockTotal) + " classes for " + instanceName + ".");
                    javax.swing.Timer hide = new javax.swing.Timer(600, e -> getGlassPane().setVisible(false));
                    hide.setRepeats(false); hide.start();
                    console.success(instanceName, "reflection", "Reflection unlocked: " + unlockTotal + " classes scanned");
            });
        }, "Reflection-Unlock-" + instanceName);
        thread.start();
    }

    public void setupUnlockIndicator(String instanceName) {
        javax.swing.JPanel overlay = new javax.swing.JPanel(new java.awt.GridBagLayout());
        javax.swing.JPanel catPanel = new javax.swing.JPanel();
        catPanel.setOpaque(false); catPanel.setLayout(new javax.swing.BoxLayout(catPanel, javax.swing.BoxLayout.Y_AXIS));
        unlockCat = new javax.swing.JLabel("<html><pre> /\\_/\\\\\n( o.o )ﾉ\n &gt; ^ &lt;</pre></html>");
        unlockStatus = new javax.swing.JLabel("Preparing " + instanceName + "...");
        unlockCat.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 16)); unlockStatus.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        unlockCat.setAlignmentX(CENTER_ALIGNMENT); unlockStatus.setAlignmentX(CENTER_ALIGNMENT);
        catPanel.add(unlockCat); catPanel.add(javax.swing.Box.createVerticalStrut(8)); catPanel.add(unlockStatus); overlay.add(catPanel);
        setGlassPane(overlay); overlay.setVisible(true);
        unlockTimer = new javax.swing.Timer(250, e -> animateCat()); unlockTimer.start();
    }

    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        toolbarPanel = new javax.swing.JPanel();
        openButton = new javax.swing.JButton();
        saveButton = new javax.swing.JButton();
        runButton = new javax.swing.JButton();
        stopButton = new javax.swing.JButton();
        addInstanceButton = new javax.swing.JButton();
        instanceSelector = new javax.swing.JComboBox<>();
        launchButton = new javax.swing.JButton();
        mainSplitPane = new javax.swing.JSplitPane();
        editorScrollPane = new javax.swing.JScrollPane();
        outputTabs = new javax.swing.JTabbedPane();
        jMenuBar1 = new javax.swing.JMenuBar();
        mnuFile = new javax.swing.JMenu();
        mnuAbout = new javax.swing.JMenuItem();
        mnuScripts = new javax.swing.JMenu();
        mnuNewScript = new javax.swing.JMenuItem();
        mnuSaveScript = new javax.swing.JMenuItem();
        mnuSaveScriptAs = new javax.swing.JMenuItem();
        mnuOpenScript = new javax.swing.JMenuItem();
        jSeparator1 = new javax.swing.JPopupMenu.Separator();
        mnuExit = new javax.swing.JMenuItem();
        mnuTools = new javax.swing.JMenu();
        mnuSettings = new javax.swing.JMenuItem();

        setDefaultCloseOperation(javax.swing.WindowConstants.EXIT_ON_CLOSE);
        setTitle("Zombie");

        toolbarPanel.setLayout(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));

        openButton.setText("Open");
        openButton.addActionListener(this::openButtonActionPerformed);
        toolbarPanel.add(openButton);

        saveButton.setText("Save");
        saveButton.addActionListener(this::saveButtonActionPerformed);
        toolbarPanel.add(saveButton);

        runButton.setText("Run");
        runButton.addActionListener(this::runButtonActionPerformed);
        toolbarPanel.add(runButton);

        stopButton.setText("Stop");
        stopButton.addActionListener(this::stopButtonActionPerformed);
        toolbarPanel.add(stopButton);

        addInstanceButton.setText("+ Instance");
        addInstanceButton.addActionListener(this::addInstanceButtonActionPerformed);
        toolbarPanel.add(addInstanceButton);

        instanceSelector.setPreferredSize(new java.awt.Dimension(160, 26));
        instanceSelector.addActionListener(this::instanceSelectorActionPerformed);
        toolbarPanel.add(instanceSelector);

        launchButton.setText("Launch");
        launchButton.addActionListener(this::launchButtonActionPerformed);
        toolbarPanel.add(launchButton);
        if (Boolean.getBoolean("zombie.swing.isolated")) {
            JButton closeInstance = new JButton("Close Instance");
            closeInstance.addActionListener(event -> {
                try { closeSelectedInstance(); }
                catch (IllegalStateException failure) { console.warn("cleanup", failure.getMessage()); }
            });
            toolbarPanel.add(closeInstance);
        }

        getContentPane().add(toolbarPanel, java.awt.BorderLayout.NORTH);

        mainSplitPane.setDividerLocation(460);
        mainSplitPane.setOrientation(javax.swing.JSplitPane.VERTICAL_SPLIT);
        mainSplitPane.setResizeWeight(0.65);
        mainSplitPane.setLeftComponent(editorScrollPane);
        mainSplitPane.setRightComponent(outputTabs);

        getContentPane().add(mainSplitPane, java.awt.BorderLayout.CENTER);

        mnuFile.setText("File");

        mnuAbout.setText("About");
        mnuAbout.addActionListener(this::mnuAboutActionPerformed);
        mnuFile.add(mnuAbout);

        mnuScripts.setText("Scripts");

        mnuNewScript.setText("New Script");
        mnuNewScript.addActionListener(this::mnuNewScriptActionPerformed);
        mnuScripts.add(mnuNewScript);

        mnuSaveScript.setText("Save Script");
        mnuSaveScript.addActionListener(this::mnuSaveScriptActionPerformed);
        mnuScripts.add(mnuSaveScript);

        mnuSaveScriptAs.setText("Save Script As");
        mnuSaveScriptAs.addActionListener(this::mnuSaveScriptAsActionPerformed);
        mnuScripts.add(mnuSaveScriptAs);

        mnuOpenScript.setText("Load Script");
        mnuOpenScript.addActionListener(this::mnuOpenScriptActionPerformed);
        mnuScripts.add(mnuOpenScript);

        mnuFile.add(mnuScripts);
        mnuFile.add(jSeparator1);

        mnuExit.setText("Exit");
        mnuExit.addActionListener(this::mnuExitActionPerformed);
        mnuFile.add(mnuExit);

        jMenuBar1.add(mnuFile);

        mnuTools.setText("Tools");

        mnuSettings.setText("Settings");
        mnuSettings.addActionListener(this::mnuSettingsActionPerformed);
        mnuTools.add(mnuSettings);

        jMenuBar1.add(mnuTools);

        setJMenuBar(jMenuBar1);

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void mnuSettingsActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuSettingsActionPerformed
        showSettings();
    }//GEN-LAST:event_mnuSettingsActionPerformed

    private void mnuExitActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuExitActionPerformed
        dispose();
    }//GEN-LAST:event_mnuExitActionPerformed

    private void mnuAboutActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuAboutActionPerformed
        showAbout();
    }//GEN-LAST:event_mnuAboutActionPerformed

    private void mnuNewScriptActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuNewScriptActionPerformed
        newScript();
    }//GEN-LAST:event_mnuNewScriptActionPerformed

    private void mnuSaveScriptActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuSaveScriptActionPerformed
        saveScript();
    }//GEN-LAST:event_mnuSaveScriptActionPerformed

    private void mnuOpenScriptActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuOpenScriptActionPerformed
        openScript();
    }//GEN-LAST:event_mnuOpenScriptActionPerformed

    private void mnuSaveScriptAsActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_mnuSaveScriptAsActionPerformed
        saveScriptAs();
    }//GEN-LAST:event_mnuSaveScriptAsActionPerformed

    private void openButtonActionPerformed(java.awt.event.ActionEvent evt) { openScript(); }
    private void saveButtonActionPerformed(java.awt.event.ActionEvent evt) { saveScript(); }
    private void runButtonActionPerformed(java.awt.event.ActionEvent evt) { runScript(); }
    private void stopButtonActionPerformed(java.awt.event.ActionEvent evt) { stopScript(); }
    private void addInstanceButtonActionPerformed(java.awt.event.ActionEvent evt) { createInstance(); }
    private void instanceSelectorActionPerformed(java.awt.event.ActionEvent evt) {
        Object selected = instanceSelector.getSelectedItem();

        if (selected == null) {
            return;
        }

        api.active(selected.toString());
    }
    private void launchButtonActionPerformed(
        java.awt.event.ActionEvent evt
    ) {
        launchInstance(api.active());
    }
    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton addInstanceButton;
    private javax.swing.JScrollPane editorScrollPane;
    private javax.swing.JComboBox<String> instanceSelector;
    private javax.swing.JMenuBar jMenuBar1;
    private javax.swing.JPopupMenu.Separator jSeparator1;
    private javax.swing.JButton launchButton;
    private javax.swing.JSplitPane mainSplitPane;
    private javax.swing.JMenuItem mnuAbout;
    private javax.swing.JMenuItem mnuExit;
    private javax.swing.JMenu mnuFile;
    private javax.swing.JMenuItem mnuNewScript;
    private javax.swing.JMenuItem mnuOpenScript;
    private javax.swing.JMenuItem mnuSaveScript;
    private javax.swing.JMenuItem mnuSaveScriptAs;
    private javax.swing.JMenu mnuScripts;
    private javax.swing.JMenuItem mnuSettings;
    private javax.swing.JMenu mnuTools;
    private javax.swing.JButton openButton;
    private javax.swing.JTabbedPane outputTabs;
    private javax.swing.JButton runButton;
    private javax.swing.JButton saveButton;
    private javax.swing.JButton stopButton;
    private javax.swing.JPanel toolbarPanel;
    // End of variables declaration//GEN-END:variables
}
