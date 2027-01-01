package ui;

import config.ZombieConfig;
import console.ConsoleLevel;
import console.ConsoleMessage;
import java.awt.Color;
import java.awt.Font;
import java.text.SimpleDateFormat;
import java.util.Date;
import client.SwingRoute;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.util.ArrayList;
import java.util.List;

public class ConsolePane extends HostTextPane {
    private final SwingRoute owner = SwingRoute.current();
    public ZombieConfig config;
    public String sourceFilter;
    public SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss");
    public List<ConsoleMessage> messages = new ArrayList<>();
    public ConsolePane(ZombieConfig config, String sourceFilter) {
        this.config = config;
        this.sourceFilter = sourceFilter;
        setEditable(false);
        setFont(new Font(Font.MONOSPACED, Font.PLAIN, config.editorFontSize));
    }

    public boolean accepts(ConsoleMessage m) {
        return sourceFilter == null || sourceFilter.equals(m.source);
    }

    public void append(ConsoleMessage m) {
        if (!accepts(m)) return;

        owner.execute(() -> {
                messages.add(m);
                appendNow(m);
        });
    }
    public void clear() {
        messages.clear();
        setText("");
    }
    public void reloadMessages() {
        setText("");

        for (ConsoleMessage message : messages) {
            appendNow(message);
        }
    }
    public void appendNow(ConsoleMessage m) {
        StyledDocument doc = getStyledDocument();
        SimpleAttributeSet time = style(new Color(120, 120, 120), false);
        SimpleAttributeSet source = style(new Color(100, 140, 190), true);
        SimpleAttributeSet body = style(color(m.level), m.level == ConsoleLevel.ERROR);
        try {
            if (config.showTimestamps) doc.insertString(doc.getLength(), "[" + clock.format(new Date(m.timestamp)) + "] ", time);
            doc.insertString(doc.getLength(), "[" + m.source + "] ", source);
            doc.insertString(doc.getLength(), m.text + "\n", body);
            if (config.autoScrollConsole) setCaretPosition(doc.getLength());
        } catch (Exception ignored) {}
    }
    public void refresh() {
        setText("");

        for (ConsoleMessage message : messages) {
            appendNow(message);
        }
    }
    public SimpleAttributeSet style(Color color, boolean bold) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, color);
        StyleConstants.setBold(a, bold);
        return a;
    }

    public Color color(ConsoleLevel level) {
        return switch (level) {
            case ERROR -> new Color(210, 80, 80);
            case WARN -> new Color(210, 160, 70);
            case SUCCESS -> new Color(80, 170, 100);
            case SCRIPT -> new Color(170, 120, 210);
            case TRACE -> new Color(130, 130, 130);
            default -> getForeground();
        };
    }
}
