package ui;

import javax.swing.JTextPane;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicTextPaneUI;

/** Target-installed LookAndFeels can name delegates invisible to host components. */
class HostTextPane extends JTextPane {
    @Override public void updateUI() {
        var defaults = UIManager.getDefaults();
        var loader = defaults.get("ClassLoader") instanceof ClassLoader explicit
                ? explicit : getClass().getClassLoader();
        if (defaults.getUIClass(getUIClassID(), loader) == null) {
            setUI(new BasicTextPaneUI());
            return;
        }
        super.updateUI();
    }
}
