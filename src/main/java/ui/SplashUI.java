package ui;

import java.awt.*;
import javax.swing.*;

/**
 * Lightweight launcher shown while Zombie selects and raises its target JAR.
 *
 * <p>The splash is an undecorated {@link JFrame}, rather than a {@link JWindow}, so Windows keeps
 * it visible as an application window and gives it normal taskbar/z-order behavior.</p>
 */
public class SplashUI extends JFrame {

    public JLabel cat;
    public JLabel tagline;
    public Runnable continueAction;
    public JTextField jarField;
    public JButton browseButton;
    public final LaunchProfileSelector launchProfile = new LaunchProfileSelector(this);

    public String[] catFrames = {
        "<html><pre> /\\_/\\<br>( ^.^ )<br> &gt; ^ &lt;</pre></html>",
        "<html><pre>  /\\_/\\<br> ( ^.^ )<br>  &lt; ^ &lt;</pre></html>",
        "<html><pre> /\\_/\\<br>( ^.^ )<br> &gt; ^ &gt;</pre></html>",
        "<html><pre>  /\\_/\\<br> ( ^.^ )<br>  &lt; ^ &lt;</pre></html>"
    };

    public Timer animation;
    public int frame;

    /** Builds the launcher UI without starting its animation or continuation action. */
    public SplashUI(String taglineText) {
        setUndecorated(true);
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        setTitle("Zombie");
        setAlwaysOnTop(true);

        JPanel outer = new JPanel(new BorderLayout());
        outer.setBackground(new Color(18, 18, 20));
        outer.setBorder(BorderFactory.createEmptyBorder(18, 24, 18, 24));

        JPanel stone = new JPanel();
        stone.setLayout(new BoxLayout(stone, BoxLayout.Y_AXIS));
        stone.setBackground(new Color(43, 43, 46));
        stone.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(82, 82, 86), 2),
            BorderFactory.createEmptyBorder(25, 45, 25, 45)));

        JLabel title = centered("Z O M B I E", 30, Font.BOLD);
        JLabel slogan = centered("BLACK MAGIC FOR BLACK BOXES", 15, Font.PLAIN);
        cat = centered(catFrames[0], 18, Font.PLAIN);
        tagline = centered(
            "<html><div style='text-align:center'>" + escape(taglineText) + "</div></html>",
            13,
            Font.ITALIC);

        JLabel brand = centered("Memory Corruption The Musical", 14, Font.PLAIN);
        JLabel continueLabel = centered("Pet the cat to continue.", 15, Font.BOLD);
        JLabel jarLabel = centered("Target JAR", 13, Font.BOLD);

        jarField = new JTextField();
        jarField.setFont(new Font("Monospaced", Font.PLAIN, 12));
        jarField.setMaximumSize(new Dimension(420, 28));

        browseButton = new JButton("Browse...");
        browseButton.setFont(new Font("Monospaced", Font.PLAIN, 12));
        browseButton.addActionListener(e -> browseJar());

        JPanel jarPanel = new JPanel();
        jarPanel.setLayout(new BoxLayout(jarPanel, BoxLayout.X_AXIS));
        jarPanel.setBackground(new Color(43, 43, 46));
        jarPanel.setAlignmentX(Component.CENTER_ALIGNMENT);
        jarPanel.add(jarField);
        jarPanel.add(Box.createHorizontalStrut(8));
        jarPanel.add(browseButton);

        continueLabel.setForeground(new Color(150, 150, 145));
        stone.add(title);
        stone.add(Box.createVerticalStrut(4));
        stone.add(slogan);
        stone.add(Box.createVerticalStrut(22));
        stone.add(cat);
        stone.add(Box.createVerticalStrut(18));
        stone.add(tagline);
        stone.add(Box.createVerticalStrut(22));
        stone.add(jarLabel);
        stone.add(Box.createVerticalStrut(6));
        stone.add(jarPanel);
        stone.add(Box.createVerticalStrut(8));
        JPanel profilePanel = new JPanel(new BorderLayout(8, 0));
        profilePanel.setOpaque(false);
        profilePanel.setAlignmentX(Component.CENTER_ALIGNMENT);
        JButton argsButton = new JButton("Args...");
        argsButton.addActionListener(event -> LaunchArgsEditor.open(this));
        profilePanel.add(launchProfile.button, BorderLayout.CENTER);
        profilePanel.add(argsButton, BorderLayout.EAST);
        profilePanel.setMaximumSize(new Dimension(420, profilePanel.getPreferredSize().height));
        stone.add(profilePanel);
        stone.add(Box.createVerticalStrut(18));
        stone.add(brand);
        stone.add(Box.createVerticalStrut(12));
        stone.add(continueLabel);

        outer.add(stone);
        setContentPane(outer);

        //Lucky does not get to decide the size of their own litterbox
        setSize(
                480,
                560
        );

        setLocationRelativeTo(null);
        setAlwaysOnTop(true);
        toFront();
        requestFocus();

        animation = new Timer(175, e -> {
                frame = (frame + 1) % catFrames.length;
                cat.setText(catFrames[frame]);
        });

        cat.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent evt) {
                    continueSplash();
            }
        });
    }

    /** Registers the action performed after the user pets the cat. */
    public void onContinue(Runnable action) {
        continueAction = action;
    }

    /** Runs the registered continuation, if one has been supplied. */
    public void continueSplash() {
        if (continueAction == null) {
            return;
        }
        continueAction.run();
    }

    /** Makes the splash visible and starts the cat animation. */
    public void showSplash() {
        setVisible(true);
        animation.start();
    }

    /** Stops splash activity and disposes the launcher window. */
    public void closeSplash() {
        animation.stop();
        setVisible(false);
        dispose();
    }

    /** Returns the currently selected target JAR path. */
    public String jarPath() {
        return jarField.getText().trim();
    }

    /** Updates the target JAR path displayed by the launcher. */
    public void jarPath(String path) {
        jarField.setText(path == null ? "" : path);
    }

    /** Opens the target-JAR chooser and copies an approved selection into the path field. */
    public void browseJar() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose a corpse to raise");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "Java Archives (*.jar)", "jar"));

        String current = jarPath();
        if (!current.isEmpty()) {
            java.io.File file = new java.io.File(current);
            if (file.isFile()) {
                chooser.setSelectedFile(file);
            } else if (file.getParentFile() != null) {
                chooser.setCurrentDirectory(file.getParentFile());
            }
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            jarPath(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    /** Creates a consistently styled, centered splash label. */
    public JLabel centered(String text, int size, int style) {
        JLabel label = new JLabel(text);
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setHorizontalAlignment(SwingConstants.CENTER);
        label.setForeground(new Color(215, 215, 210));
        label.setFont(new Font("Monospaced", style, size));
        return label;
    }

    /** Escapes user/config supplied text before embedding it in Swing's HTML label renderer. */
    public String escape(String text) {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }
}
