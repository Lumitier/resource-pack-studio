package com.lumitier.resourcepackstudio.scan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Die PvP-Items oben in der Sidebar - von Hand gepflegt, mit den alten
 * 1.8-Namen. Alle anderen Items ermittelt ItemDiscovery im Spiel.
 *
 * DIE ALTEN NAMEN SIND NACHGESCHLAGEN, NICHT GERATEN: Mit 1.13 hat Mojang
 * viele Texturen umbenannt ("The Flattening"). Wo der alte Name anders
 * lautet, steht er hier ausdruecklich; sonst gilt der neue Name auch im
 * alten Ordner textures/items. Items, die es vor 1.13 nicht gab
 * (Netherite, Kupfer, Armbrust, Streitkolben ...), haben keinen alten Pfad.
 *
 * Die modernen Namen sind gegen die Texturen von Minecraft 1.21.11
 * abgeglichen.
 */
public final class StudioItems {

	private StudioItems() {}

	public static final String SWORDS = "swords";
	public static final String AXES = "axes";
	public static final String PICKAXES = "pickaxes";
	public static final String ARMOR = "armor";
	public static final String COMBAT = "combat";
	public static final String UTILITY = "utility";
	/** Alle uebrigen Items - werden im Spiel ermittelt, siehe ItemDiscovery. */
	public static final String OTHER = "other";
	/** Getragene Ruestung - wie sie am Koerper aussieht, nicht im Inventar. */
	public static final String WORN = "worn";
	/** Kennung getragener Ruestung: "worn:" + Vanilla-Item ("worn:diamond_helmet"). Gruppe "worn/<material>". */
	public static final String WORN_ID = "worn:";
	/** Gruppe eines Sounds: "sound/" + oberster Ordner ("sound/damage"). */
	public static final String SOUND_GROUP = "sound/";
	/** Kennung eines Sounds: "sound:" + Pfad ohne sounds/ und .ogg ("sound:damage/hit1"). */
	public static final String SOUND_ID = "sound:";

	/**
	 * Alle uebrigen Texturen: "tex:" + Pfad unter textures/ ohne .png
	 * ("tex:block/lava_still"). Gruppe "tex/" + oberster Ordner ("tex/block").
	 */
	public static final String TEX_ID = "tex:";
	public static final String TEX_GROUP = "tex/";

	/**
	 * Partikel: "particle:" + Namen der Partikel, die genau diese Bilder
	 * benutzen, mit "+" verbunden ("particle:explosion",
	 * "particle:dust_plume+white_smoke"). Ein Eintrag pro Bilderfolge aus
	 * assets/minecraft/particles/*.json - nicht pro Einzelbild: Explosion
	 * hat 16 Bilder, waehlen will man sie nur als Ganzes.
	 */
	public static final String PARTICLE_ID = "particle:";

	/**
	 * HUD und Ego-Sicht: "hud:" + Schluessel ("hud:heart/frozen",
	 * "hud:hotbar", "hud:fire"). Gruppe "hud/" + Bereich ("hud/hearts").
	 * Ein Eintrag fasst zusammen, was zusammengehoert - die gefrorenen
	 * Herzen sind EIN Eintrag mit voll, halb, Hardcore und blinkend.
	 */
	public static final String HUD_ID = "hud:";
	public static final String HUD_GROUP = "hud/";
	public static final String PARTICLES = "particle";

	/**
	 * Himmel: "sky:" + Ordner der Dimension im OptiFine-Format
	 * ("sky:world0" = Oberwelt, "sky:world-1" = Nether, "sky:world1" = Ende).
	 */
	public static final String SKY_ID = "sky:";
	public static final String SKY = "sky";

	/** Wo Custom Skies in einem Pack liegen - OptiFine, und davor MCPatcher. */
	public static final String[] SKY_ROOTS = {"assets/minecraft/optifine/sky/", "assets/minecraft/mcpatcher/sky/"};

	/** Die drei Dimensionen, in der Reihenfolge der Sidebar. */
	public static final String[] SKY_DIMS = {"world0", "world-1", "world1"};

	// ------------------------------------------------------------------
	// Alles Uebrige eines Packs: jede Datei unter assets/, die kein
	// Vanilla-Bild, kein Sound und kein Himmel ist.
	// ------------------------------------------------------------------

	public static final String FILE_ID = "file:";
	public static final String FILE_GROUP = "file/";
	/** Teil-Pfad, der schon der volle Pfad im Pack ist. */
	public static final String RAW = "raw:";

	/** Kategorien der Dateien, in dieser Reihenfolge in der Seitenleiste. */
	public static final String[] FILE_CATS = {"models", "lang", "fonts", "shaders", "optifine", "mods", "other"};

