package org.rescue.platform;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@ControllerAdvice
public class PortalErrors {
    @ExceptionHandler({IllegalArgumentException.class,java.time.DateTimeException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String invalid(RuntimeException e,Model model) { model.addAttribute("message",e.getMessage());return "problem"; }
    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String invalidInput(Model model) {
        model.addAttribute("message","Check the required fields and enter values in the indicated format.");
        return "problem";
    }
    @ExceptionHandler(ReviewConflict.class) @ResponseStatus(HttpStatus.CONFLICT)
    public String conflict(ReviewConflict e, Model model) { model.addAttribute("message",e.getMessage()); return "problem"; }
    @ExceptionHandler(DuplicateKeyException.class) @ResponseStatus(HttpStatus.CONFLICT)
    public String duplicate(Model model) { model.addAttribute("message","This record already exists. If you are registering, use another email or sign in.");return "problem"; }
    @ExceptionHandler(AccessDeniedException.class) @ResponseStatus(HttpStatus.FORBIDDEN)
    public String denied(AccessDeniedException e,Model model) { model.addAttribute("message",e.getMessage());return "problem"; }
}
