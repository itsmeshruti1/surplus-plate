package org.rescue.desktop;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.datasource.url=jdbc:h2:mem:swingclient;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "app.admin.email=desktop-admin@example.org","app.admin.password=desktop-test-only-password"})
class DesktopClientTest {
    @LocalServerPort int port;
    @TempDir java.nio.file.Path temp;

    @Test void sharedDesktopSessionsTakeFoodFromDonorToCentre() throws Exception {
        String password=UUID.randomUUID().toString();
        var admin=client(); login(admin,"desktop-admin@example.org","desktop-test-only-password");
        var donor=register("DONOR",password);var ngo=register("NGO",password);var volunteer=register("VOLUNTEER",password);
        for(var a:admin.workspace().reviews())admin.post("/admin/accounts/"+a.id()+"/review",Map.of("status","VERIFIED"));
        var food=new HashMap<>(Map.of("title","Rice","category","Cooked","portions","10","storage","Keep hot","allergens","Milk",
                "address","Kitchen","temperature","65","packaging","Sealed","latitude","12.98","longitude","77.59"));
        var now=java.time.LocalDateTime.now(Words.ZONE);
        food.put("preparedAt",now.minusMinutes(10).toString());food.put("expiresAt",now.plusMinutes(90).toString());
        var connected=new java.util.concurrent.CountDownLatch(1);
        var pushed=new java.util.concurrent.CountDownLatch(1);
        var subscription=Thread.startVirtualThread(()->{
            try {ngo.watch(connected::countDown,pushed::countDown);}
            catch(Exception disconnected) {Thread.currentThread().interrupt();}
        });
        try {
            // Wait for the server to flush its opening SSE comment before posting.
            assertThat(connected.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            donor.post("/donations/save",food);
            assertThat(pushed.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {subscription.interrupt();}
        var listing=ngo.workspace().food().getFirst();
        assertThat(listing.latitude()).isEqualTo(12.98);
        assertThat(ngo.alerts().getFirst().type()).isEqualTo("NEW_FOOD");
        ngo.post("/claim/"+listing.id(),Map.of("quantity","3","requestKey",UUID.randomUUID().toString()));
        var job=volunteer.workspace().jobs().getFirst();
        assertThat(job.preparedAt()).isEqualTo(listing.preparedAt());assertThat(job.destination()).isEqualTo("NGO centre");
        String path="/rescues/"+job.id();volunteer.post(path+"/accept",Map.of());
        var image=temp.resolve("pickup.png").toFile();ImageIO.write(QrImages.encode(donor.pass(job.id())),"png",image);
        volunteer.post(path+"/handover",Map.of("stage","COLLECTION","token",QrImages.scan(image),"temperature","61","notes","Sealed"));
        ngo.post(path+"/handover",Map.of("stage","DELIVERY","token",volunteer.pass(job.id()),"temperature","60","notes","Received"));
        assertThat(ngo.workspace().mine().getFirst().status()).isEqualTo("DELIVERED");
        ngo.post("/logout",Map.of());
        assertThatThrownBy(ngo::workspace).hasMessage("sessionEnded");
    }

    private PortalClient client(){return new PortalClient(URI.create("http://127.0.0.1:"+port));}
    private PortalClient register(String role,String password) throws Exception {
        var c=client();String email=role.toLowerCase(Locale.ROOT)+"@example.org";
        c.post("/register",Map.of("name",role,"role",role,"email",email,"password",password,"address",role+" centre","phone","5551234","credential","Licence"));
        login(c,email,password);return c;
    }
    private void login(PortalClient client,String email,String password)throws Exception {
        client.post("/login",Map.of("username",email,"password",password));
    }

    @Test void matchingHandlesDateLineAndInvalidCoordinates() {
        var origin=new Location(0,179.9);
        assertThat(origin.distanceKm(0,179.9)).isZero();
        assertThat(origin.distanceKm(0,-179.9)).isBetween(22.0,22.5);
        assertThatThrownBy(()->new Location(Double.NaN,0)).hasMessage("badLocation");
        assertThat(Location.parse("12.825353883297396 77.514526071802962\r\n"))
                .isEqualTo(new Location(12.825353883297396,77.514526071802962));
        assertThatThrownBy(()->Location.parse("")).hasMessage("gpsUnavailable");
        assertThatThrownBy(()->Location.parse("invalid")).hasMessage("gpsUnavailable");
    }

    @Test void everyDesktopLanguageHasEveryKey() throws Exception {
        var reference=properties("");
        for(String tag:List.of("kn","hi")) {
            var translated=properties("_"+tag);
            assertThat(translated.keySet()).isEqualTo(reference.keySet());
            assertThat(translated.values()).noneMatch(value->value.toString().isBlank());
            var words=new Words(tag);
            assertThat(words.date(Instant.now())).isNotBlank();
            assertThat(words.t("confirmDelivery")).isNotEqualTo(new Words("en").t("confirmDelivery"));
        }
    }
    private Properties properties(String suffix)throws Exception {
        var p=new Properties();
        try(var input=getClass().getResourceAsStream("/desktop/words"+suffix+".properties")){
            p.load(new java.io.InputStreamReader(Objects.requireNonNull(input),java.nio.charset.StandardCharsets.UTF_8));
        }
        return p;
    }
}