	/**
	 * Kategorie einer Datei (Pfad klein, ab der Wurzel des Packs), oder null,
	 * wenn sie nicht als eigener Eintrag erscheinen soll.
	 */
	public static String fileCategory(String path) {
		if (path.endsWith("/") || !path.startsWith("assets/")) {
			return null;
		}
		String rest = path.substring("assets/".length());
		int slash = rest.indexOf('/');
		if (slash <= 0) {
			return null;
		}
		String ns = rest.substring(0, slash);
		String r = rest.substring(slash + 1);
		if (r.isEmpty() || r.startsWith(".")) {
			return null;
		}
		// Animations-Daten reisen mit ihrem Bild (PackBuilder).
		if (r.endsWith(".png.mcmeta")) {
			return null;
		}
		if (!"minecraft".equals(ns)) {
			return "mods";
		}
		if (r.startsWith("optifine/sky/") || r.startsWith("mcpatcher/sky/")) {
			return null;
		}
		if (r.startsWith("optifine/") || r.startsWith("mcpatcher/")) {
			return "optifine";
		}
		if (r.startsWith("models/") || r.startsWith("items/") || r.startsWith("blockstates/")
			|| r.startsWith("equipment/")) {
			return "models";
		}
		if (r.startsWith("lang/") || r.startsWith("texts/")) {
			return "lang";
		}
		if (r.startsWith("font/")) {
			return "fonts";
		}
		if (r.startsWith("shaders/") || r.startsWith("post_effect/")) {
			return "shaders";
		}
		return "other";
	}

	/** Gruppe innerhalb der Kategorie: Ordner, bei Mods der Namensraum. */
	private static String fileFolder(String path, String cat) {
		String rest = path.substring("assets/".length());
		String ns = rest.substring(0, rest.indexOf('/'));
		String r = rest.substring(ns.length() + 1);
		if ("mods".equals(cat)) {
			return ns;
		}
		String[] seg = r.split("/");
		if (seg.length <= 1) {
			return "";
		}
		if (("models".equals(seg[0]) || "optifine".equals(seg[0]) || "mcpatcher".equals(seg[0])
			|| "textures".equals(seg[0])) && seg.length > 2) {
			return seg[0] + "/" + seg[1];
		}
		return seg[0];
	}

	public static StudioItem file(String path, String cat) {
		return new StudioItem(FILE_ID + path, FILE_GROUP + cat + "/" + fileFolder(path, cat),
			List.of(new StudioItem.Part(RAW + path, List.of(), true)), null, null);
	}

	/** Ein Himmel-Eintrag. Der Teil ist nur ein Platzhalter - gesucht wird nach dem Ordner. */
	public static StudioItem sky(String dim) {
		return new StudioItem(SKY_ID + dim, SKY,
			List.of(new StudioItem.Part("optifine/sky/" + dim, List.of(), true)), null, null);
	}

	private static final List<StudioItem> ALL = build();

	public static List<StudioItem> all() {
		return ALL;
	}

