package org.rescue.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import org.rescue.platform.DesktopController.Workspace;
import org.rescue.platform.RescueService.Notification;

final class PortalClient {
    private final URI base;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    PortalClient(URI base) {
        this.base = base;
        http = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER))
                .connectTimeout(Duration.ofSeconds(6)).build();
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
    }

    private <T> T get(String path, Class<T> type) throws IOException, InterruptedException {
        var response = send(request(path).GET().build());
        if (response.statusCode() == 302) throw new Failure("sessionEnded");
        check(response.statusCode());
        return json.readValue(response.body(), type);
    }

    Workspace workspace() throws IOException, InterruptedException {
        return get("/desktop/workspace", Workspace.class);
    }

    List<Notification> alerts() throws IOException, InterruptedException {
        return List.of(get("/api/notifications", Notification[].class));
    }

    void watch(Runnable connected, Runnable changed) throws IOException, InterruptedException {
        var response=http.send(request("/desktop/alerts/stream").header("Accept","text/event-stream").GET().build(),
                HttpResponse.BodyHandlers.ofLines());
        try(var lines=response.body()) {
            if(response.statusCode()==200)lines.forEach(line->{
                if(line.startsWith(":"))connected.run();
                if(line.startsWith("data:"))changed.run();
            });
        }
    }

    String pass(long id) throws IOException, InterruptedException {
        return get("/desktop/rescues/"+id+"/pass", com.fasterxml.jackson.databind.JsonNode.class).path("token").asText();
    }

    void post(String path, Map<String,String> fields) throws IOException, InterruptedException {
        String token = get("/desktop/session", com.fasterxml.jackson.databind.JsonNode.class).path("csrf").asText();
        String body = fields.entrySet().stream().map(e -> encode(e.getKey())+"="+encode(e.getValue()))
                .collect(Collectors.joining("&"));
        var response = send(request(path).header("Content-Type","application/x-www-form-urlencoded")
                .header("X-CSRF-TOKEN",token).POST(HttpRequest.BodyPublishers.ofString(body)).build());
        if (response.statusCode()==302 || response.statusCode()==303) {
            String location=response.headers().firstValue("Location").orElse("");
            URI target=base.resolve(location);
            if ("/login".equals(target.getPath())) {
                if ("error".equals(target.getQuery())) throw new Failure("badLogin");
                if (!path.equals("/register") && !path.equals("/logout")) throw new Failure("sessionEnded");
            }
            return;
        }
        check(response.statusCode());
    }

    private static String encode(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    private static void check(int status) {
        if (status>=200 && status<300) return;
        throw new Failure(switch (status) {
            case 400 -> "invalidRequest";
            case 403 -> "denied";
            case 409 -> "conflict";
            case 429 -> "slowDown";
            default -> "connection";
        });
    }

    static final class Failure extends RuntimeException {
        @java.io.Serial private static final long serialVersionUID = 1L;
        Failure(String key) { super(key); }
    }
}
