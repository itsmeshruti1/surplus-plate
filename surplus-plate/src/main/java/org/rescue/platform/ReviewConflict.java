package org.rescue.platform;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
final class ReviewConflict extends RuntimeException {
    @java.io.Serial private static final long serialVersionUID = 1L;
    ReviewConflict() { super("This account has already been reviewed."); }
}
