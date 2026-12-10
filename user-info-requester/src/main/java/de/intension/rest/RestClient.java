package de.intension.rest;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.jboss.logging.Logger;
import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpResponse;
import org.keycloak.models.KeycloakSession;

import java.io.IOException;

public class RestClient
{
    protected static final Logger logger = Logger.getLogger(RestClient.class);

    private RestClient()
    {
    }

    /**
     * Performs a HTTP-GET request with the given bearer token.
     * <p>
     * Uses Keycloak's HTTP client, so the configured truststore and client keystore
     * (spi-connections-http-client--default--client-keystore) are applied, e.g. for mutual TLS.
     *
     * @return the response body or {@code null} if the server responded with an error status
     */
    public static String get(KeycloakSession session, String url, String accessToken)
        throws IOException
    {
        try (SimpleHttpResponse response = SimpleHttp.create(session)
            .doGet(url)
            .auth(accessToken)
            .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON)
            .asResponse()) {
            int httpCode = response.getStatus();
            if (httpCode >= 400) {
                logger.errorf("Connection failed: %s - response code: %s with message %s", url, httpCode, response.asString());
                return null;
            }
            logger.infof("Connection established: %s - response code: %s", url, httpCode);
            return response.asString();
        }
    }

}
