package gov.cms.madie.fhir.sample;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
public class StarterSampleApplication {
    public static void main(String[] args) {
        SpringApplication.run(StarterSampleApplication.class, args);
    }

    @RestController
    static class PrincipalController {
        @GetMapping("/api/principal")
        Map<String, String> principal(@AuthenticationPrincipal Jwt principal) {
            return Map.of("subject", principal.getSubject());
        }
    }
}
