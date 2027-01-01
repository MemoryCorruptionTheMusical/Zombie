package ui;

import config.LaunchProfile;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

public class LaunchProfileSelector {
    public final JButton button = new JButton("Launch profile: Auto");
    public Path selected;
    public boolean disabled;
    private List<String> launchArgs = List.of();

    public List<String> launchArgs() { return launchArgs; }

    public LaunchProfileSelector(SplashUI owner) {
        String profile = System.getProperty(LaunchProfile.PROFILE);
        if (profile != null) {
            if (profile.isEmpty()) {
                disabled = true;
                button.setText("Launch profile: None");
            } else {
                selected = Path.of(profile);
                button.setText("Launch profile: " + selected.getFileName());
            }
        }
        button.addActionListener(event -> choose(owner));
    }

    public Path forTarget(Path target) throws IOException {
        if (disabled) return null;
        if (selected != null) return selected;
        Path sidecar = LaunchProfile.sidecar(target);
        if (Files.isRegularFile(sidecar)) return sidecar;

        Path bundled = Path.of("launch-profiles", "alora-java26.launch.json");
        if (Runtime.version().feature() != 26 || !Files.isRegularFile(bundled)
                || !target.getFileName().toString().equalsIgnoreCase("client_runelite.jar")) return null;
        try (var input = Files.newInputStream(target)) {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var stream = new java.security.DigestInputStream(input, digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            return hash.equals("21891c346744e035992ef2d991a0c2a10d0cabcfe9bc99ae0f67030390cca59b")
                    ? bundled.toAbsolutePath() : null;
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new AssertionError(ex);
        }
    }

    public void choose(SplashUI owner) {
        Object[] choices = {"Auto", "None", "Browse…", "Cancel"};
        int choice = JOptionPane.showOptionDialog(owner,
                "Auto looks beside the target JAR, then checks bundled profiles.",
                "Launch profile", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, choices, choices[0]);
        if (choice == 0 || choice == 1) {
            selected = null;
            disabled = choice == 1;
            button.setText("Launch profile: " + choices[choice]);
        } else if (choice == 2) {
            var chooser = new JFileChooser();
            chooser.setDialogTitle("Choose a launch profile");
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JSON files", "json"));
            if (!owner.jarPath().isBlank()) {
                chooser.setCurrentDirectory(Path.of(owner.jarPath()).toAbsolutePath().getParent().toFile());
            }
            if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) {
                selected = chooser.getSelectedFile().toPath().toAbsolutePath();
                disabled = false;
                button.setText("Launch profile: " + selected.getFileName());
            }
        }
    }

    public boolean ready(SplashUI owner, Path target) throws IOException {
        Path path = forTarget(target);
        String wanted = path == null ? "" : LaunchProfile.identity(target, path);
        LaunchProfile profile = path == null ? null : LaunchProfile.load(path);
        String active = System.getProperty(LaunchProfile.ACTIVE, "");
        if (wanted.equals(active) || (active.isEmpty() && profile != null
                && profile.java() == Runtime.version().feature() && profile.modulePatches().isEmpty())) {
            launchArgs = profile == null ? List.of() : profile.args();
            return true;
        }
        int version = profile == null ? Runtime.version().feature() : profile.java();
        String description = path == null ? "without a launch profile" : "with " + path.getFileName();
        int answer = JOptionPane.showConfirmDialog(owner,
                "Restart Zombie on Java " + version + " " + description + "?",
                "Restart required", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return false;

        Path runtime = chooseJdk(owner, version, "Select the Java runtime");
        if (runtime == null) return false;
        var donors = new HashMap<Integer, Path>();
        if (profile != null) {
            for (var patch : profile.modulePatches()) {
                if (donors.containsKey(patch.donorJava())) continue;
                Path donor = chooseJdk(owner, patch.donorJava(), "Select the donor JDK");
                if (donor == null) return false;
                donors.put(patch.donorJava(), donor);
            }
        }

        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        var command = new ArrayList<String>();
        command.add(runtime.resolve("bin").resolve(executable).toString());
        if (profile != null && !profile.modulePatches().isEmpty()) {
            Path staging = Files.createTempDirectory("zombie-launch-");
            command.addAll(profile.stage(staging, donors));
        }
        command.add("-D" + LaunchProfile.ACTIVE + "=" + wanted);
        command.add("-D" + LaunchProfile.TARGET + "=" + target.toRealPath());
        command.add("-D" + LaunchProfile.PROFILE + "=" + (path == null ? "" : path.toRealPath()));
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add("zombie.Main");
        new ProcessBuilder(command).inheritIO().start();
        owner.closeSplash();
        System.exit(0);
        return false;
    }

    public Path chooseJdk(SplashUI owner, int feature, String title) throws IOException {
        Path current = Path.of(System.getProperty("java.home"));
        if (LaunchProfile.javaVersion(current) == feature) return current;
        String configured = System.getenv("JAVA_" + feature + "_HOME");
        if (configured != null) {
            Path home = Path.of(configured);
            if (LaunchProfile.javaVersion(home) == feature) return home;
        }
        var chooser = new JFileChooser(current.getParent().toFile());
        chooser.setDialogTitle(title + " (Java " + feature + ")");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return null;
        Path home = chooser.getSelectedFile().toPath().toAbsolutePath();
        if (LaunchProfile.javaVersion(home) != feature) {
            throw new IOException("That directory is not Java " + feature + ": " + home);
        }
        return home;
    }
}

