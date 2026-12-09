package com.lumitier.resourcepackstudio.client;

import com.lumitier.resourcepackstudio.ResourcePackStudio;
import com.lumitier.resourcepackstudio.scan.PackScanner;
import com.lumitier.resourcepackstudio.scan.ScanReport;
import com.lumitier.resourcepackstudio.scan.StudioItem;
import com.lumitier.resourcepackstudio.scan.StudioItems;
import net.minecraft.client.MinecraftClient;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Das Ergebnis der letzten Suche und die Auswahl pro Item.
 *
 * Die Suche laeuft im Hintergrund, das Ergebnis wird erst auf dem
 * Render-Thread uebernommen. Der Bildschirm liest also nie einen halben
 * Stand, und keine Textur wird angefasst, waehrend die Suche laeuft.
 *
 * DIE AUSWAHL WIRD GESPEICHERT in resourcepackstudio/selection.json - je
 * Item der Pfad des Packs und der Eintrag darin. Nach dem Start wird sie
 * mit der ersten Suche wieder zugeordnet. Gibt es ein Pack nicht mehr,
 * faellt das Item still auf Vanilla zurueck.
 */
public final class StudioIndex {

	private StudioIndex() {}

	private static volatile PackScanner.Result result;
	private static volatile boolean scanning;

	/** Zaehlt jede neue Suche - der Bildschirm baut daran seine Ansicht neu. */
	private static volatile int version;

	/** Item-Kennung -> ausgewaehlte Variante. Fehlt der Eintrag: Vanilla. */
	private static final Map<String, PackScanner.Variant> SELECTION = new HashMap<>();

	/**
	 * Alle Items der Sidebar in fester Reihenfolge - PvP zuerst. Vor der
	 * ersten Suche nur die PvP-Items.
	 */
	public static List<StudioItem> items() {
		List<StudioItem> l = items;
		return l != null ? l : StudioItems.all();
	}

	private static volatile List<StudioItem> items;

	public static PackScanner.Result result() {
		return result;
	}

	public static boolean scanning() {
		return scanning;
	}

	public static int version() {
		return version;
	}

	public static List<PackScanner.Variant> variants(StudioItem item) {
		PackScanner.Result r = result;
		if (r == null) {
			return List.of();
		}
		List<PackScanner.Variant> v = r.variants().get(item);
		return v == null ? List.of() : v;
	}

	/**
	 * "Vanilla" als bewusste Wahl beim Bearbeiten eines eigenen Packs: Die
	 * Textur aus Minecraft selbst kommt ins Pack (etwa um sie darin spaeter
	 * zu bearbeiten). Ein Platzhalter-Pack, dessen Dateien PackBuilder aus
	 * Minecrafts eigenen Ressourcen liest. Ohne diese Wahl heisst Vanilla
	 * wie bisher "nicht im Pack".
	 */
	public static final String VANILLA_MARK = "vanilla";
	public static final PackScanner.Pack VANILLA_PACK =
		new PackScanner.Pack("Vanilla", Path.of(VANILLA_MARK), false, "", "", false);

	public static boolean isVanilla(PackScanner.Variant v) {
		return v != null && v.pack().path().equals(VANILLA_PACK.path()) && !v.pack().zip()
			&& "Vanilla".equals(v.pack().name()) && v.pack().source().isEmpty();
	}

	/** Darf Vanilla bewusst ins Pack? Nicht bei Himmel, Sounds und getragener Ruestung. */
	public static boolean canIncludeVanilla(StudioItem item) {
		// Dateien ohne Vanilla-Gegenstueck: "nicht im Pack" ist dort die Vanilla-Wahl.
		return !item.sky() && !item.sound() && !item.file() && WornComposer.pieceOf(item) == null;
	}

	public static PackScanner.Variant vanillaVariant(StudioItem item) {
		List<String> entries = new java.util.ArrayList<>();
		for (StudioItem.Part p : item.parts()) {
			// Geliehene Bilder (Treppe -> Bretter) bleiben, wie sie sind.
			entries.add(p.own() ? StudioItem.Part.file(p.modern()) : null);
		}
		return new PackScanner.Variant(VANILLA_PACK, entries, false);
	}

