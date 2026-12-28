package gov.hhs.cms.fmr.fhir.starter;

import jakarta.servlet.http.HttpServletRequest;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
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
      Exception exception,
      Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    logFailure(exception, status);
    ResponseEntity<Object> result =
        errors.response(((ServletWebRequest) request).getRequest(), status);
    ProblemDetail springProblem = body instanceof ProblemDetail problem ? problem : null;
    if (springProblem == null && exception instanceof ErrorResponse errorResponse) {
      springProblem = errorResponse.getBody();
    }
    if (status.is4xxClientError()
        && springProblem != null
        && result.getBody() instanceof ProblemDetail problem) {
      problem.setDetail(springProblem.getDetail());
      if (exception instanceof BindException bindingException) {
        var fieldErrors =
            bindingException.getFieldErrors().stream()
                .map(
                    error ->
                        Map.of(
                            "field",
                            error.getField(),
                            "message",
                            error.getDefaultMessage() == null
                                ? "Invalid value"
                                : error.getDefaultMessage()))
                .toList();
        if (!fieldErrors.isEmpty()) {
          problem.setProperty("errors", fieldErrors);
        }
      }
    }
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
    HttpStatusCode status = failureStatus(exception);
    logFailure(exception, status);
    ResponseEntity<Object> response = errors.response(request, status);
    ResponseStatus responseStatus =
        AnnotatedElementUtils.findMergedAnnotation(exception.getClass(), ResponseStatus.class);
    if (status.is4xxClientError()
        && responseStatus != null
        && !responseStatus.reason().isBlank()
        && response.getBody() instanceof ProblemDetail problem) {
      problem.setDetail(responseStatus.reason());
    }
    return response;
  }

  private HttpStatusCode failureStatus(Exception exception) {
    if (exception instanceof ResourceAccessException resourceAccessException) {
      return HttpStatusCode.valueOf(causedByTimeout(resourceAccessException) ? 504 : 503);
    }
    if (exception instanceof RestClientResponseException responseException
        && responseException.getStatusCode().is5xxServerError()) {
      return HttpStatus.BAD_GATEWAY;
    }
    ResponseStatus responseStatus =
        AnnotatedElementUtils.findMergedAnnotation(exception.getClass(), ResponseStatus.class);
    if (responseStatus != null) {
      return responseStatus.code();
    }
    return HttpStatus.INTERNAL_SERVER_ERROR;
  }

  private boolean causedByTimeout(Throwable exception) {
    Throwable cause = exception;
    while (cause != null) {
      if (cause instanceof SocketTimeoutException
          || cause instanceof HttpTimeoutException
          || cause instanceof TimeoutException) {
        return true;
      }
      Throwable next = cause.getCause();
      if (next == cause) {
        break;
      }
      cause = next;
    }
    return false;
  }

  private void logFailure(Exception exception, HttpStatusCode status) {
    if (status.is5xxServerError()) {
      LOG.error("Request failed with status {}", status.value(), exception);
    } else {
      LOG.warn(
          "Request rejected with status {} ({})",
          status.value(),
          exception.getClass().getSimpleName());
    }
  }
}
