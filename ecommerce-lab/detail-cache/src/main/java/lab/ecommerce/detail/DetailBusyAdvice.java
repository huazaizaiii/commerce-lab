package lab.ecommerce.detail;

import lab.ecommerce.detail.port.DetailBusy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class DetailBusyAdvice {
    @ExceptionHandler(DetailBusy.class)
    ResponseEntity<ProblemDetail> busy(DetailBusy failure) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "1")
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, failure.getMessage()));
    }
}
