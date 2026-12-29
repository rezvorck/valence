package ru.rezvorck.valence.translate.mlkit;

import android.content.Context;

import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.common.sdkinternal.model.ModelFileHelper;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ru.rezvorck.valence.translate.Engine;

public final class MlKitEngine implements Engine {
	private static final String TAG = "Translate";

	private static volatile boolean initialized;

	private static synchronized void ensureInitialized(Context context) {
		if (initialized) {
			return;
		}
		ru.rezvorck.valence.util.Logger.i(TAG, "ML Kit is initialized by hand with its four registrars");
		com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(context.getApplicationContext(), java.util.List.of(
				new com.google.mlkit.common.internal.CommonComponentRegistrar(),
				new com.google.mlkit.nl.translate.NaturalLanguageTranslateRegistrar(),
				new com.google.mlkit.nl.languageid.internal.LanguageIdRegistrar(),
				new com.google.mlkit.nl.languageid.thin.internal.ThinLanguageIdRegistrar()));
		initialized = true;
	}

	@Override
	public boolean supports(String tag) {
		return TranslateLanguage.fromLanguageTag(tag) != null;
	}

	@Override
	public List<String> languages() {
		List<String> tags = new ArrayList<>(TranslateLanguage.getAllLanguages());
		tags.sort((a, b) -> name(a).compareToIgnoreCase(name(b)));
		return tags;
	}

	private static String name(String tag) {
		Locale locale = Locale.forLanguageTag(tag);
		String name = locale.getDisplayLanguage(locale);
		return name == null || name.isEmpty() ? tag : name;
	}

