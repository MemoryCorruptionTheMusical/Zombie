package config;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Properties;
import java.io.FileOutputStream;

public class ZombieConfig {

    public String clientTarget = "./target.jar";
    public String defaultInstanceName = "Main";

    public String autorunScript = "./scripts/autorun.js";
    public boolean loadAutorunOnStartup = true;

    public String editorFont = "Monospaced";
    public int editorFontSize = 14;
    public boolean syntaxHighlighting = true;

    public boolean showTimestamps = true;
    public boolean autoScrollConsole = true;

    public String theme = "dark";

    public void load() throws IOException {
        load("./zombie.properties");
    }

    public void load(String path) throws IOException {
        Properties properties = new Properties();

        File file = new File(path);

        if (!file.isFile()) {
            return;
        }

        try (FileInputStream input = new FileInputStream(file)) {
            properties.load(input);
        }

        clientTarget = properties.getProperty("client.jar",
            clientTarget
        );

        defaultInstanceName = properties.getProperty(
            "instance.defaultName",
        defaultInstanceName
        );

        autorunScript = properties.getProperty(
            "script.autorun",
            autorunScript
        );

        loadAutorunOnStartup = Boolean.parseBoolean(
            properties.getProperty(
            "script.loadAutorun",
            Boolean.toString(loadAutorunOnStartup)
        )
        );

        editorFont = properties.getProperty(
            "editor.font",
            editorFont
        );

        editorFontSize = Integer.parseInt(
            properties.getProperty(
            "editor.fontSize",
            Integer.toString(editorFontSize)
        )
        );
        syntaxHighlighting = Boolean.parseBoolean(
            properties.getProperty(
            "editor.syntaxHighlighting",
            Boolean.toString(syntaxHighlighting)
        )
        );
        showTimestamps = Boolean.parseBoolean(
            properties.getProperty(
            "console.timestamps",
            Boolean.toString(showTimestamps)
        )
        );

        autoScrollConsole = Boolean.parseBoolean(
            properties.getProperty(
            "console.autoScroll",
            Boolean.toString(autoScrollConsole)
        )
        );

        theme = properties.getProperty(
            "ui.theme",
            theme
        );
    }

    public void save() throws IOException {
        save("./zombie.properties");
    }

    public void save(String path) throws IOException {
        Properties properties = new Properties();

        properties.setProperty("client.jar", clientTarget);
        properties.setProperty("instance.defaultName", defaultInstanceName);

        properties.setProperty("script.autorun", autorunScript);
        properties.setProperty(
            "script.loadAutorun",
            Boolean.toString(loadAutorunOnStartup)
        );

        properties.setProperty("editor.font", editorFont);
        properties.setProperty(
            "editor.fontSize",
            Integer.toString(editorFontSize)
        );
        properties.setProperty(
            "editor.syntaxHighlighting",
            Boolean.toString(syntaxHighlighting)
        );

        properties.setProperty(
            "console.timestamps",
            Boolean.toString(showTimestamps)
        );
        properties.setProperty(
            "console.autoScroll",
            Boolean.toString(autoScrollConsole)
        );

        properties.setProperty("ui.theme", theme);

        try (FileOutputStream output =
            new FileOutputStream(path)) {

            properties.store(output, "Zombie configuration");
        }
    }
}