	/**
	 * Bewusst gewaehltes Vanilla wiederherstellen. Eigener Durchgang ueber
	 * ALLE Eintraege: Items, die kein Pack aendert, stehen gar nicht in der
	 * Variantenliste der Suche.
	 */
	private static void restoreVanilla(JsonObject root) {
		for (StudioItem it : items()) {
			JsonElement el = root.get(it.id());
			if (el != null && el.isJsonObject() && el.getAsJsonObject().has("pack")
					&& VANILLA_MARK.equals(el.getAsJsonObject().get("pack").getAsString())
					&& canIncludeVanilla(it)) {
				SELECTION.put(it.id(), vanillaVariant(it));
			}
		}
	}

	public static PackScanner.Variant selected(StudioItem item) {
		return SELECTION.get(item.id());
	}

	/** null waehlt Vanilla. Speichert sofort - die Datei ist klein. */
	public static void select(StudioItem item, PackScanner.Variant v) {
		if (v == null) {
			SELECTION.remove(item.id());
		} else {
			SELECTION.put(item.id(), v);
		}
		save();
	}

	/** Alle Items zurueck auf Vanilla. Speichert sofort. */
	public static void clearSelection() {
		SELECTION.clear();
		save();
	}

	/** Gewaehlte Varianten in Sidebar-Reihenfolge - fuer das Bauen des Packs. */
	public static Map<StudioItem, PackScanner.Variant> selectionByItem() {
		Map<StudioItem, PackScanner.Variant> out = new LinkedHashMap<>();
		for (StudioItem it : items()) {
			PackScanner.Variant v = SELECTION.get(it.id());
			if (v != null) {
				out.put(it, v);
			}
		}
		return out;
	}

	// ------------------------------------------------------------------
	// Speichern und Laden
	// ------------------------------------------------------------------

	private static boolean loaded;

	private static Path file() {
		return ResourcePackStudio.home().resolve("selection.json");
	}

