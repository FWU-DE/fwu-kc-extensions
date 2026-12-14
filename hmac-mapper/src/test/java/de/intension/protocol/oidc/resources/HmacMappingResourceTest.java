package de.intension.protocol.oidc.resources;

import de.intension.protocol.oidc.mappers.HmacPairwiseSubMapper;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.models.*;
import org.keycloak.protocol.oidc.mappers.PairwiseSubMapperHelper;
import org.keycloak.services.managers.AppAuthManager;
import org.mockito.MockedConstruction;

import java.util.HashMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HmacMappingResourceTest {

    private static final String MANAGEMENT_REALM = "management";
    private static final String VERIFIER_REALM = "vidis";
    private static final String ROLE = "hmac-config-reader";
    private static final String CLIENT_ID = "my-client";
    private static final String SECTOR_IDENTIFIER = "https://sector.example.org/sector_identifiers.json";
    private static final String SALT = "P5ZD+fqPLDTW";

    private final KeycloakSession session = mock(KeycloakSession.class);
    private final RealmModel managementRealm = mock(RealmModel.class);
    private final RealmModel verifierRealm = mock(RealmModel.class);
    private final RoleModel role = mock(RoleModel.class);
    private final UserModel user = mock(UserModel.class);
    private final ClientModel client = mock(ClientModel.class);

    private HmacMappingResource resource;
    private MockedConstruction<AppAuthManager.BearerTokenAuthenticator> authenticatorConstruction;
    /** Auth result returned by the mocked bearer token authenticator; {@code null} means "not authenticated". */
    private AppAuthManager.AuthResult authResult;

    @BeforeEach
    void setUp() {
        RealmProvider realms = mock(RealmProvider.class);
        when(session.realms()).thenReturn(realms);
        when(realms.getRealmByName(MANAGEMENT_REALM)).thenReturn(managementRealm);
        when(realms.getRealmByName(VERIFIER_REALM)).thenReturn(verifierRealm);

        when(managementRealm.getRole(ROLE)).thenReturn(role);
        when(user.getUsername()).thenReturn("reader");
        when(user.hasRole(role)).thenReturn(true);

        when(verifierRealm.getClientByClientId(CLIENT_ID)).thenReturn(client);
        when(client.getClientId()).thenReturn(CLIENT_ID);
        when(client.getProtocolMappersStream()).thenAnswer(i -> Stream.of(hmacMapper()));

        UserSessionModel userSession = mock(UserSessionModel.class);
        when(userSession.getUser()).thenReturn(user);
        authResult = mock(AppAuthManager.AuthResult.class);
        when(authResult.getSession()).thenReturn(userSession);

        authenticatorConstruction = mockConstruction(AppAuthManager.BearerTokenAuthenticator.class, (mock, ctx) -> {
            when(mock.setRealm(any())).thenReturn(mock);
            when(mock.authenticate()).thenAnswer(i -> authResult);
        });

        resource = new HmacMappingResource(session, VERIFIER_REALM, MANAGEMENT_REALM, ROLE);
    }

    @AfterEach
    void tearDown() {
        authenticatorConstruction.close();
    }

    @Test
    void should_return_salt_and_sector_identifier_when_user_has_role() {
        HmacMapperConfigResponse response = resource.getMapperConfig(CLIENT_ID);

        assertThat(response.getClientId()).isEqualTo(CLIENT_ID);
        assertThat(response.getSectorIdentifier()).isEqualTo(SECTOR_IDENTIFIER);
        assertThat(response.getSalt()).isEqualTo(SALT);
    }

    @Test
    void should_authenticate_against_management_realm() {
        resource.getMapperConfig(CLIENT_ID);

        var authenticator = authenticatorConstruction.constructed().get(0);
        verify(authenticator).setRealm(managementRealm);
    }

    @Test
    void should_return_401_when_not_authenticated() {
        authResult = null;

        assertThatThrownBy(() -> resource.getMapperConfig(CLIENT_ID))
                .isInstanceOf(ClientErrorException.class)
                .satisfies(e -> assertThat(((ClientErrorException) e).getResponse().getStatus()).isEqualTo(401));
    }

    @Test
    void should_return_403_when_user_lacks_role() {
        when(user.hasRole(role)).thenReturn(false);

        assertThatThrownBy(() -> resource.getMapperConfig(CLIENT_ID)).isInstanceOf(ForbiddenException.class);
        verify(verifierRealm, never()).getClientByClientId(any());
    }

    @Test
    void should_return_403_when_role_does_not_exist_in_management_realm() {
        when(managementRealm.getRole(ROLE)).thenReturn(null);

        assertThatThrownBy(() -> resource.getMapperConfig(CLIENT_ID)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void should_return_404_when_client_unknown() {
        assertThatThrownBy(() -> resource.getMapperConfig("unknown")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void should_return_400_when_client_has_no_hmac_mapper() {
        when(client.getProtocolMappersStream()).thenAnswer(i -> Stream.empty());

        assertThatThrownBy(() -> resource.getMapperConfig(CLIENT_ID)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void should_return_400_when_client_has_multiple_hmac_mappers() {
        when(client.getProtocolMappersStream()).thenAnswer(i -> Stream.of(hmacMapper(), hmacMapper()));

        assertThatThrownBy(() -> resource.getMapperConfig(CLIENT_ID)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void should_ignore_other_mappers() {
        ProtocolMapperModel other = new ProtocolMapperModel();
        other.setProtocolMapper("oidc-usermodel-attribute-mapper");
        other.setConfig(new HashMap<>());
        when(client.getProtocolMappersStream()).thenAnswer(i -> Stream.of(other, hmacMapper()));

        assertThat(resource.getMapperConfig(CLIENT_ID).getSalt()).isEqualTo(SALT);
    }

    private static ProtocolMapperModel hmacMapper() {
        ProtocolMapperModel mapper = new ProtocolMapperModel();
        mapper.setName("hmac");
        mapper.setProtocolMapper(HmacPairwiseSubMapper.PROTOCOL_MAPPER_ID);
        mapper.setConfig(new HashMap<>());
        PairwiseSubMapperHelper.setSalt(mapper, SALT);
        mapper.getConfig().put(PairwiseSubMapperHelper.SECTOR_IDENTIFIER_URI, SECTOR_IDENTIFIER);
        return mapper;
    }
}
