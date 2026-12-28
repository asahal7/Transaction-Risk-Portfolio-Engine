package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.model.TransactionResult;
import com.abdimaalik.portfolio.service.PortfolioService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;

@RestController
@RequestMapping("/api/transactions")
class TransactionController {

    private static final Logger log = LoggerFactory.getLogger(TransactionController.class);

    private final PortfolioService portfolio;

    TransactionController(PortfolioService portfolio) {
        this.portfolio = portfolio;
    }

    record TransactionRequest(
            @NotNull Transaction.Type type,
            @ValidAssetName String assetName,
            @ValidMoney @Positive BigDecimal amount) {
    }

    record TransactionResponse(
            long id, String idempotencyKey, AuditEntry.EventType type, String assetName, BigDecimal amount,
            BigDecimal valueBefore, BigDecimal valueAfter, long assetVersion, Instant createdAt) {

        static TransactionResponse of(AuditEntry entry) {
            return new TransactionResponse(entry.id(), entry.idempotencyKey(), entry.eventType(), entry.assetName(),
                    entry.amount(), entry.valueBefore(), entry.valueAfter(), entry.assetVersion(), entry.createdAt());
        }
    }

    /** A retry with the same key and request gets the original status and body, marked with a header. */
    @PostMapping
    ResponseEntity<Object> submit(
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "[\\x21-\\x7E]{1," + Transaction.MAX_KEY_LENGTH + "}",
                    message = "must be 1 to " + Transaction.MAX_KEY_LENGTH + " printable ASCII characters without spaces")
            String idempotencyKey,
            @Valid @RequestBody TransactionRequest request) {

        TransactionResult result = portfolio.applyTransaction(
                new Transaction(idempotencyKey, request.type(), request.assetName(), request.amount()));
        AuditEntry entry = result.entry();
        log.info("Transaction {} (replayed: {}): {} {}, audit entry {}, reasons {}", entry.status(),
                result.replayed(), entry.eventType(), entry.assetName(), entry.id(),
                entry.reasons().stream().map(RejectionReason::code).toList());

        ResponseEntity.BodyBuilder response;
        Object body;
        if (entry.status() == AuditEntry.Status.APPLIED) {
            response = ResponseEntity.status(HttpStatus.CREATED);
            body = TransactionResponse.of(entry);
        } else {
            RejectionReason reason = entry.reasons().getFirst();
            ProblemDetail problem = Problems.create(statusOf(reason.code()), reason.code().name(), reason.message());
            problem.setProperty("auditEntryId", entry.id());
            response = ResponseEntity.status(problem.getStatus());
            body = problem;
        }
        if (result.replayed()) {
            response.header("Idempotency-Replayed", "true");
        }
        return response.body(body);
    }

    private static HttpStatus statusOf(RejectionReason.Code code) {
        return switch (code) {
            case INVALID_AMOUNT, NEGATIVE_OR_ZERO_AMOUNT -> HttpStatus.BAD_REQUEST;
            case IDEMPOTENCY_KEY_CONFLICT -> HttpStatus.CONFLICT;
            default -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
    }
}
