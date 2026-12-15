package gov.cms.madie.fhir.sample;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class StarterSampleApplicationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void returnsTheVerifiedPrincipalSubject() throws Exception {
        // given
        var principal = jwt().jwt(token -> token.subject("synthetic-developer"));

        // when
        var response = mvc.perform(get("/api/principal").with(principal))
                .andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(mapper.readTree(response.getContentAsString()).path("subject").asText())
                .isEqualTo("synthetic-developer");
    }

    @Test
    void refusesProtectedRequestsUntilVerificationIsConfigured() throws Exception {
        // given
        var request = get("/api/principal").header("Authorization", "Bearer untrusted");

        // when
        var response = mvc.perform(request).andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(mapper.readTree(response.getContentAsString()).path("status").asInt()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"libs/fmr-service-starter/openapi.yaml", "services/starter-sample/openapi.yaml"})
    void validatesDesignFirstContractsAndResolvesSharedReferences(String contract) {
        // given
        var options = new ParseOptions();
        options.setResolve(true);
        options.setResolveFully(true);
        Path path = Path.of(System.getProperty("repositoryRoot")).resolve(contract);

        // when
        var result = new OpenAPIV3Parser().readLocation(path.toString(), null, options);

        // then
        assertThat(result.getMessages()).isEmpty();
        assertThat(result.getOpenAPI()).isNotNull();
        assertThat(result.getOpenAPI().getPaths()).containsKey("/actuator/health/readiness");
    }
}
