package console;

public class ConsoleMessage {
    public long timestamp;
    public String instance;
    public String source;
    public ConsoleLevel level;
    public String text;

    public ConsoleMessage(String source, ConsoleLevel level, String text) {
        this(null, source, level, text);
    }

    public ConsoleMessage(String instance, String source, ConsoleLevel level, String text) {
        this.timestamp = System.currentTimeMillis();
        this.instance = instance;
        this.source = source == null ? "system" : source;
        this.level = level == null ? ConsoleLevel.INFO : level;
        this.text = text == null ? "null" : text;
    }
}
