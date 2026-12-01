package com.lumitier.resourcepackstudio.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumitier.resourcepackstudio.ResourcePackStudio;
import com.lumitier.resourcepackstudio.scan.EntityModels;
import com.lumitier.resourcepackstudio.scan.LegacyBlocks;
import com.lumitier.resourcepackstudio.scan.StudioItem;
import com.lumitier.resourcepackstudio.scan.StudioItems;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Ermittelt ALLE flachen Items des Spiels - also alles, was im Inventar als
 * einzelnes Bild erscheint.
 *
 * WOHER DAS BILD KOMMT steht in Minecrafts eigenen Dateien, und genau die
 * werden hier gelesen - aus dem Standard-Pack, nie aus den aktiven Packs:
 *   items/apple.json        -> Modell "item/apple"
 *   models/item/apple.json  -> layer0 = "item/apple"
 * Bei Items mit mehreren Zustaenden (Uhr, Kompass, Bogen, Armbrust) wird
 * der Grundzustand genommen: fallback bzw. on_false, sonst der erste Fall.
 *
 * BLOECKE: Hat das Modell kein layer0, werden seine Quader gelesen (Wuerfel,
 * Treppe, Stufe, Zaun ...) - fuer die Vorschau die Seiten oben, Norden und
 * Osten mit ihren Bildern. Alle Bilder des Blocks werden Teile. Was nicht
 * dem Block selbst gehoert (Treppe -> Bretter), ist ein geliehener Teil;
 * siehe StudioItem.Part.own.
 *
 * Setzlinge, Blumen, Tueren usw. sind flach - ihr Bild liegt teils im
 * Block-Ordner.
 *
 * NUR VANILLA: Items anderer Mods werden uebersprungen.
 *
 * Laeuft im Hintergrund (Suche), liest nur und haelt nichts fest.
 */
public final class ItemDiscovery {

	private ItemDiscovery() {}

	/** Wie tief einer Kette von Eltern-Modellen gefolgt wird. */
	private static final int MAX_PARENTS = 8;

	/** PvP-Items zuerst, dann alle anderen flachen Items. */
	public static List<StudioItem> all() {
		List<StudioItem> curated = StudioItems.all();
		List<StudioItem> out = new ArrayList<>(curated);
		Set<String> known = new HashSet<>();
		for (StudioItem it : curated) {
			known.add(it.id());
		}

		PackResources pack;
		try {
			pack = Minecraft.getInstance().getVanillaPackResources().fullResources();
		} catch (Throwable e) {
			pack = null;
		}
		if (pack == null) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Default resource pack not available - only the PvP items are listed.");
			return out;
		}