	@Override
	public void models(Context context, Models then) {
		ensureInitialized(context);
		long bytes = modelBytes(context);
		RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class)
				.addOnSuccessListener(models -> {
					List<Model> out = new ArrayList<>();
					ModelFileHelper helper = new ModelFileHelper(com.google.mlkit.common.sdkinternal.MlKitContext.getInstance());
					for (TranslateRemoteModel model : models) {
						out.add(new Model(model.getLanguage(), name(model.getLanguage()), bytes(modelFolder(helper, model))));
					}
					out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
					StringBuilder weighed = new StringBuilder();
					for (Model model : out) {
						weighed.append(model.name()).append(' ').append(model.bytes()).append(" bytes; ");
					}
					ru.rezvorck.valence.util.Logger.i(TAG, "the models on the device: " + weighed + "the whole folder " + bytes + " bytes");
					then.got(out, bytes);
				})
				.addOnFailureListener(e -> {
					ru.rezvorck.valence.util.Logger.w(TAG, "the models could not be read", e);
					then.got(new ArrayList<>(), 0);
				});
	}

	private static long modelBytes(Context context) {
		long total = 0;
		File root = context.getApplicationContext().getNoBackupFilesDir();
		File[] files = root == null ? null : root.listFiles();
		if (files != null) {
			for (File file : files) {
				if (file.getName().startsWith("com.google.mlkit.")) {
					total += bytes(file);
				}
			}
		}
		return total;
	}

	private static File modelFolder(ModelFileHelper helper, TranslateRemoteModel model) {
		try {
			return helper.getModelDir(model.getModelNameForBackend(), model.getModelType());
		} catch (com.google.mlkit.common.MlKitException | RuntimeException e) {
			return null;
		}
	}

	private static long bytes(File directory) {
		long total = 0;
		File[] files = directory == null ? null : directory.listFiles();
		if (files != null) {
			for (File file : files) {
				total += file.isDirectory() ? bytes(file) : file.length();
			}
		}
		return total;
	}

	@Override
	public void download(Context context, String tag, boolean wifiOnly, Runnable done, Failure failed) {
		ensureInitialized(context);
		RemoteModelManager.getInstance().download(new TranslateRemoteModel.Builder(tag).build(), conditions(wifiOnly))
				.addOnSuccessListener((OnSuccessListener<Void>) v -> done.run())
				.addOnFailureListener(e -> {
					ru.rezvorck.valence.util.Logger.w(TAG, "the model could not be downloaded", e);
					failed.failed(e);
				});
	}

	@Override
	public void delete(String tag, Runnable done, Failure failed) {
		TranslateRemoteModel model = new TranslateRemoteModel.Builder(tag).build();
		RemoteModelManager.getInstance().deleteDownloadedModel(model)
				.addOnSuccessListener((OnSuccessListener<Void>) v -> {
					ModelFileHelper helper = new ModelFileHelper(com.google.mlkit.common.sdkinternal.MlKitContext.getInstance());
					wipe(modelFolder(helper, model));
					done.run();
				})
				.addOnFailureListener(e -> {
					ru.rezvorck.valence.util.Logger.w(TAG, "the model could not be deleted", e);
					failed.failed(e);
				});
	}

	@Override
	public void deleteAll(Context context, Runnable done, Failure failed) {
		ensureInitialized(context);
		Context app = context.getApplicationContext();
		RemoteModelManager manager = RemoteModelManager.getInstance();
		manager.getDownloadedModels(TranslateRemoteModel.class)
				.addOnSuccessListener(models -> {
					List<com.google.android.gms.tasks.Task<Void>> tasks = new ArrayList<>();
					for (TranslateRemoteModel model : models) {
						tasks.add(manager.deleteDownloadedModel(model));
					}
					com.google.android.gms.tasks.Tasks.whenAll(tasks)
							.addOnSuccessListener((OnSuccessListener<Void>) v -> wipeAll(app, models.size(), done))
							.addOnFailureListener(e -> {
							ru.rezvorck.valence.util.Logger.w(TAG, "some models could not be deleted", e);
							wipeAll(app, models.size(), done);
						});
				})
				.addOnFailureListener(e -> {
						ru.rezvorck.valence.util.Logger.w(TAG, "the models could not be read", e);
						wipeAll(app, 0, done);
				});
	}

	private static void wipeAll(Context app, int registered, Runnable done) {
		File folder = new File(app.getNoBackupFilesDir(), "com.google.mlkit.translate.models");
		long bytes = bytes(folder);
		wipe(folder);
		wipe(app.getDir("modelDir", Context.MODE_PRIVATE));
		ru.rezvorck.valence.util.Logger.i(TAG, "every model is deleted: " + registered + " registered, the folder " + bytes + " bytes");
		if (done != null) {
			done.run();
		}
	}

	private static void wipe(File folder) {
		if (folder != null && folder.exists() && !deleteTree(folder)) {
			ru.rezvorck.valence.util.Logger.w(TAG, "the folder could not be deleted: " + folder.getName());
		}
	}

	private static boolean deleteTree(File file) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children) {
				if (!deleteTree(child)) {
					return false;
				}
			}
		}
		return file.delete();
	}

	private static DownloadConditions conditions(boolean wifiOnly) {
		DownloadConditions.Builder builder = new DownloadConditions.Builder();
		if (wifiOnly) {
			builder.requireWifi();
		}
		return builder.build();
	}

	@Override
	public void translate(Context context, String text, String target, boolean wifiOnly, Callback callback) {
		ensureInitialized(context);
		String targetName = name(target);
		LanguageIdentifier identifier = LanguageIdentification.getClient(new LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.5f).build());
		identifier.identifyLanguage(text)
				.addOnSuccessListener((OnSuccessListener<String>) tag -> {
					identifier.close();
					String source = tag == null || tag.equals("und") ? null : TranslateLanguage.fromLanguageTag(tag);
					if (source == null) {
						ru.rezvorck.valence.util.Logger.i(TAG, "the language is not identified");
						callback.failed(UNIDENTIFIED);
						return;
					}
					ru.rezvorck.valence.util.Logger.i(TAG, "the language is identified: " + source);
					if (source.equals(target)) {
						callback.failed(SAME_LANGUAGE);
						return;
					}
					TranslatorOptions options = new TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build();
					com.google.mlkit.nl.translate.Translator translator = Translation.getClient(options);

					TranslateRemoteModel sourceModel = new TranslateRemoteModel.Builder(source).build();
					TranslateRemoteModel model = new TranslateRemoteModel.Builder(target).build();
					RemoteModelManager.getInstance().isModelDownloaded(sourceModel)
							.addOnSuccessListener((OnSuccessListener<Boolean>) sourcePresent -> {
								RemoteModelManager.getInstance().isModelDownloaded(model)
										.addOnSuccessListener((OnSuccessListener<Boolean>) present -> {
											if (!(sourcePresent && present)) {
												callback.downloading();
											}
											translator.downloadModelIfNeeded(conditions(wifiOnly))
													.addOnSuccessListener((OnSuccessListener<Void>) v -> translate(translator, text, targetName, callback))
													.addOnFailureListener(e -> {
														ru.rezvorck.valence.util.Logger.w(TAG, "the model could not be downloaded", e);
														translator.close();
														callback.failed(DOWNLOAD_FAILED);
													});
										})
										.addOnFailureListener(e -> modelsUnread(translator, callback, e));
							})
							.addOnFailureListener(e -> modelsUnread(translator, callback, e));
				})
				.addOnFailureListener(e -> {
					ru.rezvorck.valence.util.Logger.w(TAG, "the language could not be identified", e);
					identifier.close();
					callback.failed(UNIDENTIFIED);
				});
	}

	private static void modelsUnread(com.google.mlkit.nl.translate.Translator translator, Callback callback, Exception e) {
		ru.rezvorck.valence.util.Logger.w(TAG, "the models could not be read", e);
		translator.close();
		callback.failed(DOWNLOAD_FAILED);
	}

	private static void translate(com.google.mlkit.nl.translate.Translator translator, String text, String languageName, Callback callback) {
		translator.translate(text)
				.addOnSuccessListener((OnSuccessListener<String>) translated -> {
					translator.close();
					ru.rezvorck.valence.util.Logger.i(TAG, "translated into " + languageName + ": " + translated.length() + " chars");
					callback.done(translated, languageName);
				})
				.addOnFailureListener(e -> {
					ru.rezvorck.valence.util.Logger.w(TAG, "the translation failed", e);
					translator.close();
					callback.failed(FAILED);
				});
	}
}
