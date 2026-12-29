package ru.rezvorck.valence.ui.room;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EmojiData {
	public record Emoji(String emoji, String english, String russian) {}

	public record Group(String english, String russian, List<Emoji> emoji) {}

	private static List<Group> groups;

	private EmojiData() {}

	public static List<Group> groups(Context context) {
		if (groups == null) {
			synchronized (EmojiData.class) {
				if (groups == null) {
					groups = read(context);
				}
			}
		}
		return groups;
	}

	public static List<Emoji> search(Context context, String text, int limit) {
		List<Emoji> found = new ArrayList<>();
		if (text == null || text.trim().length() < 2) {
			return found;
		}
		String needle = text.trim().toLowerCase(Locale.ROOT);
		for (Group group : groups(context)) {
			for (Emoji emoji : group.emoji()) {
				if (emoji.english().toLowerCase(Locale.ROOT).contains(needle) || emoji.russian().toLowerCase(Locale.ROOT).contains(needle)) {
					found.add(emoji);
					if (found.size() >= limit) {
						return found;
					}
				}
			}
		}
		return found;
	}

	private static List<Group> read(Context context) {
		List<Group> out = new ArrayList<>();
		List<Emoji> current = null;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getResources().getAssets().open("emoji.tsv"), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				String[] parts = line.split("\t", -1);
				if (parts[0].equals("#") && parts.length >= 3) {
					if (!out.isEmpty()) {
						Group before = out.get(out.size() - 1);
						out.set(out.size() - 1, new Group(before.english(), before.russian(), distinct(before.emoji())));
					}
					current = new ArrayList<>();
					out.add(new Group(parts[1], parts[2], current));
				} else if (current != null && parts.length >= 3) {
					current.add(new Emoji(fromHex(parts[0]), parts[1], parts[2]));
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException("emoji.tsv is missing from the assets", e);
		}
		if (!out.isEmpty()) {
			Group last = out.get(out.size() - 1);
			out.set(out.size() - 1, new Group(last.english(), last.russian(), distinct(last.emoji())));
		}
		return out;
	}

	private static List<Emoji> distinct(List<Emoji> emoji) {
		android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(36, 36, android.graphics.Bitmap.Config.ARGB_8888);
		android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
		android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
		paint.setTextSize(32f);
		int[] pixels = new int[36 * 36];
		List<Emoji> out = new ArrayList<>();
		java.util.Set<java.nio.IntBuffer> seen = new java.util.HashSet<>();
		for (Emoji item : emoji) {
			bitmap.eraseColor(0);
			canvas.drawText(item.emoji(), 0, item.emoji().length(), 2f, 30f, paint);
			bitmap.getPixels(pixels, 0, 36, 0, 0, 36, 36);
			if (seen.add(java.nio.IntBuffer.wrap(pixels.clone()))) {
				out.add(item);
			}
		}
		bitmap.recycle();
		return out;
	}

	static String fromHex(String hex) {
		StringBuilder out = new StringBuilder();
		for (String part : hex.split("-")) {
			out.appendCodePoint(Integer.parseInt(part, 16));
		}
		return out.toString();
	}
}
