package com.iflytek.skillhub.auth.oauth;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Component;

/**
 * Custom token response converter for Feishu.
 *
 * <p>Feishu wraps the OAuth2 token response inside a {@code data} envelope:
 * <pre>{@code
 * {
 *   "code": 0,
 *   "msg": "success",
 *   "data": {
 *     "access_token": "u-xxx",
 *     "refresh_token": "ur-xxx",
 *     "token_type": "Bearer",
 *     "expires_in": 7200,
 *     "refresh_expires_in": 2592000
 *   }
 * }
 * }</pre>
 *
 * This converter unwraps the envelope so Spring Security can parse the standard fields.
 */
@Component
public class FeishuTokenResponseConverter
        implements Converter<Map<String, Object>, OAuth2AccessTokenResponse> {

    private static final Logger log = LoggerFactory.getLogger(FeishuTokenResponseConverter.class);

    @SuppressWarnings("unchecked")
    @Override
    public OAuth2AccessTokenResponse convert(Map<String, Object> source) {
        log.debug("Feishu token response: {}", source);

        // Check for Feishu-level error codes
        Object codeObj = source.get("code");
        if (codeObj instanceof Number && ((Number) codeObj).intValue() != 0) {
            String msg = (String) source.get("msg");
            log.error("Feishu token endpoint returned error: code={}, msg={}", codeObj, msg);
            throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException(
                "feishu_token_error: " + msg);
        }

        // Unwrap Feishu's "data" envelope if present
        Object dataObj = source.get("data");
        if (dataObj instanceof Map) {
            source = (Map<String, Object>) dataObj;
        }

        String accessToken = (String) source.get(OAuth2ParameterNames.ACCESS_TOKEN);
        String refreshToken = (String) source.get(OAuth2ParameterNames.REFRESH_TOKEN);
        String tokenType = (String) source.get(OAuth2ParameterNames.TOKEN_TYPE);
        Object expiresIn = source.get(OAuth2ParameterNames.EXPIRES_IN);

        if (accessToken == null) {
            log.error("Feishu token response missing access_token: {}", source);
            throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException(
                "feishu_token_missing_access_token");
        }

        // Feishu returns user info inline in the token response.
        // We pass it as additional parameters so OAuthLoginFlowService can
        // construct the user principal without a separate user_info HTTP call.
        Map<String, Object> additional = new java.util.HashMap<>(source);
        additional.remove(OAuth2ParameterNames.ACCESS_TOKEN);
        additional.remove(OAuth2ParameterNames.REFRESH_TOKEN);
        additional.remove(OAuth2ParameterNames.TOKEN_TYPE);
        additional.remove(OAuth2ParameterNames.EXPIRES_IN);
        additional.remove("refresh_expires_in");
        additional.remove("sid");
        additional.remove("scope");

        return OAuth2AccessTokenResponse.withToken(accessToken)
                .tokenType(OAuth2AccessToken.TokenType.BEARER)
                .refreshToken(refreshToken)
                .expiresIn(expiresIn instanceof Number ? ((Number) expiresIn).longValue() : 7200L)
                .additionalParameters(additional)
                .build();
    }
}
