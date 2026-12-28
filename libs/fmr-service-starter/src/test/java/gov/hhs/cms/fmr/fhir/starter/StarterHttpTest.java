package gov.hhs.cms.fmr.fhir.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    classes = StarterHttpTest.TestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("local")
@ExtendWith(OutputCaptureExtension.class)
class StarterHttpTest {
  private static final String LOCAL_SECRET = newSecret();

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Value("${local.server.port}")
  int port;

  @Autowired ConfigurableApplicationContext context;

  @DynamicPropertySource
  static void localKey(DynamicPropertyRegistry registry) {
    registry.add("fmr.service.local-jwt-secret", () -> LOCAL_SECRET);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/principal", "/fhir/Patient"})
  void returnsTheCorrectErrorFormatForMissingPrincipalTokens(String path) throws Exception {
    // given
    String correlationId = "local-stack-123";

    // when
    var response =
        mvc.perform(get(path).header(CorrelationIdFilter.HEADER, correlationId))
            .andReturn()
            .getResponse();
    JsonNode body = mapper.readTree(response.getContentAsString());

    // then
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(correlationId);
    if (path.startsWith("/fhir")) {
      assertThat(response.getContentType()).isEqualTo("application/fhir+json");
      assertThat(body.path("resourceType").asText()).isEqualTo("OperationOutcome");
      assertThat(body.at("/issue/0/code").asText()).isEqualTo("login");
    } else {
      assertThat(response.getContentType()).isEqualTo("application/problem+json");
      assertThat(body.path("status").asInt()).isEqualTo(401);
      assertThat(body.path("correlationId").asText()).isEqualTo(correlationId);
    }
  }

  @Test
  void authenticatesLocallySignedPrincipalTokens() throws Exception {
    // given
    String token = token(validClaims().build(), LOCAL_SECRET);

    // when
    var response =
        mvc.perform(get("/api/principal").header("Authorization", "Bearer " + token))
            .andReturn()
            .getResponse();

    // then
    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(mapper.readTree(response.getContentAsString()).path("subject").asText())
        .isEqualTo("synthetic-developer");
  }

  @Test
  void rejectsExpiredWrongIssuerWrongAudienceUnsignedAndIncompleteTokens() throws Exception {
    // given
    var claims =
        java.util.List.of(
            validClaims().expirationTime(Date.from(Instant.now().minusSeconds(120))).build(),
            validClaims().notBeforeTime(Date.from(Instant.now().plusSeconds(120))).build(),
            validClaims().issuer("another-issuer").build(),
            validClaims().audience("another-service").build(),
            validClaims().expirationTime(null).build(),
            validClaims().subject(null).build());

    // when
    for (JWTClaimsSet claim : claims) {
      var response =
          mvc.perform(
                  get("/api/principal")
                      .header("Authorization", "Bearer " + token(claim, LOCAL_SECRET)))
              .andReturn()
              .getResponse();

      // then
      assertThat(response.getStatus()).isEqualTo(401);
      assertThat(mapper.readTree(response.getContentAsString()).path("status").asInt())
          .isEqualTo(401);
    }
    var wrongSignature =
        mvc.perform(
                get("/api/principal")
                    .header("Authorization", "Bearer " + token(validClaims().build(), newSecret())))
            .andReturn()
            .getResponse();
    var malformed =
        mvc.perform(get("/fhir/Patient").header("Authorization", "Bearer not-a-jwt"))
            .andReturn()
            .getResponse();
    var unsigned =
        mvc.perform(
                get("/api/principal")
                    .header(
                        "Authorization",
                        "Bearer " + new PlainJWT(validClaims().build()).serialize()))
            .andReturn()
            .getResponse();
    assertThat(wrongSignature.getStatus()).isEqualTo(401);
    assertThat(unsigned.getStatus()).isEqualTo(401);
    assertThat(malformed.getStatus()).isEqualTo(401);
    assertThat(mapper.readTree(malformed.getContentAsString()).path("resourceType").asText())
        .isEqualTo("OperationOutcome");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/forbidden", "/fhir/forbidden"})
  void rendersAuthorizationFailuresWithoutLeakingDetails(String path) throws Exception {
    // given
    var request = get(path).with(jwt());

    // when
    var response = mvc.perform(request).andReturn().getResponse();

    // then
    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentType())
        .isEqualTo(path.startsWith("/fhir") ? "application/fhir+json" : "application/problem+json");
    assertThat(response.getContentAsString()).doesNotContain("ROLE_ADMIN", "AccessDeniedException");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/failure", "/fhir/failure"})
  void rendersAndLogsUnexpectedFailuresWithTheRequestCorrelationId(
      String path, CapturedOutput output) throws Exception {
    // given
    String correlationId = "failure-" + path.substring(1).replace('/', '-');
    var request = get(path).with(jwt()).header(CorrelationIdFilter.HEADER, correlationId);

    // when
    var response = mvc.perform(request).andReturn().getResponse();
    String log =
        output
            .getOut()
            .lines()
            .filter(line -> line.contains("Request failed with status 500"))
            .findFirst()
            .orElseThrow();

    // then
    assertThat(response.getStatus()).isEqualTo(500);
    assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(correlationId);
    assertThat(mapper.readTree(log).path("correlationId").asText()).isEqualTo(correlationId);
    assertThat(response.getContentAsString()).doesNotContain("private implementation detail");
    if (path.startsWith("/fhir")) {
      assertThat(response.getContentType()).isEqualTo("application/fhir+json");
      assertThat(mapper.readTree(response.getContentAsString()).path("resourceType").asText())
          .isEqualTo("OperationOutcome");
      assertThat(mapper.readTree(response.getContentAsString()).at("/issue/0/code").asText())
          .isEqualTo("exception");
    } else {
      assertThat(response.getContentType()).isEqualTo("application/problem+json");
      assertThat(mapper.readTree(response.getContentAsString()).path("status").asInt())
          .isEqualTo(500);
      assertThat(mapper.readTree(response.getContentAsString()).path("correlationId").asText())
          .isEqualTo(correlationId);
    }
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  @Test
  void preservesFrameworkStatusHeadersAndUsesFhirErrorsForMalformedRequests() throws Exception {
    // given
    var wrongMethod = post("/fhir/required").with(jwt());
    var malformedBody =
        post("/fhir/body").with(jwt()).contentType("application/fhir+json").content("{");

    // when
    var methodResponse = mvc.perform(wrongMethod).andReturn().getResponse();
    var bodyResponse = mvc.perform(malformedBody).andReturn().getResponse();
    var parameterResponse =
        mvc.perform(get("/fhir/required").with(jwt())).andReturn().getResponse();
    var missingResponse = mvc.perform(get("/fhir/missing").with(jwt())).andReturn().getResponse();
    var conflictResponse = mvc.perform(get("/fhir/conflict").with(jwt())).andReturn().getResponse();

    // then
    assertThat(methodResponse.getStatus()).isEqualTo(405);
    assertThat(methodResponse.getHeader("Allow")).contains("GET");
    assertThat(bodyResponse.getStatus()).isEqualTo(400);
    assertThat(parameterResponse.getStatus()).isEqualTo(400);
    assertThat(missingResponse.getStatus()).isEqualTo(404);
    assertThat(conflictResponse.getStatus()).isEqualTo(409);
    for (var response :
        java.util.List.of(
            methodResponse, bodyResponse, parameterResponse, missingResponse, conflictResponse)) {
      assertThat(response.getContentType()).isEqualTo("application/fhir+json");
      assertThat(mapper.readTree(response.getContentAsString()).path("resourceType").asText())
          .isEqualTo("OperationOutcome");
    }
  }

  @Test
  void preservesSpringClientErrorDetailsAndIncludesValidationFieldErrors() throws Exception {
    // given
    var clientErrorRequest = get("/api/client-error").with(jwt());
    var validationRequest =
        post("/api/validated")
            .with(jwt())
            .contentType("application/json")
            .content("{\"name\":\"\"}");

    // when
    var clientError = mvc.perform(clientErrorRequest).andReturn().getResponse();
    var validationError = mvc.perform(validationRequest).andReturn().getResponse();
    JsonNode validationBody = mapper.readTree(validationError.getContentAsString());

    // then
    assertThat(clientError.getStatus()).isEqualTo(400);
    assertThat(mapper.readTree(clientError.getContentAsString()).path("detail").asString())
        .isEqualTo("Please correct the supplied value");
    assertThat(validationError.getStatus()).isEqualTo(400);
    assertThat(validationBody.path("errors").get(0).path("field").asString()).isEqualTo("name");
    assertThat(validationBody.path("errors").get(0).path("message").asString()).isNotBlank();
  }

  @Test
  void mapsAnnotatedAndDownstreamFailuresToDistinctGenericResponses() throws Exception {
    // given
    var annotatedClientError = get("/api/annotated-client-error").with(jwt());
    var annotatedServerError = get("/api/annotated-server-error").with(jwt());
    var downstreamTimeout = get("/api/downstream-timeout").with(jwt());
    var downstreamUnavailable = get("/api/downstream-unavailable").with(jwt());
    var downstreamServerError = get("/api/downstream-server-error").with(jwt());

    // when
    var clientResponse = mvc.perform(annotatedClientError).andReturn().getResponse();
    var serverResponse = mvc.perform(annotatedServerError).andReturn().getResponse();
    var timeoutResponse = mvc.perform(downstreamTimeout).andReturn().getResponse();
    var unavailableResponse = mvc.perform(downstreamUnavailable).andReturn().getResponse();
    var badGatewayResponse = mvc.perform(downstreamServerError).andReturn().getResponse();

    // then
    assertThat(clientResponse.getStatus()).isEqualTo(400);
    assertThat(mapper.readTree(clientResponse.getContentAsString()).path("detail").asString())
        .isEqualTo("Invalid request from client");
    assertThat(serverResponse.getStatus()).isEqualTo(500);
    assertThat(mapper.readTree(serverResponse.getContentAsString()).path("detail").asString())
        .isEqualTo("Internal Server Error");
    assertThat(mapper.readTree(serverResponse.getContentAsString()).path("detail").asString())
        .doesNotContain("private server detail");
    assertThat(timeoutResponse.getStatus()).isEqualTo(504);
    assertThat(mapper.readTree(timeoutResponse.getContentAsString()).path("detail").asString())
        .isEqualTo("Gateway Timeout");
    assertThat(unavailableResponse.getStatus()).isEqualTo(503);
    assertThat(mapper.readTree(unavailableResponse.getContentAsString()).path("detail").asString())
        .isEqualTo("Service Unavailable");
    assertThat(badGatewayResponse.getStatus()).isEqualTo(502);
    assertThat(mapper.readTree(badGatewayResponse.getContentAsString()).path("detail").asString())
        .isEqualTo("Bad Gateway");
    for (var response :
        java.util.List.of(
            serverResponse, timeoutResponse, unavailableResponse, badGatewayResponse)) {
      assertThat(response.getContentAsString())
          .doesNotContain("private server detail", "private downstream detail");
    }
  }

  @Test
  void preservesTheOriginalFhirPathDuringContainerErrorDispatch() throws Exception {
    // given
    var request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/fhir/container-error"))
            .header("Authorization", "Bearer " + token(validClaims().build(), LOCAL_SECRET))
            .header(CorrelationIdFilter.HEADER, "container-error-123")
            .build();

    // when
    HttpResponse<String> response;
    try (var client = HttpClient.newHttpClient()) {
      response = client.send(request, HttpResponse.BodyHandlers.ofString());
    }
    JsonNode body = mapper.readTree(response.body());

    // then
    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.headers().firstValue(CorrelationIdFilter.HEADER))
        .contains("container-error-123");
    assertThat(body.path("resourceType").asText()).isEqualTo("OperationOutcome");
    assertThat(body.at("/issue/0/diagnostics").asText()).isEqualTo("Bad Request");
  }

  @Test
  void exposesHealthAndReadinessWithoutAuthenticationAndTracksReadinessState() throws Exception {
    // given
    AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);

    // when
    var unavailable = mvc.perform(get("/actuator/health/readiness")).andReturn().getResponse();
    AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
    var available = mvc.perform(get("/actuator/health/readiness")).andReturn().getResponse();
    var live = mvc.perform(get("/actuator/health/liveness")).andReturn().getResponse();
    var health = mvc.perform(get("/actuator/health")).andReturn().getResponse();

    // then
    assertThat(unavailable.getStatus()).isEqualTo(503);
    assertThat(mapper.readTree(unavailable.getContentAsString()).path("status").asText())
        .isEqualTo("OUT_OF_SERVICE");
    assertThat(available.getStatus()).isEqualTo(200);
    assertThat(live.getStatus()).isEqualTo(200);
    assertThat(health.getStatus()).isEqualTo(200);
    for (var response : java.util.List.of(available, live, health)) {
      assertThat(mapper.readTree(response.getContentAsString()).path("status").asText())
          .isEqualTo("UP");
      assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isNotBlank();
    }
    assertThat(health.getContentAsString()).doesNotContain("components", "details");
  }

  @Test
  void propagatesIncomingCorrelationThroughAutoConfiguredHttpClientsWithoutServiceWiring()
      throws Exception {
    // given
    String correlationId = "incoming-to-downstream-123";
    var receivedIds = new CopyOnWriteArrayList<String>();
    var downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    downstream.createContext(
        "/echo",
        exchange -> {
          try (exchange) {
            receivedIds.add(exchange.getRequestHeaders().getFirst(CorrelationIdFilter.HEADER));
            byte[] body = "downstream-ok".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          }
        });
    downstream.start();
    String destination = "http://127.0.0.1:" + downstream.getAddress().getPort() + "/echo";

    try {
      // when
      var response =
          mvc.perform(
                  get("/api/downstream")
                      .with(jwt())
                      .param("destination", destination)
                      .header(CorrelationIdFilter.HEADER, correlationId))
              .andReturn()
              .getResponse();

      // then
      assertThat(response.getStatus()).isEqualTo(200);
      assertThat(mapper.readTree(response.getContentAsString()).path("restClient").asString())
          .isEqualTo("downstream-ok");
      assertThat(receivedIds).containsExactly(correlationId);
      assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(correlationId);
      assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    } finally {
      downstream.stop(0);
    }
  }

  @Test
  void writesStructuredLogsWithTheRequestCorrelationId(CapturedOutput output) throws Exception {
    // given
    String correlationId = "structured-log-123";

    // when
    var response =
        mvc.perform(
                get("/api/principal").with(jwt()).header(CorrelationIdFilter.HEADER, correlationId))
            .andReturn()
            .getResponse();
    String log =
        output
            .getOut()
            .lines()
            .filter(line -> line.contains("Synthetic correlated request"))
            .findFirst()
            .orElseThrow();

    // then
    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(mapper.readTree(log).path("correlationId").asText()).isEqualTo(correlationId);
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  @Test
  void propagatesCorrelationThroughMvcAsyncWork() throws Exception {
    // given
    String correlationId = "async-request-123";

    // when
    MvcResult pending =
        mvc.perform(get("/api/async").with(jwt()).header(CorrelationIdFilter.HEADER, correlationId))
            .andReturn();
    var response =
        mvc.perform(MockMvcRequestBuilders.asyncDispatch(pending)).andReturn().getResponse();

    // then
    assertThat(response.getContentAsString()).isEqualTo(correlationId);
    assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(correlationId);
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  private static String newSecret() {
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    return Base64.getEncoder().encodeToString(key);
  }

  private JWTClaimsSet.Builder validClaims() {
    return new JWTClaimsSet.Builder()
        .subject("synthetic-developer")
        .issuer("fmr-local")
        .audience("fmr-services")
        .issueTime(new Date())
        .expirationTime(Date.from(Instant.now().plusSeconds(300)));
  }

  private String token(JWTClaimsSet claims, String secret) throws JOSEException {
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
    jwt.sign(new MACSigner(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    return jwt.serialize();
  }

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @EnableMethodSecurity
  @Import(TestController.class)
  static class TestApplication {}

  @RestController
  static class TestController {
    @Autowired RestClient.Builder restClientBuilder;

    @GetMapping("/api/downstream")
    Map<String, String> downstream(@RequestParam("destination") URI destination) {
      String clientBody =
          restClientBuilder.build().get().uri(destination).retrieve().body(String.class);
      return Map.of("restClient", clientBody);
    }

    @GetMapping("/api/principal")
    Map<String, String> principal(@AuthenticationPrincipal Jwt principal) {
      LoggerFactory.getLogger(TestController.class).info("Synthetic correlated request");
      return Map.of("subject", principal.getSubject());
    }

    @GetMapping("/api/client-error")
    void clientError() {
      throw new ErrorResponseException(
          HttpStatus.BAD_REQUEST,
          ProblemDetail.forStatusAndDetail(
              HttpStatus.BAD_REQUEST, "Please correct the supplied value"),
          null);
    }

    @PostMapping("/api/validated")
    String validated(@Valid @RequestBody ValidatedRequest request) {
      return request.name();
    }

    @GetMapping("/api/annotated-client-error")
    void annotatedClientError() {
      throw new AnnotatedClientException();
    }

    @GetMapping("/api/annotated-server-error")
    void annotatedServerError() {
      throw new AnnotatedServerException();
    }

    @GetMapping("/api/downstream-timeout")
    void downstreamTimeout() {
      throw new ResourceAccessException(
          "Downstream request failed", new SocketTimeoutException("private downstream detail"));
    }

    @GetMapping("/api/downstream-unavailable")
    void downstreamUnavailable() {
      throw new ResourceAccessException(
          "Downstream request failed", new ConnectException("private downstream detail"));
    }

    @GetMapping("/api/downstream-server-error")
    void downstreamServerError() {
      throw new HttpServerErrorException(
          HttpStatus.INTERNAL_SERVER_ERROR, "private downstream detail");
    }

    @GetMapping({"/api/forbidden", "/fhir/forbidden"})
    @PreAuthorize("hasRole('ADMIN')")
    void forbidden() {}

    @GetMapping({"/api/failure", "/fhir/failure"})
    void failure() {
      throw new IllegalStateException("private implementation detail");
    }

    @GetMapping("/fhir/required")
    String required(@RequestParam("value") String value) {
      return value;
    }

    @PostMapping("/fhir/body")
    Map<String, Object> body(@RequestBody Map<String, Object> body) {
      return body;
    }

    record ValidatedRequest(@NotBlank String name) {}

    @ResponseStatus(value = HttpStatus.BAD_REQUEST, reason = "Invalid request from client")
    static class AnnotatedClientException extends RuntimeException {}

    @ResponseStatus(value = HttpStatus.INTERNAL_SERVER_ERROR, reason = "private server detail")
    static class AnnotatedServerException extends RuntimeException {}

    @GetMapping("/fhir/conflict")
    void conflict() {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "private implementation detail");
    }

    @GetMapping("/fhir/container-error")
    void containerError(HttpServletResponse response) throws IOException {
      response.sendError(400, "private implementation detail");
    }

    @GetMapping("/api/async")
    Callable<String> async() {
      return () -> MDC.get(CorrelationIdFilter.MDC_KEY);
    }
  }
}
