package zombie;

import block.block.BlockAdmission;
import block.block.BlockLoader;
import ui.MainFrame;
import ui.SplashUI;
import ui.SplashTaglines;
import client.ClientLoader;
import client.AppInstance;
import script.API;
import script.RhinoUtil;
import config.ZombieConfig;
import config.LaunchProfile;
import console.ConsoleBus;
import javax.swing.*;
import java.io.File;
import block.block.BlockPackage;
import block.block.BlockTrustStore;
import java.util.List;
import java.util.Set;
import core.instrumentation.AgentInstaller;

public class Main {

    public static void main(String[] args) throws Exception {

        /*
         * Load Zombie-wide configuration before showing Lucky.
         */
        bigbrother.ExitTrace.startIfEnabled();
        ZombieConfig config = new ZombieConfig();
        config.load();

        /*
         * Lucky guards the classloader.
         */
        SplashUI splash = new SplashUI(
            new SplashTaglines().random()
        );

        /*
         * Settings provides the default corpse.
         * The user may choose another for this resurrection.
         */
        splash.jarPath(System.getProperty(LaunchProfile.TARGET, config.clientTarget));

        RhinoUtil rhino = new RhinoUtil();
        API api = new API(rhino);
        ConsoleBus console = new ConsoleBus();
        api.console = console;

        splash.onContinue(() -> {

                String selectedJar = splash.jarPath();
                File jar = new File(selectedJar);

                /*
                 * Lucky refuses to raise imaginary corpses.
                 */
                if (!jar.isFile()) {
                    JOptionPane.showMessageDialog(
                    splash,
                    "That corpse appears to be missing.",
                    "Invalid JAR",
                    JOptionPane.ERROR_MESSAGE
                );

                    return;
            }

                /*
                 * If this isn't the configured default, ask whether
                 * this is a permanent change or just tonight's corpse.
                 */
                try {
                    if (!splash.launchProfile.ready(splash, jar.toPath())) return;
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(splash, ex.getMessage(),
                            "Launch profile could not be applied", JOptionPane.ERROR_MESSAGE);
                    return;
                }

                File defaultJar = new File(config.clientTarget);

                boolean differentJar =
                !jar.getAbsoluteFile().equals(
            defaultJar.getAbsoluteFile()
            );

                if (differentJar) {
                    int choice = JOptionPane.showConfirmDialog(
                    splash,
                    "This isn't your configured default JAR.\n\n"
                        + "Make this the default for future sessions?",
                    "Set default JAR?",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE
                );

                    if (choice == JOptionPane.CANCEL_OPTION
                        || choice == JOptionPane.CLOSED_OPTION) {

                        return;
                }

                    if (choice == JOptionPane.YES_OPTION) {
                        config.clientTarget = jar.getAbsolutePath();

                        try {
                            config.save();
                    } catch (Exception ex) {
                            ex.printStackTrace();

                            JOptionPane.showMessageDialog(
                            splash,
                            "Zombie could not save the new default JAR.\n\n"
                                + ex,
                            "Configuration Error",
                            JOptionPane.ERROR_MESSAGE
                        );

                            return;
                    }
                }
            }

                try {
                    System.out.println(
                    "Loading target JAR: "
                        + jar.getAbsolutePath()
                    );
                    
                    // Sit the JVM down, handcuff it to the table, and offer it a Coke.
                    AgentInstaller.tryInstall();

                    /*
                    * Graves wake before Zombie raises a corpse.
                    *
                    * Discovery happens once so the same package
                    * set flows from the early Grave pass into the
                    * later Tombstone/Lazarus pass.
                    */
                   BlockLoader blockLoader =
                           new BlockLoader();

                    File blocks = new File("./blocks");
                    if (!blocks.isDirectory()) {
                        if (blocks.mkdir()) {
                            JOptionPane.showMessageDialog(
                                    splash,
                                    "The blocks folder was missing, so Zombie created an empty one.\n"
                                    + "Core will run without Blocks. That's normal for a Core-only install.\n\n"
                                    + "Expected Blocks? Restore them here and restart Zombie.\n"
                                    + blocks.toPath().toAbsolutePath().normalize(),
                                    "Missing Blocks folder",
                                    JOptionPane.WARNING_MESSAGE
                            );
                        } else if (!blocks.isDirectory()) {
                            throw new java.io.IOException("Cannot create the Blocks folder at "
                                    + blocks.toPath().toAbsolutePath().normalize()
                                    + ". Check write permissions and look for a file named blocks.");
                        }
                    }

                    List<BlockPackage> discoveredPackages =
                            blockLoader.discoverAll(blocks);

                    BlockTrustStore trustStore =
                            new BlockTrustStore(
                                    new File("./block-trust.json")
                            );

                    trustStore.load();

                    BlockAdmission admission =
                            new BlockAdmission(
                                    trustStore,
                                    splash
                            );

                    List<BlockPackage> blockPackages =
                            admission.admitAll(
                                    discoveredPackages
                            );

                    Set<String> loadedGraves =
                            blockLoader.loadGraves(
                                    blockPackages
                            );

                    /*
                     * Nothing target-specific exists until Lucky
                     * approves the resurrection.
                     */
                    ClientLoader loader =
                    ClientLoader.forSession(jar.getAbsoluteFile(), splash.launchProfile.launchArgs());

                    api.blockTrust = trustStore;
                    api.loadedGraves = Set.copyOf(loadedGraves);
                    api.runtimeBlocks = () ->
                            blockLoader.loadRuntime(blockPackages, loadedGraves, trustStore);
                    api.add(
                    config.defaultInstanceName,
                    loader
                );

                    api.active(config.defaultInstanceName);
                    
                    /*
                     * Install the generic scripting API only after
                     * the initial instance exists.
                     */
                    api.install();

                    MainFrame frame = new MainFrame(
                    rhino,
                    api,
                    console,
                    config
                );

                    frame.setVisible(true);
                    splash.closeSplash();

            } catch (Throwable ex) {
                    ex.printStackTrace();

                    JOptionPane.showMessageDialog(
                    splash,
                    "Zombie could not raise this JAR.\n\n"
                        + ex,
                    "Resurrection Failed",
                    JOptionPane.ERROR_MESSAGE
                );
            }
        });

        SwingUtilities.invokeLater(splash::showSplash);
    }
}
