package com.iflytek.skillhub.auth.oauth;

import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Provider-specific claims extractor that unwraps the Feishu OAuth2 user_info
 * response and normalizes it into the standard OAuthClaims record.
 *
 * <p>Feishu nests user identity fields inside a {@code data} envelope:
 * <pre>{@code
 * {
 *   "code": 0,
 *   "msg": "success",
 *   "data": {
 *     "open_id": "ou_xxx",
 *     "union_id": "on_xxx",
 *     "name": "张三",
 *     "email": "zhangsan@company.com",
 *     "avatar_url": "https://..."
 *   }
 * }
 * }</pre>
 */
@Component
public class FeishuClaimsExtractor implements OAuthClaimsExtractor {

    @Override
    public String getProvider() {
        return "feishu";
    }

    @Override
    public OAuthClaims extract(OAuth2UserRequest request, OAuth2User oAuth2User) {
        Map<String, Object> attrs = oAuth2User.getAttributes();

        // Feishu wraps the user info inside a "data" envelope in the
        // user_info endpoint response. When user info is sourced from
        // the token response (inline), the envelope is already unwrapped.
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) attrs.get("data");
        if (data == null) {
            data = attrs; // already unwrapped (from token response inline user info)
        }

        String openId = data != null ? (String) data.get("open_id") : null;
        String name = data != null ? (String) data.get("name") : null;
        String email = data != null ? (String) data.get("email") : null;
        boolean hasEmail = email != null && !email.isBlank();

        // open_id is the stable user identifier within a Feishu tenant
        return new OAuthClaims(
            "feishu",
            openId != null ? openId : "unknown",
            hasEmail ? email : null,
            hasEmail,
            name != null ? name : openId,
            attrs
        );
    }
}
