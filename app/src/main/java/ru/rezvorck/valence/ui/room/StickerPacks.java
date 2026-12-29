package ru.rezvorck.valence.ui.room;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.crypto.EncryptedFile;
import ru.rezvorck.valence.data.StickerItemEntity;
import ru.rezvorck.valence.data.StickerPackEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.net.HttpResponse;
import ru.rezvorck.valence.util.Logger;

public final class StickerPacks {
	private static final String TAG = "Stickers";
	private static final long MAX_BYTES = 4L * 1024 * 1024;

	private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

	public record Source(String name, String prefix, String base, String linkPattern, String imagePattern) {
		public boolean pages() {
			return imagePattern != null;
		}

		public String searchUrl(String query, int page) {
			return pages() ? base + "/search?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8) + "&page=" + page : base + "/index.php";
		}

		public String packPage(String slug) {
			return base + "/pack/" + slug;
		}

		public String absolute(String address) {
			return address.startsWith("https://") || address.startsWith("http://") ? address : base + "/" + address;
		}
	}

	private static String linksOf(String base) {
		URI uri = URI.create(base);
		String path = uri.getPath().replaceAll("/[a-z]{2}$", "");
		return "href=\"(?:" + Pattern.quote("https://" + uri.getHost()) + ")?(?:" + Pattern.quote(path) + ")?/(?:[a-z]{2})/pack/([^\"]+)";
	}

	public static final Source OWN = new Source("rezvorck.ru", "rz-", "https://valence.rezvorck.ru/stickers", null, null);

	public static final Source LOCAL = new Source("local", "lo-", "", null, null);

	public static final Source CLOUD = new Source("stickers.cloud", "sc-", "https://stickers.cloud/en", linksOf("https://stickers.cloud/en"),
			"https://img\\.stickers\\.cloud/packs/[A-Za-z0-9-]+/webp/(?:static|animated)/[A-Za-z0-9-]+\\.webp");

	public static final List<Source> ALL = List.of(OWN, CLOUD);

	private static final long MAX_ARCHIVE_BYTES = 48L * 1024 * 1024;
	private static final long MAX_ENTRY_BYTES = 4L * 1024 * 1024;
	private static final int MAX_ENTRIES = 600;
	private static final Pattern SLUG = Pattern.compile("[A-Za-z0-9_-]{1,64}");
	private static final Pattern PICTURE = Pattern.compile(".*\\.(webp|png)", Pattern.CASE_INSENSITIVE);
	private static final Pattern TITLE = Pattern.compile("<bdi[^>]*>([^<]+)</bdi>");
	private static final Pattern AUTHOR = Pattern.compile("list-pack-author[^>]*>.*?<bdi[^>]*>([^<]+)</bdi>", Pattern.DOTALL);
	private static final Pattern OG_TITLE = Pattern.compile("property=\"og:title\" content=\"([^\"]+?)(?: stickers for [^\"]*)?\"");

	private StickerPacks() {}

	public record Found(Source source, String slug, String title, String icon, String author, String archive) {}

	public record Remote(String id, String title, List<RemoteSticker> stickers, List<Remote> others, File folder) {}

	public record RemoteSticker(String emoji, String url, int width, int height, long size) {}

	public static void search(AppContainer container, String query, int page, Consumer<List<Found>> then, Consumer<String> failed) {
		List<Source> sources = ALL;
		List<Found>[] results = new List[sources.size()];
		String[] errors = new String[sources.size()];
		java.util.concurrent.atomic.AtomicInteger left = new java.util.concurrent.atomic.AtomicInteger(sources.size());
		for (int i = 0; i < sources.size(); i++) {
			final Source source = sources.get(i);
			final int at = i;
			container.executors().network.execute(() -> {
				try {
					results[at] = source.pages() ? searchPages(container, source, query, page) : searchCatalogue(container, source, query);
				} catch (IOException | RuntimeException e) {
					errors[at] = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
					Logger.w(TAG, "the search of " + source.name() + " failed", e);
					results[at] = List.of();
				}
				if (left.decrementAndGet() == 0) {
					List<Found> all = new ArrayList<>();
					StringBuilder counts = new StringBuilder();
					boolean none = true;
					for (int j = 0; j < sources.size(); j++) {
						all.addAll(results[j]);
						if (!results[j].isEmpty() || errors[j] == null) {
							counts.append(counts.length() == 0 ? "" : ", ").append(results[j].size()).append(" of ").append(sources.get(j).name());
						}
						none &= errors[j] != null;
					}
					Logger.i(TAG, "the search \"" + query.length() + " chars\", page " + page + ": " + all.size() + " pack(s)" + (counts.length() == 0 ? "" : " (" + counts + ")"));
					if (none) {
						String message = errors[0] == null ? "" : errors[0];
						container.executors().postToMain(() -> failed.accept(message));
					} else {
						container.executors().postToMain(() -> then.accept(all));
					}
				}
			});
		}
	}

