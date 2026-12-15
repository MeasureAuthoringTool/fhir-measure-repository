package gov.cms.madie.fhir.starter;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FmrErrorController implements ErrorController {
    private static final Logger LOG = LoggerFactory.getLogger(FmrErrorController.class);
    private final FmrErrorResponses errors;

    public FmrErrorController(FmrErrorResponses errors) {
        this.errors = errors;
    }

    @RequestMapping("${server.error.path:${error.path:/error}}")
    ResponseEntity<Object> error(HttpServletRequest request) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatusCode statusCode = HttpStatusCode.valueOf(status instanceof Integer value ? value : 500);
        if (statusCode.is5xxServerError()) {
            LOG.error("Servlet request failed with status {}", statusCode.value(),
                    request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Throwable failure ? failure : null);
        } else {
            LOG.warn("Servlet request rejected with status {}", statusCode.value());
        }
        return errors.response(request, statusCode);
    }
}
