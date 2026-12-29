package ru.rezvorck.valence.util;

import android.content.Context;
import ru.rezvorck.valence.util.Logger;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class Journal {
	public static final int FILE_BYTES = 1024 * 1024;

	public static final int COPIES = 4;
	private static final String FILE_NAME = "app.log";

	private static volatile Thread thread;
	private static volatile Process process;

	private Journal() {}

	public static synchronized void start(Context context) {
		if (thread != null) {
			return;
		}
		Context app = context.getApplicationContext();
		Thread started = new Thread(() -> run(app), "journal");
		started.setPriority(Thread.MIN_PRIORITY);
		thread = started;
		started.start();
	}

	public static synchronized void stop() {
		Thread current = thread;
		thread = null;
		Process running = process;
		if (running != null) {
			running.destroy();
		}
		if (current != null) {
			try {
				current.join(2000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	public static boolean running() {
		return thread != null;
	}

	public static void awaitDrained(long timeoutMs) {
		if (thread == null) {
			return;
		}
		try {
			Thread.sleep(Math.min(timeoutMs, 1500));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public static List<File> files(Context context) {
		List<File> out = new ArrayList<>();
		File dir = SharedFolder.get(context);
		for (int i = 0; i <= COPIES; i++) {
			File file = new File(dir, i == 0 ? FILE_NAME : FILE_NAME + "." + i);
			if (file.exists()) {
				out.add(file);
			}
		}
		return out;
	}

	public static long bytes(Context context) {
		long bytes = 0;
		for (File file : files(context)) {
			bytes += file.length();
		}
		return bytes;
	}

	public static void clear(Context context) {
		boolean again = thread != null;
		stop();
		for (File file : files(context)) {
			file.delete();
		}
		if (again) {
			start(context);
		}
	}

	private static void run(Context app) {
		Writer writer = null;
		try {
			writer = openWithRetry(app);
			if (writer == null) {
				return;
			}
			long written = new File(SharedFolder.get(app), FILE_NAME).length();

			writer.write("# journal started " + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd-MM HH:mm:ss")) + ", pid " + android.os.Process.myPid() + ", logcat *:I, folder " + SharedFolder.get(app) + "\n");
			writer.flush();

			process = new ProcessBuilder("logcat", "-v", "threadtime", "--pid=" + android.os.Process.myPid(), "*:I").redirectErrorStream(true).start();
			BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isEmpty() || noise(line)) {
					continue;
				}
				line = redact(line);
				writer.write(line);
				writer.write('\n');
				writer.flush();
				written += line.length() + 1;
				if (written >= FILE_BYTES) {
					writer.close();
					rotate(app);
					writer = open(app);
					written = 0;
				}
			}
		} catch (IOException | RuntimeException e) {
			Logger.w("Journal", "the journal stopped", e);
			try {
				Writer witness = writer != null ? writer : open(app);
				if (witness != null) {
					witness.write("# journal stopped: " + e + "\n");
					witness.close();
				}
			} catch (IOException | RuntimeException ignored) {
			}
			writer = null;
		} finally {
			process = null;
			if (writer != null) {
				try {
					writer.close();
				} catch (IOException ignored) {
				}
			}
		}
	}

	public static synchronized void crash(Context app, String thread, Throwable error) {
		String head = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")) + ' ' + android.os.Process.myPid() + ' ' + android.os.Process.myTid()
				+ " E Crash   : uncaught exception on thread " + thread + " (Valence " + CrashLog.version(app) + ", " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", android " + android.os.Build.VERSION.RELEASE + ", API " + android.os.Build.VERSION.SDK_INT + ")";
		java.io.StringWriter stack = new java.io.StringWriter();
		error.printStackTrace(new java.io.PrintWriter(stack));
		try {
			Writer writer = running() ? null : openWithRetry(app);
			if (writer != null) {
				writer.write(head + "\n" + stack + "\n");
				writer.close();
			}
		} catch (IOException | RuntimeException e) {
			android.util.Log.w("Journal", "the crash could not be written into the journal", e);
		}
	}

	public static synchronized String lastCrash(Context app) {
		java.util.regex.Pattern head = java.util.regex.Pattern.compile("^\\S+\\s+\\S+\\s+\\d+\\s+\\d+\\s+E\\s+Crash\\s*:\\s*uncaught exception");
		for (File file : files(app)) {
			List<String> lines;
			try {
				lines = java.nio.file.Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
			} catch (IOException e) {
				continue;
			}
			for (int i = lines.size() - 1; i >= 0; i--) {
				if (!head.matcher(lines.get(i)).matches()) {
					continue;
				}
				StringBuilder block = new StringBuilder(lines.get(i));
				for (int j = i + 1; j < lines.size(); j++) {
					String line = lines.get(j);
					if (line.isEmpty() || (!line.startsWith("\t") && !line.startsWith("Caused by") && !line.startsWith("\t..."))) {
						break;
					}
					block.append('\n').append(line);
				}
				return block.toString();
			}
		}
		return null;
	}

	private static Writer openWithRetry(Context app) {
		for (int attempt = 0; attempt < 5; attempt++) {
			try {
				Writer writer = open(app);
				if (writer != null) {
					return writer;
				}
			} catch (IOException e) {
				Logger.w("Journal", "the journal file is not ready (attempt " + (attempt + 1) + ")", e);
			}
			try {
				Thread.sleep(1000);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return null;
			}
		}
		return null;
	}

	private static final String[] NOISE = {"AdrenoGLES", "OplusCamera", "OplusFramework", "OplusBracket", "OplusStatistics", "OplusScroll", "OplusBattery",
		"OplusCustomize", "OplusInputMethod", "libc", "Quality", "VRI[", "SurfaceControl", "BLASTBufferQueue", "OpenGLRenderer", "WindowOnBackDispatcher",
		"chatty", "ViewRootImpl", "InputMethod", "ImeTracker", "HandWritingStubImpl", "ActivityThread", "DynamicFramerate", "AAudio", "libEGL",
		"cr_VideoCapture", "CameraManagerGlobal", "ListServiceUtils", "SchedAssist", "DynamiteModule", "LibraryVersion", "GoogleApiManager",
		"TfLite", "tflite", "TFLite", "MLKit", "TRuntime", "FirebaseApp", "FeatureFlagsImpl", "ezvorck.valence", "Compiler", "ProfileSaver",
		"Theme", "HwViewRootImpl", "OpenGLRenderer", "AudioTrack", "AudioManager", "AudioFlinger", "VideoCapabilities", "CCodec", "Codec2",
		"MediaCodec", "BufferQueue", "Gralloc", "Grafika", "SurfaceView", "View", "InputEventReceiver", "InputTransport", "HandWritingStub",
		"ImeTracker", "InsetsController", "AutofillManager", "ContentCaptureHelper", "Looper", "Choreographer", "HWUI", "skia", "Parcel",
		"zygote", "nativeloader", "nativeloader", "art", "art::", "DexFile", "oat", "OatFile", "ClassLinker", "jit", "WaitForGc", "BackgroundDex",
		"DexManager", "BaseDexClassLoader", "ClassLoaderContext", "ziparchive", "libziparchive", "FINISHED", "VMRuntime", "Runtime",
		"native", "chromium", "cr_", "RemoteModelUtils", "FinalizerDaemon", "FirebaseInitProvider", "AssistStructure", "ImeBackDispatcher", "RemoteInputConnectionImpl",
		"WebViewFactory", "CameraManagerExtImpl",
		"oplus.android.", "OneTrace", "OplusFeatureCache", "AdrenoUtils", "OplusExSystemServiceHelper",
		"MediaPlayer", "AudioRecord", "AudioSystem", "AudioEffect", "AudioStreamBuilder", "AudioStreamLegacy", "AudioCapabilities", "BpBinder", "qdgralloc",
		"CameraManager", "CameraDeviceImplExtImpl", "CameraDevice", "ConnectivityManager", "System.err", "DecorView[]", "SelectActionModeHelper",
		"androidtc", "MessageQueue"};

	private static final java.util.regex.Pattern HEAD = java.util.regex.Pattern.compile("^\\S+\\s+\\S+\\s+\\d+\\s+\\d+\\s+[VDIWEF]\\s+([^:]*):");

	private static final java.util.regex.Pattern SECRET_VALUE = java.util.regex.Pattern.compile(
			"(?i)\\b(access_token|refresh_token|logout_token|join_request|token|secret|password|passphrase|pushkey|api_key)=([^\\s&\"']+)");

	private static String redact(String line) {
		return SECRET_VALUE.matcher(line).replaceAll("$1=<redacted>");
	}

	private static boolean noise(String line) {
		java.util.regex.Matcher head = HEAD.matcher(line);
		if (!head.find()) {
			return false;
		}
		String tag = head.group(1).trim();
		for (String prefix : NOISE) {
			if (tag.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	private static Writer open(Context app) throws IOException {
		File file = new File(SharedFolder.get(app), FILE_NAME);
		if (file.length() >= FILE_BYTES) {
			rotate(app);
		}
		return new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8);
	}

	private static void rotate(Context app) {
		File dir = SharedFolder.get(app);
		try {
			new File(dir, FILE_NAME + "." + COPIES).delete();
			for (int i = COPIES - 1; i >= 1; i--) {
				File from = new File(dir, FILE_NAME + (i == 1 ? "" : "." + (i - 1)));
				File to = new File(dir, FILE_NAME + "." + i);
				if (!from.exists()) {
					continue;
				}
				java.nio.file.Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			try (FileOutputStream truncate = new FileOutputStream(new File(dir, FILE_NAME), false)) {
			}
		} catch (IOException | RuntimeException e) {
			Logger.w("Journal", "the journal could not be rotated", e);
		}
	}

	public static String tail(File file, int bytes) {
		long length = file.length();
		int from = (int) Math.max(0, length - bytes);
		try (InputStream in = new FileInputStream(file)) {
			byte[] all = in.readAllBytes();
			if (all.length <= from) {
				return "";
			}
			String text = new String(all, from, all.length - from, StandardCharsets.UTF_8);
			int newline = from > 0 ? text.indexOf('\n') : -1;
			return newline >= 0 ? text.substring(newline + 1) : text;
		} catch (IOException | RuntimeException e) {
			return "";
		}
	}
}
