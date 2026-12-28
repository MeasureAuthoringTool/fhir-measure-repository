package gov.hhs.cms.fmr.fhir.starter;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.ObjectMapper;

public final class FmrErrorResponses {
  private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
  private final FmrServiceProperties properties;
  private final ObjectMapper objectMapper;

  public FmrErrorResponses(FmrServiceProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public ResponseEntity<Object> response(HttpServletRequest request, HttpStatusCode status) {
    String requestUri =
        request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String originalUri
            ? originalUri
            : request.getRequestURI();
    String path = requestUri.substring(request.getContextPath().length());
    HttpStatus knownStatus = HttpStatus.resolve(status.value());
    String title = knownStatus == null ? "Request failed" : knownStatus.getReasonPhrase();
    String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
    if (path.equals(properties.fhirBasePath())
        || path.startsWith(properties.fhirBasePath() + "/")) {
      return ResponseEntity.status(status)
          .contentType(FHIR_JSON)
          .body(
              Map.of(
                  "resourceType",
                  "OperationOutcome",
                  "issue",
                  List.of(
                      Map.of(
                          "severity",
                          "error",
                          "code",
                          issueCode(status.value()),
                          "diagnostics",
                          title),
                      Map.of(
                          "severity",
                          "information",
                          "code",
                          "informational",
                          "diagnostics",
                          "correlationId=" + correlationId))));
    }
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, title);
    problem.setTitle(title);
    problem.setInstance(URI.create(requestUri));
    if (correlationId != null) {
      problem.setProperty("correlationId", correlationId);
    }
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  public void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status)
      throws IOException {
    ResponseEntity<Object> entity = response(request, status);
    response.setStatus(status.value());
    response.setContentType(entity.getHeaders().getContentType().toString());
    objectMapper.writeValue(response.getOutputStream(), entity.getBody());
  }

  private String issueCode(int status) {
    return switch (status) {
      case 401 -> "login";
      case 403 -> "forbidden";
      case 404 -> "not-found";
      case 405 -> "not-supported";
      case 409 -> "conflict";
      case 422 -> "processing";
      case 429 -> "throttled";
      default -> status >= 500 ? "exception" : "invalid";
    };
  }
}
