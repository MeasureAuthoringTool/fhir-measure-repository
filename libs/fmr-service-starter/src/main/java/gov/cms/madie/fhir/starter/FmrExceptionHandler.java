package gov.cms.madie.fhir.starter;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class FmrExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(FmrExceptionHandler.class);
    private final FmrErrorResponses errors;

    public FmrExceptionHandler(FmrErrorResponses errors) {
        this.errors = errors;
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        logFailure(exception, status);
        ResponseEntity<Object> result = errors.response(((ServletWebRequest) request).getRequest(), status);
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.setContentType(result.getHeaders().getContentType());
        return new ResponseEntity<>(result.getBody(), responseHeaders, status);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> accessDenied(AccessDeniedException exception, HttpServletRequest request) {
        logFailure(exception, HttpStatus.FORBIDDEN);
        return errors.response(request, HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpectedFailure(Exception exception, HttpServletRequest request) {
        logFailure(exception, HttpStatus.INTERNAL_SERVER_ERROR);
        return errors.response(request, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private void logFailure(Exception exception, HttpStatusCode status) {
        if (status.is5xxServerError()) {
            LOG.error("Request failed with status {}", status.value(), exception);
        } else {
            LOG.warn("Request rejected with status {} ({})", status.value(), exception.getClass().getSimpleName());
        }
    }
}
