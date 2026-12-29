package ru.rezvorck.valence.matrix.auth;

public record OidcProvider(String issuer, String authorizationEndpoint, String tokenEndpoint, String registrationEndpoint,
		String revocationEndpoint, String accountManagementUri, java.util.List<String> accountManagementActions) {}
