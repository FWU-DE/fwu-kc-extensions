package de.intension.protocol.oidc.resources;

import de.intension.keycloak.IntensionKeycloakContainer;
import de.intension.protocol.oidc.mappers.HmacPairwiseSubMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.*;
import org.keycloak.util.JsonSerialization;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for {@code GET /admin/realms/{management-realm}/hmac/config/{clientId}}
 * against a real Keycloak with the extension deployed.
 */
@Testcontainers
class HmacMappingResourceIT {

    private static final String MANAGEMENT_REALM = "management";
    private static final String VERIFIER_REALM = "vidis";
    private static final String ROLE = "hmac-config-reader";
    private static final String PASSWORD = "test";

    private static final String CLIENT_WITH_MAPPER = "client-with-mapper";
    private static final String CLIENT_WITHOUT_MAPPER = "client-without-mapper";
    private static final String SECTOR_IDENTIFIER = "https://sector.example.org/sector_identifiers.json";
    private static final String SALT = "P5ZD+fqPLDTW";

    private static final HttpClient http = HttpClient.newHttpClient();

    @Container
    private static final IntensionKeycloakContainer keycloak = new IntensionKeycloakContainer()
            .withProviderClassesFrom("target/classes")
            .withFeaturesEnabled("admin-api")
            .withEnv("KC_SPI_ADMIN_REALM_RESTAPI_EXTENSION_HMAC_VERIFIER_REALM", VERIFIER_REALM)
            .withEnv("KC_SPI_ADMIN_REALM_RESTAPI_EXTENSION_HMAC_MANAGEMENT_REALM", MANAGEMENT_REALM)
            .withEnv("KC_SPI_ADMIN_REALM_RESTAPI_EXTENSION_HMAC_CONFIG_READER_ROLE", ROLE);

    @BeforeAll
    static void setUpRealms() {
        Keycloak admin = keycloak.getKeycloakAdminClient();

        // management realm: users calling the endpoint
        admin.realms().create(realm(MANAGEMENT_REALM));
        RealmResource management = admin.realm(MANAGEMENT_REALM);
        RoleRepresentation role = new RoleRepresentation();
        role.setName(ROLE);
        management.roles().create(role);
        String readerId = createUser(management, "reader");
        createUser(management, "nobody");
        management.users().get(readerId).roles().realmLevel().add(List.of(management.roles().get(ROLE).toRepresentation()));

        // verifier realm: clients with HMAC mappers; also has a user holding the role name to prove realm separation
        admin.realms().create(realm(VERIFIER_REALM));
        RealmResource vidis = admin.realm(VERIFIER_REALM);
        vidis.roles().create(role);
        String vidisUserId = createUser(vidis, "vidis-user");
        vidis.users().get(vidisUserId).roles().realmLevel().add(List.of(vidis.roles().get(ROLE).toRepresentation()));
        createClient(vidis, CLIENT_WITH_MAPPER, List.of(hmacMapper()));
        createClient(vidis, CLIENT_WITHOUT_MAPPER, List.of());
    }

    @Test
    void should_return_mapper_config_when_user_has_role() throws Exception {
        HttpResponse<String> response = getConfig(MANAGEMENT_REALM, token(MANAGEMENT_REALM, "reader"), CLIENT_WITH_MAPPER);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).startsWith("application/json"));
        @SuppressWarnings("unchecked")
        Map<String, Object> body = JsonSerialization.readValue(response.body(), Map.class);
        assertThat(body).containsEntry("clientId", CLIENT_WITH_MAPPER)
                .containsEntry("sectorIdentifier", SECTOR_IDENTIFIER)
                .containsEntry("salt", SALT);
    }

    @Test
    void should_return_401_without_token() throws Exception {
        assertThat(getConfig(MANAGEMENT_REALM, null, CLIENT_WITH_MAPPER).statusCode()).isEqualTo(401);
    }

    @Test
    void should_return_403_when_user_lacks_role() throws Exception {
        assertThat(getConfig(MANAGEMENT_REALM, token(MANAGEMENT_REALM, "nobody"), CLIENT_WITH_MAPPER).statusCode()).isEqualTo(403);
    }

    @Test
    void should_reject_user_from_verifier_realm_even_with_role() throws Exception {
        String vidisToken = token(VERIFIER_REALM, "vidis-user");

        // calling via the management realm path: Keycloak itself rejects tokens from a different realm
        assertThat(getConfig(MANAGEMENT_REALM, vidisToken, CLIENT_WITH_MAPPER).statusCode()).isEqualTo(403);
        // calling via the verifier realm path: token is not from the management realm
        assertThat(getConfig(VERIFIER_REALM, vidisToken, CLIENT_WITH_MAPPER).statusCode()).isEqualTo(401);
    }

    @Test
    void should_return_404_for_unknown_client() throws Exception {
        assertThat(getConfig(MANAGEMENT_REALM, token(MANAGEMENT_REALM, "reader"), "unknown").statusCode()).isEqualTo(404);
    }

    @Test
    void should_return_400_when_client_has_no_hmac_mapper() throws Exception {
        assertThat(getConfig(MANAGEMENT_REALM, token(MANAGEMENT_REALM, "reader"), CLIENT_WITHOUT_MAPPER).statusCode()).isEqualTo(400);
    }

    private static HttpResponse<String> getConfig(String pathRealm, String token, String clientId) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(keycloak.getAuthServerUrl() + "/admin/realms/" + pathRealm + "/hmac/config/" + clientId))
                .GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String token(String realm, String username) throws IOException, InterruptedException {
        String form = "grant_type=password&client_id=admin-cli"
                + "&username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(keycloak.getAuthServerUrl() + "/realms/" + realm + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("token response: %s", response.body()).isEqualTo(200);
        return (String) JsonSerialization.readValue(response.body(), Map.class).get("access_token");
    }

    private static RealmRepresentation realm(String name) {
        RealmRepresentation realm = new RealmRepresentation();
        realm.setRealm(name);
        realm.setEnabled(true);
        return realm;
    }

    private static String createUser(RealmResource realm, String username) {
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(PASSWORD);
        password.setTemporary(false);

        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEnabled(true);
        user.setEmail(username + "@example.org");
        user.setEmailVerified(true);
        user.setFirstName(username);
        user.setLastName(username);
        user.setCredentials(List.of(password));
        try (var response = realm.users().create(user)) {
            assertThat(response.getStatus()).as("create user %s", username).isEqualTo(201);
        }
        return realm.users().searchByUsername(username, true).get(0).getId();
    }

    private static void createClient(RealmResource realm, String clientId, List<ProtocolMapperRepresentation> mappers) {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(clientId);
        client.setProtocol("openid-connect");
        client.setPublicClient(true);
        client.setProtocolMappers(mappers);
        try (var response = realm.clients().create(client)) {
            assertThat(response.getStatus()).as("create client %s", clientId).isEqualTo(201);
        }
    }

    private static ProtocolMapperRepresentation hmacMapper() {
        ProtocolMapperRepresentation mapper = new ProtocolMapperRepresentation();
        mapper.setName("hmac-sub");
        mapper.setProtocol("openid-connect");
        mapper.setProtocolMapper(HmacPairwiseSubMapper.PROTOCOL_MAPPER_ID);
        mapper.setConfig(Map.of(
                "sectorIdentifierUri", SECTOR_IDENTIFIER,
                "pairwiseSubAlgorithmSalt", SALT,
                "pairwiseSubHashAlgorithm", "HmacSHA256",
                "pairwiseLocalSubIdentifier", "id",
                "access.token.claim", "true"));
        return mapper;
    }
}
