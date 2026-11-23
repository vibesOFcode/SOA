package ma.mobility.integration.carsharing;

import ma.mobility.integration.canonical.ErrorCodes;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice
public class CarsharingExceptionHandler {

    @ExceptionHandler(CarsharingService.NotAvailableException.class)
    public ProblemDetail notAvailable(CarsharingService.NotAvailableException exception) {
        return problem(HttpStatus.CONFLICT, ErrorCodes.NOT_AVAILABLE, exception.getMessage());
    }

    @ExceptionHandler(CarsharingService.IdempotencyConflictException.class)
    public ProblemDetail idempotencyConflict(CarsharingService.IdempotencyConflictException exception) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCodes.IDEMPOTENCY_CONFLICT, exception.getMessage());
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class,
            HttpMediaTypeNotSupportedException.class
    })
    public ProblemDetail invalidRequest(Exception exception) {
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.INVALID_REQUEST, exception.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(code);
        problem.setProperty("code", code);
        return problem;
    }
}
