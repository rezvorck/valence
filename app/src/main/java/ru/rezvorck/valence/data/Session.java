package ru.rezvorck.valence.data;

public record Session(String homeserverUrl, String userId, String deviceId, String accessToken, String refreshToken,
		String oidcIssuer, String oidcTokenEndpoint, String oidcClientId, Long accessTokenExpiresAtMs, String logoutToken) {
	private Session expiringIn(Long expiresInMs) {
		Long expiresAt = expiresInMs == null || expiresInMs <= 0 ? null : System.currentTimeMillis() + expiresInMs;
		return expiresAt == null && accessTokenExpiresAtMs == null ? this
				: new Session(homeserverUrl, userId, deviceId, accessToken, refreshToken, oidcIssuer, oidcTokenEndpoint, oidcClientId, expiresAt, logoutToken);
	}

	public static Session password(String homeserverUrl, String userId, String deviceId, String accessToken, String refreshToken, Long expiresInMs) {
		return password(homeserverUrl, userId, deviceId, accessToken, refreshToken, expiresInMs, null);
	}

	public static Session password(String homeserverUrl, String userId, String deviceId, String accessToken, String refreshToken, Long expiresInMs, String logoutToken) {
		return new Session(homeserverUrl, userId, deviceId, accessToken, refreshToken, null, null, null, null, logoutToken).expiringIn(expiresInMs);
	}

	public static Session password(String homeserverUrl, String userId, String deviceId, String accessToken, String refreshToken) {
		return password(homeserverUrl, userId, deviceId, accessToken, refreshToken, null);
	}

	public static Session oidc(String homeserverUrl, String userId, String deviceId, String accessToken, String refreshToken,
			String issuer, String tokenEndpoint, String clientId, Long expiresInMs, String logoutToken) {
		return new Session(homeserverUrl, userId, deviceId, accessToken, refreshToken, issuer, tokenEndpoint, clientId, null, logoutToken).expiringIn(expiresInMs);
	}

	public boolean isOidc() {
		return oidcTokenEndpoint != null;
	}

	public Session withTokens(String newAccessToken, String newRefreshToken, Long expiresInMs, String newLogoutToken) {
		return new Session(homeserverUrl, userId, deviceId, newAccessToken, newRefreshToken, oidcIssuer, oidcTokenEndpoint, oidcClientId, null,
				newLogoutToken != null ? newLogoutToken : logoutToken).expiringIn(expiresInMs);
	}

	public Session withTokens(String newAccessToken, String newRefreshToken, Long expiresInMs) {
		return withTokens(newAccessToken, newRefreshToken, expiresInMs, null);
	}

	public Session withTokens(String newAccessToken, String newRefreshToken) {
		return withTokens(newAccessToken, newRefreshToken, null);
	}

	public String describe() {
		return userId + "/" + deviceId + " on " + homeserverUrl + (isOidc() ? " (OpenID Connect)" : refreshToken != null ? " with a refresh token" : "")
				+ (accessTokenExpiresAtMs == null ? ", the access token does not expire"
						: ", the access token expires " + ru.rezvorck.valence.util.Logger.time(accessTokenExpiresAtMs));
	}
}
