package org.rescue.desktop;

import java.awt.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.assertj.core.api.Assertions.assertThat;

class SwingWindowTest {
    @Test void languageSwitchReachesRegistrationDialog() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var prefs=Preferences.userNodeForPackage(DesktopWindow.class);
        String saved=prefs.get("language",null);
        var closed=new CountDownLatch(1);
        try {
            DesktopWindow.open(URI.create("http://127.0.0.1:1"),closed::countDown);
            JFrame frame=await(()->Arrays.stream(Window.getWindows()).filter(w->w instanceof JFrame && w.isShowing())
                    .map(JFrame.class::cast).findFirst().orElse(null));
            var originalRoot=onEdt(frame::getContentPane);
            var picker=onEdt(()->descendant(frame,JComboBox.class));
            for(String tag:java.util.List.of("kn","hi","en")) {
                var words=new Words(tag);
                onEdt(()->{picker.setSelectedItem(Words.LANGUAGES.get(tag));return true;});
                assertThat(onEdt(frame::getContentPane)).isSameAs(originalRoot);
                assertThat(onEdt(()->descendant(frame,JComboBox.class))).isSameAs(picker);
                assertThat(onEdt(frame::getTitle)).isEqualTo(words.t("brand"));
                JButton register=await(()->findButton(frame,words.t("register")));
                SwingUtilities.invokeLater(register::doClick);
                JDialog dialog=await(()->Arrays.stream(frame.getOwnedWindows()).filter(Window::isShowing)
                        .filter(JDialog.class::isInstance).map(JDialog.class::cast).findFirst().orElse(null));
                assertThat(onEdt(dialog::getTitle)).isEqualTo(words.t("register"));
                assertThat(onEdt(()->findButton(dialog,words.t("cancel")))).isNotNull();
                onEdt(()->{dialog.dispose();return true;});
            }
            onEdt(()->{frame.dispose();return true;});
            assertThat(closed.await(5,TimeUnit.SECONDS)).isTrue();
        } finally {
            if(saved==null)prefs.remove("language");else prefs.put("language",saved);
            onEdt(()->{for(var window:Window.getWindows())if(window.isDisplayable())window.dispose();return true;});
        }
    }
    private static JButton findButton(Container panel,String text) {
        for(var c:panel.getComponents()){
            if(c instanceof JButton button && text.equals(button.getText()))return button;
            if(c instanceof Container child){var match=findButton(child,text);if(match!=null)return match;}
        }
        return null;
    }
    private static <T extends Component>T descendant(Container root,Class<T> type) {
        for(var c:root.getComponents()) {
            if(type.isInstance(c))return type.cast(c);
            if(c instanceof Container child){T found=descendant(child,type);if(found!=null)return found;}
        }
        return null;
    }
    private static <T>T await(Supplier<T> query)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do {T value=onEdt(query);if(value!=null)return value;Thread.sleep(30);}while(System.nanoTime()<end);
        throw new AssertionError("Swing component did not appear");
    }
    private static <T>T onEdt(Supplier<T> query)throws Exception {
        var task=new FutureTask<T>(query::get);SwingUtilities.invokeAndWait(task);return task.get();
    }
}
