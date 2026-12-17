package de.intension.keycloak;

import dasniko.testcontainers.keycloak.ExtendableKeycloakContainer;

public class IntensionKeycloakContainer extends ExtendableKeycloakContainer<IntensionKeycloakContainer> {

    private static final String KEYCLOAK_VERSION = System.getProperty("keycloak.version", "latest");
    private static final String KEYCLOAK_IMAGE = System.getProperty("keycloak.image", "quay.io/keycloak/keycloak");

    public IntensionKeycloakContainer() {
        super(KEYCLOAK_IMAGE + ":" + KEYCLOAK_VERSION);
    }
}
