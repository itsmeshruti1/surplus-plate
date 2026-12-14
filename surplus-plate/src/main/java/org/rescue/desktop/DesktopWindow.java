package org.rescue.desktop;

import java.awt.*;
import java.io.File;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import org.rescue.platform.DesktopController.Workspace;
import org.rescue.platform.RescueService.*;

public final class DesktopWindow {
    private static final Color INK=new Color(27,47,54), FOREST=new Color(22,80,68), PAPER=new Color(247,249,246);
    private final JFrame frame=new JFrame("Surplus Plate");
    private final Preferences prefs=Preferences.userNodeForPackage(DesktopWindow.class);
    private final PortalClient api;
    private final ExecutorService io=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
    private final javax.swing.Timer timer=new javax.swing.Timer(4000,e->poll());
    private final ExecutorService settings=Executors.newSingleThreadExecutor();
    private Words words=Words.forLanguage(prefs.get("language","en"));
    private Workspace data;
    private List<Notification> alerts=List.of();
    private String page="food";
    private Location origin;
    private JTable table;
    private List<Long> rowIds=List.of();
    private final JLabel feedback=new JLabel(" ");
    private boolean busy, polling;
    private Thread stream;
    private final Runnable close;

    private DesktopWindow(URI server,Runnable close) { api=new PortalClient(server); this.close=close; }

