package org.rescue.platform;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.rescue.Listing;
import org.rescue.platform.AccountService.Account;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RescueService {
    public record Donation(long id, long donorId, String donorName, String title, String category, int totalPortions,
            int availablePortions, String storage, String allergens, Instant preparedAt, Instant expiresAt,
            String address, double temperature, String packaging, boolean withdrawn, Instant createdAt,
            Double latitude, Double longitude) {
        public Listing listing() { return new Listing(id, title, donorName, category, totalPortions, availablePortions,
                storage, allergens, createdAt, expiresAt, availablePortions == 0, address); }
    }
    public record DonationInput(String title, String category, int portions, String storage, String allergens,
            Instant preparedAt, Instant expiresAt, String address, double temperature, String packaging, Double latitude, Double longitude) {
        public DonationInput(String title, String category, int portions, String storage, String allergens, Instant preparedAt,
                Instant expiresAt, String address, double temperature, String packaging) {
            this(title, category, portions, storage, allergens, preparedAt, expiresAt, address, temperature, packaging, null, null);
        }
    }
    public record Rescue(long id, long donationId, long donorId, long ngoId, Long volunteerId, String title,
            String donorName, String ngoName, String pickupAddress, String destination, int portions, String storage,
            Instant deadline, String status, Instant deliveredAt, Instant preparedAt) {}
    public record Notification(long id, String type, String title, String message, String linkUrl, Instant timestamp, boolean read) {}
    private final JdbcTemplate db;
    private final AccountService accounts;
    private final org.springframework.context.ApplicationEventPublisher events;
    public RescueService(JdbcTemplate db, AccountService accounts, org.springframework.context.ApplicationEventPublisher events) {
        this.db=db; this.accounts=accounts; this.events=events;
    }
    private static Instant instant(ResultSet r, String col) throws SQLException {
        Timestamp value = r.getTimestamp(col); return value == null ? null : value.toInstant();
    }
    private static final String DONATION_SQL = "SELECT d.*, a.name donor_name FROM donations d JOIN accounts a ON a.id=d.donor_id";
    private static final RowMapper<Donation> DONATION = (r,n) -> new Donation(r.getLong("id"),r.getLong("donor_id"),r.getString("donor_name"),
        r.getString("title"),r.getString("category"),r.getInt("total_portions"),r.getInt("available_portions"),r.getString("storage"),
        r.getString("allergens"),instant(r,"prepared_at"),instant(r,"expires_at"),r.getString("address"),r.getDouble("temperature"),r.getString("packaging"),r.getBoolean("withdrawn"),instant(r,"created_at"),
        r.getObject("latitude", Double.class),r.getObject("longitude", Double.class));
    private static final String RESCUE_SQL = """
        SELECT r.*, d.donor_id, d.title, d.address pickup_address, d.storage, d.prepared_at, d.expires_at deadline,
            a.name donor_name, n.name ngo_name
        FROM rescues r JOIN donations d ON d.id=r.donation_id
        JOIN accounts a ON a.id=d.donor_id JOIN accounts n ON n.id=r.ngo_id
        """;
    private static final RowMapper<Rescue> RESCUE = (r,n) -> new Rescue(r.getLong("id"),r.getLong("donation_id"),r.getLong("donor_id"),
        r.getLong("ngo_id"),r.getObject("volunteer_id",Long.class),r.getString("title"),r.getString("donor_name"),r.getString("ngo_name"),
        r.getString("pickup_address"),r.getString("destination"),r.getInt("portions"),r.getString("storage"),instant(r,"deadline"),
        r.getString("status"),instant(r,"delivered_at"),instant(r,"prepared_at"));
    public List<Donation> publicDonations() { return db.query(DONATION_SQL + " WHERE NOT d.withdrawn AND a.status='VERIFIED' ORDER BY d.expires_at", DONATION); }
    public List<Donation> myDonations(Account a) { return db.query(DONATION_SQL + " WHERE d.donor_id=? ORDER BY d.created_at DESC", DONATION, a.id()); }
    public Donation donation(long id) {
        return db.query(DONATION_SQL + " WHERE d.id=?", DONATION, id).stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Donation not found."));
    }
    public Donation editableDonation(long id) {
        Donation d = donation(id); Account a = accounts.current(); accounts.require(a,"DONOR");
        if (d.donorId()!=a.id()) throw new AccessDeniedException("This donation belongs to another donor.");
        return d;
    }
    private long insert(String sql, Object... args) {
        var key = new GeneratedKeyHolder();
        db.update(c -> { var s = c.prepareStatement(sql, new String[]{"id"});
            for (int i=0;i<args.length;i++) s.setObject(i+1,args[i]); return s; }, key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    private void validate(DonationInput f) {
        AccountService.check(f.title(),160,"Food name"); AccountService.check(f.storage(),500,"Storage instructions");
        AccountService.check(f.allergens(),300,"Allergen declaration"); AccountService.check(f.address(),500,"Pickup address");
        AccountService.check(f.packaging(),300,"Packaging and condition");
        if (!List.of("Cooked","Bakery","Chilled","Packaged","Produce").contains(f.category())) throw new IllegalArgumentException("Select a valid food category.");
        if(f.portions()<1 || f.portions()>100000) throw new IllegalArgumentException("Portions must be between 1 and 100000.");
        if ((f.latitude()==null) != (f.longitude()==null) || (f.latitude()!=null &&
                (!Double.isFinite(f.latitude()) || Math.abs(f.latitude())>90 || !Double.isFinite(f.longitude()) || Math.abs(f.longitude())>180)))
            throw new IllegalArgumentException("Invalid coordinates.");
        temperature(f.temperature());
        if(f.preparedAt()==null || f.expiresAt()==null || f.preparedAt().isAfter(Instant.now()) || !f.expiresAt().isAfter(Instant.now()) || !f.expiresAt().isAfter(f.preparedAt()))
            throw new IllegalArgumentException("Preparation must be in the past and expiry must be after preparation and now.");
    }
    private void temperature(double value) {
        if(!Double.isFinite(value) || value < -80 || value > 150) throw new IllegalArgumentException("Enter a temperature between -80 and 150 degrees Celsius.");
    }
    @Transactional public long saveDonation(Long id, DonationInput f) {
        Account a=accounts.current(); accounts.require(a,"DONOR"); accounts.requireVerified(a); validate(f);
        long result;
        if(id==null) {
            result=insert("INSERT INTO donations(donor_id,title,category,total_portions,available_portions,storage,allergens,prepared_at,expires_at,address,temperature,packaging,latitude,longitude) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                a.id(),f.title(),f.category(),f.portions(),f.portions(),f.storage(),f.allergens(),Timestamp.from(f.preparedAt()),Timestamp.from(f.expiresAt()),f.address(),f.temperature(),f.packaging(),f.latitude(),f.longitude());
            db.update("""
                INSERT INTO notifications(account_id,type,message,event_key)
                SELECT id,'NEW_FOOD',?,? FROM accounts WHERE role='NGO' AND status='VERIFIED'
                """, "New food available: "+f.title(), "donation:"+result);
            events.publishEvent(LiveAlerts.Change.newFood());
        } else {
            lockDonation(id); Donation d=editableDonation(id);
            if(db.queryForObject("SELECT COUNT(*) FROM rescues WHERE donation_id=?",Long.class,id)>0)
                throw new IllegalArgumentException("A reserved batch cannot be edited. Create a new donation or report a safety incident.");
            if(d.withdrawn()) throw new IllegalArgumentException("Withdrawn donations cannot be edited.");
            db.update("UPDATE donations SET title=?,category=?,total_portions=?,available_portions=?,storage=?,allergens=?,prepared_at=?,expires_at=?,address=?,temperature=?,packaging=?,latitude=?,longitude=? WHERE id=?",
                f.title(),f.category(),f.portions(),f.portions(),f.storage(),f.allergens(),Timestamp.from(f.preparedAt()),Timestamp.from(f.expiresAt()),f.address(),f.temperature(),f.packaging(),f.latitude(),f.longitude(),id);
            result=id;
        }
        audit(null,a.id(),"DONATION_SAVED","Donation " + result);
        return result;
    }
    private void lockDonation(long id) {
        if(db.queryForList("SELECT id FROM donations WHERE id=? FOR UPDATE",id).isEmpty()) throw new IllegalArgumentException("Donation not found.");
    }
    private Rescue lockRescue(long id) {
        if(db.queryForList("SELECT id FROM rescues WHERE id=? FOR UPDATE",id).isEmpty()) throw new IllegalArgumentException("Rescue not found.");
        return rescue(id);
    }
    public Rescue rescue(long id) { return db.query(RESCUE_SQL+" WHERE r.id=?",RESCUE,id).stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Rescue not found.")); }
    @Transactional public long reserve(long donationId, int quantity, String requestKey) {
        Account a=accounts.current(); accounts.require(a,"NGO"); accounts.requireVerified(a);
        AccountService.check(requestKey,64,"Reservation request key");
        lockDonation(donationId);
        var previous=db.queryForList("SELECT id FROM rescues WHERE ngo_id=? AND request_key=?",Long.class,a.id(),requestKey);
        if(!previous.isEmpty()) {
            Rescue original=rescue(previous.getFirst());
            if(original.donationId()!=donationId || original.portions()!=quantity) throw new IllegalArgumentException("This reservation request was already used. Reload the listings before making a new reservation.");
            return original.id();
        }
        Donation d=donation(donationId);
        if(d.withdrawn() || !accounts.byId(d.donorId()).verified() || !d.expiresAt().isAfter(Instant.now())) throw new IllegalArgumentException("This donation is no longer available.");
        if(quantity<1 || quantity>d.availablePortions()) throw new IllegalArgumentException("Choose a quantity between 1 and the available stock.");
        db.update("UPDATE donations SET available_portions=available_portions-? WHERE id=?",quantity,donationId);
        long id=insert("INSERT INTO rescues(donation_id,ngo_id,portions,destination,status,pickup_token,delivery_token,collection_token,request_key) VALUES (?,?,?,?,'AVAILABLE',?,?,?,?)",
            donationId,a.id(),quantity,a.address(),token(),token(),token(),requestKey);
        audit(id,a.id(),"RESERVED",quantity+" portions reserved for "+a.name());
        notifyParticipants(rescue(id),"RESERVED","Reservation #"+id+" created.");
        return id;
    }
    private String token() { return UUID.randomUUID().toString().replace("-","")+UUID.randomUUID().toString().replace("-",""); }
    public List<Rescue> visibleRescues(Account a) {
        if(a.is("ADMIN")) return db.query(RESCUE_SQL+" ORDER BY r.created_at DESC",RESCUE);
        return db.query(RESCUE_SQL+" WHERE d.donor_id=? OR r.ngo_id=? OR r.volunteer_id=? ORDER BY r.created_at DESC",RESCUE,a.id(),a.id(),a.id());
    }
    public List<Rescue> availableRescues(Account a) {
        if(!a.is("VOLUNTEER")) return List.of();
        return db.query(RESCUE_SQL+" WHERE r.status='AVAILABLE' AND d.expires_at>CURRENT_TIMESTAMP AND NOT d.withdrawn AND a.status='VERIFIED' AND n.status='VERIFIED' ORDER BY d.expires_at",RESCUE);
    }
    @Transactional public void accept(long id) {
        Account a=accounts.current(); accounts.require(a,"VOLUNTEER"); accounts.requireVerified(a);
        Rescue r=lockRescue(id); active(r);
        if(!r.status().equals("AVAILABLE")) throw new IllegalArgumentException("Another volunteer has already accepted this rescue.");
        if(!accounts.byId(r.ngoId()).verified() || !accounts.byId(r.donorId()).verified()) throw new IllegalArgumentException("The donor and NGO must be approved.");
        db.update("UPDATE rescues SET volunteer_id=?,status='ACCEPTED',accepted_at=CURRENT_TIMESTAMP WHERE id=?",a.id(),id);
        audit(id,a.id(),"ACCEPTED","Volunteer assigned"); notifyParticipants(rescue(id),"ACCEPTED","Rescue #"+id+" has a volunteer.");
    }
    private void active(Rescue r) {
        if(!r.deadline().isAfter(Instant.now()) || donation(r.donationId()).withdrawn()) throw new IllegalArgumentException("The food deadline has passed or the batch has been withdrawn.");
        if(db.queryForObject("SELECT COUNT(*) FROM incidents WHERE rescue_id=? AND resolved_at IS NULL",Long.class,r.id())>0)
            throw new IllegalArgumentException("This rescue is on hold while an administrator reviews a reported incident.");
    }
    private boolean participant(Rescue r, Account a) {
        return a.is("ADMIN") || a.id()==r.donorId() || a.id()==r.ngoId() || Objects.equals(r.volunteerId(),a.id());
    }
    public Rescue accessibleRescue(long id) {
        Rescue r=rescue(id); if(!participant(r,accounts.current())) throw new AccessDeniedException("This rescue belongs to another account."); return r;
    }
    public String handoverToken(Rescue r, Account a) {
        if(!Objects.equals(r.volunteerId(),a.id()) || !List.of("ACCEPTED","PICKED_UP").contains(r.status())) return "";
        String column=r.status().equals("ACCEPTED") ? "pickup_token" : "delivery_token";
        return db.queryForObject("SELECT "+column+" FROM rescues WHERE id=?",String.class,r.id());
    }
    @Transactional public String collectionPass(long id) {
        Account a=accounts.current();
        Rescue r=lockRescue(id);
        if(a.id()!=r.donorId()) throw new AccessDeniedException("Only the donor may show a collection pass.");
        if(!r.status().equals("ACCEPTED")) throw new IllegalArgumentException("No volunteer is awaiting collection.");
        active(r);
        // Reservations created before V5 receive their pass on first display.
        db.update("UPDATE rescues SET collection_token=? WHERE id=? AND collection_token IS NULL",token(),id);
        return db.queryForObject("SELECT collection_token FROM rescues WHERE id=?",String.class,id);
    }
    @Transactional public void handover(long id, String stage, String token, double temperature, String notes) {
        Account a=accounts.current(); accounts.requireVerified(a); Rescue r=lockRescue(id); active(r);
        temperature(temperature); AccountService.check(notes,500,"Food condition notes");
        boolean volunteerScan=stage.equals("COLLECTION");
        boolean pickup=volunteerScan || stage.equals("PICKUP");
        if(!pickup && !stage.equals("DELIVERY")) throw new IllegalArgumentException("Invalid handover stage.");
        if(volunteerScan ? !Objects.equals(a.id(),r.volunteerId()) : pickup ? a.id()!=r.donorId() : a.id()!=r.ngoId()) throw new AccessDeniedException("Only the handing-over donor or receiving NGO can confirm this checkpoint.");
        String expected=pickup ? "ACCEPTED" : "PICKED_UP";
        if(!r.status().equals(expected)) throw new IllegalArgumentException("This checkpoint has already been completed or is not ready.");
        String stored=db.queryForObject("SELECT "+(volunteerScan?"collection_token":pickup?"pickup_token":"delivery_token")+" FROM rescues WHERE id=?",String.class,id);
        if(token==null || stored==null || !java.security.MessageDigest.isEqual(stored.getBytes(java.nio.charset.StandardCharsets.UTF_8),token.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("The handover code is invalid. Ask the assigned volunteer for the current code.");
        db.update("INSERT INTO handovers(rescue_id,actor_id,stage,temperature,condition_notes) VALUES (?,?,?,?,?)",id,a.id(),pickup?"PICKUP":"DELIVERY",temperature,notes);
        db.update("UPDATE rescues SET status=?,"+(pickup?"picked_up_at":"delivered_at")+"=CURRENT_TIMESTAMP WHERE id=?",pickup?"PICKED_UP":"DELIVERED",id);
        audit(id,a.id(),pickup?"PICKUP":"DELIVERY","Handover recorded at "+temperature+" C");
        notifyParticipants(r,pickup?"PICKUP":"DELIVERY","Rescue #"+id+": "+(pickup?"pickup confirmed":"delivery confirmed"));
    }
    @Transactional public void cancel(long id, String reason) {
        Account a=accounts.current(); Rescue r=lockRescue(id);
        if(a.id()!=r.ngoId() && a.id()!=r.donorId() && !a.is("ADMIN")) throw new AccessDeniedException("Only the donor, recipient or administrator can cancel a reservation.");
        AccountService.check(reason,500,"Cancellation reason");
        if(!List.of("AVAILABLE","ACCEPTED").contains(r.status())) throw new IllegalArgumentException("Only rescues awaiting pickup can be cancelled.");
        db.update("UPDATE rescues SET status='CANCELLED' WHERE id=?",id);
        lockDonation(r.donationId());
        db.update("UPDATE donations SET available_portions=available_portions+? WHERE id=?",r.portions(),r.donationId());
        audit(id,a.id(),"CANCELLED",reason); notifyParticipants(r,"CANCELLED","Rescue #"+id+" cancelled: "+reason);
    }
    @Transactional public void release(long id, String reason) {
        Account a=accounts.current(); Rescue r=lockRescue(id);
        if(!Objects.equals(r.volunteerId(),a.id()) && !a.is("ADMIN")) throw new AccessDeniedException("Only the assigned volunteer or administrator can release this task.");
        AccountService.check(reason,500,"Release reason"); active(r);
        if(!r.status().equals("ACCEPTED")) throw new IllegalArgumentException("Only tasks awaiting pickup can be reassigned.");
        notifyParticipants(r,"RELEASED","Rescue #"+id+" needs a replacement volunteer: "+reason);
        db.update("UPDATE rescues SET status='AVAILABLE',volunteer_id=NULL,accepted_at=NULL,pickup_token=?,delivery_token=?,collection_token=? WHERE id=?",token(),token(),token(),id);
        audit(id,a.id(),"RELEASED",reason);
    }
    @Transactional public void withdraw(long id) {
        lockDonation(id); Donation d=editableDonation(id);
        if(db.queryForObject("SELECT COUNT(*) FROM rescues WHERE donation_id=? AND status IN ('AVAILABLE','ACCEPTED','PICKED_UP')",Long.class,id)>0)
            throw new IllegalArgumentException("Cancel reservations awaiting pickup first. For food in transit, report a safety incident.");
        db.update("UPDATE donations SET withdrawn=TRUE WHERE id=?",id);
        audit(null,accounts.current().id(),"DONATION_WITHDRAWN","Donation "+d.id());
    }
    @Transactional public void reportIncident(long rescueId, String details) {
        lockRescue(rescueId);
        Rescue r=accessibleRescue(rescueId); Account a=accounts.current(); AccountService.check(details,1000,"Incident details");
        long id=insert("INSERT INTO incidents(rescue_id,reporter_id,details) VALUES (?,?,?)",rescueId,a.id(),details);
        audit(rescueId,a.id(),"INCIDENT_REPORTED",details);
        for(Long admin:db.queryForList("SELECT id FROM accounts WHERE role='ADMIN'",Long.class)) notify(admin,"INCIDENT","Incident #"+id+" requires review.","incident:"+id);
        notifyParticipants(r,"INCIDENT","Safety incident reported for rescue #"+rescueId+". Review before further handling.");
    }
    @Transactional public void resolveIncident(long id, String resolution) {
        Account a=accounts.current(); accounts.require(a,"ADMIN"); AccountService.check(resolution,1000,"Resolution");
        if(db.update("UPDATE incidents SET resolution=?,resolved_at=CURRENT_TIMESTAMP WHERE id=? AND resolved_at IS NULL",resolution,id)!=1)
            throw new IllegalArgumentException("Incident not found or already resolved.");
        long rescueId=db.queryForObject("SELECT rescue_id FROM incidents WHERE id=?",Long.class,id);
        audit(rescueId,a.id(),"INCIDENT_RESOLVED",resolution); notifyParticipants(rescue(rescueId),"INCIDENT_RESOLVED","Incident #"+id+" resolved: "+resolution);
    }
    public List<Map<String,Object>> incidents(Account a) {
        if(!a.is("ADMIN")) return List.of(); return db.queryForList("SELECT * FROM incidents ORDER BY created_at DESC");
    }
    public List<Map<String,Object>> history(long id) { accessibleRescue(id); return db.queryForList("SELECT action,details,created_at FROM audit_events WHERE rescue_id=? ORDER BY id",id); }
    public List<Map<String,Object>> handovers(long id) { accessibleRescue(id); return db.queryForList("SELECT stage,temperature,condition_notes,recorded_at FROM handovers WHERE rescue_id=? ORDER BY id",id); }
    private void audit(Long rescue, Long actor, String action, String detail) {
        db.update("INSERT INTO audit_events(rescue_id,actor_id,action,details) VALUES (?,?,?,?)",rescue,actor,action,detail);
    }
    private void notify(long account, String type, String message, String key) {
        int inserted=db.update("INSERT INTO notifications(account_id,type,message,event_key) SELECT ?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM notifications WHERE account_id=? AND event_key=?)",account,type,message,key,account,key);
        if(inserted>0) events.publishEvent(new LiveAlerts.Change(account));
    }
    private void notifyParticipants(Rescue r, String type, String message) {
        Set<Long> ids=new HashSet<>(List.of(r.donorId(),r.ngoId())); if(r.volunteerId()!=null) ids.add(r.volunteerId());
        String key=UUID.randomUUID().toString(); for(long id:ids) notify(id,type,message,key);
    }
    public List<Notification> notifications(Account a) {
        return db.query("SELECT * FROM notifications WHERE account_id=? ORDER BY id DESC LIMIT 50",(r,n)->new Notification(r.getLong("id"),r.getString("type"),r.getString("type").replace('_',' '),r.getString("message"),"/dashboard",instant(r,"created_at"),r.getTimestamp("read_at")!=null),a.id());
    }
    public long unread(Account a) { return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE account_id=? AND read_at IS NULL",Long.class,a.id()); }
    public void markRead(Account a) { db.update("UPDATE notifications SET read_at=CURRENT_TIMESTAMP WHERE account_id=? AND read_at IS NULL",a.id()); }
    public long deliveredPortions() { return db.queryForObject("SELECT COALESCE(SUM(portions),0) FROM rescues WHERE status='DELIVERED'",Long.class); }
    public long volunteers() { return db.queryForObject("SELECT COUNT(*) FROM accounts WHERE role='VOLUNTEER'",Long.class); }
    public Map<String,Long> metrics(Account a) {
        var rows=visibleRescues(a); return Map.of("deliveredPortions",rows.stream().filter(r->r.status().equals("DELIVERED")).mapToLong(Rescue::portions).sum(),
            "deliveries",rows.stream().filter(r->r.status().equals("DELIVERED")).count(),"missed",rows.stream().filter(r->r.status().equals("MISSED")).count(),
            "active",rows.stream().filter(r->List.of("AVAILABLE","ACCEPTED","PICKED_UP").contains(r.status())).count());
    }
    public List<Long> pendingRescueIds() { return db.queryForList("SELECT id FROM rescues WHERE status IN ('AVAILABLE','ACCEPTED','PICKED_UP')",Long.class); }
    @Transactional public void processDeadline(long id) {
        Rescue r=lockRescue(id); if(!List.of("AVAILABLE","ACCEPTED","PICKED_UP").contains(r.status())) return;
        Instant now=Instant.now();
        if(!r.deadline().isAfter(now)) {
            db.update("UPDATE rescues SET status='MISSED' WHERE id=?",id); audit(id,null,"MISSED","Deadline passed before delivery.");
            notifyParticipants(r,"MISSED","Rescue #"+id+" missed its deadline. Do not distribute expired food.");
        } else if(r.deadline().isBefore(now.plusSeconds(3600))) {
            Set<Long> ids=new HashSet<>(List.of(r.donorId(),r.ngoId())); if(r.volunteerId()!=null) ids.add(r.volunteerId());
            for(long user:ids) notify(user,"DEADLINE_ALERT","Rescue #"+id+" expires within an hour.","deadline:"+id);
        }
    }
}
