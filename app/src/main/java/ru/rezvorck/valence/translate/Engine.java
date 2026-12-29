package ru.rezvorck.valence.translate;

import android.content.Context;

import java.util.List;

/** The translation engine as the app sees it; the implementation ships as a downloadable module (see Module). Callbacks arrive on the main thread. */
public interface Engine {

	interface Callback {
		default void downloading() {}

		void done(String text, String languageName);

		void failed(String reason);
	}

	record Model(String tag, String name, long bytes) {}

	String SAME_LANGUAGE = "same";
	String UNSUPPORTED = "unsupported";
	String UNIDENTIFIED = "unidentified";
	String DOWNLOAD_FAILED = "download";
	String FAILED = "failed";

	boolean supports(String tag);

	List<String> languages();

	/** Translates into the target language: the source language is identified on the device, a missing model is downloaded (Wi-Fi only when asked). */
	void translate(Context context, String text, String targetTag, boolean wifiOnly, Callback callback);

	void models(Context context, Models then);

	interface Models {
		void got(List<Model> models, long bytes);
	}

	void download(Context context, String tag, boolean wifiOnly, Runnable done, Failure failed);

	void delete(String tag, Runnable done, Failure failed);

	/** Deletes every downloaded model and their folder: the module's switch-off. */
	void deleteAll(Context context, Runnable done, Failure failed);

	interface Failure {
		void failed(Exception error);
	}
}
