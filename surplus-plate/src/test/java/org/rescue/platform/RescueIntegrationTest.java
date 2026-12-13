package org.rescue.platform;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.rescue.platform.AccountService.Account;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=${TEST_DATABASE_URL:jdbc:h2:mem:rescuetest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1}",
    "spring.datasource.username=${TEST_DATABASE_USER:sa}","spring.datasource.password=${TEST_DATABASE_PASSWORD:}",
    "app.admin.email=","app.admin.password=","app.mail-key=isolated-test","app.mail-from=mail@example.org","app.reminders.delay-ms=3600000"})
@AutoConfigureMockMvc
class RescueIntegrationTest {
    @Autowired RescueService service;
    @Autowired AccountService accounts;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean java.net.http.HttpClient mailClient;
    Account donor,ngo,volunteer,admin,other;
    static final String PASSWORD=UUID.randomUUID().toString();
    static final String HASH=new BCryptPasswordEncoder(4).encode(PASSWORD);
    @BeforeEach void setup() {
        SecurityContextHolder.clearContext();
        for(String table:List.of("handovers","audit_events","notifications","incidents","rescues","donations","accounts")) db.update("DELETE FROM "+table);
        donor=account("donor","DONOR");ngo=account("ngo","NGO");volunteer=account("volunteer","VOLUNTEER");admin=account("admin","ADMIN");other=account("other","NGO");
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    Account account(String name,String role) {
        db.update("INSERT INTO accounts(email,password_hash,name,role,phone,address,credential,status) VALUES (?,?,?,?,?,?,?,'VERIFIED')",
            name+"@example.org",HASH,name,role,"9999999999",name+" address","Registration 123");
        return accounts.byEmail(name+"@example.org");
    }
    <T> T as(Account a,Supplier<T> action) {
        var old=SecurityContextHolder.getContext();var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(a.email(),"",List.of(new SimpleGrantedAuthority("ROLE_"+a.role()))));
        SecurityContextHolder.setContext(context);try{return action.get();}finally{SecurityContextHolder.setContext(old);}
    }
    void runAs(Account a,Runnable action) { as(a,()->{action.run();return null;}); }
    RescueService.DonationInput input(int portions) {
        return new RescueService.DonationInput("Vegetable rice","Cooked",portions,"Keep hot","Mustard",Instant.now().minusSeconds(600),Instant.now().plusSeconds(7200),"Kitchen address",65,"Sealed food containers");
    }
    long donation(int portions) { return as(donor,()->service.saveDonation(null,input(portions))); }
    long reserve(long d,int n) { return as(ngo,()->service.reserve(d,n,UUID.randomUUID().toString())); }
    String token(long id,String column) { return db.queryForObject("SELECT "+column+" FROM rescues WHERE id=?",String.class,id); }
    long accepted() { long id=reserve(donation(10),4);runAs(volunteer,()->service.accept(id));return id; }

