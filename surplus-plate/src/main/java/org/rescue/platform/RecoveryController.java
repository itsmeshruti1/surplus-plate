package org.rescue.platform;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class RecoveryController {
    private final PasswordRecovery recovery;
    RecoveryController(PasswordRecovery recovery) { this.recovery = recovery; }
    @GetMapping("/forgot-password") String forgot() { return "forgot-password"; }
    @PostMapping("/forgot-password") String request(@RequestParam String email, RedirectAttributes flash) {
        email = AccountService.normalize(email);
        if (!AccountService.validEmail(email)) throw new IllegalArgumentException("Enter a valid email address.");
        recovery.request(email);
        flash.addFlashAttribute("notice","If the email exists, a reset link has been sent.");
        return "redirect:/forgot-password";
    }
    @GetMapping("/reset-password") String form(@RequestParam(defaultValue="") String token, Model model) {
        model.addAttribute("token",token);
        return "reset-password";
    }
    @PostMapping("/reset-password") String reset(@RequestParam String token,@RequestParam String password,
            @RequestParam String confirmation, RedirectAttributes flash) {
        recovery.reset(token,password,confirmation);
        flash.addFlashAttribute("notice","Password updated. Sign in with your new password.");
        return "redirect:/login";
    }
}
