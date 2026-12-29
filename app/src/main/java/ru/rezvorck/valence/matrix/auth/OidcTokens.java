package ru.rezvorck.valence.matrix.auth;

public record OidcTokens(String accessToken, String refreshToken, Long expiresInMs, String logoutToken) {}
