package org.rescue.platform;

import java.time.*;
import java.util.*;
import org.rescue.service.QrCodeService;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PortalController {
    private final AccountService accounts;
    private final RescueService service;
    private final QrCodeService qr;
    public PortalController(AccountService accounts,RescueService service,QrCodeService qr) { this.accounts=accounts;this.service=service;this.qr=qr; }
    @GetMapping("/login") public String login() { return "login"; }
    @GetMapping({"/register","/ngo/register","/volunteer/register"}) public String register() { return "register"; }
    @PostMapping("/register") public String register(@RequestParam String email,@RequestParam String password,@RequestParam String name,
        @RequestParam String role,@RequestParam String phone,@RequestParam String address,@RequestParam(defaultValue="") String credential, RedirectAttributes flash) {
        accounts.register(email,password,name,role,phone,address,credential);
        flash.addFlashAttribute("notice","Account created. Sign in to continue. Donor and NGO accounts require administrator approval.");
        return "redirect:/login";
    }
    @GetMapping({"/dashboard","/admin/dashboard","/ngo/dashboard","/volunteer/dashboard","/verify"}) public String dashboard(@RequestParam(defaultValue="PENDING") String filter, Model model, jakarta.servlet.http.HttpSession session) {
        var a=accounts.current(); model.addAttribute("account",a);
        if (a.is("DONOR")) return "donor-dashboard";
        if (a.is("ADMIN")) {
            if (!List.of("PENDING","VERIFIED","REJECTED").contains(filter)) throw new IllegalArgumentException("Invalid review filter.");
            if (session.getAttribute("reviewNotice") != null) {
                model.addAttribute("notice",session.getAttribute("reviewNotice"));
                session.removeAttribute("reviewNotice");
            }
            var all = accounts.reviewQueue();
            model.addAttribute("reviews",all.stream().filter(row -> row.status().equals(filter)).toList());
            model.addAttribute("counts",all.stream().collect(java.util.stream.Collectors.groupingBy(AccountService.Account::status,java.util.stream.Collectors.counting())));
            model.addAttribute("filter",filter);
        }
        model.addAttribute("rescues",service.visibleRescues(a));
        model.addAttribute("available",service.availableRescues(a)); model.addAttribute("notifications",service.notifications(a));
        model.addAttribute("metrics",service.metrics(a));
        model.addAttribute("incidents",service.incidents(a)); return "dashboard";
    }
    @GetMapping("/donations/manage") public String manage(Model model) {
        var a = accounts.current();
        model.addAttribute("account",a);
        model.addAttribute("donations",service.myDonations(a));
        model.addAttribute("rescues",service.visibleRescues(a));
        return "donor-work";
    }
    @GetMapping("/donations/new") public String newDonation(Model model) { model.addAttribute("account",accounts.current()); return "donation-form"; }
    @GetMapping("/donations/{id}/edit") public String editDonation(@PathVariable long id,Model model) {
        var d=service.editableDonation(id); model.addAttribute("donation",d); model.addAttribute("account",accounts.current());
        model.addAttribute("prepared",LocalDateTime.ofInstant(d.preparedAt(),ZoneId.of("Asia/Kolkata")));
        model.addAttribute("expires",LocalDateTime.ofInstant(d.expiresAt(),ZoneId.of("Asia/Kolkata"))); return "donation-form";
    }
    @PostMapping("/donations/save") public String save(@RequestParam(required=false) Long id,@RequestParam String title,@RequestParam String category,
        @RequestParam int portions,@RequestParam String storage,@RequestParam String allergens,@RequestParam String preparedAt,@RequestParam String expiresAt,
        @RequestParam String address,@RequestParam double temperature,@RequestParam String packaging, @RequestParam(required=false) Double latitude,
        @RequestParam(required=false) Double longitude, RedirectAttributes flash) {
        ZoneId zone=ZoneId.of("Asia/Kolkata");
        service.saveDonation(id,new RescueService.DonationInput(title,category,portions,storage,allergens,
            LocalDateTime.parse(preparedAt).atZone(zone).toInstant(),LocalDateTime.parse(expiresAt).atZone(zone).toInstant(),address,temperature,packaging,latitude,longitude));
        flash.addFlashAttribute("notice","Donation saved."); return "redirect:/dashboard";
    }
    @PostMapping("/donations/{id}/withdraw") public String withdraw(@PathVariable long id) { service.withdraw(id); return "redirect:/dashboard"; }
    @PostMapping(value="/admin/accounts/{id}/review", produces="text/html") public String review(@PathVariable long id,@RequestParam String status,
            @RequestParam(defaultValue="") String reason, RedirectAttributes flash) {
        accounts.review(id,status,reason);
        flash.addFlashAttribute("notice",status.equals("VERIFIED") ? "Account approved." : "Account rejected.");
        return "redirect:/admin/dashboard";
    }
    @PostMapping(value="/admin/accounts/{id}/review", produces="application/json")
    @ResponseBody public Map<String,String> reviewJson(@PathVariable long id,@RequestParam String status,
            @RequestParam(defaultValue="") String reason, jakarta.servlet.http.HttpSession session) {
        accounts.review(id,status,reason);
        session.setAttribute("reviewNotice",status.equals("VERIFIED") ? "Account approved." : "Account rejected.");
        return Map.of("status",status);
    }
    @GetMapping("/rescues/{id}") public String detail(@PathVariable long id,Model model) {
        var a=accounts.current(); var r=service.accessibleRescue(id); String token=service.handoverToken(r,a);
        model.addAttribute("account",a);model.addAttribute("rescue",r);model.addAttribute("donation",service.donation(r.donationId()));
        model.addAttribute("token",token); model.addAttribute("qr",token.isEmpty()?"":qr.generateQrCodeDataUrl(token));
        model.addAttribute("history",service.history(id)); model.addAttribute("handovers",service.handovers(id)); return "rescue-detail";
    }
    @PostMapping("/rescues/{id}/accept") public String accept(@PathVariable long id) { service.accept(id);return "redirect:/rescues/"+id; }
    @PostMapping("/rescues/{id}/handover") public String handover(@PathVariable long id,@RequestParam String stage,@RequestParam String token,
        @RequestParam double temperature,@RequestParam String notes) { service.handover(id,stage,token,temperature,notes);return "redirect:/rescues/"+id; }
    @PostMapping("/rescues/{id}/cancel") public String cancel(@PathVariable long id,@RequestParam String reason) { service.cancel(id,reason);return "redirect:/rescues/"+id; }
    @PostMapping("/rescues/{id}/release") public String release(@PathVariable long id,@RequestParam String reason) { service.release(id,reason);return "redirect:/dashboard"; }
    @PostMapping("/rescues/{id}/incidents") public String incident(@PathVariable long id,@RequestParam String details,RedirectAttributes flash) {
        service.reportIncident(id,details);flash.addFlashAttribute("notice","Incident reported to the administrator and rescue participants.");return "redirect:/rescues/"+id;
    }
    @PostMapping("/admin/incidents/{id}/resolve") public String resolve(@PathVariable long id,@RequestParam String resolution) { service.resolveIncident(id,resolution);return "redirect:/dashboard"; }
    @GetMapping("/api/notifications") @ResponseBody public List<RescueService.Notification> notifications() { return service.notifications(accounts.current()); }
    @GetMapping("/api/notifications/unread-count") @ResponseBody public Map<String,Long> unread() { return Map.of("unreadCount",service.unread(accounts.current())); }
    @PostMapping("/api/notifications/mark-read") @ResponseBody public Map<String,String> readApi() { service.markRead(accounts.current());return Map.of("status","ok"); }
    @PostMapping("/notifications/read") public String read() { service.markRead(accounts.current());return "redirect:/dashboard"; }
    @GetMapping("/reports/rescues.csv") public ResponseEntity<String> export() {
        var rows=service.visibleRescues(accounts.current());
        StringBuilder csv=new StringBuilder("Rescue,Donation,Recipient,Portions,Status,Deadline,Delivered at\r\n");
        for(var r:rows) csv.append(r.id()).append(',').append(cell(r.title())).append(',').append(cell(r.ngoName())).append(',')
            .append(r.portions()).append(',').append(r.status()).append(',').append(r.deadline()).append(',').append(r.deliveredAt()==null?"":r.deliveredAt()).append("\r\n");
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=rescues.csv").contentType(MediaType.parseMediaType("text/csv;charset=UTF-8")).body(csv.toString());
    }
    private String cell(String value) {
        String s=value.replace("\r"," ").replace("\n"," ");
        if(s.stripLeading().matches("^[=+@-].*")) s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
}