    public static void open(URI server,Runnable close) {
        SwingUtilities.invokeLater(()->new DesktopWindow(server,close).start());
    }
    private void start() {
        try {UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());}
        catch(ReflectiveOperationException | UnsupportedLookAndFeelException unavailable) { /* Use the installed Swing default. */ }
        Font regional=new Font("Nirmala UI",Font.PLAIN,14);
        if(regional.canDisplayUpTo("ಕನ್ನಡ हिन्दी")==-1) {
            for(Object key:Collections.list(UIManager.getDefaults().keys())) {
                if(UIManager.get(key) instanceof javax.swing.plaf.FontUIResource)
                    UIManager.put(key,new javax.swing.plaf.FontUIResource(regional));
            }
        }
        SwingUtilities.updateComponentTreeUI(frame);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { timer.stop(); settings.shutdown(); stopStream(); io.shutdownNow(); close.run(); }
        });
        frame.setSize(1180,740);
        frame.setMinimumSize(new Dimension(740,460));
        frame.setLocationRelativeTo(null); draw(); frame.setVisible(true);
        timer.start();
    }
    private String t(String key,Object... args) { return words.t(key,args); }
    private boolean role(String key) { return data.account().is(key); }

    private void draw() {
        frame.setTitle(t("brand"));
        Long selected=selected();
        JPanel root=new JPanel(new BorderLayout()); root.setBackground(PAPER);
        JPanel top=new JPanel(new BorderLayout(16,0)); top.setBackground(FOREST);
        top.setBorder(new EmptyBorder(14,22,14,22));
        JLabel brand=label("brand"); brand.setForeground(Color.WHITE);
        brand.setFont(brand.getFont().deriveFont(Font.BOLD,22f)); top.add(brand,BorderLayout.WEST);
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.TRAILING,8,0)); tools.setOpaque(false);
        JLabel language=label("language"); language.setForeground(Color.WHITE); tools.add(language);
        JComboBox<String> langs=new JComboBox<>(new String[]{"English","ಕನ್ನಡ","हिन्दी"});
        langs.setSelectedItem(Words.LANGUAGES.get(words.locale.getLanguage()));
        language.setLabelFor(langs);
        langs.addActionListener(e->{
            String tag=Words.LANGUAGES.entrySet().stream().filter(x->x.getValue().equals(langs.getSelectedItem())).findFirst().orElseThrow().getKey();
            if(words.locale.getLanguage().equals(tag))return;
            words=Words.forLanguage(tag);
            frame.setTitle(t("brand"));
            translate(frame.getContentPane());
            frame.revalidate(); frame.repaint();
            settings.execute(()->prefs.put("language",tag));
        });
        tools.add(langs);
        if(data!=null) tools.add(button("signOut",()->act(null,()->{api.post("/logout",Map.of());return true;},v->signedOut())));
        top.add(tools,BorderLayout.EAST); root.add(top,BorderLayout.NORTH);
        table=null; rowIds=List.of();
        if(data==null) {
            JPanel center=new JPanel(new GridBagLayout()); center.setBackground(PAPER);
            JPanel card=new JPanel(); card.setLayout(new BoxLayout(card,BoxLayout.Y_AXIS));
            card.setBorder(new EmptyBorder(32,38,32,38)); card.setBackground(Color.WHITE);
            card.add(heading("welcome")); card.add(Box.createVerticalStrut(8)); card.add(label("intro"));
            card.add(Box.createVerticalStrut(22));
            JPanel actions=actions(); actions.add(button("signIn",this::login)); actions.add(button("register",this::register));
            card.add(actions); center.add(card); root.add(center);
        } else {
            JPanel side=new JPanel(); side.setBackground(Color.WHITE); side.setLayout(new BoxLayout(side,BoxLayout.Y_AXIS));
            side.setBorder(new EmptyBorder(22,14,16,14));
            side.add(new JLabel(data.account().name())); side.add(label(()->t(data.account().role())+" · "+t(data.account().status())));
            side.add(Box.createVerticalStrut(24));
            nav(side,"food"); if(role("VOLUNTEER")) nav(side,"jobs"); nav(side,"mine");
            if(role("ADMIN")) nav(side,"reviews"); nav(side,"alerts");
            root.add(side,BorderLayout.WEST);
            JPanel body=new JPanel(new BorderLayout(0,14)); body.setBackground(PAPER); body.setBorder(new EmptyBorder(22,20,20,20));
            JPanel title=new JPanel(new BorderLayout()); title.setOpaque(false); title.add(heading(page),BorderLayout.WEST);
            title.add(button("refresh",()->refresh(null)),BorderLayout.EAST); body.add(title,BorderLayout.NORTH);
            switch(page) {
                case "food" -> food(body);
                case "reviews" -> reviews(body);
                case "alerts" -> notifications(body);
                default -> rescues(body);
            }
            root.add(body);
        }
        feedback.setBorder(new EmptyBorder(6,18,8,18)); feedback.setForeground(INK); root.add(feedback,BorderLayout.SOUTH);
        frame.setContentPane(root);
        if(selected!=null && table!=null && rowIds.contains(selected)) table.setRowSelectionInterval(rowIds.indexOf(selected),rowIds.indexOf(selected));
        frame.revalidate(); frame.repaint();
    }
    private void nav(JPanel panel,String key) {
        JButton b=button(key,()->{page=key;table=null;draw();}); b.setHorizontalAlignment(SwingConstants.LEADING);
        if(key.equals("alerts")) {
            long unread=alerts.stream().filter(n->!n.read()).count();
            if(unread>0) bind(b,()->b.setText(t(key)+"  ("+words.number(unread)+")"));
        }
        b.setMaximumSize(new Dimension(225,38)); b.setEnabled(!page.equals(key)); panel.add(b);panel.add(Box.createVerticalStrut(5));
    }
    private void bind(JComponent component,Runnable update) {
        component.putClientProperty("localeUpdate",update);
        update.run();
    }
    private void translate(Component component) {
        if(component instanceof JComponent c && c.getClientProperty("localeUpdate") instanceof Runnable update)update.run();
        if(component instanceof Container parent)for(Component child:parent.getComponents())translate(child);
    }
    private JLabel label(Supplier<String> text) {
        JLabel label=new JLabel();
        bind(label,()->label.setText(text.get()));
        return label;
    }
    private JLabel label(String key) {return label(()->t(key));}
    private void status(String key) {
        bind(feedback,()->feedback.setText(key.isEmpty()?" ":t(key)));
    }
    private JLabel heading(String key) {
        JLabel label=label(key);label.setForeground(INK);label.setFont(label.getFont().deriveFont(Font.BOLD,24f));return label;
    }
    private JButton button(String key,Runnable action) {
        JButton b=new JButton();bind(b,()->b.setText(t(key)));b.addActionListener(e->action.run());return b;
    }
    private JPanel actions() {
        JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEADING,5,3));bar.setOpaque(false);return bar;
    }
    private Long selected() { int i=table==null?-1:table.getSelectedRow();return i>=0 && i<rowIds.size()?rowIds.get(i):null; }
    private long selection() {
        Long id=selected(); if(id==null)throw new PortalClient.Failure("chooseRow");return id;
    }
    private JButton rowButton(String key,Runnable action) {
        return button(key,()->{try{selection();action.run();}catch(PortalClient.Failure e){status(e.getMessage());}});
    }
    private <T> void grid(JPanel body,String[] keys,List<T> rows,ToLongFunction<T> id,Function<T,Object[]> cells,String empty) {
        if(rows.isEmpty()) {var message=label(empty);message.setHorizontalAlignment(SwingConstants.CENTER);body.add(message);return;}
        // JTable requests only visible cells. Keep translated rows until the locale changes.
        class LocalizedModel extends AbstractTableModel {
            @java.io.Serial private static final long serialVersionUID=1L;
            private transient Map<Integer,Object[]> cache=new HashMap<>();
            @Override public int getRowCount(){ return rows.size(); }
            @Override public int getColumnCount(){ return keys.length; }
            @Override public Object getValueAt(int row,int col){
                Object value=cache.computeIfAbsent(row,i->cells.apply(rows.get(i)))[col];
                return value instanceof Number n ? words.number(n) : value;
            }
        }
        var model=new LocalizedModel();
        JTable grid=new JTable(model);
        table=grid;
        grid.setRowHeight(34);grid.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        grid.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        bind(grid,()->{
            model.cache=new HashMap<>();
            var metrics=grid.getFontMetrics(grid.getFont());
            for(int col=0;col<keys.length;col++) {
                var column=grid.getColumnModel().getColumn(col);
                String header=t(keys[col]);column.setHeaderValue(header);
                int width=metrics.stringWidth(header)+28;
                for(int row=0;row<Math.min(rows.size(),8);row++)
                    width=Math.max(width,metrics.stringWidth(Objects.toString(model.getValueAt(row,col),""))+28);
                column.setPreferredWidth(Math.min(520,Math.max(88,width)));
            }
            grid.getTableHeader().repaint();grid.repaint();
        });
        rowIds=rows.stream().mapToLong(id).boxed().toList();
        table.setFillsViewportHeight(true);body.add(new JScrollPane(table),BorderLayout.CENTER);
    }

    private void food(JPanel body) {
        List<Donation> rows=new ArrayList<>(data.food());
        if(origin!=null) rows.sort(Comparator.comparingDouble(this::km));
        String[] keys={"title","distance","portions","preparedAt","expiresAt","address","DONOR","category","allergens","storage","packaging","temperature"};
        grid(body,keys,rows,Donation::id,d->new Object[]{d.title(),origin==null || d.latitude()==null?"—":words.number(km(d)),
                d.availablePortions(),words.date(d.preparedAt()),words.date(d.expiresAt()),d.address(),d.donorName(),t(d.category()),
                d.allergens(),d.storage(),d.packaging(),d.temperature()},"emptyFood");
        JPanel bar=actions();bar.add(button("location",this::location));
        if(role("DONOR") && data.account().verified())bar.add(button("postFood",this::donation));
        if(role("NGO") && data.account().verified() && !rows.isEmpty())bar.add(rowButton("reserve",this::reserve));
        body.add(bar,BorderLayout.SOUTH);
    }
    private double km(Donation d) { return d.latitude()==null?Double.POSITIVE_INFINITY:origin.distanceKm(d.latitude(),d.longitude()); }

    private void reviews(JPanel body) {
        var rows=data.reviews();
        grid(body,new String[]{"name","role","credential","phone","email","address"},rows,a->a.id(),
                a->new Object[]{a.name(),t(a.role()),a.credential(),a.phone(),a.email(),a.address()},"emptyReviews");
        if(rows.isEmpty())return;
        JPanel bar=actions(); bar.add(rowButton("approve",()->review(true)));bar.add(rowButton("reject",()->review(false)));body.add(bar,BorderLayout.SOUTH);
    }

    private void notifications(JPanel body) {
        grid(body,new String[]{"notification","when","readStatus"},alerts,Notification::id,
                n->new Object[]{words.alert(n),words.date(n.timestamp()),t(n.read()?"read":"unread")},"emptyAlerts");
        JPanel bar=actions();bar.add(button("markRead",()->act(null,()->{api.post("/api/notifications/mark-read",Map.of());return api.alerts();},
                notes->{alerts=notes;draw();})));body.add(bar,BorderLayout.SOUTH);
    }
    private void rescues(JPanel body) {
        var rows=page.equals("jobs")?data.jobs():data.mine();
        grid(body,new String[]{"order","title","status","portions","address","destination","preparedAt","expiresAt"},rows,Rescue::id,
                r->new Object[]{r.id(),r.title(),t(r.status()),r.portions(),r.pickupAddress(),r.destination(),words.date(r.preparedAt()),words.date(r.deadline())},"emptyRescues");
        if(rows.isEmpty())return;
        JPanel bar=actions();
        if(page.equals("jobs"))bar.add(rowButton("accept",()->post(null,"/rescues/"+selection()+"/accept",Map.of())));
        else bar.add(rowButton("manage",()->manage(rows.stream().filter(r->r.id()==selection()).findFirst().orElseThrow())));
        body.add(bar,BorderLayout.SOUTH);
    }

    private void manage(Rescue r) {
        String path="/rescues/"+r.id();
        JPanel panel=new JPanel();panel.setLayout(new BoxLayout(panel,BoxLayout.Y_AXIS));
        for(String line:List.of(r.title()+" · "+t(r.status()),t("portions")+"  "+r.portions(),
                t("address")+"  "+r.pickupAddress(),t("destination")+"  "+r.destination(),t("storage")+"  "+r.storage(),
                t("preparedAt")+"  "+words.date(r.preparedAt()),t("expiresAt")+"  "+words.date(r.deadline())))panel.add(new JLabel(line));
        JPanel bar=actions();
        JDialog dialog=new JDialog(frame,t("order")+" #"+r.id(),true);
        BiConsumer<String,Runnable> option=(key,action)->bar.add(button(key,()->{dialog.dispose();action.run();}));
        boolean accepted=r.status().equals("ACCEPTED"),transit=r.status().equals("PICKED_UP");
        if(accepted && role("DONOR") || transit && role("VOLUNTEER"))option.accept("showPass",()->showPass(r.id()));
        if(accepted && role("VOLUNTEER")) {
            option.accept("collect",()->scan(path,"COLLECTION"));option.accept("release",()->reason(path+"/release","release"));
        }
        if(transit && role("NGO"))option.accept("confirmDelivery",()->scan(path,"DELIVERY"));
        if((accepted || r.status().equals("AVAILABLE")) && (role("DONOR") || role("NGO") || role("ADMIN")))
            option.accept("cancelOrder",()->reason(path+"/cancel","cancelOrder"));
        option.accept("close",()->{});
        panel.setBorder(new EmptyBorder(20,20,16,20));panel.add(Box.createVerticalStrut(14));panel.add(bar);
        dialog.add(panel);dialog.pack();dialog.setLocationRelativeTo(frame);dialog.setVisible(true);
    }

    private void showPass(long id) {
        act(null,()->{String code=api.pass(id);return Map.entry(code,QrImages.encode(code));},pass->{
            JPanel panel=new JPanel(new BorderLayout(6,6));
            panel.add(new JLabel(new ImageIcon(pass.getValue())),BorderLayout.CENTER);
            JTextField code=new JTextField(pass.getKey(),32); code.setEditable(false);panel.add(code,BorderLayout.SOUTH);
            JOptionPane.showOptionDialog(frame,panel,t("order")+" #"+id,JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,
                    null,new String[]{t("close")},t("close"));
        });
    }

    private void scan(String path,String stage) {
        var form=form(stage.equals("COLLECTION")?"collect":"confirmDelivery","confirm");
        var token=form.field("token","");
        var imagePath=form.field("qrPath","");
        form.extra(button("readImage",()->{
            String file=imagePath.getText().strip();
            act(form,()->{
                try{return QrImages.scan(new File(file));}catch(Exception e){throw new PortalClient.Failure("badQr");}
            },token::setText);
        }));
        form.field("temperature","");form.field("notes","");
        form.open(fields->{required(fields,"token","notes","temperature");number(fields,"temperature");
            fields.remove("qrPath");fields.put("stage",stage);post(form,path+"/handover",fields);});
    }

    private EntryForm form(String title,String action) { return new EntryForm(frame,words,title,action); }
    private void login() {
        var form=form("signIn","signIn");form.field("email","");form.password();
        form.open(fields->{required(fields,"email","password");
            act(form,()->{api.post("/login",Map.of("username",fields.get("email"),"password",fields.get("password")));return snapshot();},
                    snapshot->{form.dialog.dispose(); apply(snapshot,false);});
        });
    }
    private void register() {
        var form=form("register","register");form.choice("role","NGO","VOLUNTEER","DONOR");
        form.field("name","");form.field("email","");form.password();form.extra(new JLabel(t("passwordHint")));
        form.field("phone","");form.field("address","");form.field("credential","");form.extra(new JLabel(t("credentialHint")));
        form.open(fields->{required(fields,"email","name","password","phone","address");
            if(!fields.get("role").equals("VOLUNTEER"))required(fields,"credential");
            if(fields.get("password").length()<12 || fields.get("password").getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
                throw new PortalClient.Failure("passwordHint");
            act(form,()->{api.post("/register",fields);return true;},v->{form.dialog.dispose();status("registered");});
        });
    }
    private void location() {
        var form=form("location","apply");coordinateFields(form,origin);
        form.open(fields->{origin=point(fields);form.dialog.dispose();draw();status("nearest");});
    }
    private void coordinateFields(EntryForm form,Location point) {
        var lat=form.field("latitude",point==null?"":Double.toString(point.latitude()));
        var lon=form.field("longitude",point==null?"":Double.toString(point.longitude()));
        form.extra(button("useGps",()->{form.problem("");act(form,Location::device,p->{form.problem("");lat.setText(Double.toString(p.latitude()));lon.setText(Double.toString(p.longitude()));});}));
    }
    private Location point(Map<String,String> fields) {
        try {return new Location(Double.parseDouble(fields.get("latitude")),Double.parseDouble(fields.get("longitude")));}
        catch(NumberFormatException e){throw new PortalClient.Failure("badLocation");}
    }
    private void donation() {
        var form=form("postFood","publish");form.field("title","");form.choice("category","Cooked","Bakery","Chilled","Packaged","Produce");
        form.field("portions","");Instant now=Instant.now();form.date("preparedAt",now);form.date("expiresAt",now.plusSeconds(3600));
        form.field("address",data.account().address());coordinateFields(form,null);
        form.field("storage","");form.field("allergens","");form.field("temperature","");form.field("packaging","");
        form.open(fields->{required(fields,"title","portions","address","storage","allergens","temperature","packaging");
            point(fields);number(fields,"temperature");int quantity=Integer.parseInt(fields.get("portions"));
            if(quantity<1 || quantity>100000)throw new PortalClient.Failure("badQuantity");
            var prepared=java.time.LocalDateTime.parse(fields.get("preparedAt")).atZone(Words.ZONE).toInstant();
            var expiry=java.time.LocalDateTime.parse(fields.get("expiresAt")).atZone(Words.ZONE).toInstant();
            if(prepared.isAfter(Instant.now()) || !expiry.isAfter(Instant.now()) || !expiry.isAfter(prepared))throw new PortalClient.Failure("badDates");
            post(form,"/donations/save",fields);});
    }
    private void reserve() {
        long id=selection();var d=data.food().stream().filter(item->item.id()==id).findFirst().orElseThrow();
        String requestKey=UUID.randomUUID().toString();
        var form=form("reserve","reserve");form.extra(new JLabel(d.title()+" · "+t("destination")+"  "+data.account().address()));
        form.field("portions","1");
        form.open(fields->{int quantity=Integer.parseInt(fields.get("portions"));
            if(quantity<1 || quantity>d.availablePortions())throw new PortalClient.Failure("badQuantity");
            post(form,"/claim/"+id,Map.of("quantity",Integer.toString(quantity),"requestKey",requestKey));});
    }
    private void review(boolean approve) {
        long id=selection();var form=form(approve?"approve":"reject","confirm");
        var a=data.reviews().stream().filter(row->row.id()==id).findFirst().orElseThrow();
        form.extra(new JLabel(a.name()+" · "+a.credential()));
        if(!approve) form.field("reason","");
        form.open(fields->{fields.put("status",approve?"VERIFIED":"REJECTED");post(form,"/admin/accounts/"+id+"/review",fields);});
    }
    private void reason(String path,String title) {
        var form=form(title,"confirm");form.field("reason","");form.open(fields->{required(fields,"reason");post(form,path,fields);});
    }
    private static void required(Map<String,String> fields,String... keys) {
        for(String key:keys)if(fields.get(key).isBlank())throw new PortalClient.Failure("required");
    }
    private static void number(Map<String,String> fields,String key) {
        double n=Double.parseDouble(fields.get(key));
        if(!Double.isFinite(n) || n< -80 || n>150)throw new PortalClient.Failure("badTemp");
    }

    private record Snapshot(Workspace workspace,List<Notification> alerts) {}
    private Snapshot snapshot() throws Exception {return new Snapshot(api.workspace(),api.alerts());}
    private void stopStream(){if(stream!=null){stream.interrupt();stream=null;}}
    private void startStream() {
        if(stream!=null && stream.isAlive())return;
        stream=Thread.startVirtualThread(()->{
            try { api.watch(()->{},()->SwingUtilities.invokeLater(this::poll)); }
            catch(Exception e) { /* The periodic refresh also reconnects a closed stream. */ }
        });
    }
    private void signedOut(){stopStream();data=null;alerts=List.of();origin=null;page="food";status("");draw();}
    private void apply(Snapshot next,boolean announce) {
        if(announce && !next.alerts().isEmpty() && (alerts.isEmpty() || next.alerts().getFirst().id()>alerts.getFirst().id()))
        {
            Notification latest=next.alerts().getFirst();
            bind(feedback,()->feedback.setText(words.alert(latest)));
        }
        boolean changed=!next.workspace().equals(data) || !next.alerts().equals(alerts);
        data=next.workspace();alerts=next.alerts();startStream();if(changed)draw();
    }
    private void post(EntryForm form,String path,Map<String,String> values) {
        act(form,()->{api.post(path,values);return true;},v->{if(form!=null)form.dialog.dispose();status("saved");refresh(null);});
    }
    private void refresh(EntryForm form) {act(form,this::snapshot,s->apply(s,true));}
    private void poll() {
        if(data==null || busy || polling)return;
        polling=true;
        io.submit(()->{
            try {Snapshot next=snapshot();SwingUtilities.invokeLater(()->{polling=false;if(!busy && data!=null)apply(next,true);});}
            catch(Exception e){SwingUtilities.invokeLater(()->{polling=false;if(!busy && data!=null)error(null,e);});}
        });
    }
    private <T> void act(EntryForm form,Callable<T> work,Consumer<T> done) {
        if(busy)return;
        busy=true;frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        if(form!=null){form.submit.setEnabled(false);form.dialog.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));}
        io.submit(()->{
            try{T value=work.call();SwingUtilities.invokeLater(()->{ready(form);done.accept(value);});}
            catch(Exception e){SwingUtilities.invokeLater(()->{ready(form);error(form,e);});}
        });
    }
    private void ready(EntryForm form) {busy=false;frame.setCursor(Cursor.getDefaultCursor());if(form!=null){form.submit.setEnabled(true);form.dialog.setCursor(Cursor.getDefaultCursor());}}
    private void error(EntryForm form,Exception error) {
        String key=error instanceof PortalClient.Failure?error.getMessage():"connection";
        if(key.equals("sessionEnded")) {
            for(Window window:frame.getOwnedWindows())window.dispose();
            signedOut();status(key);return;
        }
        if(form!=null)form.problem(key);else status(key);
    }
}
