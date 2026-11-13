package ma.mobility.integration.bridge.core;

import ma.mobility.integration.canonical.ErrorCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Traduit les erreurs legacy en {@code application/problem+json} canonique.
 * La distinction 409 (métier, ne pas rejouer) / 503 (technique, rejouable)
 * est ce qui permet à la saga et aux circuit breakers de réagir correctement.
 */
@RestControllerAdvice
public class BridgeExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(BridgeExceptionHandler.class);

    @ExceptionHandler(NotAvailableException.class)
    public ProblemDetail notAvailable(NotAvailableException e) {
        return problem(HttpStatus.CONFLICT, ErrorCodes.NOT_AVAILABLE, e.getMessage());
    }

    @ExceptionHandler(OperatorUnavailableException.class)
    public ProblemDetail unavailable(OperatorUnavailableException e) {
        log.warn("Opérateur legacy indisponible : {}", e.getMessage(), e.getCause());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.OPERATOR_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(IdempotencyStore.IdempotencyConflictException.class)
    public ProblemDetail conflict(IdempotencyStore.IdempotencyConflictException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCodes.IDEMPOTENCY_CONFLICT, e.getMessage());
    }

    @ExceptionHandler({IllegalArgumentException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ProblemDetail invalid(Exception e) {
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.INVALID_REQUEST, e.getMessage());
    }

    static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(code);
        pd.setProperty("code", code);
        return pd;
    }
}