		int skipped = 0;
		Set<List<String>> seenSpecial = new HashSet<>();
		Map<String, int[]> tints = new HashMap<>();
		int cubes = 0;
		for (Item item : BuiltInRegistries.ITEM) {
			if (item == Items.AIR) {
				continue;
			}
			Identifier id = BuiltInRegistries.ITEM.getKey(item);
			if (!Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace())) {
				continue;
			}
			// Farben auch fuer die festen PvP-Eintraege (Lederruestung).
			try {
				int[] t = readTints(pack, id.getPath());
				if (t != null) {
					tints.put(id.getPath(), t);
					// Getragene Lederruestung: dieselbe Standardfarbe wie das Item.
					tints.put(StudioItems.WORN_ID + id.getPath(), t);
				}
			} catch (Throwable ignored) {
			}
			if (known.contains(id.getPath())) {
				continue;
			}
			StudioItem found;
			try {
				String tex = flatTexture(pack, id.getPath());
				found = tex != null
					? StudioItem.flat(id.getPath(), StudioItems.OTHER, tex, legacyOf(tex))
					: block(pack, item, id.getPath());
				if (found == null) {
					found = special(pack, item, id.getPath(), seenSpecial);
				} else if (id.getPath().equals("trident")) {
					// In der Hand und geworfen ist der Dreizack 3D - eigenes Bild.
					List<StudioItem.Part> parts = new ArrayList<>(found.parts());
					if (exists(pack, "textures/entity/trident.png")) {
						parts.add(new StudioItem.Part("entity/trident", List.of(), true));
					}
					found = new StudioItem(found.id(), found.group(), List.copyOf(parts), null, null);
				}
			} catch (Throwable e) {
				found = null;
			}
			if (found == null) {
				skipped++;
				continue;
			}
			if (found.cube()) {
				cubes++;
			}
			out.add(found);
		}
		TINTS = Map.copyOf(tints);
		// Partikel vor den Texturen: Ihre Bilder gelten danach als vergeben
		// und tauchen nicht nochmal einzeln unter Texturen auf.
		int particles = addParticles(pack, out);
		int hud = addHud(pack, out);
		int textures = addTextures(pack, out);
		for (String dim : StudioItems.SKY_DIMS) {
			out.add(StudioItems.sky(dim));
		}
		int sounds = addSounds(pack, out);
		ResourcePackStudio.LOGGER.info("[Resource Pack Studio] {} entries: {} block(s), {} HUD, {} particle(s), {} other texture(s), {} sound(s), the rest items. {} item(s) skipped (chests, beds, heads ...).",
			out.size(), cubes, hud, particles, textures, sounds, skipped);
		return out;
	}

	// ------------------------------------------------------------------
	// Einfaerbung (Gras, Blaetter, Leder)
	// ------------------------------------------------------------------

	/** Platzhalter fuer "Grasfarbe" - Alpha 0 kommt bei echten Farben nicht vor. */
	private static final int GRASS = 0x00000001;
	/** Grasfarbe, falls die Farbtabelle noch nicht geladen ist (Vanilla-Wert). */
	private static final int GRASS_FALLBACK = 0xFF7CBD6B;
	private static final int WHITE = 0xFFFFFFFF;

	/** Item-Kennung -> Farbe je "tintindex". Unveraenderlich, wird als Ganzes ersetzt. */
	private static volatile Map<String, int[]> TINTS = Map.of();

	/**
	 * Farbe, mit der Minecraft eine Flaeche mit diesem tintindex einfaerbt -
	 * wie im Inventar. Weiss, wenn nichts eingefaerbt wird. Keine Allokation:
	 * wird pro Flaeche und Bild gerufen.
	 */
	public static int tint(String itemId, int index) {
		if (index < 0) {
			return WHITE;
		}
		int[] t = TINTS.get(itemId);
		if (t == null || index >= t.length) {
			return WHITE;
		}
		if (t[index] != GRASS) {
			return t[index];
		}
		// Wie Minecraft: Temperatur 0,5 und Niederschlag 1,0 aus der
		// Farbtabelle des Spiels. Vor dem Laden liefert sie Magenta.
		int c = net.minecraft.world.level.GrassColor.get(0.5, 1.0);
		return c == 0xFFFF00FF ? GRASS_FALLBACK : (c | 0xFF000000);
	}

	/**
	 * Liest "tints" aus items/<id>.json - aus dem ersten Modell, das welche
	 * hat. Bekannt: constant (feste Farbe), grass (Farbtabelle), dye
	 * (Standardfarbe, Leder). Alles andere (Trank, Karte, Feuerwerk) bleibt
	 * weiss - dort ist die Farbe nicht fest.
	 */
	private static int[] readTints(PackResources pack, String itemId) throws Exception {
		JsonElement def = read(pack, Identifier.withDefaultNamespace("items/" + itemId + ".json"));
		JsonArray arr = findTints(def, 0);
		if (arr == null || arr.isEmpty()) {
			return null;
		}
		int[] out = new int[arr.size()];
		boolean any = false;
		for (int i = 0; i < out.length; i++) {
			out[i] = WHITE;
			if (!arr.get(i).isJsonObject()) {
				continue;
			}
			JsonObject t = arr.get(i).getAsJsonObject();
			String type = t.has("type") ? t.get("type").getAsString() : "";
			if (type.endsWith("constant") && t.has("value")) {
				out[i] = t.get("value").getAsInt() | 0xFF000000;
			} else if (type.endsWith("dye") && t.has("default")) {
				out[i] = t.get("default").getAsInt() | 0xFF000000;
			} else if (type.endsWith("grass")) {
				out[i] = GRASS;
			} else {
				continue;
			}
			any = any || out[i] != WHITE;
		}
		return any ? out : null;
	}

	private static JsonArray findTints(JsonElement node, int depth) {
		if (node == null || depth > 10) {
			return null;
		}
		if (node.isJsonObject()) {
			JsonObject o = node.getAsJsonObject();
			if (o.has("tints") && o.get("tints").isJsonArray()) {
				return o.getAsJsonArray("tints");
			}
			for (Map.Entry<String, JsonElement> e : o.entrySet()) {
				JsonArray r = findTints(e.getValue(), depth + 1);
				if (r != null) {
					return r;
				}
			}
		} else if (node.isJsonArray()) {
			for (JsonElement e : node.getAsJsonArray()) {
				JsonArray r = findTints(e, depth + 1);
				if (r != null) {
					return r;
				}
			}
		}
		return null;
	}

	/**
	 * Bild eines Items relativ zu textures/ ("item/apple"), oder null, wenn
	 * es kein flaches Item ist.
	 */
	private static String flatTexture(PackResources pack, String itemId) throws Exception {
		JsonElement def = read(pack, Identifier.withDefaultNamespace("items/" + itemId + ".json"));
		if (def == null || !def.isJsonObject()) {
			return null;
		}
		String model = baseModel(def.getAsJsonObject().get("model"), 0);
		for (int i = 0; model != null && i < MAX_PARENTS; i++) {
			Identifier mid = Identifier.tryParse(model);
			if (mid == null) {
				return null;
			}
			JsonElement m = read(pack, Identifier.fromNamespaceAndPath(mid.getNamespace(), "models/" + mid.getPath() + ".json"));
			if (m == null || !m.isJsonObject()) {
				return null;
			}
			JsonObject o = m.getAsJsonObject();
			if (o.has("textures") && o.get("textures").isJsonObject()) {
				JsonElement l0 = o.getAsJsonObject("textures").get("layer0");
				if (l0 != null && l0.isJsonPrimitive()) {
					Identifier t = Identifier.tryParse(l0.getAsString());
					if (t == null || !Identifier.DEFAULT_NAMESPACE.equals(t.getNamespace())) {
						return null;
					}
					String p = t.getPath();
					return p.startsWith("item/") || p.startsWith("block/") ? p : null;
				}
			}
			JsonElement parent = o.get("parent");
			model = parent != null && parent.isJsonPrimitive() ? parent.getAsString() : null;
		}
		return null;
	}

	/**
	 * Alle Sounds aus Minecrafts Standard-Pack (assets/minecraft/sounds).
	 * Ein Eintrag pro Datei - Packs ersetzen Sounds dateiweise. Gruppe ist
	 * der oberste Ordner (damage, entity, random ...).
	 */
	private static int addSounds(PackResources pack, List<StudioItem> out) {
		java.util.TreeSet<String> paths = new java.util.TreeSet<>();
		try {
			pack.listResources(PackType.CLIENT_RESOURCES, Identifier.DEFAULT_NAMESPACE, "sounds",
				(id, supplier) -> {
					String p = id.getPath();
					if (p.endsWith(".ogg")) {
						paths.add(p.substring(0, p.length() - 4));
					}
				});
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not list the vanilla sounds.", e);
		}
		for (String p : paths) {
			// p = "sounds/damage/hit1"
			String rel = p.substring(StudioItem.SOUNDS.length());
			int slash = rel.indexOf('/');
			String group = StudioItems.SOUND_GROUP + (slash > 0 ? rel.substring(0, slash) : "");
			out.add(StudioItem.flat(StudioItems.SOUND_ID + rel, group, p, List.of()));
		}
		return paths.size();
	}

	/**
	 * ALLE uebrigen Texturen des Spiels - alles, was ein Resource Pack
	 * aendern kann und noch keinen Eintrag hat: Lava, Wasser, Feuer,
	 * Portal, Sonne und Mond, Mobs, Oberflaeche (Herzen, Hotbar ...),
	 * Partikel, Gemaelde, Effekt-Symbole, Bogen beim Spannen ...
	 *
	 * Gelesen aus Minecrafts Standard-Pack, also genau die Bilder, die es im
	 * Spiel gibt. Was schon zu einem Item, Block oder einer Ruestung gehoert,
	 * kommt nicht doppelt.
	 *
	 * Gruppe: der oberste Ordner (block, entity, gui ...). Animierte
	 * Texturen (Lava, Wasser) sind normale Bilder mit .mcmeta daneben - die
	 * nimmt PackBuilder automatisch mit.
	 */
	/**
	 * Ein Eintrag je Bilderfolge aus assets/minecraft/particles/*.json.
	 *
	 * WARUM NACH BILDERFOLGE UND NICHT NACH PARTIKEL: Mehrere Partikel
	 * teilen sich dieselben Bilder (Rauch, Wolke, Staub ...). Waehlt man
	 * einen davon, aendern sich im Spiel alle - zwei Eintraege fuer dieselben
	 * Bilder wuerden das Gegenteil versprechen. Der Eintrag nennt deshalb
	 * alle Partikel, die die Folge benutzen.
	 *
	 * Alte 1.8-Packs hatten alle Partikel auf EINEM Blatt
	 * (particle/particles.png) - das passt nicht auf einzelne Bilder und
	 * bleibt daher unter Texturen.
	 */
	private static int addParticles(PackResources pack, List<StudioItem> out) {
		// Bilderfolge (Pfade, durch Komma verbunden) -> Partikelnamen.
		java.util.TreeMap<String, java.util.TreeSet<String>> bySet = new java.util.TreeMap<>();
		java.util.Map<String, List<String>> frames = new HashMap<>();
		try {
			pack.listResources(PackType.CLIENT_RESOURCES, Identifier.DEFAULT_NAMESPACE, "particles",
				(id, supplier) -> {
					String p = id.getPath();
					if (!p.endsWith(".json")) {
						return;
					}
					String name = p.substring(p.lastIndexOf('/') + 1, p.length() - 5);
					try (InputStream s = supplier.get();
					     InputStreamReader r = new InputStreamReader(s, StandardCharsets.UTF_8)) {
						JsonElement root = JsonParser.parseReader(r);
						if (!root.isJsonObject() || !root.getAsJsonObject().has("textures")) {
							return;
						}
						List<String> list = new ArrayList<>();
						for (JsonElement t : root.getAsJsonObject().getAsJsonArray("textures")) {
							Identifier tid = Identifier.tryParse(t.getAsString());
							if (tid != null && tid.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) {
								list.add("particle/" + tid.getPath());
							}
						}
						if (list.isEmpty()) {
							return;
						}
						String key = String.join(",", list);
						bySet.computeIfAbsent(key, k -> new java.util.TreeSet<>()).add(name);
						frames.putIfAbsent(key, List.copyOf(list));
					} catch (Exception e) {
						ResourcePackStudio.LOGGER.debug("[Resource Pack Studio] Skipped particle {}", p, e);
					}
				});
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not list the vanilla particles.", e);
		}
		// Nach Name sortiert, nicht nach Bildpfad - so steht "Explosion"
		// bei E und nicht dort, wo zufaellig ihr erstes Bild einsortiert ist.
		List<StudioItem> found = new ArrayList<>();
		for (Map.Entry<String, java.util.TreeSet<String>> e : bySet.entrySet()) {
			List<StudioItem.Part> parts = new ArrayList<>();
			for (String f : frames.get(e.getKey())) {
				parts.add(new StudioItem.Part(f, List.of(), true));
			}
			found.add(new StudioItem(StudioItems.PARTICLE_ID + String.join("+", e.getValue()),
				StudioItems.PARTICLES, List.copyOf(parts), null, null));
		}
		found.sort(java.util.Comparator.comparing(StudioItem::id));
		out.addAll(found);
		return found.size();
	}

	/**
	 * HUD-Bilder (Herzen, Hotbar, Hunger, Ruestung, Luft, XP-Leiste ...) und
	 * das Feuer in der Ego-Sicht - zusammengefasst zu Eintraegen.
	 *
	 * Seit 1.20.2 liegt jedes HUD-Bild einzeln unter gui/sprites/hud/.
	 * Alte Packs haben alles auf einem Blatt (gui/icons.png) - das laesst
	 * sich nicht auf Herzen, Hotbar usw. aufteilen und bleibt unter Texturen.
	 *
	 * DAS FEUER der Ego-Sicht ist dasselbe Bild wie der Feuer-Block
	 * (block/fire_1, fire_0). Wer es hier waehlt, aendert beides - so ist es
	 * auch im Spiel.
	 */
	private static int addHud(PackResources pack, List<StudioItem> out) {
		java.util.TreeSet<String> paths = new java.util.TreeSet<>();
		java.util.Set<String> all = new HashSet<>();
		try {
			pack.listResources(PackType.CLIENT_RESOURCES, Identifier.DEFAULT_NAMESPACE, "textures",
				(id, supplier) -> {
					String p = id.getPath();
					if (p.endsWith(".png")) {
						String m = p.substring("textures/".length(), p.length() - 4);
						all.add(m);
						if (m.startsWith(HUD_DIR)) {
							paths.add(m);
						}
					}
				});
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not list the HUD textures.", e);
		}
		// Schluessel -> Bilder, Schluessel -> Bereich. Sortiert nach Schluessel.
		java.util.TreeMap<String, List<String>> groups = new java.util.TreeMap<>();
		Map<String, String> area = new HashMap<>();
		for (String p : paths) {
			String rest = p.substring(HUD_DIR.length());
			String key;
			String where;
			if (rest.startsWith("heart/")) {
				String n = rest.substring("heart/".length());
				String kind = n.startsWith("container") ? "container"
					: n.startsWith("vehicle_") ? "vehicle"
					: n.startsWith("hardcore_") ? "hardcore"
					: n.contains("_") && !n.startsWith("full") && !n.startsWith("half")
					? n.substring(0, n.indexOf('_')) : "normal";
				key = "heart/" + kind;
				where = "hearts";
			} else if (rest.indexOf('/') >= 0) {
				continue;                            // Unterordner, die keine Herzen sind: unbekannt
			} else if (rest.startsWith("hotbar")) {
				key = "hotbar";
				where = "hotbar";
			} else if (rest.startsWith("food_")) {
				key = rest.contains("hunger") ? "food_hunger" : "food";
				where = "bars";
			} else if (rest.startsWith("armor_")) {
				key = "armor";
				where = "bars";
			} else if (rest.startsWith("air")) {
				key = "air";
				where = "bars";
			} else if (rest.startsWith("experience_bar")) {
				key = "experience_bar";
				where = "bars";
			} else if (rest.startsWith("jump_bar")) {
				key = "jump_bar";
				where = "bars";
			} else if (rest.startsWith("crosshair")) {
				key = "crosshair";
				where = "other";
			} else {
				key = rest;
				where = "other";
			}
			groups.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
			area.putIfAbsent(key, where);
		}
		// Feuer in der Ego-Sicht: beide Bilder, wenn es sie gibt.
		for (String fire : new String[] {"fire", "soul_fire"}) {
			List<String> f = new ArrayList<>();
			for (String n : new String[] {"block/" + fire + "_1", "block/" + fire + "_0"}) {
				if (all.contains(n)) {
					f.add(n);
				}
			}
			if (!f.isEmpty()) {
				groups.put(fire, f);
				area.put(fire, "first_person");
			}
		}

		int n = 0;
		for (String a : new String[] {"first_person", "hearts", "hotbar", "bars", "other"}) {
			for (Map.Entry<String, List<String>> e : groups.entrySet()) {
				if (!a.equals(area.get(e.getKey()))) {
					continue;
				}
				List<String> files = new ArrayList<>(e.getValue());
				// Voll zuerst, dann halb - die Vorschau zeichnet daraus eine
				// Herzreihe. Hotbar zuerst, dann der Auswahlrahmen.
				files.sort(java.util.Comparator.comparingInt(ItemDiscovery::hudOrder)
					.thenComparing(java.util.Comparator.naturalOrder()));
				List<StudioItem.Part> parts = new ArrayList<>();
				for (String f : files) {
					parts.add(new StudioItem.Part(f, List.of(), true));
				}
				out.add(new StudioItem(StudioItems.HUD_ID + e.getKey(), StudioItems.HUD_GROUP + a,
					List.copyOf(parts), null, null));
				n++;
			}
		}
		return n;
	}

	private static final String HUD_DIR = "gui/sprites/hud/";

	/** Reihenfolge der Bilder eines HUD-Eintrags: Hauptbild zuerst. */
	private static int hudOrder(String path) {
		String n = path.substring(path.lastIndexOf('/') + 1);
		int o = 0;
		if (n.contains("hardcore")) o += 2;
		if (n.contains("blinking")) o += 4;
		if (n.contains("half")) o += 1;
		if (n.contains("selection")) o += 1;
		if (n.contains("offhand") || n.contains("attack")) o += 3;
		if (n.contains("empty") || n.contains("background")) o += 1;
		return o;
	}

	private static int addTextures(PackResources pack, List<StudioItem> out) {
		Set<String> covered = new HashSet<>();
		for (StudioItem it : out) {
			for (StudioItem.Part part : it.parts()) {
				covered.add(part.modern());
			}
		}
		java.util.TreeSet<String> paths = new java.util.TreeSet<>();
		try {
			pack.listResources(PackType.CLIENT_RESOURCES, Identifier.DEFAULT_NAMESPACE, "textures",
				(id, supplier) -> {
					String p = id.getPath();
					if (p.endsWith(".png")) {
						paths.add(p.substring("textures/".length(), p.length() - 4));
					}
				});
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not list the vanilla textures.", e);
		}
		int n = 0;
		for (String modern : paths) {
			if (covered.contains(modern)) {
				continue;
			}
			int slash = modern.indexOf('/');
			String folder = slash > 0 ? modern.substring(0, slash) : "";
			// Bloecke und Items hatten in 1.8 andere Ordner und teils
			// andere Namen - alles andere liegt in alten Packs am selben Ort.
			List<String> legacy = folder.equals("block") || folder.equals("item") ? legacyOf(modern) : List.of();
			out.add(StudioItem.flat(StudioItems.TEX_ID + modern, StudioItems.TEX_GROUP + folder, modern, legacy));
			n++;
		}
		return n;
	}

	/** 1.8 hatte "items"/"blocks" statt "item"/"block" - und teils andere Namen. */
	private static List<String> legacyOf(String modern) {
		String l = LegacyBlocks.legacy(modern);
		return l == null ? List.of() : List.of(l);
	}

	/**
	 * Ein Block mit 3D-Vorschau, oder null, wenn sein Modell keine Quader
	 * hat (Kisten, Betten, Schilder - die zeichnet Minecraft anders).
	 */
	private static StudioItem block(PackResources pack, Item item, String itemId) throws Exception {
		JsonElement def = read(pack, Identifier.withDefaultNamespace("items/" + itemId + ".json"));
		if (def == null || !def.isJsonObject()) {
			return null;
		}
		String model = baseModel(def.getAsJsonObject().get("model"), 0);

		// Kette der Modelle ablaufen: Bilder sammeln (das Kind gewinnt) und
		// das erste Modell mit Elementen merken.
		Map<String, String> textures = new HashMap<>();
		JsonArray elements = null;
		for (int i = 0; model != null && i < MAX_PARENTS; i++) {
			Identifier mid = Identifier.tryParse(model);
			if (mid == null) {
				return null;
			}
			JsonElement m = read(pack, Identifier.fromNamespaceAndPath(mid.getNamespace(), "models/" + mid.getPath() + ".json"));
			if (m == null || !m.isJsonObject()) {
				break;
			}
			JsonObject o = m.getAsJsonObject();
			if (o.has("textures") && o.get("textures").isJsonObject()) {
				for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("textures").entrySet()) {
					if (e.getValue().isJsonPrimitive()) {
						textures.putIfAbsent(e.getKey(), e.getValue().getAsString());
					}
				}
			}
			if (elements == null && o.has("elements") && o.get("elements").isJsonArray()) {
				elements = o.getAsJsonArray("elements");
			}
			JsonElement parent = o.get("parent");
			model = parent != null && parent.isJsonPrimitive() ? parent.getAsString() : null;
		}
		if (elements == null || elements.isEmpty()) {
			return null;
		}

		// Quader einlesen. Teile entstehen dabei in der Reihenfolge, in der
		// sie zuerst gebraucht werden.
		List<String> paths = new ArrayList<>();
		List<StudioItem.Box> boxes = new ArrayList<>();
		for (JsonElement el : elements) {
			if (!el.isJsonObject()) {
				continue;
			}
			JsonObject e = el.getAsJsonObject();
			float[] from = vec(e.get("from"));
			float[] to = vec(e.get("to"));
			if (from == null || to == null || !e.has("faces") || !e.get("faces").isJsonObject()) {
				continue;
			}
			JsonObject faces = e.getAsJsonObject("faces");
			// Standard-Ausschnitte wie in Minecraft, wenn "uv" fehlt.
			StudioItem.Face up = face(faces, "up", textures, paths,
				from[0], from[2], to[0], to[2]);
			StudioItem.Face north = face(faces, "north", textures, paths,
				16 - to[0], 16 - to[1], 16 - from[0], 16 - from[1]);
			StudioItem.Face east = face(faces, "east", textures, paths,
				16 - to[2], 16 - to[1], 16 - from[2], 16 - from[1]);
			if (up == null && north == null && east == null) {
				continue;
			}
			boxes.add(new StudioItem.Box(from[0], from[1], from[2], to[0], to[1], to[2], up, north, east));
		}
		if (boxes.isEmpty()) {
			return null;
		}
		// Hinten zuerst: Je weiter nach Osten, oben und Norden, desto naeher
		// am Betrachter. So verdecken vordere Quader die hinteren richtig.
		boxes.sort((a, b) -> Float.compare(
			(a.x1() + a.x2()) + (a.y1() + a.y2()) - (a.z1() + a.z2()),
			(b.x1() + b.x2()) + (b.y1() + b.y2()) - (b.z1() + b.z2())));

		// Uebrige Bilder des Modells (Partikel, Unterseite ...) auch als Teile.
		for (String v : textures.values()) {
			String p = resolve(v, textures);
			if (p != null && !paths.contains(p)) {
				paths.add(p);
			}
		}

		// Eigene Bilder: der Name passt zum Block ("oak_log" -> oak_log,
		// oak_log_top; "snow_block" -> snow). Alles andere ist geliehen
		// (Eichentreppe -> Eichenbretter, Werkbank -> Bretter unten).
		List<StudioItem.Part> parts = new ArrayList<>();
		for (String p : paths) {
			String name = p.substring(p.lastIndexOf('/') + 1);
			boolean own = name.startsWith(itemId) || itemId.startsWith(name);
			parts.add(new StudioItem.Part(p, legacyOf(p), own));
		}

		String block = item instanceof BlockItem bi ? BuiltInRegistries.BLOCK.getKey(bi.getBlock()).getPath() : null;
		return new StudioItem(itemId, StudioItems.OTHER, List.copyOf(parts), List.copyOf(boxes), block);
	}

	private static float[] vec(JsonElement arr) {
		if (arr == null || !arr.isJsonArray() || arr.getAsJsonArray().size() != 3) {
			return null;
		}
		float[] v = new float[3];
		for (int i = 0; i < 3; i++) {
			JsonElement e = arr.getAsJsonArray().get(i);
			if (!e.isJsonPrimitive()) {
				return null;
			}
			v[i] = e.getAsFloat();
		}
		return v;
	}

	/** Eine Seite: Bild aufloesen, Teil-Nummer vergeben, Ausschnitt lesen. */
	private static StudioItem.Face face(JsonObject faces, String side, Map<String, String> textures,
	                                    List<String> paths, float du1, float dv1, float du2, float dv2) {
		JsonElement f = faces.get(side);
		if (f == null || !f.isJsonObject()) {
			return null;
		}
		String tex = faceTexture(faces, side, textures);
		if (tex == null) {
			return null;
		}
		int part = paths.indexOf(tex);
		if (part < 0) {
			paths.add(tex);
			part = paths.size() - 1;
		}
		float[] uv = {du1, dv1, du2, dv2};
		JsonElement u = f.getAsJsonObject().get("uv");
		if (u != null && u.isJsonArray() && u.getAsJsonArray().size() == 4) {
			for (int i = 0; i < 4; i++) {
				uv[i] = u.getAsJsonArray().get(i).getAsFloat();
			}
		}
		JsonElement ti = f.getAsJsonObject().get("tintindex");
		int tint = ti != null && ti.isJsonPrimitive() ? ti.getAsInt() : -1;
		return new StudioItem.Face(part, uv[0], uv[1], uv[2], uv[3], 0, tint);
	}

	private static String faceTexture(JsonObject faces, String side, Map<String, String> textures) {
		JsonElement f = faces.get(side);
		if (f == null || !f.isJsonObject() || !f.getAsJsonObject().has("texture")) {
			return null;
		}
		return resolve(f.getAsJsonObject().get("texture").getAsString(), textures);
	}

	/** "#side" -> "block/oak_log" ueber die Bildliste. null, wenn es kein Block-Bild ist. */
	private static String resolve(String ref, Map<String, String> textures) {
		String v = ref;
		for (int i = 0; v != null && v.startsWith("#") && i < 10; i++) {
			v = textures.get(v.substring(1));
		}
		if (v == null || v.startsWith("#")) {
			return null;
		}
		Identifier t = Identifier.tryParse(v);
		if (t == null || !Identifier.DEFAULT_NAMESPACE.equals(t.getNamespace())) {
			return null;
		}
		return t.getPath().startsWith("block/") ? t.getPath() : null;
	}

	/**
	 * Sucht im Item-Eintrag das Modell des Grundzustands.
	 *
	 * "special" (Schild, Kisten, Koepfe ...) wird bewusst NICHT aufgeloest:
	 * Diese Items zeichnet Minecraft aus mehreren Teilen, ein einzelnes
	 * Bild gibt es nicht.
	 */
	private static String baseModel(JsonElement node, int depth) {
		if (node == null || !node.isJsonObject() || depth > 8) {
			return null;
		}
		JsonObject o = node.getAsJsonObject();
		String type = o.has("type") ? o.get("type").getAsString() : "";
		if (type.endsWith("special")) {
			return null;
		}
		if (type.endsWith(":model") || type.equals("model")) {
			JsonElement m = o.get("model");
			return m != null && m.isJsonPrimitive() ? m.getAsString() : null;
		}
		// Je nach Ansicht verschieden (Fernrohr, Dreizack): die Fassung fuer
		// das Inventar ("gui") gewinnt - in der Hand sind sie 3D.
		JsonElement gui = guiCase(o);
		if (gui != null) {
			String r = baseModel(gui, depth + 1);
			if (r != null) {
				return r;
			}
		}
		for (String key : new String[] {"fallback", "on_false"}) {
			String r = baseModel(o.get(key), depth + 1);
			if (r != null) {
				return r;
			}
		}
		for (String key : new String[] {"cases", "entries", "models"}) {
			JsonElement arr = o.get(key);
			if (arr != null && arr.isJsonArray()) {
				JsonArray a = arr.getAsJsonArray();
				for (JsonElement e : a) {
					// cases/entries: {model: {...}}, models: {...} direkt
					JsonElement inner = e.isJsonObject() && e.getAsJsonObject().has("model")
						&& e.getAsJsonObject().get("model").isJsonObject()
						? e.getAsJsonObject().get("model") : e;
					String r = baseModel(inner, depth + 1);
					if (r != null) {
						return r;
					}
				}
			}
		}
		return null;
	}

	/** Bei select nach display_context: das Modell fuer "gui", sonst null. */
	private static JsonElement guiCase(JsonObject o) {
		JsonElement prop = o.get("property");
		JsonElement cases = o.get("cases");
		if (prop == null || !prop.isJsonPrimitive() || !prop.getAsString().endsWith("display_context")
			|| cases == null || !cases.isJsonArray()) {
			return null;
		}
		for (JsonElement c : cases.getAsJsonArray()) {
			if (!c.isJsonObject()) {
				continue;
			}
			JsonElement when = c.getAsJsonObject().get("when");
			boolean gui = when != null && (when.isJsonArray()
				? when.getAsJsonArray().contains(new com.google.gson.JsonPrimitive("gui"))
				: when.isJsonPrimitive() && when.getAsString().equals("gui"));
			if (gui) {
				return c.getAsJsonObject().get("model");
			}
		}
		return null;
	}

	// ------------------------------------------------------------------
	// Sondermodelle: Kisten, Betten, Shulker, Banner, Koepfe, Schild ...
	// ------------------------------------------------------------------

	/**
	 * Items, die Minecraft aus einem Wesen-Modell zeichnet. Ihre Bilder
	 * liegen unter textures/entity/ und sind "Faltbogen" - alle Seiten auf
	 * einem Bild. Die Vorschau zeigt den ganzen Bogen.
	 *
	 * Welche Bilder: aus dem Eintrag "texture" des Sondermodells, oder fest
	 * je Art (Schild, Banner, Koepfe). Nur Bilder, die es in Vanilla gibt.
	 * Spielerkoepfe fehlen - die zeigen einen Skin, kein Pack-Bild.
	 */
	private static StudioItem special(PackResources pack, Item item, String itemId, Set<List<String>> seen) throws Exception {
		JsonElement def = read(pack, Identifier.withDefaultNamespace("items/" + itemId + ".json"));
		if (def == null || !def.isJsonObject()) {
			return null;
		}
		JsonObject sp = findSpecial(def.getAsJsonObject().get("model"), 0);
		if (sp == null) {
			return null;
		}
		String type = sp.has("type") ? path(sp.get("type").getAsString()) : "";
		String tex = sp.has("texture") ? path(sp.get("texture").getAsString()) : null;
		List<String> textures = new ArrayList<>();
		switch (type) {
			case "chest" -> {
				if (tex != null) {
					textures.add("entity/chest/" + tex);
					textures.add("entity/chest/" + tex + "_left");
					textures.add("entity/chest/" + tex + "_right");
				}
			}
			case "bed" -> {
				if (tex != null) {
					textures.add("entity/bed/" + tex);
				}
			}
			case "shulker_box" -> {
				if (tex != null) {
					textures.add("entity/shulker/" + tex);
				}
			}
			case "banner" -> {
				textures.add("entity/banner_base");
				textures.addAll(listTextures(pack, "entity/banner"));
			}
			case "shield" -> {
				textures.add("entity/shield_base_nopattern");
				textures.add("entity/shield_base");
				textures.addAll(listTextures(pack, "entity/shield"));
			}
			case "conduit" -> {
				textures.add("entity/conduit/base");
				textures.add("entity/conduit/cage");
			}
			case "decorated_pot" -> {
				textures.add("entity/decorated_pot/decorated_pot_base");
				textures.add("entity/decorated_pot/decorated_pot_side");
			}
			case "head" -> {
				String kind = sp.has("kind") ? sp.get("kind").getAsString() : "";
				String t = switch (kind) {
					case "skeleton" -> "entity/skeleton/skeleton";
					case "wither_skeleton" -> "entity/skeleton/wither_skeleton";
					case "zombie" -> "entity/zombie/zombie";
					case "creeper" -> "entity/creeper/creeper";
					case "piglin" -> "entity/piglin/piglin";
					case "dragon" -> "entity/enderdragon/dragon";
					default -> null;
				};
				if (t != null) {
					textures.add(t);
				}
			}
			default -> {
				// Kupfergolem-Statue u. ae.: "texture" ist ein voller Pfad.
				if (tex != null && tex.startsWith("textures/") && tex.endsWith(".png")) {
					textures.add(tex.substring(9, tex.length() - 4));
				}
			}
		}
		// Nur, was es wirklich gibt.
		textures.removeIf(t -> !exists(pack, "textures/" + t + ".png"));
		if (textures.isEmpty() || !seen.add(List.copyOf(textures))) {
			// Leer - oder dieselben Bilder wie ein Eintrag davor (16 Banner
			// teilen sich ein Bild, gewachste Statuen die ungewachsten).
			return null;
		}
		List<StudioItem.Part> parts = new ArrayList<>();
		for (String t : textures) {
			parts.add(new StudioItem.Part(t, List.of(), true));
		}
		String block = item instanceof BlockItem bi ? BuiltInRegistries.BLOCK.getKey(bi.getBlock()).getPath() : null;
		// 3D-Vorschau, wo das Modell bekannt ist - sonst der ganze Bogen.
		List<StudioItem.Box> boxes = switch (type) {
			case "chest" -> EntityModels.chest();
			case "shulker_box" -> EntityModels.shulker();
			case "bed" -> EntityModels.bed();
			case "banner" -> EntityModels.banner();
			case "shield" -> EntityModels.shield();
			case "head" -> {
				// Skelett, Wither, Creeper: 64x32. Zombie, Piglin: 64x64.
				// Drache: anderes Modell - Bogen.
				String t0 = textures.get(0);
				yield t0.contains("enderdragon") ? null
					: EntityModels.head(64, t0.contains("zombie") || t0.contains("piglin") ? 64 : 32);
			}
			default -> null;
		};
		return new StudioItem(itemId, StudioItems.OTHER, List.copyOf(parts), boxes, block);
	}

	/** Erstes Sondermodell im Item-Eintrag (Grundzustand bevorzugt). */
	private static JsonObject findSpecial(JsonElement node, int depth) {
		if (node == null || !node.isJsonObject() || depth > 8) {
			return null;
		}
		JsonObject o = node.getAsJsonObject();
		String type = o.has("type") ? o.get("type").getAsString() : "";
		if (type.endsWith("special")) {
			JsonElement m = o.get("model");
			return m != null && m.isJsonObject() ? m.getAsJsonObject() : null;
		}
		for (String key : new String[] {"fallback", "on_false"}) {
			JsonObject r = findSpecial(o.get(key), depth + 1);
			if (r != null) {
				return r;
			}
		}
		JsonElement cases = o.get("cases");
		if (cases != null && cases.isJsonArray()) {
			for (JsonElement c : cases.getAsJsonArray()) {
				if (c.isJsonObject()) {
					JsonObject r = findSpecial(c.getAsJsonObject().get("model"), depth + 1);
					if (r != null) {
						return r;
					}
				}
			}
		}
		return null;
	}

	/**
	 * Alle Bilder eines Ordners unter textures/ ("entity/banner" -> die
	 * Banner-Muster), sortiert. Fuer Banner und Schild: Die Muster sind
	 * eigene Bilder und gehoeren zum selben Eintrag.
	 */
	private static List<String> listTextures(PackResources pack, String dir) {
		java.util.TreeSet<String> out = new java.util.TreeSet<>();
		try {
			pack.listResources(PackType.CLIENT_RESOURCES, Identifier.DEFAULT_NAMESPACE, "textures/" + dir,
				(id, supplier) -> {
					String p = id.getPath();
					if (p.endsWith(".png")) {
						out.add(p.substring("textures/".length(), p.length() - 4));
					}
				});
		} catch (Throwable ignored) {
		}
		return new ArrayList<>(out);
	}

	private static String path(String ref) {
		Identifier id = Identifier.tryParse(ref);
		return id == null ? ref : id.getPath();
	}

	private static boolean exists(PackResources pack, String path) {
		try {
			return pack.getResource(PackType.CLIENT_RESOURCES, Identifier.withDefaultNamespace(path)) != null;
		} catch (Throwable e) {
			return false;
		}
	}

	private static JsonElement read(PackResources pack, Identifier id) throws Exception {
		IoSupplier<InputStream> in = pack.getResource(PackType.CLIENT_RESOURCES, id);
		if (in == null) {
			return null;
		}
		try (InputStream s = in.get();
		     InputStreamReader r = new InputStreamReader(s, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(r);
		}
	}
}
