package script;

import java.awt.BorderLayout;
import client.SwingRoute;
import java.util.function.Supplier;
import java.util.concurrent.ExecutionException;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.Scriptable;

public class ScriptGUI {
    public JFrame frame;
    public JPanel body;
    public Map<String, JComponent> components = new LinkedHashMap<>();

    private final SwingRoute owner;

    public ScriptGUI(String title) {
        this(title, SwingRoute.current());
    }

    ScriptGUI(String title, SwingRoute owner) {
        this.owner = owner;
        Runnable create = () -> {
            frame = new JFrame(title);
            body = new JPanel(new GridLayout(0, 1, 6, 6));
            body.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            frame.setLayout(new BorderLayout());
            frame.add(body, BorderLayout.CENTER);
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        };
        // Script workers expect the frame to exist on return. An unrelated
        // Swing thread must never block waiting for this one.
        if (SwingUtilities.isEventDispatchThread()) onEdt(create);
        else read(() -> { create.run(); return null; });
    }

    private <T> T read(Supplier<T> query) {
        if (owner.isDispatchThread()) return query.get();
        if (SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Read script controls on their owner queue or a script worker");
        try {
            return owner.submit(query::get).get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException(ex.getCause());
        }
    }

    public void label(String id, String text) { onEdt(() -> add(id, new JLabel(text))); }
    public void progress(String id, int value) {
        onEdt(() -> {
            JProgressBar p = new JProgressBar(0, 100);
            p.setValue(value);
            p.setStringPainted(true);
            add(id, p);
        });
    }
    public void checkbox(String id, String text, boolean selected) {
        onEdt(() -> add(id, new JCheckBox(text, selected)));
    }
    public void field(String id, String value) { onEdt(() -> add(id, new JTextField(value))); }

    public void button(String text, Object callback) {
        onEdt(() -> {
            JButton button = new JButton(text);
            button.addActionListener(e -> invoke(callback));
            add("button:" + components.size(), button);
        });
    }

    public void text(String id, String value) {
        onEdt(() -> {
                JComponent c = components.get(id);
                if (c instanceof JLabel l) l.setText(value);
                else if (c instanceof AbstractButton b) b.setText(value);
                else if (c instanceof JTextField f) f.setText(value);
        });
    }

    public void value(String id, int value) { onEdt(() -> { JComponent c = components.get(id); if (c instanceof JProgressBar p) p.setValue(value); }); }
    public boolean checked(String id) { return read(() -> components.get(id) instanceof JCheckBox b && b.isSelected()); }
    public String value(String id) { return read(() -> components.get(id) instanceof JTextField f ? f.getText() : null); }

    public void show() { onEdt(() -> { frame.pack(); frame.setLocationByPlatform(true); frame.setVisible(true); }); }
    public void close() { onEdt(() -> { if (frame != null) frame.dispose(); }); }

    public void add(String id, JComponent component) {
        onEdt(() -> {
            components.put(id, component);
            body.add(component);
            body.revalidate();
            body.repaint();
        });
    }

    public void invoke(Object callback) {
        if (!(callback instanceof Function fn)) return;
        Thread t = new Thread(() -> {
                Context cx = Context.enter();
                try {
                    Scriptable scope = fn.getParentScope();
                    fn.call(cx, scope, scope, new Object[0]);
            } finally { Context.exit(); }
        }, "Zombie-ScriptGUI");
        t.start();
    }

    public void onEdt(Runnable r) { if (owner.isDispatchThread()) r.run(); else owner.execute(r); }
}
