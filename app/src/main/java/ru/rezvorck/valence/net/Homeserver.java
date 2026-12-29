package ru.rezvorck.valence.net;

public record Homeserver(String host, String baseUrl, String authIssuer) {
	public String url(String path) {
		return baseUrl + path;
	}
}
