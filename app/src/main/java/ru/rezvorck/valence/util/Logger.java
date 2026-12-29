package ru.rezvorck.valence.util;

import android.content.Context;
import android.util.Log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class Logger {
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
	private static final int MAX_LINE = 4000;
	private static final RingBuffer<String> RECENT = new RingBuffer<>(600);
	private static volatile boolean verbose = true;

	private static volatile boolean enabled;

	private Logger() {}

	public static void setVerbose(boolean value) {
		verbose = value;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
	}

	public static boolean enabled() {
		return enabled;
	}

	public static void startJournal(Context context) {
		Journal.start(context);
	}

	public static void stopJournal() {
		Journal.stop();
	}

	public static void awaitDrained(long timeoutMs) {
		Journal.awaitDrained(timeoutMs);
	}

	public static List<java.io.File> files(Context context) {
		return Journal.files(context);
	}

	public static long filesBytes(Context context) {
		return Journal.bytes(context);
	}

	public static void clearFiles(Context context) {
		Journal.clear(context);
	}

	public static void d(String tag, String message) {
		if (verbose && enabled) {
			Log.d(tag, message);
			record("D", tag, message, null);
		}
	}

	public static void i(String tag, String message) {
		if (enabled) {
			Log.i(tag, message);
			record("I", tag, message, null);
		}
	}

	public static void w(String tag, String message) {
		if (enabled) {
			Log.w(tag, message);
			record("W", tag, message, null);
		}
	}

	public static void w(String tag, String message, Throwable error) {
		if (enabled) {
			Log.w(tag, message, error);
			record("W", tag, message, error);
		}
	}

	public static void e(String tag, String message, Throwable error) {
		if (enabled) {
			Log.e(tag, message, error);
			record("E", tag, message, error);
		}
	}

	public static List<String> recent() {
		return RECENT.snapshot();
	}

	public static String time(long epochMs) {
		return java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm"));
	}

	private static void record(String level, String tag, String message, Throwable error) {
		StringBuilder line = new StringBuilder(128)
				.append(LocalTime.now().format(TIME)).append(' ')
				.append(level).append('/').append(tag).append(": ").append(message);
		if (error != null) {
			StringWriter stack = new StringWriter();
			error.printStackTrace(new PrintWriter(stack));
			line.append('\n').append(stack);
		}
		String text = line.length() > MAX_LINE ? line.substring(0, MAX_LINE) + "…" : line.toString();
		RECENT.add(text);
	}
}
