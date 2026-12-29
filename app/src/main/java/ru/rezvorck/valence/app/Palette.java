package ru.rezvorck.valence.app;

import ru.rezvorck.valence.R;

public final class Palette {
	private Palette() {}

	public static final int[] COLOURS = {0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF3949AB, 0xFF1E88E5, 0xFF039BE5, 0xFF00ACC1, 0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFC0CA33, 0xFFF9A825, 0xFFFB8C00, 0xFFF4511E, 0xFF6D4C41, 0xFF757575, 0xFF546E7A, 0xFF00695C, 0xFF283593, 0xFFAD1457, 0xFFEF6C00, 0xFF2E7D32, 0xFF1565C0, 0xFF33691E};

	public static final int[] LIGHT_STYLES = {R.style.Theme_Palette0_Light, R.style.Theme_Palette1_Light, R.style.Theme_Palette2_Light, R.style.Theme_Palette3_Light, R.style.Theme_Palette4_Light, R.style.Theme_Palette5_Light, R.style.Theme_Palette6_Light, R.style.Theme_Palette7_Light, R.style.Theme_Palette8_Light, R.style.Theme_Palette9_Light, R.style.Theme_Palette10_Light, R.style.Theme_Palette11_Light, R.style.Theme_Palette12_Light, R.style.Theme_Palette13_Light, R.style.Theme_Palette14_Light, R.style.Theme_Palette15_Light, R.style.Theme_Palette16_Light, R.style.Theme_Palette17_Light, R.style.Theme_Palette18_Light, R.style.Theme_Palette19_Light, R.style.Theme_Palette20_Light, R.style.Theme_Palette21_Light, R.style.Theme_Palette22_Light, R.style.Theme_Palette23_Light};

	public static final int[] DARK_STYLES = {R.style.Theme_Palette0_Dark, R.style.Theme_Palette1_Dark, R.style.Theme_Palette2_Dark, R.style.Theme_Palette3_Dark, R.style.Theme_Palette4_Dark, R.style.Theme_Palette5_Dark, R.style.Theme_Palette6_Dark, R.style.Theme_Palette7_Dark, R.style.Theme_Palette8_Dark, R.style.Theme_Palette9_Dark, R.style.Theme_Palette10_Dark, R.style.Theme_Palette11_Dark, R.style.Theme_Palette12_Dark, R.style.Theme_Palette13_Dark, R.style.Theme_Palette14_Dark, R.style.Theme_Palette15_Dark, R.style.Theme_Palette16_Dark, R.style.Theme_Palette17_Dark, R.style.Theme_Palette18_Dark, R.style.Theme_Palette19_Dark, R.style.Theme_Palette20_Dark, R.style.Theme_Palette21_Dark, R.style.Theme_Palette22_Dark, R.style.Theme_Palette23_Dark};

	public static int count() {
		return COLOURS.length;
	}

	public static int clamp(int index) {
		return index < 0 || index >= COLOURS.length ? 0 : index;
	}
}
