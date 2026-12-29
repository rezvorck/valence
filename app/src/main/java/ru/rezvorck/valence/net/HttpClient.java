package ru.rezvorck.valence.net;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import android.content.Context;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.util.Logger;

public final class HttpClient {
	private static final String TAG = "Http";
	private static final int CONNECT_TIMEOUT_MS = 15_000;
	private static final int DEFAULT_READ_TIMEOUT_MS = 30_000;
	private static final int UPLOAD_READ_TIMEOUT_MS = 120_000;
	private static final long MAX_BODY_BYTES = 64L * 1024 * 1024;

	private static final long NOTIFIED_BYTES = 512L * 1024;

	private final String userAgent;

	private final Context app;

	public HttpClient(String userAgent, Context app) {
		this.userAgent = userAgent;
		this.app = app;
	}

	public HttpResponse get(String url, Map<String, String> headers) throws IOException {
		return request("GET", url, headers, null);
	}

	public HttpResponse get(String url, Map<String, String> headers, int maxRedirects) throws IOException {
		return execute("GET", url, headers, null, null, DEFAULT_READ_TIMEOUT_MS, maxRedirects, 0);
	}

	public HttpResponse post(String url, Map<String, String> headers, Json body) throws IOException {
		return request("POST", url, headers, body == null ? null : body.write());
	}

	public HttpResponse put(String url, Map<String, String> headers, Json body) throws IOException {
		return request("PUT", url, headers, body == null ? null : body.write());
	}

	public String redirectTarget(String url, Map<String, String> headers) throws IOException {
		HttpURLConnection connection = open("GET", url, headers, null, "application/json", DEFAULT_READ_TIMEOUT_MS);
		try {
			int code = connection.getResponseCode();
			return isRedirect(code) ? connection.getHeaderField("Location") : null;
		} finally {
			connection.disconnect();
		}
	}

	public HttpResponse request(String method, String url, Map<String, String> headers, String body) throws IOException {
		return execute(method, url, headers, body, "application/json", DEFAULT_READ_TIMEOUT_MS, 0, 0);
	}

	private final java.util.List<InFlight> inFlight = new java.util.concurrent.CopyOnWriteArrayList<>();

	private record InFlight(String url, HttpURLConnection connection) {}

	public void abort(String urlPart) {
		int cut = 0;
		for (InFlight request : inFlight) {
			if (request.url().contains(urlPart)) {
				cut++;
				request.connection().disconnect();
			}
		}
		Logger.i(TAG, cut + " request(s) in flight cut by '" + urlPart + "'");
	}

	public HttpResponse execute(String method, String url, Map<String, String> headers, String body, String contentType,
			int readTimeoutMs, int maxRedirects, int redirectCount) throws IOException {
		HttpURLConnection connection = open(method, url, headers, body, contentType, readTimeoutMs);
		InFlight tracked = new InFlight(url, connection);
		inFlight.add(tracked);
		try {
			return executeTracked(connection, method, url, headers, body, contentType, readTimeoutMs, maxRedirects, redirectCount);
		} finally {
			inFlight.remove(tracked);
		}
	}

	private HttpResponse executeTracked(HttpURLConnection connection, String method, String url, Map<String, String> headers, String body, String contentType,
			int readTimeoutMs, int maxRedirects, int redirectCount) throws IOException {
		int code;
		try {
			if (body != null) {
				try (OutputStream out = connection.getOutputStream()) {
					out.write(body.getBytes(StandardCharsets.UTF_8));
				}
			}
			code = connection.getResponseCode();
		} catch (IOException e) {
			Logger.w(TAG, method + " " + redact(url) + " failed: " + e);
			throw e;
		}
		Logger.d(TAG, method + " " + redact(url) + " -> " + code);
		if (isRedirect(code) && redirectCount < maxRedirects && ("GET".equals(method) || code == 307 || code == 308)) {
			String location = connection.getHeaderField("Location");
			if (location != null) {
				URL next = new URL(new URL(url), location);
				String scheme = next.getProtocol();
				if ("https".equals(scheme) || "http".equals(scheme)) {
					return execute(method, next.toString(), headers, body, contentType, readTimeoutMs, maxRedirects, redirectCount + 1);
				}
			}
		}
		return readResponse(connection, code);
	}

	private HttpURLConnection open(String method, String url, Map<String, String> headers, String body, String contentType, int readTimeoutMs) throws IOException {
		HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
		connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
		connection.setReadTimeout(readTimeoutMs);
		connection.setInstanceFollowRedirects(false);
		connection.setRequestMethod(method);
		connection.setRequestProperty("User-Agent", userAgent);
		connection.setRequestProperty("Accept", "application/json");
		for (Map.Entry<String, String> header : headers.entrySet()) {
			connection.setRequestProperty(header.getKey(), header.getValue());
		}
		if (body != null) {
			connection.setDoOutput(true);
			connection.setRequestProperty("Content-Type", contentType);
			connection.setFixedLengthStreamingMode(body.getBytes(StandardCharsets.UTF_8).length);
		}
		return connection;
	}

	private static HttpResponse readResponse(HttpURLConnection connection, int code) throws IOException {
		InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
		String body = stream == null ? "" : readUtf8(stream);
		if (code >= 400) {
			if (!(code == 404 && absentStateEvent(connection))) {
				ru.rezvorck.valence.util.Logger.w("Http", connection.getRequestMethod() + " " + connection.getURL().getHost() + connection.getURL().getPath() + " -> " + code);
			}
		}
		return new HttpResponse(code, body, connection.getContentType());
	}

