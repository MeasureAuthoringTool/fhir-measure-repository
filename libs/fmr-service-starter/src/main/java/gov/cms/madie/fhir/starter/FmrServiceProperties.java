package gov.cms.madie.fhir.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fmr.service")
public record FmrServiceProperties(String fhirBasePath, String localJwtSecret) {
    public FmrServiceProperties {
        if (fhirBasePath == null) {
            fhirBasePath = "/fhir";
        }
        if (!fhirBasePath.matches("/[A-Za-z0-9_/-]*[A-Za-z0-9_-]")) {
            throw new IllegalArgumentException("fmr.service.fhir-base-path must be an absolute path without a trailing slash");
        }
    }
}
