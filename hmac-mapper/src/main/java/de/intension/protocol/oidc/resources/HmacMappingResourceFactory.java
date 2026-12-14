package de.intension.protocol.oidc.resources;

import org.keycloak.Config;
import org.keycloak.Config.Scope;
import org.keycloak.common.Profile;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.provider.EnvironmentDependentProviderFactory;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProvider;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProviderFactory;

public class HmacMappingResourceFactory
        implements AdminRealmResourceProviderFactory, EnvironmentDependentProviderFactory {

    public static final String PROVIDER_ID = "hmac";
    public static final String VERIFIER_REALM = "verifier-realm";
    public static final String MANAGEMENT_REALM = "management-realm";
    public static final String CONFIG_READER_ROLE = "config-reader-role";
    public static final String DEFAULT_CONFIG_READER_ROLE = "hmac-config-reader";
    private String verifierRealm;
    private String managementRealm;
    private String configReaderRole;

    @Override
    public AdminRealmResourceProvider create(KeycloakSession session) {
        return new HmacMappingResource(session, this.verifierRealm, this.managementRealm, this.configReaderRole);
    }

    @Override
    public void init(Scope config) {
        this.verifierRealm = config.get(VERIFIER_REALM);
        this.managementRealm = config.get(MANAGEMENT_REALM);
        this.configReaderRole = config.get(CONFIG_READER_ROLE, DEFAULT_CONFIG_READER_ROLE);
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
    }

    @Override
    public void close() {
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isSupported(Config.Scope config) {
        return Profile.isFeatureEnabled(Profile.Feature.ADMIN_API);
    }
}
