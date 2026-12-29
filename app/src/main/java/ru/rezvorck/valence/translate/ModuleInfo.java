package ru.rezvorck.valence.translate;

import java.util.Map;

final class ModuleInfo {
	static final String VERSION = "1.7";

	static final String BASE = "https://valence.rezvorck.ru/valence/modules/";
	static final String MIRROR = "https://rezvorck.github.io/valence/modules/";
	static final String[] SOURCES = {BASE, MIRROR};
	static final String[] SOURCE_NAMES = {"the site", "the mirror"};
	private static final Map<String, Long> BYTES = Map.of("arm64-v8a", 9355860L, "armeabi-v7a", 8585170L, "x86_64", 9663931L, "x86", 9814295L);
	private static final Map<String, String> SHA256 = Map.of("arm64-v8a", "19fea31252c7ce8ea1e282e60b4082bbf50138179a240630b1a14f2ae567ad9e", "armeabi-v7a", "f791f3f5ae3d109b489568929abb8f8c4a877d94fd861d00f1a513387647846c", "x86_64", "ba66ea65871702f4db9689195f5f0b50cf9f98d19c1217d59d2b02c4ef9712da", "x86", "95c75abae101734266870f0c4bdcc1bf96da7c38e84c321b1bfe36991a198e1c");

	private static final Map<String, String> LIB_SHA256 = Map.of("arm64-v8a", "35b3d0366291347e3f25e80e809ee398d716aea49cd03278007fedd526a1496f", "armeabi-v7a", "cdf803c7a17cadf5f53314365dd3c999746d98c510863c636de62c7acd8cb016", "x86_64", "d7e1b7be14a5cd2c20331c9a511efb3e98b777347abf7eb9bce9166fcb246975", "x86", "8501cf6c07570a276539399d2e63b7f3f9f46714b33607599a28ab6b3f33878e");
	private static final String DEX_SHA256 = "6faa265678bc7c32f7ec414bb056690697f4a6a3149a769d62543a6d0689d5ed";

	static String libSha256(String abi) {
		return LIB_SHA256.getOrDefault(abi, "");
	}

	static String dexSha256() {
		return DEX_SHA256;
	}

	private ModuleInfo() {}

	static String url(String abi) {
		return url(abi, 0);
	}

	static String url(String abi, int source) {
		return SOURCES[source] + "translator_" + VERSION + "-" + abi + ".zip";
	}

	static long bytes(String abi) {
		return BYTES.getOrDefault(abi, 0L);
	}

	static String sha256(String abi) {
		return SHA256.getOrDefault(abi, "");
	}
}
