package lab.ecommerce.inventory.api;

import lab.ecommerce.inventory.domain.InventoryRuleViolation;
import lab.ecommerce.inventory.service.InventoryFailure;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class InventoryErrors {
    @ExceptionHandler(InventoryRuleViolation.class)
    ResponseEntity<ProblemDetail> invalidInventory(InventoryRuleViolation violation) {
        return problem(HttpStatus.BAD_REQUEST, violation.getMessage());
    }

    @ExceptionHandler(InventoryFailure.class)
    ResponseEntity<ProblemDetail> mapFailure(InventoryFailure failure) {
        return switch (failure.reason()) {
            case NOT_FOUND -> problem(HttpStatus.NOT_FOUND, "Stock not found");
            case ALREADY_INITIALIZED -> problem(HttpStatus.CONFLICT, "Stock already initialized");
            case INSUFFICIENT_STOCK -> problem(HttpStatus.CONFLICT, "Insufficient stock");
            case KEY_CONFLICT -> problem(HttpStatus.CONFLICT, "Key already used for a different deduction");
            case STALE_STOCK -> problem(HttpStatus.CONFLICT, "Stock changed since it was loaded. Refresh and retry.");
            case OVERLOADED -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "1")
                    .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, "Inventory is busy"));
        };
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
