package org.rescue;

import java.security.Principal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.rescue.platform.AccountService;
import org.rescue.platform.RescueService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PageController {
    public record Card(Listing listing, long secondsLeft, int percentLeft, String expiryStatus, String formattedExpiry,
        String timeRemainingText, boolean expired, boolean fullyClaimed) {}
    private final RescueService service;
    private final AccountService accounts;
    public PageController(RescueService service, AccountService accounts) { this.service=service; this.accounts=accounts; }
    @GetMapping("/")
    public String home(@RequestParam(required=false) String category, Principal principal, Model model) {
        Instant now=Instant.now();
        var listings=service.publicDonations().stream().map(RescueService.Donation::listing).toList();
        var formatter=DateTimeFormatter.ofPattern("d MMM, h:mm a",Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));
        model.addAttribute("cards",listings.stream().map(l -> {
            long seconds=Math.max(0,Duration.between(now,l.expiresAt()).getSeconds());
            long total=Math.max(1,Duration.between(l.listedAt(),l.expiresAt()).getSeconds());
            boolean expired=seconds==0;
            return new Card(l,seconds,(int)Math.min(100,seconds*100/total),expired?"expired":seconds<7200?"critical":"normal",
                formatter.format(l.expiresAt()),expired?"Expired":"Expires in "+(seconds/3600)+" h "+((seconds%3600)/60)+" min",expired,l.availablePortions()==0);
        }).toList());
        model.addAttribute("categories",listings.stream().map(Listing::category).distinct().sorted().toList());
        model.addAttribute("active",category==null?"":category);
        model.addAttribute("requestKey",UUID.randomUUID().toString());
        model.addAttribute("portionsRescued",service.deliveredPortions());
        model.addAttribute("totalVolunteers",service.volunteers());
        if(principal!=null) {
            var user=accounts.current(); model.addAttribute("account",user);
            model.addAttribute("notifications",service.notifications(user)); model.addAttribute("unreadCount",service.unread(user));
        } else { model.addAttribute("notifications",List.of()); model.addAttribute("unreadCount",0); }
        return "index";
    }
    @PostMapping("/claim/{id}")
    public String claim(@PathVariable long id,@RequestParam int quantity,@RequestParam String requestKey,RedirectAttributes flash) {
        long rescue=service.reserve(id,quantity,requestKey);
        flash.addFlashAttribute("notice","Reservation confirmed. Your NGO address is the delivery destination.");
        return "redirect:/rescues/"+rescue;
    }
}