	private static boolean absentStateEvent(HttpURLConnection connection) {
		return "GET".equals(connection.getRequestMethod()) && connection.getURL().getPath().contains("/state/");
	}

	private static String readUtf8(InputStream in) throws IOException {
		try (InputStream stream = in) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			int read;
			while ((read = stream.read(buffer)) != -1) {
				if (out.size() + read > MAX_BODY_BYTES) {
					throw new IOException("response body exceeds " + MAX_BODY_BYTES + " bytes");
				}
				out.write(buffer, 0, read);
			}
			return out.toString(StandardCharsets.UTF_8.name());
		}
	}

	private static boolean isRedirect(int code) {
		return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
	}

	public HttpResponse upload(String url, Map<String, String> headers, File file, String contentType) throws IOException {
		HttpURLConnection connection = open("POST", url, headers, null, null, UPLOAD_READ_TIMEOUT_MS);
		connection.setDoOutput(true);
		connection.setRequestProperty("Content-Type", contentType);
		connection.setFixedLengthStreamingMode(file.length());
		try (InputStream in = new FileInputStream(file); OutputStream out = connection.getOutputStream()) {
			byte[] buffer = new byte[64 * 1024];
			int read;
			while ((read = in.read(buffer)) != -1) {
				out.write(buffer, 0, read);
			}
		}
		Logger.d(TAG, "POST upload " + file.length() + " bytes");
		return readResponse(connection, connection.getResponseCode());
	}

	public interface Progress {
		void onProgress(long done, long total);
	}

	public boolean download(String url, Map<String, String> headers, File target, long maxBytes) {
		return download(url, headers, target, maxBytes, null);
	}

	public boolean download(String url, Map<String, String> headers, File target, long maxBytes, @androidx.annotation.Nullable Progress progress) {
		return download(url, headers, target, maxBytes, progress, null);
	}

	public boolean download(String url, Map<String, String> headers, File target, long maxBytes, @androidx.annotation.Nullable Progress progress, @androidx.annotation.Nullable String label) {
		for (int attempt = 0; attempt < 2; attempt++) {
			retryWaits.set(0);
			int code = downloadOnce(url, headers, target, maxBytes, progress, label);
			if (code == 200) {
				return true;
			}
			boolean again = attempt == 0 && (code == 429 || code >= 500);
			if (!again) {
				return false;
			}
			long wait = Math.min(retryWaits.get() > 0 ? retryWaits.get() : 2000, 10000);
			try {
				Thread.sleep(wait);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return false;
	}

	private static long retryAfterMs(HttpURLConnection connection) {
		try (InputStream in = connection.getErrorStream()) {
			if (in == null) {
				return 0;
			}
			String body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\\"retry_after_ms\\\"\\s*:\\s*(\\d+)").matcher(body);
			return m.find() ? Long.parseLong(m.group(1)) : 0;
		} catch (IOException | RuntimeException e) {
			return 0;
		}
	}

	private final java.util.concurrent.atomic.AtomicLong retryWaits = new java.util.concurrent.atomic.AtomicLong();

	private int downloadOnce(String url, Map<String, String> headers, File target, long maxBytes, @androidx.annotation.Nullable Progress progress, @androidx.annotation.Nullable String label) {
		File part = new File(target.getPath() + ".part");
		int transfer = 0;
		try {
			HttpURLConnection connection = open("GET", url, headers, null, null, DEFAULT_READ_TIMEOUT_MS);
			connection.setRequestProperty("Accept", "image/*,*/*;q=0.8");
			int code = connection.getResponseCode();
			if (code < 200 || code >= 300) {
				long wait = code == 429 ? retryAfterMs(connection) : 0;
				Logger.w(TAG, "download failed " + redact(url) + ": HTTP " + code + (wait > 0 ? " (retry_after_ms " + wait + ")" : ""));
				if (wait > 0) {
					retryWaits.set(wait);
				}
				return code;
			}
			long expected = connection.getContentLength();
			try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(part)) {
				byte[] buffer = new byte[16 * 1024];
				long total = 0;
				long told = 0;
				int read;
				while ((read = in.read(buffer)) != -1) {
					total += read;
					if (total > maxBytes) {
					part.delete();
					return -1;
					}
					out.write(buffer, 0, read);
					if (transfer == 0 && (expected > NOTIFIED_BYTES || total > NOTIFIED_BYTES) && app != null) {
						transfer = ru.rezvorck.valence.media.TransferService.begin(app, label);
					}
					if (progress != null && total - told >= 64 * 1024) {
						told = total;
						progress.onProgress(total, expected);
					}
				}
				if (progress != null && told < total) {
					progress.onProgress(total, expected);
				}
			}
			if (!part.renameTo(target)) {
				part.delete();
				return -1;
			}
			return 200;
		} catch (IOException e) {
			Logger.w(TAG, "download failed " + redact(url) + ": " + e);
			part.delete();
			return -1;
		} finally {
			if (transfer != 0) {
				ru.rezvorck.valence.media.TransferService.end(transfer);
			}
		}
	}

	private static String redact(String url) {
		int query = url.indexOf('?');
		return query < 0 ? url : url.substring(0, query) + "?…";
	}
}
