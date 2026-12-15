package de.intension.protocol.oidc.resources;

import de.intension.protocol.oidc.mappers.HmacPairwiseSubMapper;
import de.intension.protocol.oidc.mappers.HmacPairwiseSubMapperHelper;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.ProtocolMapperModel;
import org.keycloak.models.RealmModel;
import org.keycloak.models.RoleModel;
import org.keycloak.models.UserModel;
import org.keycloak.protocol.oidc.mappers.PairwiseSubMapperHelper;
import org.keycloak.services.managers.AppAuthManager;
import org.keycloak.services.resources.admin.AdminEventBuilder;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProvider;
import org.keycloak.services.resources.admin.fgap.AdminPermissionEvaluator;

public class HmacMappingResource
    implements AdminRealmResourceProvider
{

    private final KeycloakSession session;

    private final String                verifierRealm;
    private final String                managementRealm;
    private final String                configReaderRole;

    private static final String   ATTRIBUTE_NAME = "hmac-clientId";

    private final Logger          logger         = Logger.getLogger(this.getClass());

    public HmacMappingResource(KeycloakSession session, String verifierRealm, String managementRealm, String configReaderRole)
    {
        this.session = session;
        this.verifierRealm = verifierRealm;
        this.managementRealm = managementRealm;
        this.configReaderRole = configReaderRole;
    }

    @Override
    public void close()
    {
    }

    @Override
    public Object getResource(KeycloakSession session, RealmModel realm, AdminPermissionEvaluator auth, AdminEventBuilder adminEvent)
    {
        return this;
    }

    @POST
    @Path("")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.TEXT_PLAIN)
    public Response getUserId(final HmacMappingRequest request)
    {
        var client = checkAccess(request.getClientId());

        var hmacMapper = getHmacMapper(client);

        String testValue = request.getTestValue();
        for (String value : request.getOriginalValues()) {
            var encryptedId = HmacPairwiseSubMapperHelper.generateIdentifier(hmacMapper, value);
            logger.debugf("Encrypted value for original value '%s' is '%s'", testValue, encryptedId);
            if (encryptedId.equals(testValue)) {
                return Response.ok(value).build();
            }
        }
        return Response.status(Response.Status.NOT_FOUND).build();
    }

    /**
     * Get salt and sector identifier of the "HMAC Pairwise subject with static sectorIdentifier" mapper
     * configured for the given client in the verifier realm.
     * <p>
     * The bearer token must be issued by the management realm and the user must have the realm role
     * configured via {@code config-reader-role} (default {@value HmacMappingResourceFactory#DEFAULT_CONFIG_READER_ROLE})
     * in the management realm.
     */
    @GET
    @Path("config/{clientId}")
    @Produces(MediaType.APPLICATION_JSON)
    public HmacMapperConfigResponse getMapperConfig(@PathParam("clientId") final String clientId)
    {
        var user = authenticate();
        RealmModel managementRealmModel = session.realms().getRealmByName(this.managementRealm);
        RoleModel role = managementRealmModel.getRole(this.configReaderRole);
        if (role == null || !user.hasRole(role)) {
            logger.warnf("User '%s' without role '%s' requested HMAC mapper config for client '%s'", user.getUsername(), configReaderRole, clientId);
            throw new ForbiddenException();
        }
        var client = getVerifierClient(user, clientId);
        var hmacMapper = getHmacMapper(client);
        logger.infof("User '%s' read HMAC mapper config for client '%s'", user.getUsername(), clientId);
        return new HmacMapperConfigResponse(client.getClientId(),
                PairwiseSubMapperHelper.getSectorIdentifierUri(hmacMapper),
                PairwiseSubMapperHelper.getSalt(hmacMapper));
    }

    /**
     * Authenticate the bearer token against the management realm.
     *
     * @return the authenticated user
     */
    private UserModel authenticate()
    {
        RealmModel managementRealmModel = this.session.realms().getRealmByName(this.managementRealm);
        var authenticate = new AppAuthManager.BearerTokenAuthenticator(session).setRealm(managementRealmModel).authenticate();
        if (authenticate == null) {
            logger.warn("Unauthorized request to resource");
            throw new ClientErrorException(Response.Status.UNAUTHORIZED);
        }
        return authenticate.getSession().getUser();
    }

    private ClientModel getVerifierClient(UserModel user, String clientId)
    {
        var realm = session.realms().getRealmByName(this.verifierRealm);
        var client = realm.getClientByClientId(clientId);
        if (client == null) {
            logger.warnf("Request from user '%s' for unknown client '%s'", user.getUsername(), clientId);
            throw new NotFoundException("Client '" + clientId + "' does not exist");
        }
        return client;
    }

    /**
     * Check whether requesting user has access to request for this client.
     * User needs to have attribute "hmac-clientId" matching the client ID.
     *
     * @return Client found with parameter clientId
     */
    private ClientModel checkAccess(String clientId)
    {
        var user = authenticate();
        var client = getVerifierClient(user, clientId);
        var clientIds = user.getAttributeStream(ATTRIBUTE_NAME).toList();
        if (!clientIds.contains(client.getClientId())) {
            logger.warnf("Request from user '%s' for forbidden client '%s'", user.getUsername(), clientId);
            throw new ForbiddenException();
        }
        return client;
    }

    /**
     * Get the mapper with id "oidc-hmac-pairwise-subject-mapper" from the client's configuration.
     */
    private ProtocolMapperModel getHmacMapper(ClientModel client)
    {
        var mappers = client.getProtocolMappersStream().filter(m -> HmacPairwiseSubMapper.PROTOCOL_MAPPER_ID.equals(m.getProtocolMapper())).toList();
        if (mappers.size() != 1) {
            String error = mappers.isEmpty() ? "Client does not have protocol mapper '" + HmacPairwiseSubMapper.PROTOCOL_MAPPER_ID + "' configured"
                    : "Client has more than one protocol mapper '" + HmacPairwiseSubMapper.PROTOCOL_MAPPER_ID + "' configured";
            logger.warn(error);
            throw new BadRequestException(error);
        }
        return mappers.get(0);
    }

}
