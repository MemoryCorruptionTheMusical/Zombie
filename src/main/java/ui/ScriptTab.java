package ui;

import java.io.File;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;

public class ScriptTab {

    public File file;
    public JTextPane editor;
    public JScrollPane scrollPane;
    public ScriptHighlighter highlighter;
    public boolean dirty;

    public ScriptTab(File file) {
        this.file = file;

        editor = new HostTextPane();
        scrollPane = new JScrollPane(editor);
        highlighter = new ScriptHighlighter(editor);
    }

    public String name() {
        return file == null
            ? "Untitled"
            : file.getName();
    }
}