    @Test void fullWorkflowRequiresDistinctRoleBoundCheckpointsAndCountsDeliveryOnce() {
        long d=donation(10);String key=UUID.randomUUID().toString();
        long r=as(ngo,()->service.reserve(d,4,key));
        assertThat(as(ngo,()->service.reserve(d,4,key))).isEqualTo(r);
        assertThat(service.donation(d).availablePortions()).isEqualTo(6);
        assertThat(service.deliveredPortions()).isZero();
        runAs(volunteer,()->service.accept(r));String pickup=token(r,"pickup_token"),delivery=token(r,"delivery_token");
        assertThat(pickup).isNotEqualTo(delivery);
        assertThatThrownBy(()->runAs(volunteer,()->service.handover(r,"PICKUP",pickup,65,"Sealed"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->runAs(ngo,()->service.handover(r,"DELIVERY",delivery,65,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->runAs(donor,()->service.handover(r,"PICKUP","wrong",65,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        runAs(donor,()->service.handover(r,"PICKUP",pickup,65,"Sealed"));
        assertThatThrownBy(()->runAs(ngo,()->service.handover(r,"DELIVERY",pickup,63,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        runAs(ngo,()->service.handover(r,"DELIVERY",delivery,63,"Received intact"));
        assertThat(service.deliveredPortions()).isEqualTo(4);
        assertThatThrownBy(()->runAs(ngo,()->service.handover(r,"DELIVERY",delivery,63,"Replay"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM handovers WHERE rescue_id=?",Long.class,r)).isEqualTo(2);
        assertThat(service.metrics(volunteer).get("deliveries")).isEqualTo(1);
    }
    @Test void volunteerMustScanCurrentDonorPassForOwnAssignment() {
        long id=accepted();
        String pass=as(donor,()->service.collectionPass(id));
        assertThatThrownBy(()->as(volunteer,()->service.collectionPass(id))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->runAs(ngo,()->service.handover(id,"COLLECTION",pass,60,"Sealed"))).isInstanceOf(AccessDeniedException.class);
        String legacy=as(volunteer,()->service.handoverToken(service.rescue(id),volunteer));
        assertThatThrownBy(()->runAs(volunteer,()->service.handover(id,"COLLECTION",legacy,60,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        runAs(volunteer,()->service.release(id,"Reassign"));runAs(volunteer,()->service.accept(id));
        assertThatThrownBy(()->runAs(volunteer,()->service.handover(id,"COLLECTION",pass,60,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        String current=as(donor,()->service.collectionPass(id));
        runAs(volunteer,()->service.handover(id,"COLLECTION",current,60,"Sealed"));
        assertThatThrownBy(()->runAs(volunteer,()->service.handover(id,"COLLECTION",current,60,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        String delivery=as(volunteer,()->service.handoverToken(service.rescue(id),volunteer));
        runAs(ngo,()->service.handover(id,"DELIVERY",delivery,56,"Received"));
        assertThat(service.rescue(id).status()).isEqualTo("DELIVERED");
    }

    @Test void concurrentReservationsCannotOversell() throws Exception {
        long d=donation(10);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var futures=new ArrayList<Future<Boolean>>();
            for(Account a:List.of(ngo,other)) futures.add(pool.submit(()->{start.await();try{as(a,()->service.reserve(d,7,UUID.randomUUID().toString()));return true;}catch(IllegalArgumentException e){return false;}}));
            start.countDown();int wins=0;for(var f:futures) if(f.get(10,TimeUnit.SECONDS)) wins++;
            assertThat(wins).isEqualTo(1);assertThat(service.donation(d).availablePortions()).isEqualTo(3);
        }
    }
    @Test void concurrentVolunteerAcceptHasOneWinner() throws Exception {
        long r=reserve(donation(10),4);Account v2=account("volunteer2","VOLUNTEER");var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var futures=new ArrayList<Future<Boolean>>();
            for(Account a:List.of(volunteer,v2)) futures.add(pool.submit(()->{start.await();try{runAs(a,()->service.accept(r));return true;}catch(IllegalArgumentException e){return false;}}));
            start.countDown();int wins=0;for(var f:futures) if(f.get(10,TimeUnit.SECONDS)) wins++;
            assertThat(wins).isEqualTo(1);
        }
    }
    @Test void cancellationsRestoreStockExactlyOnceAndReleaseRotatesCodes() {
        long r=accepted();long d=service.rescue(r).donationId();String old=token(r,"pickup_token");
        runAs(volunteer,()->service.release(r,"Unavailable"));assertThat(service.rescue(r).volunteerId()).isNull();
        assertThat(token(r,"pickup_token")).isNotEqualTo(old);runAs(volunteer,()->service.accept(r));
        assertThatThrownBy(()->runAs(donor,()->service.handover(r,"PICKUP",old,65,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        runAs(ngo,()->service.cancel(r,"No longer needed"));assertThat(service.donation(d).availablePortions()).isEqualTo(10);
        assertThatThrownBy(()->runAs(ngo,()->service.cancel(r,"Retry"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.donation(d).availablePortions()).isEqualTo(10);
    }
    @Test void accountIsolationAndVerificationAreEnforcedInServiceAndHttp() throws Exception {
        long r=accepted();
        assertThatThrownBy(()->as(other,()->service.accessibleRescue(r))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->runAs(other,()->service.cancel(r,"Not mine"))).isInstanceOf(AccessDeniedException.class);
        assertThat(service.visibleRescues(other)).isEmpty();
        assertThat(service.notifications(other)).extracting(RescueService.Notification::type).containsExactly("NEW_FOOD");
        long unread=service.unread(donor);service.markRead(ngo);assertThat(service.unread(donor)).isEqualTo(unread);
        db.update("UPDATE accounts SET status='PENDING' WHERE id=?",ngo.id());
        assertThatThrownBy(()->reserve(donation(5),1)).isInstanceOf(AccessDeniedException.class);
        mvc.perform(post("/admin/accounts/"+donor.id()+"/review").with(user(ngo.email()).roles("NGO")).with(csrf()).param("status","VERIFIED")).andExpect(status().isForbidden());
        mvc.perform(get("/rescues/"+r).with(user(other.email()).roles("NGO"))).andExpect(status().isForbidden());
    }
    @Test void expiredFoodCannotBeReservedAcceptedOrHandedOver() {
        long r=accepted();long d=service.rescue(r).donationId();
        db.update("UPDATE donations SET expires_at=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(30)),d);
        assertThatThrownBy(()->reserve(d,1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->runAs(donor,()->service.handover(r,"PICKUP",token(r,"pickup_token"),65,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        service.processDeadline(r);service.processDeadline(r);
        assertThat(service.rescue(r).status()).isEqualTo("MISSED");assertThat(service.deliveredPortions()).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM audit_events WHERE rescue_id=? AND action='MISSED'",Long.class,r)).isEqualTo(1);
    }
    @Test void deadlineNotificationsAreDeduplicatedAndPrivate() {
        long r=accepted();db.update("UPDATE donations SET expires_at=? WHERE id=?",Timestamp.from(Instant.now().plusSeconds(1800)),service.rescue(r).donationId());
        service.processDeadline(r);service.processDeadline(r);
        assertThat(service.notifications(ngo).stream().filter(n->n.type().equals("DEADLINE_ALERT")).count()).isEqualTo(1);
        assertThat(service.notifications(other)).extracting(RescueService.Notification::type).containsExactly("NEW_FOOD");
    }
    @Test void incidentsBlockHandoversUntilAdminResolution() {
        long r=accepted();runAs(volunteer,()->service.reportIncident(r,"Packaging damaged"));
        assertThatThrownBy(()->runAs(donor,()->service.handover(r,"PICKUP",token(r,"pickup_token"),65,"Sealed"))).isInstanceOf(IllegalArgumentException.class);
        long incident=db.queryForObject("SELECT id FROM incidents WHERE rescue_id=?",Long.class,r);
        assertThatThrownBy(()->runAs(ngo,()->service.resolveIncident(incident,"Fine"))).isInstanceOf(AccessDeniedException.class);
        runAs(admin,()->service.resolveIncident(incident,"Inspected and repackaged safely"));
        runAs(donor,()->service.handover(r,"PICKUP",token(r,"pickup_token"),65,"Repacked"));
        assertThat(service.rescue(r).status()).isEqualTo("PICKED_UP");
    }
    @Test void donationsValidateOwnershipAndCannotChangeReservedBatchEvidence() {
        long d=donation(10);Account d2=account("donor2","DONOR");
        assertThatThrownBy(()->runAs(d2,()->service.saveDonation(d,input(20)))).isInstanceOf(AccessDeniedException.class);
        runAs(donor,()->service.saveDonation(d,input(12)));assertThat(service.donation(d).availablePortions()).isEqualTo(12);
        reserve(d,4);assertThatThrownBy(()->runAs(donor,()->service.saveDonation(d,input(20)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->runAs(donor,()->service.withdraw(d))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->donation(-1)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void publicRegistrationCannotCreateAdminAndPasswordsAreHashed() {
        assertThatThrownBy(()->accounts.register("evil@example.org",PASSWORD,"Evil","ADMIN","999","Address","Credential")).isInstanceOf(IllegalArgumentException.class);
        Account a=accounts.register(" New@Example.org ",PASSWORD,"New NGO","NGO","999","Address","Registration");
        assertThat(a.status()).isEqualTo("PENDING");assertThat(a.email()).isEqualTo("new@example.org");
        String hash=db.queryForObject("SELECT password_hash FROM accounts WHERE id=?",String.class,a.id());
        assertThat(hash).isNotEqualTo(PASSWORD);assertThat(new BCryptPasswordEncoder().matches(PASSWORD,hash)).isTrue();
    }
    @Test void pagesRenderWithEmptyAndPopulatedDataAndExposeNoOtherUsersTokens() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());mvc.perform(get("/login")).andExpect(status().isOk());mvc.perform(get("/register")).andExpect(status().isOk());
        long r=accepted();
        mvc.perform(get("/").with(user(ngo.email()).roles("NGO"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("requestKey")));
        for(Account a:List.of(donor,ngo,volunteer,admin)) {
            mvc.perform(get("/dashboard").with(user(a.email()).roles(a.role()))).andExpect(status().isOk());
            mvc.perform(get("/rescues/"+r).with(user(a.email()).roles(a.role()))).andExpect(status().isOk());
        }
        mvc.perform(get("/rescues/"+r).with(user(donor.email()).roles("DONOR"))).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(token(r,"pickup_token")))));
        mvc.perform(get("/donations/new").with(user(donor.email()).roles("DONOR"))).andExpect(status().isOk());
        mvc.perform(get("/donations/"+service.rescue(r).donationId()+"/edit").with(user(donor.email()).roles("DONOR"))).andExpect(status().isOk());
    }
    @Test void loginCsrfAndUnauthenticatedAccessAreProtected() throws Exception {
        mvc.perform(get("/dashboard")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/claim/1")).andExpect(status().isForbidden());
        mvc.perform(post("/login").with(csrf()).param("username",ngo.email()).param("password",PASSWORD)).andExpect(redirectedUrl("/dashboard"));
        mvc.perform(get("/api/notifications").with(user(other.email()).roles("NGO"))).andExpect(content().json("[]"));
        mvc.perform(post("/api/notifications/mark-read").with(user(ngo.email()).roles("NGO"))).andExpect(status().isForbidden());
    }

    @Test void passwordRecoveryConsumesOnlyFreshTokensAndRevokesSessions() throws Exception {
        var login = mvc.perform(post("/login").with(csrf()).param("username",donor.email()).param("password",PASSWORD))
                .andExpect(redirectedUrl("/dashboard")).andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) login.getRequest().getSession();
        String token = "A".repeat(43);
        String replacement = UUID.randomUUID().toString();
        for (int seconds : new int[]{-60, 600}) {
            db.update("UPDATE accounts SET reset_hash=?, reset_expires=? WHERE id=?", PasswordRecovery.digest(token),
                    Timestamp.from(Instant.now().plusSeconds(seconds)), donor.id());
            var result = mvc.perform(post("/reset-password").with(csrf()).param("token",token)
                    .param("password",replacement).param("confirmation",replacement));
            if (seconds < 0) result.andExpect(status().isBadRequest());
            else result.andExpect(redirectedUrl("/login"));
        }
        for (String bad : List.of(token,"invalid"))
            mvc.perform(post("/reset-password").with(csrf()).param("token",bad).param("password",replacement)
                    .param("confirmation",replacement)).andExpect(status().isBadRequest());
        mvc.perform(get("/dashboard").session(session)).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/login").with(csrf()).param("username",donor.email()).param("password",PASSWORD)).andExpect(redirectedUrl("/login?error"));
        mvc.perform(post("/login").with(csrf()).param("username",donor.email()).param("password",replacement)).andExpect(redirectedUrl("/dashboard"));
    }
    @Test void recoveryRequestsHaveIdenticalPublicResponses() throws Exception {
        java.net.http.HttpResponse<Void> accepted = org.mockito.Mockito.mock();
        org.mockito.Mockito.when(accepted.statusCode()).thenReturn(202);
        org.mockito.Mockito.when(mailClient.send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.<java.net.http.HttpResponse.BodyHandler<Void>>any())).thenReturn(accepted);
        for (String email : List.of(donor.email(),"missing@example.org"))
            mvc.perform(post("/forgot-password").with(csrf()).param("email",email))
                .andExpect(redirectedUrl("/forgot-password"))
                .andExpect(flash().attribute("notice","If the email exists, a reset link has been sent."));
        org.mockito.Mockito.verify(mailClient,org.mockito.Mockito.timeout(3000)).send(
                org.mockito.ArgumentMatchers.argThat(req -> req.uri().toString().equals("https://api.resend.com/emails")),
                org.mockito.ArgumentMatchers.any());
        assertThat(db.queryForObject("SELECT reset_hash FROM accounts WHERE id=?",String.class,donor.id()))
                .matches("[a-f0-9]{64}");
    }
    @Test void migratedDonationSchemaIncludesOptionalPickupCoordinates() {
        var columns = db.query("SELECT column_name FROM information_schema.columns WHERE lower(table_name)='donations'",
                (row,n) -> row.getString(1).toLowerCase(Locale.ROOT));
        assertThat(columns).containsExactlyInAnyOrder("id","donor_id","title","category","total_portions","available_portions",
                "storage","allergens","prepared_at","expires_at","address","temperature","packaging","withdrawn","created_at","latitude","longitude");
    }
    @Test void repeatedReviewCannotOverrideFirstDecision() throws Exception {
        db.update("UPDATE accounts SET status='PENDING' WHERE id=?",donor.id());
        var path = "/admin/accounts/"+donor.id()+"/review";
        mvc.perform(post(path).with(user(admin.email()).roles("ADMIN")).with(csrf()).param("status","REJECTED").param("reason","Missing licence")
                .accept("application/json")).andExpect(status().isOk());
        mvc.perform(post(path).with(user(admin.email()).roles("ADMIN")).with(csrf()).param("status","VERIFIED")
                .accept("application/json")).andExpect(status().isConflict());
        assertThat(accounts.byId(donor.id()).rejectionReason()).isEqualTo("Missing licence");
        mvc.perform(get("/admin/dashboard").with(user(donor.email()).roles("DONOR"))).andExpect(status().isForbidden());
        mvc.perform(get("/donations/manage").with(user(admin.email()).roles("ADMIN"))).andExpect(status().isForbidden());
    }
    @Test void loginThrottlesRepeatedAttempts() throws Exception {
        for (int n = 0; n < 21; n++) {
            var result = mvc.perform(post("/login").with(req -> {req.setRemoteAddr("127.0.0.55");return req;})
                    .with(csrf()).param("username",donor.email()).param("password","invalid"));
            if (n == 20) result.andExpect(status().isTooManyRequests());
        }
    }

    @Test void signupRejectsDuplicateEmailAndInvalidInput() throws Exception {
        for (String email : List.of(donor.email().toUpperCase(Locale.ROOT),"incomplete")) {
            mvc.perform(post("/register").with(csrf()).param("email",email).param("password",PASSWORD)
                    .param("name","Kitchen").param("role","DONOR").param("phone","12345")
                    .param("address","Test street").param("credential","Registration"))
                    .andExpect(email.contains("@") ? status().isConflict() : status().isBadRequest());
        }
    }
    @Test void resetRequestIsRateLimited() throws Exception {
        for (int n = 0; n <= 10; n++) {
            var result = mvc.perform(post("/forgot-password").with(req -> {req.setRemoteAddr("127.0.0.56");return req;})
                    .with(csrf()).param("email","unused@example.org"));
            if (n == 10) result.andExpect(status().isTooManyRequests());
            else result.andExpect(redirectedUrl("/forgot-password"));
        }
    }
}
