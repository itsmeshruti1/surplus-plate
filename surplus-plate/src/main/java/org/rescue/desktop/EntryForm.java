package org.rescue.desktop;

import java.awt.*;
import java.time.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class EntryForm {
    private final Words words;
    final JDialog dialog;
    final JButton submit;
    private final JPanel fields = new JPanel(new GridBagLayout());
    private final Map<String,JComponent> inputs = new LinkedHashMap<>();
    private final JTextArea problem = new JTextArea(2,24);
    private int row;

    EntryForm(JFrame owner, Words words, String title, String action) {
        this.words=words;
        dialog=new JDialog(owner,words.t(title),true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        fields.setBorder(new EmptyBorder(16,18,4,18));
        JPanel footer=new JPanel(new BorderLayout(8,8));
        footer.setBorder(new EmptyBorder(4,18,12,18));
        problem.setEditable(false); problem.setFocusable(false); problem.setLineWrap(true); problem.setWrapStyleWord(true);
        problem.setOpaque(false); problem.setFont(new JLabel().getFont());
        problem.setForeground(new Color(156,48,33));
        footer.add(problem,BorderLayout.NORTH);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.TRAILING));
        JButton close=new JButton(words.t("cancel"));
        close.addActionListener(e->dialog.dispose());
        submit=new JButton(words.t(action));
        buttons.add(close); buttons.add(submit);
        footer.add(buttons,BorderLayout.SOUTH);
        JScrollPane scroll=new JScrollPane(fields);
        scroll.setBorder(null);
        dialog.add(scroll,BorderLayout.CENTER);
        dialog.add(footer,BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(submit);
    }

    JTextField field(String key, String value) {
        JTextField field=new JTextField(value,25);
        add(key,field); return field;
    }
    void password() { add("password",new JPasswordField(25)); }

    void choice(String key, String... keys) {
        JComboBox<String> box=new JComboBox<>(keys);
        box.setRenderer(new DefaultListCellRenderer() {
            @java.io.Serial private static final long serialVersionUID=1L;
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus) {
                return super.getListCellRendererComponent(list,words.t((String)value),index,selected,focus);
            }
        });
        add(key,box);
    }

    void date(String key, Instant value) {
        JSpinner spin=new JSpinner(new SpinnerDateModel(Date.from(value),null,null,Calendar.MINUTE));
        JSpinner.DateEditor editor=new JSpinner.DateEditor(spin,"yyyy-MM-dd HH:mm");
        SimpleDateFormat format=editor.getFormat();
        format.setTimeZone(TimeZone.getTimeZone(Words.ZONE));
        format.setLenient(false);
        spin.setEditor(editor);
        editor.getTextField().setValue(spin.getValue());
        add(key,spin);
    }

    void extra(JComponent c) {
        GridBagConstraints g=constraints(0);
        g.gridwidth=2; fields.add(c,g); row++;
    }
    private GridBagConstraints constraints(int column) {
        GridBagConstraints g=new GridBagConstraints();
        g.gridx=column; g.gridy=row; g.insets=new Insets(4,4,4,4);
        g.anchor=GridBagConstraints.LINE_START;
        if(column==1) { g.weightx=1; g.fill=GridBagConstraints.HORIZONTAL; }
        return g;
    }
    private void add(String key,JComponent field) {
        JLabel label=new JLabel(words.t(key)); label.setLabelFor(field);
        inputs.put(key,field);
        fields.add(label,constraints(0)); fields.add(field,constraints(1)); row++;
    }
    void problem(String key) { problem.setText(words.t(key)); }
    void open(Consumer<Map<String,String>> onSubmit) {
        submit.addActionListener(e->{
            var values=new LinkedHashMap<String,String>();
            try {
                for(var item:inputs.entrySet()) {
                    String value=switch(item.getValue()) {
                        case JPasswordField password -> new String(password.getPassword());
                        case JTextField field -> field.getText().strip();
                        case JComboBox<?> combo -> Objects.toString(combo.getSelectedItem());
                        case JSpinner spinner -> {
                            spinner.commitEdit();
                            yield LocalDateTime.ofInstant(((Date)spinner.getValue()).toInstant(),Words.ZONE).toString();
                        }
                        default -> throw new IllegalStateException();
                    };
                    values.put(item.getKey(),value);
                }
                onSubmit.accept(values);
            } catch(PortalClient.Failure failure) { problem(failure.getMessage()); }
            catch(java.text.ParseException | NumberFormatException invalid) { problem("invalidRequest"); }
        });
        dialog.pack();
        var area=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setSize(Math.min(area.width,Math.max(dialog.getWidth()+24,510)),Math.min(dialog.getHeight()+12,area.height-32));
        dialog.setLocationRelativeTo(dialog.getOwner()); dialog.setVisible(true);
    }
}
