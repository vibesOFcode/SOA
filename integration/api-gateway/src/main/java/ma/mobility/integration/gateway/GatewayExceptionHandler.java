package ma.mobility.integration.gateway;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

@RestControllerAdvice
public class GatewayExceptionHandler {
    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail orchestratorUnavailable(ResourceAccessException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_GATEWAY, "The saga orchestrator is unavailable");
        problem.setTitle("ORCHESTRATOR_UNAVAILABLE");
        problem.setProperty("code", "ORCHESTRATOR_UNAVAILABLE");
        return problem;
    }
}
