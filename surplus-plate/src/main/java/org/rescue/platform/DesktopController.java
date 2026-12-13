package org.rescue.platform;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.rescue.platform.AccountService.Account;
import org.rescue.platform.RescueService.Donation;
import org.rescue.platform.RescueService.Rescue;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/desktop")
public class DesktopController {
    public record Workspace(Account account, List<Donation> food, List<Rescue> jobs, List<Rescue> mine, List<Account> reviews) {}
    private final AccountService accounts;
    private final RescueService service;

    private final LiveAlerts live;

    public DesktopController(AccountService accounts, RescueService service, LiveAlerts live) {
        this.live = live;
        this.accounts = accounts;
        this.service = service;
    }

    @GetMapping("/session")
    public Map<String,String> session(CsrfToken csrf) {
        return Map.of("csrf", csrf.getToken());
    }

    @GetMapping(value="/alerts/stream",produces="text/event-stream")
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream() throws java.io.IOException {
        return live.subscribe(accounts.current());
    }

    @GetMapping("/workspace")
    public Workspace workspace() {
        Account a = accounts.current();
        var food = service.publicDonations().stream()
                .filter(d -> d.availablePortions() > 0 && d.expiresAt().isAfter(Instant.now())).toList();
        var reviews = a.is("ADMIN") ? accounts.reviewQueue().stream().filter(row -> row.status().equals("PENDING")).toList() : List.<Account>of();
        return new Workspace(a, food, service.availableRescues(a), service.visibleRescues(a), reviews);
    }

    @GetMapping("/rescues/{id}/pass")
    public Map<String,String> pass(@PathVariable long id) {
        var a = accounts.current();
        var r = service.accessibleRescue(id);
        String pass = a.is("DONOR") ? service.collectionPass(id) : service.handoverToken(r,a);
        if (pass.isEmpty()) throw new IllegalArgumentException("No pass is available.");
        return Map.of("token", pass);
    }
}
