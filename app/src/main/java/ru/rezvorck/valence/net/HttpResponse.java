package ru.rezvorck.valence.net;

public record HttpResponse(int code, String body, String contentType) {
	public boolean isSuccessful() {
		return code >= 200 && code < 300;
	}
}
