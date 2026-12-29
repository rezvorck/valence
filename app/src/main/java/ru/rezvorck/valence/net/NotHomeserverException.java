package ru.rezvorck.valence.net;

import java.io.IOException;

public class NotHomeserverException extends IOException {
	public NotHomeserverException(String message) {
		super(message);
	}
}