	private static void save() {
		JsonObject root = new JsonObject();
		for (Map.Entry<String, PackScanner.Variant> e : SELECTION.entrySet()) {
			JsonObject o = new JsonObject();
			o.addProperty("pack", e.getValue().pack().path().toString());
			o.addProperty("entry", e.getValue().entry());
			root.add(e.getKey(), o);
		}
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), new GsonBuilder().setPrettyPrinting().create().toJson(root),
				StandardCharsets.UTF_8);
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not save the selection.", e);
		}
	}

	/** Gespeicherte Auswahl dem frischen Suchergebnis zuordnen. Einmal pro Start. */
	private static void loadSaved(PackScanner.Result r) {
		if (!Files.isRegularFile(file())) {
			return;
		}
		try {
			JsonElement root = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8));
			if (!root.isJsonObject()) {
				return;
			}
			for (Map.Entry<StudioItem, List<PackScanner.Variant>> e : r.variants().entrySet()) {
				JsonElement el = root.getAsJsonObject().get(e.getKey().id());
				if (el == null || !el.isJsonObject()) {
					continue;
				}
				JsonObject o = el.getAsJsonObject();
				if (!o.has("pack") || !o.has("entry")) {
					continue;
				}
				String pack = o.get("pack").getAsString();
				String entry = o.get("entry").getAsString();
				for (PackScanner.Variant v : e.getValue()) {
					if (v.pack().path().toString().equals(pack) && v.entry().equals(entry)) {
						SELECTION.put(e.getKey().id(), v);
						break;
					}
				}
			}
			restoreVanilla(root.getAsJsonObject());
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not read the saved selection.", e);
		}
	}

	private static final Map<Path, long[]> OWN_COUNTS = new java.util.concurrent.ConcurrentHashMap<>();

	/**
	 * Wie viele Texturen ein eigenes Pack enthaelt - aus seiner Auswahl-Datei,
	 * bei alten Packs aus credits.txt. Gemerkt je Datei und Aenderungszeit,
	 * damit die Seitenleiste nicht bei jedem Bild Zips oeffnet. -1 = unbekannt.
	 */
	public static int ownCount(PackScanner.Pack own) {
		long mod;
		try {
			mod = Files.getLastModifiedTime(own.path()).toMillis();
		} catch (Exception e) {
			return -1;
		}
		long[] c = OWN_COUNTS.get(own.path());
		if (c != null && c[0] == mod) {
			return (int) c[1];
		}
		int n;
		JsonObject sel = readOwnSelection(own);
		if (sel != null) {
			n = sel.size();
		} else {
			List<String[]> credits = readOwnCredits(own);
			n = credits.isEmpty() ? -1 : credits.size();
		}
		OWN_COUNTS.put(own.path(), new long[] {mod, n});
		return n;
	}

	/** Packs, die das Studio gebaut hat - fuer "Pack bearbeiten". Nach Namen sortiert. */
	public static List<PackScanner.Pack> ownPacks() {
		PackScanner.Result r = result;
		if (r == null) {
			return List.of();
		}
		List<PackScanner.Pack> out = new java.util.ArrayList<>();
		for (PackScanner.Pack p : r.packs()) {
			if (p.own()) {
				out.add(p);
			}
		}
		out.sort((x, y) -> x.name().compareToIgnoreCase(y.name()));
		return out;
	}

	/**
	 * Oeffnet ein selbst gebautes Pack zum Bearbeiten: Die Auswahl, aus der
	 * es gebaut wurde, wird wieder hergestellt.
	 *
	 * Je Eintrag zuerst das urspruengliche Pack. Gibt es das nicht mehr
	 * (geloescht, umbenannt), das Bild aus dem eigenen Pack selbst - so geht
	 * nichts verloren. Aeltere eigene Packs ohne Auswahl-Datei: alles, was
	 * sie enthalten, wird aus ihnen selbst gewaehlt.
	 *
	 * @return wie viele Eintraege gewaehlt wurden
	 */
	public static int openOwn(PackScanner.Pack own) {
		PackScanner.Result r = result;
		if (r == null) {
			return 0;
		}
		JsonObject saved = readOwnSelection(own);
		// Packs von vor 2.2.0 haben keine Auswahl-Datei, aber eine
		// credits.txt mit "eintrag (pfad)  <-  Packname". Daraus laesst sich
		// die Herkunft meist wiederherstellen.
		List<String[]> credits = saved == null ? readOwnCredits(own) : List.of();
		SELECTION.clear();
		for (Map.Entry<StudioItem, List<PackScanner.Variant>> e : r.variants().entrySet()) {
			String id = e.getKey().id();
			PackScanner.Variant pick = null;
			JsonElement el = saved == null ? null : saved.get(id);
			if (el != null && el.isJsonObject() && el.getAsJsonObject().has("pack")
					&& el.getAsJsonObject().has("entry")) {
				String pack = el.getAsJsonObject().get("pack").getAsString();
				String entry = el.getAsJsonObject().get("entry").getAsString();
				for (PackScanner.Variant v : e.getValue()) {
					if (!v.pack().own() && v.pack().path().toString().equals(pack) && v.entry().equals(entry)) {
						pick = v;
						break;
					}
				}
			}
			if (pick == null && !credits.isEmpty()) {
				outer:
				for (String[] c : credits) {
					for (PackScanner.Variant v : e.getValue()) {
						if (!v.pack().own() && v.pack().name().equals(c[1]) && v.entry().endsWith(c[0])) {
							pick = v;
							break outer;
						}
					}
				}
			}
			// Nicht (mehr) im Original zu finden - oder keine Auswahl-Datei:
			// das Bild aus dem eigenen Pack.
			if (pick == null && (saved == null || el != null)) {
				for (PackScanner.Variant v : e.getValue()) {
					if (v.pack().path().equals(own.path())) {
						pick = v;
						break;
					}
				}
			}
			if (pick != null) {
				SELECTION.put(id, pick);
			}
		}
		if (saved != null) {
			restoreVanilla(saved);
		}
		save();
		version++;
		return SELECTION.size();
	}

	/** Aus credits.txt: je Zeile {pfad, packname}. Leer, wenn es keine gibt. */
	private static List<String[]> readOwnCredits(PackScanner.Pack own) {
		List<String[]> out = new java.util.ArrayList<>();
		try {
			String text = null;
			if (own.zip()) {
				try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(own.path().toFile())) {
					java.util.zip.ZipEntry e = z.getEntry(own.prefix() + "credits.txt");
					if (e != null) {
						try (java.io.InputStream in = z.getInputStream(e)) {
							text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
						}
					}
				}
			} else {
				Path f = own.path().resolve("credits.txt");
				if (Files.isRegularFile(f)) {
					text = Files.readString(f, StandardCharsets.UTF_8);
				}
			}
			if (text == null) {
				return out;
			}
			for (String line : text.split("\\R")) {
				int arrow = line.indexOf("  <-  ");
				int open = line.lastIndexOf(" (", arrow);
				int close = line.lastIndexOf(')', arrow);
				if (arrow < 0 || open < 0 || close < open) {
					continue;
				}
				String path = line.substring(open + 2, close);
				// Himmel: "(3 file(s))" ist kein Pfad.
				if (path.endsWith("file(s)") || path.endsWith("file(s")) {
					continue;
				}
				out.add(new String[] {path, line.substring(arrow + 6).trim()});
			}
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not read the credits of {}", own.path(), e);
		}
		return out;
	}

	private static JsonObject readOwnSelection(PackScanner.Pack own) {
		try {
			String text = null;
			if (own.zip()) {
				try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(own.path().toFile())) {
					java.util.zip.ZipEntry e = z.getEntry(PackScanner.SELECTION_FILE);
					if (e != null) {
						try (java.io.InputStream in = z.getInputStream(e)) {
							text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
						}
					}
				}
			} else {
				Path f = own.path().resolve(PackScanner.SELECTION_FILE);
				if (Files.isRegularFile(f)) {
					text = Files.readString(f, StandardCharsets.UTF_8);
				}
			}
			if (text == null) {
				return null;
			}
			JsonElement root = JsonParser.parseString(text);
			return root.isJsonObject() ? root.getAsJsonObject() : null;
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not read the selection of {}", own.path(), e);
			return null;
		}
	}

	private static String pendingItem;
	private static Path pendingPack;

	/** Nach der naechsten Suche diesen Eintrag aus diesem Pack waehlen (Editor). */
	public static void selectAfterScan(String itemId, Path pack) {
		pendingItem = itemId;
		pendingPack = pack;
	}

	public static int selectionCount() {
		return SELECTION.size();
	}

	/**
	 * Neue Suche im Hintergrund. Laeuft schon eine, passiert nichts - zwei
	 * gleichzeitig wuerden sich nur gegenseitig ausbremsen.
	 */
	public static synchronized void rescan() {
		if (scanning) {
			return;
		}
		scanning = true;
		version++;
		Thread t = new Thread(StudioIndex::run, "Resource Pack Studio - Scan");
		t.setDaemon(true);
		t.start();
	}

	private static void run() {
		List<Path> roots = List.of(ResourcePackStudio.resourcePacksDir(), ResourcePackStudio.packsDir());
		PackScanner.Result r = null;
		try {
			r = PackScanner.scan(roots, ItemDiscovery.all());
			ScanReport.write(r, roots);
			int total = 0;
			for (List<PackScanner.Variant> vs : r.variants().values()) {
				total += vs.size();
			}
			ResourcePackStudio.LOGGER.info("[Resource Pack Studio] Scanned {} pack(s) in {} ms, {} texture(s).",
				r.packs().size(), r.millis(), total);
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.error("[Resource Pack Studio] Scan failed.", e);
		}
		PackScanner.Result done = r;
		MinecraftClient.getInstance().execute(() -> apply(done));
	}

	/** Auf dem Render-Thread: neues Ergebnis uebernehmen. */
	private static void apply(PackScanner.Result r) {
		if (r != null) {
			result = r;
			items = List.copyOf(r.variants().keySet());
			// Eine Auswahl, deren Pack es nicht mehr gibt, ist wertlos.
			// Zuordnung ueber Pfad und Eintrag, nicht ueber das Objekt -
			// das ist nach jeder Suche ein neues.
			SELECTION.replaceAll((id, old) -> find(r, id, old));
			SELECTION.values().removeIf(v -> v == null);
			if (!loaded) {
				loaded = true;
				loadSaved(r);
			}
			// Gerade gespeicherte Zeichnung gleich auswaehlen.
			if (pendingItem != null) {
				for (Map.Entry<StudioItem, List<PackScanner.Variant>> e : r.variants().entrySet()) {
					if (!e.getKey().id().equals(pendingItem)) {
						continue;
					}
					for (PackScanner.Variant v : e.getValue()) {
						if (v.pack().path().equals(pendingPack)) {
							SELECTION.put(pendingItem, v);
							save();
						}
					}
				}
				pendingItem = null;
				pendingPack = null;
			}
		}
		Textures.clear();
		PackModels.clear();
		scanning = false;
		version++;
	}

	private static PackScanner.Variant find(PackScanner.Result r, String itemId, PackScanner.Variant old) {
		for (Map.Entry<StudioItem, List<PackScanner.Variant>> e : r.variants().entrySet()) {
			if (!e.getKey().id().equals(itemId)) {
				continue;
			}
			for (PackScanner.Variant v : e.getValue()) {
				if (v.pack().path().equals(old.pack().path()) && v.entry().equals(old.entry())) {
					return v;
				}
			}
		}
		return null;
	}
}