	private static List<Found> searchPages(AppContainer container, Source source, String query, int page) throws IOException {
		HttpResponse answer = container.http().get(source.searchUrl(query, page), Map.of("User-Agent", USER_AGENT, "Accept", "text/html"), 5);
		if (!answer.isSuccessful()) {
			throw new IOException("the search page answered " + answer.code());
		}
		return parseSearch(answer.body(), source);
	}

	private static volatile String catalogue;
	private static volatile long catalogueAt;

	private static List<Found> searchCatalogue(AppContainer container, Source source, String query) throws IOException {
		String json = catalogue;
		if (json == null || System.currentTimeMillis() - catalogueAt > 3 * 60_000L) {
			HttpResponse answer = container.http().get(source.searchUrl(query, 1), Map.of("Accept", "application/json"), 5);
			if (!answer.isSuccessful()) {
				HttpResponse fallback = container.http().get(source.base() + "/index.json", Map.of("Accept", "application/json"), 5);
				if (!fallback.isSuccessful()) {
					throw new IOException("the catalogue answered " + answer.code());
				}
				answer = fallback;
			}
			json = answer.body();
			catalogue = json;
			catalogueAt = System.currentTimeMillis();
		}
		return parseCatalogue(json, source, query);
	}

	public static void fetch(AppContainer container, Found found, Consumer<Remote> then, Consumer<String> failed) {
		container.executors().network.execute(() -> {
			try {
				Remote remote = found.archive() == null ? page(container, found) : archive(container, found);

				rememberLink(container, remote, linkOf(found));
				container.executors().postToMain(() -> then.accept(remote));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the pack could not be read", e);
				container.executors().postToMain(() -> failed.accept(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
			}
		});
	}

	private static String linkOf(Found found) {
		return found.archive() != null ? found.archive() : found.source().packPage(found.slug());
	}

	private static void rememberLink(AppContainer container, Remote remote, String link) {
		if (link == null || remote.id() == null) {
			return;
		}
		container.settings().setPackLink(remote.id(), link);
		for (Remote other : remote.others()) {
			container.settings().setPackLink(other.id(), link);
		}
	}

	private static final Pattern CLOUD_PAGE = Pattern.compile("https?://(?:www\\.)?stickers\\.cloud/(?:[a-z]{2}/)?pack/([A-Za-z0-9_-]+)/?");

	public static String installedIdOf(String link) {
		if (link == null) {
			return null;
		}
		if (link.endsWith(".zip")) {
			String file = link.substring(link.lastIndexOf('/') + 1);
			String slug = file.substring(0, file.length() - 4);
			return SLUG.matcher(slug).matches() ? OWN.prefix() + slug : null;
		}
		Matcher page = CLOUD_PAGE.matcher(link);
		return page.matches() ? CLOUD.prefix() + page.group(1) : null;
	}

	public static void openLink(AppContainer container, String link, String name, Consumer<Remote> then, Consumer<String> failed) {
		String title = name == null || name.isBlank() ? null : name;
		if (link.endsWith(".zip")) {
			String file = link.substring(link.lastIndexOf('/') + 1);
			String slug = file.substring(0, file.length() - 4);
			if (!SLUG.matcher(slug).matches()) {
				slug = "pack";
			}
			fetch(container, new Found(OWN, slug, title == null ? slug : title, "", "", link), then, failed);
			return;
		}
		Matcher page = CLOUD_PAGE.matcher(link);
		if (page.matches()) {
			String slug = page.group(1);
			fetch(container, new Found(CLOUD, slug, title == null ? slug : title, "", "", null), then, failed);
			return;
		}
		pasted(container, link, then, failed);
	}

	private static Remote page(AppContainer container, Found found) throws IOException {
		HttpResponse answer = container.http().get(found.source().packPage(found.slug()), Map.of("User-Agent", USER_AGENT, "Accept", "text/html"), 5);
		if (!answer.isSuccessful()) {
			throw new IOException("the pack page answered " + answer.code());
		}
		return parsePack(answer.body(), found.source(), found.slug());
	}

	private static Remote archive(AppContainer container, Found found) throws IOException {
		File zip = temp("pack-" + found.slug(), ".zip");
		try {
			if (!container.http().download(found.archive(), Map.of("Accept", "application/zip"), zip, MAX_ARCHIVE_BYTES)) {
				throw new IOException("the archive did not come");
			}
			File folder = new File(new File(ValenceApp.context().getCacheDir(), "stickers"), found.slug());
			Remote remote = readArchive(zip, found.source(), found.slug(), found.title(), folder);
			Logger.i(TAG, "the archive of " + found.source().name() + " is unpacked: " + remote.stickers().size() + " sticker(s)");
			return remote;
		} finally {
			zip.delete();
		}
	}

	public static void importArchive(AppContainer container, android.net.Uri uri, Consumer<Remote> then, Consumer<String> failed) {
		container.executors().io.execute(() -> {
			File zip = null;
			String slug = slug(displayName(uri));
			File folder = new File(new File(ValenceApp.context().getCacheDir(), "stickers"), slug);
			try {
				zip = temp("pack-" + slug, ".zip");
				try (InputStream in = ValenceApp.context().getContentResolver().openInputStream(uri); OutputStream out = Files.newOutputStream(zip.toPath())) {
					if (in == null) {
						throw new IOException("the file did not open");
					}
					byte[] buffer = new byte[32 * 1024];
					long total = 0;
					int read;
					while ((read = in.read(buffer)) > 0) {
						total += read;
						if (total > MAX_ARCHIVE_BYTES) {
							throw new IOException("the archive is too big");
						}
						out.write(buffer, 0, read);
					}
				}
				Remote remote = readArchive(zip, LOCAL, slug, title(displayName(uri)), folder);
				Logger.i(TAG, "a local archive is unpacked: " + remote.stickers().size() + " sticker(s)");
				container.executors().postToMain(() -> then.accept(remote));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the local archive could not be read", e);
				deleteTree(folder);
				String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
				container.executors().postToMain(() -> failed.accept(message));
			} finally {
				if (zip != null) {
					zip.delete();
				}
			}
		});
	}

	private static String displayName(android.net.Uri uri) {
		try (android.database.Cursor cursor = ValenceApp.context().getContentResolver().query(uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
			if (cursor != null && cursor.moveToFirst()) {
				String name = cursor.getString(0);
				if (name != null && !name.isEmpty()) {
					return name;
				}
			}
		} catch (RuntimeException e) {
		}
		return "pack.zip";
	}

	private static String slug(String fileName) {
		String slug = fileName.replaceAll("\\.[A-Za-z0-9]+$", "").replaceAll("[^A-Za-z0-9_-]", "-").replaceAll("-{2,}", "-").replaceAll("^-+|-+$", "");
		if (slug.isEmpty()) {
			slug = "pack";
		}
		return slug.length() > 64 ? slug.substring(0, 64) : slug;
	}

	private static String title(String fileName) {
		return fileName.replaceAll("\\.[A-Za-z0-9]+$", "");
	}

	public static void pasted(AppContainer container, String address, Consumer<Remote> then, Consumer<String> failed) {
		container.executors().network.execute(() -> {
			try {
				Remote remote = whatsapp(container, address);
				rememberLink(container, remote, address);
				container.executors().postToMain(() -> then.accept(remote));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the pack could not be read", e);
				container.executors().postToMain(() -> failed.accept(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
			}
		});
	}

	private static Remote whatsapp(AppContainer container, String address) throws IOException {
		HttpResponse answer = container.http().get(address, Map.of("Accept", "application/json"));
		JsonObject json = Json.parse(answer.body()).asObject();
		List<Remote> packs = new ArrayList<>();
		for (Json item : json.arrayOr("sticker_packs", Json.array()).values()) {
			JsonObject pack = item.asObject();
			List<RemoteSticker> stickers = new ArrayList<>();
			for (Json one : pack.arrayOr("stickers", Json.array()).values()) {
				JsonObject sticker = one.asObject();
				String image = sticker.stringOr("image_url", null);
				if (image == null || !image.startsWith("https://")) {
					continue;
				}
				String emojis = sticker.stringOr("emojis", "");
				stickers.add(new RemoteSticker(emojis.isEmpty() ? "🙂" : emojis.substring(0, emojis.offsetByCodePoints(0, 1)), image, 512, 512, 0));
			}
			packs.add(new Remote("wa-" + sha(address + pack.stringOr("identifier", "pack")), pack.stringOr("name", "WhatsApp"), stickers, List.of(), null));
		}
		if (packs.isEmpty()) {
			throw new IOException("no sticker_packs");
		}
		Remote first = packs.get(0);
		return new Remote(first.id(), first.title(), first.stickers(), packs.subList(1, packs.size()), null);
	}

	public static Remote readArchive(File zip, Source source, String slug, String fallbackTitle, File folder) throws IOException {
		if (!SLUG.matcher(slug).matches()) {
			throw new IOException("not a pack name: " + slug);
		}
		deleteTree(folder);
		if (!folder.isDirectory() && !folder.mkdirs()) {
			throw new IOException("the folder could not be made");
		}
		Map<String, File> pictures = new TreeMap<>();
		String contents = null;
		try (ZipFile archive = new ZipFile(zip)) {
			Enumeration<? extends ZipEntry> entries = archive.entries();
			int count = 0;
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				if (entry.isDirectory()) {
					continue;
				}
				if (++count > MAX_ENTRIES) {
					throw new IOException("too many files in the archive");
				}
				String name = entry.getName();
				String base = name.substring(name.lastIndexOf('/') + 1);
				if (base.isEmpty() || name.contains("..") || name.contains("\\") || name.startsWith("/") || entry.getSize() > MAX_ENTRY_BYTES) {
					continue;
				}
				boolean manifest = base.equals("contents.json");
				if (!manifest && !PICTURE.matcher(base).matches() || manifest && contents != null || !manifest && pictures.containsKey(base)) {
					continue;
				}
				File out = new File(folder, manifest ? "contents.json" : "picture-" + String.format(Locale.ROOT, "%03d", pictures.size()) + "-" + base);
				try (InputStream in = archive.getInputStream(entry); OutputStream sink = Files.newOutputStream(out.toPath())) {
					byte[] buffer = new byte[16 * 1024];
					long total = 0;
					int read;
					while ((read = in.read(buffer)) > 0) {
						total += read;
						if (total > MAX_ENTRY_BYTES) {
							throw new IOException("a file of the archive is too big");
						}
						sink.write(buffer, 0, read);
					}
				}
				if (manifest) {
					contents = Files.readString(out.toPath(), StandardCharsets.UTF_8);
				} else {
					pictures.put(base, out);
				}
			}
		} catch (java.util.zip.ZipException e) {
			throw new IOException("not an archive: " + e.getMessage());
		}
		if (pictures.isEmpty()) {
			throw new IOException("no pictures in the archive");
		}
		String title = fallbackTitle == null || fallbackTitle.isEmpty() ? slug : fallbackTitle;
		List<RemoteSticker> stickers = new ArrayList<>();
		List<String> listed = new ArrayList<>();
		List<String> emojis = new ArrayList<>();
		if (contents != null) {
			JsonObject pack = Json.parse(contents).asObject().arrayOr("sticker_packs", Json.array()).values().stream().findFirst().map(Json::asObject).orElse(null);
			if (pack != null) {
				String name = pack.stringOr("name", "");
				if (!name.isEmpty()) {
					title = name;
				}
				String trayFile = pack.stringOr("tray_image_file", "");
				if (!trayFile.isEmpty()) {
					pictures.remove(trayFile.substring(trayFile.lastIndexOf('/') + 1));
				}
				for (Json item : pack.arrayOr("stickers", Json.array()).values()) {
					JsonObject sticker = item.asObject();
					String file = sticker.stringOr("image_file", "");
					listed.add(file.substring(file.lastIndexOf('/') + 1));
					StringBuilder emoji = new StringBuilder();
					for (Json one : sticker.arrayOr("emojis", Json.array()).values()) {
						if (one.isString() && emoji.length() < 12) {
							emoji.append(one.asString());
						}
					}
					emojis.add(emoji.toString());
				}
			}
		}
		for (int i = 0; i < listed.size(); i++) {
			File picture = pictures.remove(listed.get(i));
			if (picture != null) {
				stickers.add(local(picture, i < emojis.size() ? emojis.get(i) : ""));
			}
		}
		for (File picture : new ArrayList<>(pictures.values())) {
			stickers.add(local(picture, ""));
		}
		return new Remote(source.prefix() + slug, title, stickers, List.of(), folder);
	}

	private static RemoteSticker local(File picture, String emoji) {
		return new RemoteSticker(emoji.isEmpty() ? "🙂" : emoji, picture.toURI().toString(), 512, 512, picture.length());
	}

	public static File localFile(String url) {
		if (url == null || !url.startsWith("file:")) {
			return null;
		}
		return new File(URI.create(url));
	}

	public static void deleteTree(File folder) {
		if (folder == null || !folder.exists()) {
			return;
		}
		File[] children = folder.listFiles();
		if (children != null) {
			for (File child : children) {
				deleteTree(child);
			}
		}
		if (!folder.delete()) {
			folder.deleteOnExit();
		}
	}

	public static List<Found> parseCatalogue(String json, Source source, String query) {
		List<Found> out = new ArrayList<>();
		Json root = Json.parse(json);
		Iterable<Json> packs = root.isArray() ? root.asArray().values() : root.asObject().arrayOr("packs", Json.array()).values();
		for (Json item : packs) {
			JsonObject pack = item.asObject();
			String slug = pack.stringOr("slug", "");
			String zip = pack.stringOr("zip", "");
			if (!SLUG.matcher(slug).matches() || zip.isEmpty()) {
				continue;
			}
			String name = pack.stringOr("name", "");
			String author = pack.stringOr("author", "");
			String icon = pack.stringOr("icon", "");
			if (matches(slug, name, author, query)) {
				out.add(new Found(source, slug, name.isEmpty() ? slug : name, icon.isEmpty() ? "" : source.absolute(icon), author, source.absolute(zip)));
			}
		}
		return out;
	}

	private static boolean matches(String slug, String name, String author, String query) {
		String haystack = (name + " " + author + " " + slug).toLowerCase(Locale.ROOT);
		for (String word : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
			if (!word.isEmpty() && !haystack.contains(word)) {
				return false;
			}
		}
		return true;
	}

	public static List<Found> parseSearch(String html, Source source) {
		Map<String, Found> found = new LinkedHashMap<>();
		Pattern link = Pattern.compile(source.linkPattern());
		Pattern image = Pattern.compile(source.imagePattern());
		for (Matcher links = link.matcher(html); links.find(); ) {
			String slug = links.group(1);
			if (found.containsKey(slug)) {
				continue;
			}
			int end = Math.min(html.length(), links.end() + 2500);
			String block = html.substring(links.start(), end);
			Matcher title = TITLE.matcher(block);
			String name = title.find() ? title.group(1).trim() : slug;
			Matcher icon = image.matcher(block);
			String picture = icon.find() ? icon.group() : "";
			Matcher author = AUTHOR.matcher(block);
			String by = author.find() ? author.group(1).trim() : "";
			if (picture.isEmpty()) {
				continue;
			}
			found.put(slug, new Found(source, slug, name, picture, by, null));
		}
		return new ArrayList<>(found.values());
	}

	public static String words(String alt, String name) {
		String rest = alt.replace(name, "").replace("Sticker", "").replaceAll("[\\d\\s\\-\\u2013\\u2014]+", " ").trim();
		return rest.isEmpty() ? "" : rest;
	}

	public static Remote parsePack(String html, Source source, String slug) throws IOException {
		Matcher title = OG_TITLE.matcher(html);
		String name = title.find() ? title.group(1).trim() : slug;
		Map<String, RemoteSticker> stickers = new LinkedHashMap<>();
		for (Matcher image = Pattern.compile(source.imagePattern()).matcher(html); image.find(); ) {
			String url = image.group();
			if (stickers.containsKey(url)) {
				continue;
			}
			String alt = "";
			Matcher tag = Pattern.compile("alt=\"([^\"]*)\"[^>]*src=\"" + Pattern.quote(url) + "\"").matcher(html);
			if (tag.find()) {
				alt = words(tag.group(1), name);
			}
			stickers.put(url, new RemoteSticker(alt.isEmpty() ? "🙂" : alt, url, 512, 512, 0));
		}
		if (stickers.isEmpty()) {
			throw new IOException("no pictures on the page");
		}
		return new Remote(source.prefix() + slug, name, new ArrayList<>(stickers.values()), List.of(), null);
	}

	private static String mimeType(String url) {
		return url.toLowerCase(Locale.ROOT).endsWith(".png") ? "image/png" : "image/webp";
	}

	private static final android.util.LruCache<String, Bitmap> PICTURES = new android.util.LruCache<>(64);

	public static Bitmap preview(AppContainer container, String url) {
		Bitmap known = PICTURES.get(url);
		if (known != null) {
			return known;
		}
		File local = localFile(url);
		File file = local;
		if (local == null) {
			try {
				file = temp("preview", ".webp");
			} catch (IOException e) {
				return null;
			}
		}
		try {
			if (local == null && !container.http().download(url, Map.of("User-Agent", USER_AGENT), file, MAX_BYTES)) {
				Logger.w(TAG, "a picture of " + host(url) + " did not come");
				return null;
			}
			Bitmap bitmap = decode(Files.readAllBytes(file.toPath()), 256);
			if (bitmap != null) {
				PICTURES.put(url, bitmap);
			}
			return bitmap;
		} catch (IOException | RuntimeException e) {
			return null;
		} finally {
			if (local == null) {
				file.delete();
			}
		}
	}

	private static String host(String url) {
		try {
			return URI.create(url).getHost();
		} catch (RuntimeException e) {
			return "a file";
		}
	}

	private static Bitmap decode(byte[] bytes, int size) {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / size);
		return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
	}

	public static List<StickerItemEntity> recent(AppContainer container) {
		List<StickerItemEntity> out = new ArrayList<>();
		for (String item : container.settings().recentStickers()) {
			String[] parts = item.split("\u0002", -1);
			if (parts.length < 5) {
				continue;
			}
			StickerItemEntity sticker = new StickerItemEntity();
			sticker.packId = "recent";
			sticker.url = parts[0];
			sticker.body = parts[1];
			try {
				sticker.width = Integer.parseInt(parts[2]);
				sticker.height = Integer.parseInt(parts[3]);
				sticker.size = Long.parseLong(parts[4]);
			} catch (NumberFormatException e) {
				continue;
			}
			sticker.place = out.size();
			out.add(sticker);
		}
		return out;
	}

	public static void show(AppContainer container, String url, android.widget.ImageView view) {
		Bitmap known = PICTURES.get(url);
		if (known != null) {
			view.setImageBitmap(known);
			return;
		}
		container.executors().io.execute(() -> {
			Bitmap bitmap = preview(container, url);
			container.executors().postToMain(() -> {
				if (bitmap != null && url.equals(view.getTag())) {
					view.setImageBitmap(bitmap);
				}
			});
		});
	}

	public static void install(AppContainer container, Remote pack, Consumer<Integer> progress, Runnable done, Consumer<String> failed) {
		container.executors().network.execute(() -> {
			try {
				List<StickerItemEntity> items = new ArrayList<>();
				for (RemoteSticker sticker : pack.stickers()) {
					File local = localFile(sticker.url());
					File file = local != null ? local : temp("sticker", ".webp");
					try {
						if (local == null && !container.http().download(sticker.url(), Map.of("User-Agent", USER_AGENT), file, MAX_BYTES)) {
							throw new IOException("a sticker did not come");
						}
						String type = mimeType(sticker.url());
						String mxc = Json.parse(container.api().upload(MediaApi.uploadPath(type.endsWith("png") ? "sticker.png" : "sticker.webp"), file, type).body()).asObject().string("content_uri");
						StickerItemEntity item = new StickerItemEntity();
						item.packId = pack.id();
						item.url = mxc;
						item.body = sticker.emoji();
						item.width = sticker.width();
						item.height = sticker.height();
						item.size = file.length();
						item.place = items.size();
						items.add(item);
					} finally {
						if (local == null) {
							file.delete();
						}
					}
					int count = items.size();
					container.executors().postToMain(() -> progress.accept(count));
				}
				StickerPackEntity entity = new StickerPackEntity();
				entity.id = pack.id();
				entity.title = pack.title();
				entity.icon = items.isEmpty() ? "" : items.get(0).url;
				entity.count = items.size();
				entity.addedAt = System.currentTimeMillis();
				container.executors().db.submit(() -> container.database().stickers().replace(pack.id(), entity, items)).get();
				Logger.i(TAG, "a sticker pack is installed: " + items.size() + " sticker(s)");
				deleteTree(pack.folder());
				installOthers(container, pack.others(), 0, done);
			} catch (Exception e) {
				Logger.w(TAG, "the pack could not be installed", e);
				container.executors().postToMain(() -> failed.accept(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
			}
		});
	}

	private static void installOthers(AppContainer container, List<Remote> others, int at, Runnable done) {
		if (at >= others.size()) {
			container.executors().postToMain(done);
			return;
		}
		install(container, others.get(at), count -> {}, () -> installOthers(container, others, at + 1, done), failure -> Logger.w(TAG, "a further pack could not be installed: " + failure));
	}

	public static void send(AppContainer container, String roomId, boolean encrypted, StickerItemEntity item, JsonObject meta) {
		container.executors().network.execute(() -> {
			try {
				JsonObject content = Json.object().put("body", item.body);
				if (meta != null) {
					content.putAll(meta);
				}
				JsonObject info = Json.object().put("mimetype", "image/webp").put("w", item.width).put("h", item.height).put("size", item.size);
				if (encrypted) {
					File plain = temp("sticker", ".webp");
					File cipher = temp("encrypted", null);
					try {
						if (!container.api().download(MediaApi.downloadPath(item.url, true), plain)) {
							throw new IOException("the sticker did not come back");
						}
						EncryptedFile.Encryption encryption = EncryptedFile.encryptFile(plain, cipher);
						String mxc = Json.parse(container.api().upload(MediaApi.uploadPath(null), cipher, "application/octet-stream").body()).asObject().string("content_uri");
						content.put("file", encryption.file(mxc));
					} finally {
						plain.delete();
						cipher.delete();
					}
				} else {
					content.put("url", item.url);
				}
				content.put("info", info);

				String link = container.settings().packLink(item.packId);
				if (link != null) {
					String title = item.packId;
					try {
						StickerPackEntity pack = container.executors().db.submit(() -> container.database().stickers().pack(item.packId)).get();
						if (pack != null && !pack.title.isEmpty()) {
							title = pack.title;
						}
					} catch (Exception e) {
						Logger.w(TAG, "the pack of a sticker could not be read", e);
					}
					content.put("ru.rezvorck.valence.sticker_pack", Json.object().put("url", link).put("name", title));
				}
				container.outbox().enqueue(roomId, "m.sticker", content, container.sessions().get() == null ? "" : container.sessions().get().userId());
				container.settings().addRecentSticker(item.url, item.body, item.width, item.height, item.size);
				Logger.i(TAG, "a sticker is sent" + (encrypted ? " (encrypted again for the room)" : "") + (link != null ? " with its pack's address" : ""));
			} catch (Exception e) {
				Logger.w(TAG, "the sticker could not be sent", e);
				container.executors().postToMain(() -> android.widget.Toast.makeText(ValenceApp.context(), R.string.attachment_upload_failed, android.widget.Toast.LENGTH_SHORT).show());
			}
		});
	}

	private static String sha(String text) {
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
			StringBuilder out = new StringBuilder();
			for (byte b : digest) {
				out.append(String.format("%02x", b));
			}
			return out.substring(0, 12);
		} catch (java.security.NoSuchAlgorithmException e) {
			return Integer.toHexString(text.hashCode());
		}
	}

	private static File temp(String prefix, String suffix) throws IOException {
		return File.createTempFile(prefix, suffix, ValenceApp.context().getCacheDir());
	}
}
