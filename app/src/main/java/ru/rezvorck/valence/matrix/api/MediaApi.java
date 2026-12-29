package ru.rezvorck.valence.matrix.api;

import ru.rezvorck.valence.util.Forms;

public final class MediaApi {
	public record Mxc(String serverName, String mediaId) {}

	private MediaApi() {}

	public static Mxc parse(String mxc) {
		if (mxc == null || !mxc.startsWith("mxc://")) {
			return null;
		}
		String rest = mxc.substring("mxc://".length());
		int slash = rest.indexOf('/');
		if (slash <= 0 || slash == rest.length() - 1) {
			return null;
		}
		return new Mxc(rest.substring(0, slash), rest.substring(slash + 1));
	}

	public static String thumbnailPath(String mxc, int width, int height, boolean authenticated) {
		return thumbnailPath(mxc, width, height, authenticated, true);
	}

	public static String thumbnailPath(String mxc, int width, int height, boolean authenticated, boolean crop) {
		Mxc parts = parse(mxc);
		if (parts == null) {
			return null;
		}
		String prefix = authenticated ? "/_matrix/client/v1/media/thumbnail/" : "/_matrix/media/v3/thumbnail/";
		return prefix + Forms.encodeComponent(parts.serverName()) + "/" + Forms.encodeComponent(parts.mediaId())
				+ "?width=" + width + "&height=" + height + "&method=" + (crop ? "crop" : "scale");
	}

	public static String downloadPath(String mxc, boolean authenticated) {
		Mxc parts = parse(mxc);
		if (parts == null) {
			return null;
		}
		String prefix = authenticated ? "/_matrix/client/v1/media/download/" : "/_matrix/media/v3/download/";
		return prefix + Forms.encodeComponent(parts.serverName()) + "/" + Forms.encodeComponent(parts.mediaId());
	}

	public static String uploadPath(String filename) {
		return "/_matrix/media/v3/upload?filename=" + Forms.encodeComponent(filename == null ? "file" : filename);
	}
}
