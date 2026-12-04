package com.sixbean.testpike.common.config;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * Raises the Tomcat multipart part-count ceiling at its real control point.
 *
 * Tomcat 10.1.42 caps how many file parts one multipart request may carry via  # leak-keep: tomcat-version-not-host-address
 * the connector attribute maxPartCount (shipped default 10); Spring Boot's
 * MultipartProperties has no such knob, so a batch document upload of more
 * than ten files dies in parse with FileCountLimitExceededException before
 * any controller ceiling check runs. The value comes from the installation
 * env key TP_MULTIPART_MAX_FILE_COUNT (shipped default 64, sized above the
 * hot upload.batch.max-files ceiling of 50). Requests beyond the ceiling are
 * typed into an actionable refusal by GlobalExceptionHandler, never a raw 500.
 */
@Component
public class MultipartPartCountCustomizer
        implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final int maxPartCount;

    public MultipartPartCountCustomizer(
            @Value("${TP_MULTIPART_MAX_FILE_COUNT:64}") int maxPartCount) {
        this.maxPartCount = maxPartCount;
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addConnectorCustomizers((Connector connector) -> connector.setMaxPartCount(maxPartCount));
    }
}
