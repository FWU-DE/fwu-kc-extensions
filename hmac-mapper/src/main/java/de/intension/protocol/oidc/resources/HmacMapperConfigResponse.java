package de.intension.protocol.oidc.resources;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Configuration values of a client's "HMAC Pairwise subject with static sectorIdentifier" mapper.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class HmacMapperConfigResponse {
    private String clientId;
    private String sectorIdentifier;
    private String salt;
}
