package com.iflytek.skillhub.auth.oauth;

import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.endpoint.DefaultAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Delegating {@link OAuth2AccessTokenResponseClient} that uses custom
 * response handling for Feishu (whose token endpoint wraps the result in
 * a {@code data} envelope), and falls back to the default Spring Security
 * behaviour for all other providers.
 */
@Component
public class FeishuTokenResponseClient
        implements OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> {

    private final DefaultAuthorizationCodeTokenResponseClient delegate =
            new DefaultAuthorizationCodeTokenResponseClient();

    private final RestClient restClient = RestClient.builder().build();

    @Override
    public OAuth2AccessTokenResponse getTokenResponse(
            OAuth2AuthorizationCodeGrantRequest request) {

        if (!"feishu".equals(request.getClientRegistration().getRegistrationId())) {
            return delegate.getTokenResponse(request);
        }

        // Feishu: manual token exchange because the response is wrapped in "data"
        var reg = request.getClientRegistration();
        String tokenUri = reg.getProviderDetails().getTokenUri();

        Map<String, Object> body = restClient.post()
                .uri(tokenUri)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "grant_type",    "authorization_code",
                        "app_id",        reg.getClientId(),
                        "app_secret",    reg.getClientSecret(),
                        "code",          request.getAuthorizationExchange()
                                .getAuthorizationResponse().getCode(),
                        "redirect_uri",  reg.getRedirectUri()))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        return new FeishuTokenResponseConverter().convert(body);
    }
}
