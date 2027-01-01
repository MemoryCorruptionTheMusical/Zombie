package ui;

import java.awt.Color;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JTextPane;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

public class ScriptHighlighter {
    public JTextPane editor;
    public Timer timer;
    public boolean enabled = true;
    public boolean applying;

    public Pattern tokenPattern = Pattern.compile(
        "(//.*?$|/\\*.*?\\*/)|" +
        "(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|" +
        "\\b(var|let|const|if|else|for|while|do|function|return|new|true|false|null|undefined|try|catch|finally|throw|break|continue|switch|case|default|typeof|instanceof)\\b|" +
        "\\b(api|instance|client|player|scene|clazz|get|set|call|callAs|fields|methods|print|sleep|running|gui)\\b|" +
        "\\b(0x[0-9a-fA-F]+|\\d+(?:\\.\\d+)?)\\b",
        Pattern.MULTILINE | Pattern.DOTALL
    );

    public ScriptHighlighter(JTextPane editor) {
        this.editor = editor;
        timer = new Timer(180, e -> highlight());
        timer.setRepeats(false);
        editor.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { changed(); }
                public void removeUpdate(DocumentEvent e) { changed(); }
                public void changedUpdate(DocumentEvent e) { if (!applying) changed(); }
        });
    }

    public void changed() { if (enabled && !applying) timer.restart(); }
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;

        if (enabled) {
            highlight();
        } else {
            clearHighlighting();
        }
    }
    public void clearHighlighting() {
        StyledDocument doc = editor.getStyledDocument();

        SimpleAttributeSet normal = new SimpleAttributeSet();
        StyleConstants.setForeground(normal, editor.getForeground());

        doc.setCharacterAttributes(
            0,
            doc.getLength(),
            normal,
            false
        );
    }
    public void highlight() {
        StyledDocument doc = editor.getStyledDocument();
        applying = true;
        try {
            String text = doc.getText(0, doc.getLength());
            doc.setCharacterAttributes(0, doc.getLength(), attr(editor.getForeground(), false, false), true);
            Matcher m = tokenPattern.matcher(text);
            while (m.find()) {
                SimpleAttributeSet a;
                if (m.group(1) != null) a = attr(new Color(110, 145, 105), false, true);
                else if (m.group(2) != null) a = attr(new Color(190, 130, 95), false, false);
                else if (m.group(3) != null) a = attr(new Color(150, 110, 190), true, false);
                else if (m.group(4) != null) a = attr(new Color(80, 145, 190), true, false);
                else a = attr(new Color(170, 130, 80), false, false);
                doc.setCharacterAttributes(m.start(), m.end() - m.start(), a, true);
            }
        } catch (Exception ignored) {
        } finally { applying = false; }
    }

    public SimpleAttributeSet attr(Color color, boolean bold, boolean italic) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, color);
        StyleConstants.setBold(a, bold);
        StyleConstants.setItalic(a, italic);
        return a;
    }

}