	private static List<StudioItem> build() {
		List<StudioItem> l = new ArrayList<>();

		// Werkzeuge: Holz und Gold hiessen bis 1.12 "wood_" und "gold_".
		for (String tool : new String[] {"sword", "axe", "pickaxe"}) {
			String group = tool.equals("sword") ? SWORDS : tool.equals("axe") ? AXES : PICKAXES;
			l.add(item("wooden_" + tool, group, "wood_" + tool));
			l.add(item("stone_" + tool, group, "stone_" + tool));
			l.add(item("copper_" + tool, group));
			l.add(item("iron_" + tool, group, "iron_" + tool));
			l.add(item("golden_" + tool, group, "gold_" + tool));
			l.add(item("diamond_" + tool, group, "diamond_" + tool));
			l.add(item("netherite_" + tool, group));
		}

		// Ruestung: Gold hiess "gold_", Kette hiess schon "chainmail_".
		String[] pieces = {"helmet", "chestplate", "leggings", "boots"};
		for (String p : pieces) {
			// Leder: Grundbild (im Spiel eingefaerbt) + Overlay darueber.
			l.add(new StudioItem("leather_" + p, ARMOR, List.of(
				new StudioItem.Part("item/leather_" + p, List.of("items/leather_" + p), true),
				new StudioItem.Part("item/leather_" + p + "_overlay", List.of("items/leather_" + p + "_overlay"), true)),
				null, null));
			l.add(item("chainmail_" + p, ARMOR, "chainmail_" + p));
			l.add(item("copper_" + p, ARMOR));
			l.add(item("iron_" + p, ARMOR, "iron_" + p));
			l.add(item("golden_" + p, ARMOR, "gold_" + p));
			l.add(item("diamond_" + p, ARMOR, "diamond_" + p));
			l.add(item("netherite_" + p, ARMOR));
		}

		// Getragene Ruestung - je Teil ein Eintrag (Helm, Brust, Hose,
		// Schuhe). Seit 1.21.2 unter entity/equipment/, davor (auch in 1.8)
		// unter models/armor/<material>_layer_1 bzw. _layer_2 fuer die Hose.
		// Helm, Brust und Schuhe liegen in EINEM Bild (Lage 1) - beim
		// Erstellen setzt WornComposer es aus den gewaehlten Packs zusammen.
		String[][] worn = {
			// Material im Pfad, alter Name, Item-Vorsilbe
			{"leather", "leather", "leather"}, {"chainmail", "chainmail", "chainmail"},
			{"copper", null, "copper"}, {"iron", "iron", "iron"}, {"gold", "gold", "golden"},
			{"diamond", "diamond", "diamond"}, {"netherite", "netherite", "netherite"}};
		for (String[] m : worn) {
			String group = WORN + "/" + m[0];
			List<StudioItem.Part> layer1 = new ArrayList<>();
			List<StudioItem.Part> layer2 = new ArrayList<>();
			layer1.add(wornPart("humanoid/" + m[0], m[1] == null ? null : m[1] + "_layer_1"));
			layer2.add(wornPart("humanoid_leggings/" + m[0], m[1] == null ? null : m[1] + "_layer_2"));
			if (m[0].equals("leather")) {
				layer1.add(wornPart("humanoid/leather_overlay", "leather_layer_1_overlay"));
				layer2.add(wornPart("humanoid_leggings/leather_overlay", "leather_layer_2_overlay"));
			}
			l.add(new StudioItem(WORN_ID + m[2] + "_helmet", group, List.copyOf(layer1),
				wornBoxes(m[0], EntityModels.Piece.HELMET), null));
			l.add(new StudioItem(WORN_ID + m[2] + "_chestplate", group, List.copyOf(layer1),
				wornBoxes(m[0], EntityModels.Piece.CHESTPLATE), null));
			l.add(new StudioItem(WORN_ID + m[2] + "_leggings", group, List.copyOf(layer2),
				wornBoxes(m[0], EntityModels.Piece.LEGGINGS), null));
			l.add(new StudioItem(WORN_ID + m[2] + "_boots", group, List.copyOf(layer1),
				wornBoxes(m[0], EntityModels.Piece.BOOTS), null));
		}
		l.add(new StudioItem(WORN_ID + "turtle_helmet", WORN + "/turtle",
			List.of(wornPart("humanoid/turtle_scute", "turtle_layer_1")),
			EntityModels.armor(EntityModels.Piece.HELMET, 0), null));
		// Elytra: seit 1.9 unter entity/elytra.png. Vorschau als Bogen.
		l.add(new StudioItem(WORN_ID + "elytra", WORN + "/elytra", List.of(new StudioItem.Part(
			"entity/equipment/wings/elytra", List.of("entity/elytra"), true)), null, null));

		// Kampf
		l.add(item("ender_pearl", COMBAT, "ender_pearl"));
		l.add(item("golden_apple", COMBAT, "apple_golden"));
		l.add(item("bow", COMBAT, "bow_standby"));
		l.add(item("arrow", COMBAT, "arrow"));
		l.add(StudioItem.flat("crossbow", COMBAT, "item/crossbow_standby", List.of()));
		l.add(item("potion", COMBAT, "potion_bottle_drinkable"));
		l.add(item("splash_potion", COMBAT, "potion_bottle_splash"));
		l.add(item("lingering_potion", COMBAT));
		// 1.11/1.12 hiess die Textur "totem".
		l.add(item("totem_of_undying", COMBAT, "totem"));
		l.add(item("fishing_rod", COMBAT, "fishing_rod_uncast"));
		l.add(item("snowball", COMBAT, "snowball"));
		l.add(item("egg", COMBAT, "egg"));
		l.add(item("mace", COMBAT));
		l.add(item("wind_charge", COMBAT));

		// Nuetzliches
		l.add(item("cooked_beef", UTILITY, "beef_cooked"));
		l.add(item("golden_carrot", UTILITY, "carrot_golden"));
		l.add(item("water_bucket", UTILITY, "bucket_water"));
		l.add(item("lava_bucket", UTILITY, "bucket_lava"));
		l.add(item("bucket", UTILITY, "bucket_empty"));
		l.add(item("experience_bottle", UTILITY, "experience_bottle"));
		l.add(item("flint_and_steel", UTILITY, "flint_and_steel"));
		l.add(item("shears", UTILITY, "shears"));

		return Collections.unmodifiableList(l);
	}

	private static StudioItem.Part wornPart(String modern, String legacyName) {
		return new StudioItem.Part("entity/equipment/" + modern,
			legacyName == null ? List.of() : List.of("models/armor/" + legacyName), true);
	}

	/** Leder hat ein Overlay - dessen Quader liegen direkt auf den Grundquadern. */
	private static List<StudioItem.Box> wornBoxes(String material, EntityModels.Piece piece) {
		return material.equals("leather") ? EntityModels.armorWithOverlay(piece) : EntityModels.armor(piece, 0);
	}

	private static StudioItem item(String id, String group, String... legacy) {
		List<String> old = new ArrayList<>(legacy.length);
		for (String l : legacy) {
			old.add("items/" + l);
		}
		return StudioItem.flat(id, group, "item/" + id, List.copyOf(old));
	}
}
