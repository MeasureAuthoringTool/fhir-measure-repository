package gov.cms.madie.fhir.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import jakarta.servlet.ServletException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CorrelationIdTest {
  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "bad id",
        "unsafe\r\nid",
        "long-id-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"
      })
  void replacesMissingOrUnsafeIdsAndCleansUpAfterTheRequest(String suppliedId) throws Exception {
    // given
    var request = new MockHttpServletRequest();
    var response = new MockHttpServletResponse();
    if (suppliedId != null) {
      request.addHeader(CorrelationIdFilter.HEADER, suppliedId);
    }

    // when
    new CorrelationIdFilter()
        .doFilter(
            request,
            response,
            (incoming, outgoing) ->
                assertThat(MDC.get(CorrelationIdFilter.MDC_KEY))
                    .isEqualTo(response.getHeader(CorrelationIdFilter.HEADER)));

    // then
    assertThat(UUID.fromString(response.getHeader(CorrelationIdFilter.HEADER))).isNotNull();
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  @Test
  void restoresThePreviousContextEvenWhenTheFilterChainFails() {
    // given
    var request = new MockHttpServletRequest();
    request.addHeader(CorrelationIdFilter.HEADER, "request-123");
    MDC.put(CorrelationIdFilter.MDC_KEY, "previous-context");

    try {
      // when
      assertThatThrownBy(
              () ->
                  new CorrelationIdFilter()
                      .doFilter(
                          request,
                          new MockHttpServletResponse(),
                          (incoming, outgoing) -> {
                            assertThat(MDC.get(CorrelationIdFilter.MDC_KEY))
                                .isEqualTo("request-123");
                            throw new ServletException("synthetic failure");
                          }))
          .isInstanceOf(ServletException.class);

      // then
      assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isEqualTo("previous-context");
    } finally {
      MDC.clear();
    }
  }

  @Test
  void propagatesCorrelationThroughCustomizedBlockingClients() {
    // given
    var configuration = new FmrServiceAutoConfiguration();
    var builder = RestClient.builder();
    configuration.fmrRestClientCustomizer().customize(builder);
    var restClientServer = MockRestServiceServer.bindTo(builder).build();
    restClientServer
        .expect(requestTo("http://downstream.example/test"))
        .andExpect(header(CorrelationIdFilter.HEADER, "outbound-123"))
        .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));
    var restClient = builder.build();
    var restTemplate =
        new RestTemplateBuilder()
            .additionalCustomizers(configuration.fmrRestTemplateCustomizer())
            .build();
    var restTemplateServer = MockRestServiceServer.bindTo(restTemplate).build();
    restTemplateServer
        .expect(requestTo("http://downstream.example/test"))
        .andExpect(header(CorrelationIdFilter.HEADER, "outbound-123"))
        .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));

    try (var ignored = MDC.putCloseable(CorrelationIdFilter.MDC_KEY, "outbound-123")) {
      // when
      String clientBody =
          restClient.get().uri("http://downstream.example/test").retrieve().body(String.class);
      String templateBody =
          restTemplate.getForObject("http://downstream.example/test", String.class);

      // then
      assertThat(clientBody).isEqualTo("ok");
      assertThat(templateBody).isEqualTo("ok");
      restClientServer.verify();
      restTemplateServer.verify();
    }
  }
}
