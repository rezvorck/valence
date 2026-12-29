package ru.rezvorck.valence.net;

import java.io.IOException;

public class InsecureServerException extends IOException {
	public InsecureServerException(String baseUrl) {
		super("insecure base URL " + baseUrl);
	}
}
