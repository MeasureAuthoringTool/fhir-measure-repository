package gov.hhs.cms.fmr.fhir.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tools.jackson.databind.json.JsonMapper;

class StarterConfigurationTest {
  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  FmrServiceAutoConfiguration.class, SecurityAutoConfiguration.class,
                  ServletWebSecurityAutoConfiguration.class, JacksonAutoConfiguration.class));

  @Test
  void rejectsTokensWhenNoVerifierIsConfigured() {
    // given
    var configuration = new FmrServiceAutoConfiguration();
    var properties = new FmrServiceProperties(null, null);

    // when
    JwtDecoder decoder =
        configuration.fmrJwtDecoder(properties, new FmrServiceAutoConfiguration.LocalKeyGuard());

    // then
    assertThatThrownBy(() -> decoder.decode("untrusted"))
        .isInstanceOf(BadJwtException.class)
        .hasMessageContaining("not configured");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "prod", "test"})
  void acceptsTheSameDevelopmentSignedTokenLocallyButRejectsItOutsideLocal(String nonLocalProfile)
      throws Exception {
    // given
    String developmentKey = "synthetic-development-key-for-profile-tests";
    var claims =
        new JWTClaimsSet.Builder()
            .subject("synthetic-developer")
            .issuer("fmr-local")
            .audience("fmr-services")
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    var signedToken = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
    signedToken.sign(new MACSigner(developmentKey.getBytes(StandardCharsets.UTF_8)));
    String token = signedToken.serialize();

    runner
        .withPropertyValues(
            "spring.profiles.active=local", "fmr.service.local-jwt-secret=" + developmentKey)
        .run(
            context -> {
              // when
              var principal = context.getBean(JwtDecoder.class).decode(token);

              // then
              assertThat(principal.getSubject()).isEqualTo("synthetic-developer");
            });

    runner
        .withPropertyValues("spring.profiles.active=" + nonLocalProfile)
        .run(
            context -> {
              // when
              var verifier = context.getBean(JwtDecoder.class);

              // then
              assertThatThrownBy(() -> verifier.decode(token))
                  .isInstanceOf(BadJwtException.class)
                  .hasMessageContaining("not configured");
            });
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "prod", "local,prod"})
  void refusesDevelopmentKeysOutsideAnExclusivelyLocalProfile(String profiles) {
    // given
    var configured =
        runner.withPropertyValues(
            "spring.profiles.active=" + profiles,
            "fmr.service.local-jwt-secret=synthetic-test-key-not-a-real-secret");

    // when
    configured.run(
        context -> {
          // then
          assertThat(context).hasFailed();
          assertThat(context.getStartupFailure())
              .hasRootCauseMessage(
                  "fmr.service.local-jwt-secret requires local as the only active profile");
        });
  }

  @Test
  void refusesShortLocalDevelopmentKeys() {
    // given
    var configured =
        runner.withPropertyValues(
            "spring.profiles.active=local", "fmr.service.local-jwt-secret=short");

    // when
    configured.run(
        context -> {
          // then
          assertThat(context).hasFailed();
          assertThat(context.getStartupFailure())
              .hasRootCauseMessage(
                  "fmr.service.local-jwt-secret must contain at least 32 UTF-8 bytes");
        });
  }

  @Test
  void allowsAServicesVerifierToReplaceTheStub() {
    // given
    var configured = runner.withUserConfiguration(CustomVerifier.class);

    // when
    configured.run(
        context -> {
          // then
          assertThat(context).hasNotFailed().hasSingleBean(JwtDecoder.class);
          assertThat(context.getBean(JwtDecoder.class))
              .isSameAs(context.getBean("serviceVerifier"));
        });
  }

  @Test
  void doesNotAllowACustomVerifierToBypassTheLocalKeyGuard() {
    // given
    var configured =
        runner
            .withUserConfiguration(CustomVerifier.class)
            .withPropertyValues(
                "fmr.service.local-jwt-secret=synthetic-test-key-not-a-real-secret");

    // when
    configured.run(
        context -> {
          // then
          assertThat(context).hasFailed();
          assertThat(context.getStartupFailure())
              .hasRootCauseMessage(
                  "fmr.service.local-jwt-secret requires local as the only active profile");
        });
  }

  @Test
  void allowsExplicitOverridesOfOperationalDefaults() {
    // given
    var environment =
        new MockEnvironment().withProperty("logging.structured.format.console", "logstash");

    // when
    new FmrEnvironmentPostProcessor().postProcessEnvironment(environment, null);

    // then
    assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("logstash");
    assertThat(environment.getProperty("management.endpoint.health.probes.enabled"))
        .isEqualTo("true");
    assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health");
    assertThat(environment.getProperty("spring.main.banner-mode")).isEqualTo("off");
  }

  @Test
  void classifiesOnlyTheConfiguredFhirPathAndItsDescendantsAsFhir() {
    // given
    var errors =
        new FmrErrorResponses(new FmrServiceProperties("/r4", null), JsonMapper.builder().build());
    var fhirRequest = new MockHttpServletRequest("GET", "/context/r4/Patient");
    fhirRequest.setContextPath("/context");
    var nonFhirRequest = new MockHttpServletRequest("GET", "/r4-other");

    // when
    var fhir = errors.response(fhirRequest, org.springframework.http.HttpStatus.BAD_REQUEST);
    var nonFhir = errors.response(nonFhirRequest, org.springframework.http.HttpStatus.BAD_REQUEST);

    // then
    assertThat(fhir.getHeaders().getContentType().toString()).isEqualTo("application/fhir+json");
    assertThat(nonFhir.getHeaders().getContentType().toString())
        .isEqualTo("application/problem+json");
  }

  @Configuration(proxyBeanMethods = false)
  static class CustomVerifier {
    @Bean
    JwtDecoder serviceVerifier() {
      return token -> {
        throw new BadJwtException("Synthetic verifier");
      };
    }
  }
}
