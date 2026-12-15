package gov.cms.madie.fhir.starter;

import jakarta.servlet.DispatcherType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.task.TaskDecorator;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.ObjectMapper;

@AutoConfiguration(before = {
        ServletWebSecurityAutoConfiguration.class,
        OAuth2ResourceServerAutoConfiguration.class,
        ErrorMvcAutoConfiguration.class
})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(FmrServiceProperties.class)
public class FmrServiceAutoConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(FmrServiceAutoConfiguration.class);

    @Bean
    FilterRegistrationBean<CorrelationIdFilter> fmrCorrelationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration =
                new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setAsyncSupported(true);
        registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR));
        return registration;
    }

    @Bean
    RestClientCustomizer fmrRestClientCustomizer() {
        return builder -> builder.requestInterceptor(new CorrelationIdInterceptor());
    }

    @Bean
    RestTemplateCustomizer fmrRestTemplateCustomizer() {
        return template -> template.getInterceptors().add(new CorrelationIdInterceptor());
    }

    @Bean
    @ConditionalOnMissingBean(TaskDecorator.class)
    TaskDecorator fmrTaskDecorator() {
        return task -> {
            var context = MDC.getCopyOfContextMap();
            return () -> {
                var previous = MDC.getCopyOfContextMap();
                try {
                    if (context == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(context);
                    }
                    task.run();
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            };
        };
    }

    @Bean
    @ConditionalOnMissingBean
    FmrErrorResponses fmrErrorResponses(FmrServiceProperties properties, ObjectMapper mapper) {
        return new FmrErrorResponses(properties, mapper);
    }

    @Bean
    @ConditionalOnMissingBean
    FmrExceptionHandler fmrExceptionHandler(FmrErrorResponses errors) {
        return new FmrExceptionHandler(errors);
    }

    @Bean
    @ConditionalOnMissingBean(org.springframework.boot.webmvc.error.ErrorController.class)
    FmrErrorController fmrErrorController(FmrErrorResponses errors) {
        return new FmrErrorController(errors);
    }

    @Bean
    LocalKeyGuard fmrLocalKeyGuard(FmrServiceProperties properties, Environment environment) {
        if (properties.localJwtSecret() != null
                && !Arrays.equals(environment.getActiveProfiles(), new String[] {"local"})) {
            throw new IllegalStateException("fmr.service.local-jwt-secret requires local as the only active profile");
        }
        return new LocalKeyGuard();
    }

    @Bean
    @ConditionalOnMissingBean
    JwtDecoder fmrJwtDecoder(FmrServiceProperties properties, LocalKeyGuard guard) {
        if (properties.localJwtSecret() == null) {
            LOG.warn("Principal-token verifier is not configured; protected requests will be rejected");
            return token -> {
                throw new BadJwtException("Principal-token verification is not configured");
            };
        }
        byte[] key = properties.localJwtSecret().getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            throw new IllegalArgumentException("fmr.service.local-jwt-secret must contain at least 32 UTF-8 bytes");
        }
        LOG.warn("Local development principal-token verification enabled; not for deployed environments");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> requiredClaims = jwt ->
                jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank()
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("fmr-local"),
                new JwtClaimValidator<>(JwtClaimNames.AUD,
                        (List<String> audience) -> audience != null && audience.contains("fmr-services")),
                requiredClaims));
        return decoder;
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    SecurityFilterChain fmrSecurityFilterChain(HttpSecurity http, FmrErrorResponses errors) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, exception) -> {
            LOG.warn("Principal-token authentication rejected");
            response.setHeader("WWW-Authenticate", "Bearer");
            errors.write(request, response, HttpStatus.UNAUTHORIZED);
        };
        AccessDeniedHandler forbidden = (request, response, exception) -> {
            LOG.warn("Principal-token authorization rejected");
            errors.write(request, response, HttpStatus.FORBIDDEN);
        };
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class)).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .oauth2ResourceServer(resource -> resource
                        .jwt(jwt -> {})
                        .authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .build();
    }

    static final class LocalKeyGuard {}
}
