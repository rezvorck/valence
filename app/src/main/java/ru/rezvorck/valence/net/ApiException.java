package ru.rezvorck.valence.net;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public class ApiException extends IOException {
	public static final String M_FORBIDDEN = "M_FORBIDDEN";
	public static final String M_LIMIT_EXCEEDED = "M_LIMIT_EXCEEDED";
	public static final String M_UNKNOWN_TOKEN = "M_UNKNOWN_TOKEN";
	public static final String M_USER_DEACTIVATED = "M_USER_DEACTIVATED";
	public static final String M_DUPLICATE_ANNOTATION = "M_DUPLICATE_ANNOTATION";

	public final int status;
	public final String errcode;
	public final String error;

	public final long retryAfterMs;

	public final Json body;

	private ApiException(int status, String errcode, String error, long retryAfterMs, Json body) {
		super(status + " " + (errcode != null ? errcode : "") + (error != null ? ": " + error : ""));
		this.status = status;
		this.errcode = errcode;
		this.error = error;
		this.retryAfterMs = retryAfterMs;
		this.body = body;
	}

	public static ApiException of(HttpResponse response) {
		String errcode = null;
		String error = null;
		long retryAfterMs = -1;
		Json body = null;
		try {
			body = Json.parse(response.body());
			if (body.isObject()) {
				JsonObject object = body.asObject();
				errcode = object.stringOr("errcode", null);
				error = object.stringOr("error", null);
				retryAfterMs = object.longOr("retry_after_ms", -1L);
			}
		} catch (JsonParseException ignored) {
		}
		return new ApiException(response.code(), errcode, error, retryAfterMs, body);
	}

	public String describe() {
		return status + " " + (errcode != null ? errcode : "") + (error != null ? ": " + error : "") + (isSoftLogout() ? " (soft logout)" : "");
	}

	public boolean is(String code) {
		return code.equals(errcode);
	}

	public boolean isUnknownToken() {
		return M_UNKNOWN_TOKEN.equals(errcode);
	}

	public boolean isRateLimited() {
		return M_LIMIT_EXCEEDED.equals(errcode);
	}

	public boolean isRefused() {
		return status >= 400 && status < 500 && !isRateLimited() && !isUnknownToken();
	}

	public boolean isSoftLogout() {
		return body != null && body.isObject() && body.asObject().boolOr("soft_logout", false);
	}
}
