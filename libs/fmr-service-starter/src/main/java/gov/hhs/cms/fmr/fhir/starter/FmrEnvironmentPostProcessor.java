package gov.hhs.cms.fmr.fhir.starter;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

public final class FmrEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
  @Override
  public void postProcessEnvironment(
      ConfigurableEnvironment environment, SpringApplication application) {
    environment
        .getPropertySources()
        .addLast(
            new MapPropertySource(
                "fmrServiceDefaults",
                Map.of(
                    "spring.main.banner-mode", "off",
                    "logging.structured.format.console", "ecs",
                    "management.endpoints.web.exposure.include", "health",
                    "management.endpoint.health.probes.enabled", "true",
                    "management.endpoint.health.show-details", "never",
                    "management.endpoint.health.group.readiness.include", "readinessState")));
  }

  @Override
  public int getOrder() {
    return Ordered.LOWEST_PRECEDENCE;
  }
}
