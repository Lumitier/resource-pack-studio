package com.lumitier.resourcepackstudio.client;

import com.lumitier.resourcepackstudio.scan.PackScanner;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Die ersten Zeilen einer Textdatei aus einem Pack (Modell, Sprache,
 * Shader ...) - fuer die Vorschau im Studio. Gelesen wird hoechstens 8 KB,
 * zwischengespeichert bis zur naechsten Suche.
 */
final class FileText {

	private FileText() {}

	private static final Map<String, List<String>> CACHE = new HashMap<>();

	static void clear() {
		CACHE.clear();
	}

	static List<String> lines(PackScanner.Variant v, int max) {
		String key = v.pack().path() + "!" + v.entries();
		List<String> all = CACHE.computeIfAbsent(key, k -> read(v));
		return all.size() <= max ? all : all.subList(0, max);
	}

	private static List<String> read(PackScanner.Variant v) {
		byte[] all = v.entries().isEmpty() || v.entries().get(0) == null ? null
			: PackBuilder.read(v, v.entries().get(0));
		byte[] data = all == null ? null : java.util.Arrays.copyOf(all, Math.min(all.length, 8192));
		List<String> out = new ArrayList<>();
		if (data == null) {
			return out;
		}
		String s = new String(data, StandardCharsets.UTF_8).replace("\r", "").replace("\t", "  ");
		for (String l : s.split("\n")) {
			// Steuerzeichen und sehr lange Zeilen kuerzen - Vorschau, kein Editor.
			String clean = l.replaceAll("\\p{Cntrl}", "");
			out.add(clean.length() > 200 ? clean.substring(0, 200) : clean);
			if (out.size() >= 60) {
				break;
			}
		}
		return out;
	}
}
