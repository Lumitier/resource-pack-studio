package com.lumitier.resourcepackstudio.client;

import com.lumitier.lumilib.client.Draw;
import com.lumitier.lumilib.client.LumiScreen;
import com.lumitier.lumilib.client.Metrics;
import com.lumitier.lumilib.client.ScaledScreen;
import com.lumitier.lumilib.client.SearchField;
import com.lumitier.lumilib.client.Surface;
import com.lumitier.lumilib.client.Anim;
import com.lumitier.lumilib.client.Theme;
import com.lumitier.lumilib.client.Ui;
import com.lumitier.lumilib.client.gpu.Backdrop;
import com.lumitier.lumilib.client.gpu.Sdf;
import com.lumitier.resourcepackstudio.ResourcePackStudio;
import com.lumitier.resourcepackstudio.scan.PackScanner;
import com.lumitier.resourcepackstudio.scan.StudioItem;
import com.lumitier.resourcepackstudio.scan.StudioItems;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.ScreenRect;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Das Studio: links die Items, rechts alle Texturen, die die Packs dafuer
 * haben.
 *
 * AUFBAU WIE DER LUMILIB-HUB - gleiche Masse, gleiche Reihenfolge beim
 * Zeichnen (Bildschirmkopie, Unschaerfe, Abdunklung, Schatten, Glas,
 * Sidebar). Dadurch sieht das Studio aus wie ein Teil des Hubs.
 *
 * DIE AKTIVEN PACKS SPIELEN KEINE ROLLE: Die Bilder in der Sidebar kommen
 * aus Minecrafts Standard-Pack, die der Varianten direkt aus den Dateien
 * (siehe Textures).
 *
 * GLEICHE GROESSE AUF JEDER GUI-STUFE: ScaledScreen aus LumiLib, wie der
 * Hub selbst.
 *
 * KEINE NEUEN OBJEKTE PRO BILD: Namen, Zaehler und gekuerzte Pack-Namen
 * werden einmal berechnet - bei init(), nach jeder Suche und beim Klicken.
 * render() liest nur.
 */
public final class StudioScreen extends ScaledScreen implements LumiScreen {

	private static final int PREVIEW = 56;
	private static final int CARD_PAD = 10;
	private static final int ART_H = PREVIEW + 12;
	private static final int CARD_H = CARD_PAD + ART_H + 8 + Ui.SMALL_H + 4 + Ui.SMALL_H + Ui.SMALL_D + CARD_PAD;
	private static final int CARD_MIN_W = 104;
	private static final int CARD_GAP = Metrics.CARD_GAP;
	private static final int ITEM_ICON = 16;
	/** Wie lange ein Partikel-Einzelbild in der Vorschau steht. Minecraft spielt sie aehnlich schnell ab. */
	private static final long PARTICLE_FRAME_MS = 120L;
	private static final int GROUP_H = Metrics.SECTION_H;

	/** Zuletzt offenes Item - beim naechsten Oeffnen steht man wieder dort. */
	private static String lastItem;

	private final Screen parent;
	/** Alle Items - PvP zuerst, dann der Rest. Wechselt nach der ersten Suche. */
	private List<StudioItem> items = StudioIndex.items();
	/** Anzeige-Reihenfolge: PvP wie vorgegeben, der Rest A-Z nach Namen. */
	private int[] order = new int[0];
	private final SearchField search = new SearchField();
	/** Kleingeschriebene Namen - fuer die Suche, einmal berechnet. */
	private String[] itemKeys = new String[0];
	private String noMatchLabel = "";
	private int searchY;

	// Lage - wie im Hub
	private int px, py, pw, ph;
	private int sx, sy, sw, sh;
	private int cx, cy, cw, ch;
	private int listTop, listBottom;
	private int sideTop, sideBottom;
	private int cols, colW;

	// Sidebar-Zeilen: Gruppenkopf (item == -1) oder Item
	private String[] rowLabel = new String[0];
	private int[] rowItem = new int[0];
	private int[] rowY = new int[0];
	private int[] rowH = new int[0];
	private int sideHeight;
	private int sideScroll;

	// Inhalt
	private int selected;
	private int scroll;
	private int contentHeight;

	// Zwischenspeicher, neu gebaut bei Aenderungen
	private int builtVersion = Integer.MIN_VALUE;
	private String[] itemNames = new String[0];
	private String[] itemCounts = new String[0];
	@SuppressWarnings("unchecked")
	private List<PackScanner.Variant>[] variants = new List[0];
	private String[] cardNames = new String[0];
	private String headerTitle = "";
	private String headerCount = "";
	private String headerSub = "";
	/** Kleine Zeile unter dem Namen einer Karte: woher die Version kommt. */
	private String[] cardFrom = new String[0];
	private String sideTitle = "";
	private String sideSub = "";
	private String vanillaLabel = "";
	private String emptyLabel = "";
	private String scanningLabel = "";
	private String rescanLabel = "";
	private String failedLabel = "";

	// Knopf "Rescan" oben rechts - Lage fuer Klicks
	private int rescanX, rescanY, rescanW, rescanH;
	// Knopf "Alles abwaehlen" links daneben - nur, wenn etwas gewaehlt ist
	private int clearX, clearW;
	private String clearLabel = "";

	// ---- Pack erstellen ------------------------------------------------
	private static final int BTN_H = 20;

	/** Was gerade ueber dem Studio liegt. */
	private enum Dialog { NONE, NAME, WORKING, DONE, ERROR, CLEAR, OPEN }

	/** Eigenes Pack, das gerade bearbeitet wird - oder null. Baut man unter seinem Namen, wird es ersetzt. */
	private PackScanner.Pack editing;
	/** Als Ordner statt als .zip speichern. Bleibt fuer die Sitzung, wie zuletzt gewaehlt. */
	private static boolean asFolder;
	private int zipX, folderX, formatY, formatW;
	private String formatLabel = "";
	private String zipLabel = "";
	private String folderLabel = "";
	/** "Pack bearbeiten" oben rechts - nur, wenn es eigene Packs gibt. */
	private int editX, editW;
	private String editLabel = "";
	/** Zeilen im Oeffnen-Dialog: Lage fuer den Klick. */
	private List<PackScanner.Pack> openPacks = List.of();
	private int openListY, openRowH = 22;
	private static final int OPEN_MAX = 8;
	private static final int RING = 44;

	private Dialog dialog = Dialog.NONE;
	private final NameField nameField = new NameField();
	private final PackIcon icon = new PackIcon();
	/** Zeile unter dem Icon: Hinweis oder Fehler. */
	private String iconMsg = "";
	private boolean iconMsgWarn;
	private int chooseX, chooseY, chooseW, removeX, removeW;
	private String chooseLabel = "";
	private String removeLabel = "";
	private String iconLabel = "";

	/**
	 * Dialog-Flaeche: deckend, aus LumiLibs Palette.
	 *
	 * Deckend, weil das Glas darunter verwirrte. Aus der Palette und nicht
	 * mehr fest dunkel: Vorher hatte der Dialog eigene Farben (dialogFill(),
	 * Theme.TEXT und so weiter), die nur im dunklen Thema passten - im hellen
	 * stand ein schwarzer Kasten mitten im hellen Studio. Jetzt ist es die
	 * Farbe des Hub-Panels, nur ohne Durchsicht.
	 */
	private static int dialogFill() {
		return Theme.PANEL | 0xFF000000;
	}

	/** Knopf unter der Maus: dieselbe Farbe, ein Stueck heller. */
	private static int hoverOf(int argb) {
		return Anim.mix(argb, 0xFFFFFFFF, 0.14F);
	}

	/** Wann der aktuelle Dialog erschien - fuer seine Einblendung. */
	private long dialogAt;
	private Dialog shownDialog = Dialog.NONE;
	private static final int ICON_BOX = 32;
	private PackBuilder.Built built;
	private String createLabel = "";

	// Lage fuer Klicks
	private int createX, createY, createW;
	private int dlgX, dlgY, dlgW, dlgH;
	private int okX, okY, okW;
	private int noX, noY, noW;
	private String okLabel = "";
	private String noLabel = "";
	private String dlgTitle = "";
	private String dlgLine1 = "";
	private String dlgLine2 = "";
	private String dlgLine3 = "";

	public StudioScreen(Screen parent) {
		super(Text.translatable("resourcepackstudio.studio.title"));
		this.parent = parent;
		this.selected = Math.max(0, indexOf(lastItem));
	}

	// ------------------------------------------------------------------
	// Aufbau
	// ------------------------------------------------------------------

	@Override
	protected void init() {
		// ZUERST: legt width/height auf die eigene Groesse.
		super.init();
		layout();
		buildNames();
		buildRows();
		this.noMatchLabel = Text.translatable("resourcepackstudio.studio.no_match").getString();
		this.vanillaLabel = Text.translatable("resourcepackstudio.studio.vanilla").getString();
		this.emptyLabel = Text.translatable("resourcepackstudio.studio.empty").getString();
		this.scanningLabel = Text.translatable("resourcepackstudio.studio.scanning").getString();
		this.rescanLabel = Text.translatable("resourcepackstudio.studio.rescan").getString();
		this.clearLabel = Text.translatable("resourcepackstudio.clear.button").getString();
		this.failedLabel = Text.translatable("resourcepackstudio.studio.failed").getString();
		this.sideTitle = Text.translatable("resourcepackstudio.studio.title").getString();

		this.builtVersion = Integer.MIN_VALUE;
		this.scroll = 0;

		if (StudioIndex.result() == null && !StudioIndex.scanning()) {
			StudioIndex.rescan();
		}
	}

	private int indexOf(String id) {
		if (id == null) {
			return 0;
		}
		for (int i = 0; i < items.size(); i++) {
			if (items.get(i).id().equals(id)) {
				return i;
			}
		}
		return 0;
	}

	/**
	 * Namen in der Spielsprache und die Reihenfolge - einmal pro init() und
	 * wenn die Item-Liste wechselt.
	 *
	 * NAME UEBER DAS ITEM, nicht "item.minecraft." + Kennung: Bei Tueren,
	 * Setzlingen usw. heisst der Schluessel "block.minecraft.".
	 */
	private void buildNames() {
		int n = items.size();
		this.itemNames = new String[n];
		this.itemKeys = new String[n];
		for (int i = 0; i < n; i++) {
			StudioItem it = items.get(i);
			if (it.file()) {
				String p = it.filePath();
				itemNames[i] = p.substring(p.lastIndexOf('/') + 1);
				itemKeys[i] = (itemNames[i] + " " + p.replace('_', ' ').replace('/', ' ')).toLowerCase(Locale.ROOT)
					+ " " + p;
				continue;
			}
			if (it.texture()) {
				// Pfad ohne den obersten Ordner, lesbar gemacht:
				// "tex:block/lava_still" -> "Lava still",
				// "tex:entity/chest/normal" -> "Chest / Normal".
				String rel = it.id().substring(StudioItems.TEX_ID.length());
				int slash = rel.indexOf('/');
				String inner = slash > 0 ? rel.substring(slash + 1) : rel;
				itemNames[i] = prettyPath(inner);
				itemKeys[i] = (itemNames[i] + " " + rel.replace('_', ' ').replace('/', ' ')).toLowerCase(Locale.ROOT)
					+ " " + rel;
				continue;
			}
			if (it.hud()) {
				// Name aus der Sprachdatei, wenn es einen gibt ("Frozen Hearts"),
				// sonst aus dem Schluessel ("heart/frozen" -> "Frozen").
				String key = it.id().substring(StudioItems.HUD_ID.length());
				String lang = "resourcepackstudio.hud." + key.replace('/', '.');
				itemNames[i] = net.minecraft.client.resource.language.I18n.hasTranslation(lang)
					? Text.translatable(lang).getString()
					: prettyPath(key.substring(key.lastIndexOf('/') + 1));
				itemKeys[i] = (itemNames[i] + " hud " + key.replace('/', ' ').replace('_', ' '))
					.toLowerCase(Locale.ROOT);
				continue;
			}
			if (it.particle()) {
				// "particle:dust_plume+white_smoke" -> "Dust plume / White smoke".
				// Mehr als drei Namen kuerzen - der Rest steht in der Suche.
				String[] names = it.id().substring(StudioItems.PARTICLE_ID.length()).split("\\+");
				StringBuilder sb = new StringBuilder();
				for (int k = 0; k < Math.min(3, names.length); k++) {
					if (k > 0) {
						sb.append(" / ");
					}
					sb.append(prettyPath(names[k]));
				}
				if (names.length > 3) {
					sb.append(" +").append(names.length - 3);
				}
				itemNames[i] = sb.toString();
				itemKeys[i] = (String.join(" ", names).replace('_', ' ') + " particle partikel " + itemNames[i])
					.toLowerCase(Locale.ROOT);
				continue;
			}
			if (it.sky()) {
				String dim = it.id().substring(StudioItems.SKY_ID.length());
				itemNames[i] = Text.translatable("resourcepackstudio.sky." + dim).getString();
				itemKeys[i] = (itemNames[i] + " sky skybox himmel " + dim).toLowerCase(Locale.ROOT);
				continue;
			}
			if (it.sound()) {
				// Pfad ohne den Gruppenordner: "damage/hit1" -> "hit1".
				String rel = it.id().substring(StudioItems.SOUND_ID.length());
				int slash = rel.indexOf('/');
				itemNames[i] = slash > 0 ? rel.substring(slash + 1) : rel;
				itemKeys[i] = rel.replace('_', ' ').replace('/', ' ').toLowerCase(Locale.ROOT) + " " + rel;
				continue;
			}
			// Getragene Ruestung heisst wie ihr Item ("worn:diamond_helmet" -> Diamond Helmet).
			String itemId = it.id().startsWith(StudioItems.WORN_ID)
				? it.id().substring(StudioItems.WORN_ID.length()) : it.id();
			String key = Registries.ITEM.get(Identifier.ofVanilla(itemId)).getTranslationKey();
			itemNames[i] = Text.translatable(key).getString();
			// Name UND Kennung: "gold" findet so auch "Golden Sword".
			itemKeys[i] = (itemNames[i] + " " + it.id().replace('_', ' ')).toLowerCase(Locale.ROOT);
		}
		// PvP-Gruppen behalten ihre Reihenfolge, "other" wird alphabetisch.
		Integer[] o = new Integer[n];
		for (int i = 0; i < n; i++) {
			o[i] = i;
		}
		Arrays.sort(o, (a, b) -> {
			boolean oa = StudioItems.OTHER.equals(items.get(a).group());
			boolean ob = StudioItems.OTHER.equals(items.get(b).group());
			if (oa != ob) {
				return oa ? 1 : -1;
			}
			if (!oa) {
				return Integer.compare(a, b);
			}
			return String.CASE_INSENSITIVE_ORDER.compare(itemNames[a], itemNames[b]);
		});
		this.order = new int[n];
		for (int i = 0; i < n; i++) {
			order[i] = o[i];
		}
	}

	// ---- Aufklappbare Kategorien -------------------------------------
	//
	// Wie bei Mod Menu: oben "Blocks", dann "Items" (spaeter "Sounds"), je
	// mit Pfeil zum Auf- und Zuklappen. Waehrend gesucht wird, sind alle
	// offen - sonst saehe man Treffer in zugeklappten Kategorien nicht.

	// Reihenfolge in der Sidebar: Items, Blocks, Worn armor, Textures,
	// Skies, Sounds.
	private static final int CAT_ITEMS = 0;
	private static final int CAT_BLOCKS = 1;
	private static final int CAT_WORN = 2;
	private static final int CAT_HUD = 3;
	private static final int CAT_PARTICLES = 4;
	private static final int CAT_TEXTURES = 5;
	private static final int CAT_SKIES = 6;
	private static final int CAT_SOUNDS = 7;
	private static final int CAT_MODELS = 8;
	private static final int CAT_COUNT = 15;
	/** "Meine Packs": ganz oben, eigene Zeilen statt Items. */
	private static final int CAT_MINE = 15;
	/** Zeile fuer ein eigenes Pack: PACK_ROW - Index in {@link #mine}. */
	private static final int PACK_ROW = -1000;


	private static boolean isPackRow(int row) {
		return row <= PACK_ROW;
	}


	private static boolean isCatRow(int row) {
		return row <= CAT_ROW && row > CAT_ROW - 100;
	}

	/** Nach "Hinzufuegen": Hinweis oben in der Seitenleiste, bis etwas gewaehlt wird. */
	private boolean addHint;
	/** Rechts die Seite des geoeffneten Packs statt der Varianten eines Items. */
	private boolean packPage;
	/** Was im geoeffneten Pack steckt (Item-Indizes), bei jedem buildRows neu. */
	private List<Integer> packEntries = List.of();
	/** Hoehe einer Pack-Zeile links: Name und darunter Anzahl/Format. */
	private static final int PACK_ROW_H = 30;
	private static final int TILE_H = CARD_H;

	/** Eigene Packs in der Reihenfolge der Seitenleiste. */
	private List<PackScanner.Pack> mine = List.of();

	/** rowItem-Wert fuer den Kopf einer Kategorie: -10 - Kategorie. */
	private static final int CAT_ROW = -10;

	/**
	 * Offene Kategorien. Bei jedem Oeffnen des Studios ist alles zu - auch
	 * nach einem Neustart. Ein Fensterwechsel (init) aendert nichts daran.
	 */
	private final java.util.Set<Integer> expanded = new java.util.HashSet<>(java.util.Set.of(CAT_MINE));

	/**
	 * Waehrend einer Suche: zugeklappte Kategorien. Bei einer Suche ist erst
	 * einmal alles offen (sonst saehe man die Treffer nicht), man kann aber
	 * trotzdem zuklappen. Wird geleert, sobald das Suchfeld leer ist.
	 */
	private final java.util.Set<Integer> searchCollapsed = new java.util.HashSet<>();

	private boolean isOpen(int cat) {
		return search.text().isBlank() ? expanded.contains(cat) : !searchCollapsed.contains(cat);
	}

	private String[] rowCount = new String[0];

	/** Blocks: alles mit 3D-Vorschau und Bloecke mit Sondermodell (Kiste, Bett ...). */
	private static int category(StudioItem it) {
		if (it.file()) {
			String g = it.group().substring(StudioItems.FILE_GROUP.length());
			String c = g.substring(0, g.indexOf('/'));
			int i = java.util.Arrays.asList(StudioItems.FILE_CATS).indexOf(c);
			return CAT_MODELS + Math.max(0, i);
		}
		if (it.sound()) {
			return CAT_SOUNDS;
		}
		if (it.sky()) {
			return CAT_SKIES;
		}
		if (it.hud()) {
			return CAT_HUD;
		}
		if (it.particle()) {
			return CAT_PARTICLES;
		}
		if (it.texture()) {
			return CAT_TEXTURES;
		}
		if (it.group().startsWith(StudioItems.WORN)) {
			return CAT_WORN;
		}
		// Bloecke: alles mit Block (auch Kisten, Betten). Das Schild hat
		// eine 3D-Vorschau, ist aber ein Item.
		return it.block() != null ? CAT_BLOCKS : CAT_ITEMS;
	}

	private static final String[] CAT_KEYS = {
		"resourcepackstudio.studio.cat.items",
		"resourcepackstudio.studio.cat.blocks",
		"resourcepackstudio.studio.cat.worn",
		"resourcepackstudio.studio.cat.hud",
		"resourcepackstudio.studio.cat.particles",
		"resourcepackstudio.studio.cat.textures",
		"resourcepackstudio.studio.cat.skies",
		"resourcepackstudio.studio.cat.sounds",
		"resourcepackstudio.studio.cat.models",
		"resourcepackstudio.studio.cat.lang",
		"resourcepackstudio.studio.cat.fonts",
		"resourcepackstudio.studio.cat.shaders",
		"resourcepackstudio.studio.cat.optifine",
		"resourcepackstudio.studio.cat.mods",
		"resourcepackstudio.studio.cat.other",
		"resourcepackstudio.studio.cat.mine"};

	private void buildRows() {
		buildRows(true);
	}

	/** "chest/normal_left" -> "Chest / Normal left". */
	private static String prettyPath(String path) {
		StringBuilder sb = new StringBuilder();
		for (String seg : path.split("/")) {
			if (sb.length() > 0) {
				sb.append(" / ");
			}
			String w = seg.replace('_', ' ');
			sb.append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
		}
		return sb.toString();
	}

	/** "damage" -> "Damage", "entity" -> "Entity". */
	private static String folderLabel(String folder) {
		return folder.isEmpty() ? "" : Character.toUpperCase(folder.charAt(0)) + folder.substring(1);
	}

	/**
	 * Kategorien, Gruppenkoepfe und Eintraege untereinander, gefiltert nach
	 * der Suche. Nur neu gebaut, wenn sich etwas aendert - nicht pro Bild.
	 */
	private void buildRows(boolean resetScroll) {
		String q = search.text().trim().toLowerCase(Locale.ROOT);
		List<String> labels = new ArrayList<>();
		List<String> counts = new ArrayList<>();
		List<Integer> idx = new ArrayList<>();
		this.mine = StudioIndex.ownPacks();
		List<Integer> entries = new ArrayList<>();
		if (editing != null) {
			for (int i = 0; i < items.size(); i++) {
				if (StudioIndex.selected(items.get(i)) != null) {
					entries.add(i);
				}
			}
		}
		this.packEntries = entries;

		// Zahlen je Kategorie fuer die linke Spalte.
		java.util.Arrays.fill(catCounts, 0);
		java.util.Arrays.fill(catChanged, 0);
		for (int k = 0; k < order.length; k++) {
			int i = order[k];
			int c = category(items.get(i));
			catCounts[c]++;
			if (itemCounts.length > i && !itemCounts[i].isEmpty()) {
				catChanged[c]++;
			}
		}
		catCounts[CAT_MINE] = mine.size();

		boolean searching = !q.isEmpty();
		if (searching || activeCat == CAT_MINE) {
			List<Integer> mineHits = new ArrayList<>();
			for (int k = 0; k < mine.size(); k++) {
				if (q.isEmpty() || mine.get(k).name().toLowerCase(Locale.ROOT).contains(q)) {
					mineHits.add(k);
				}
			}
			if (searching && !mineHits.isEmpty()) {
				labels.add(Text.translatable(CAT_KEYS[CAT_MINE]).getString());
				counts.add(Integer.toString(mineHits.size()));
				idx.add(CAT_ROW - CAT_MINE);
			}
			if (!searching && mine.isEmpty()) {
				labels.add(Text.translatable("resourcepackstudio.mine.empty").getString());
				counts.add(null);
				idx.add(-1);
			}
			for (int k : mineHits) {
				PackScanner.Pack pk = mine.get(k);
				labels.add(pk.name());
				counts.add(pk.zip() ? ".zip" : Text.translatable("resourcepackstudio.format.folder").getString());
				idx.add(PACK_ROW - k);
			}
		}
		if (searching || activeCat != CAT_MINE) {
			for (int cat : DISPLAY) {
				if (!searching && cat != activeCat) {
					continue;
				}
				List<Integer> hitsInCat = new ArrayList<>();
				for (int k = 0; k < order.length; k++) {
					int i = order[k];
					if (category(items.get(i)) != cat) {
						continue;
					}
					if (searching ? !itemKeys[i].contains(q)
						: changedOnly && (itemCounts.length <= i || itemCounts[i].isEmpty())) {
						continue;
					}
					hitsInCat.add(i);
				}
				if (hitsInCat.isEmpty()) {
					continue;
				}
				if (searching) {
					labels.add(Text.translatable(CAT_KEYS[cat]).getString());
					counts.add(Integer.toString(hitsInCat.size()));
					idx.add(CAT_ROW - cat);
				}
				String group = null;
				for (int i : hitsInCat) {
					StudioItem it = items.get(i);
					if (cat != CAT_BLOCKS && cat != CAT_SKIES && cat != CAT_PARTICLES && !it.group().equals(group)) {
						group = it.group();
						String gl;
						if (it.file()) {
							String g = group.substring(StudioItems.FILE_GROUP.length());
							gl = folderLabel(g.substring(g.indexOf('/') + 1).replace('_', ' '));
						} else if (cat == CAT_HUD) {
							gl = Text.translatable("resourcepackstudio.hud.group."
								+ group.substring(StudioItems.HUD_GROUP.length())).getString();
						} else if (cat == CAT_SOUNDS) {
							gl = folderLabel(group.substring(StudioItems.SOUND_GROUP.length()));
						} else if (cat == CAT_TEXTURES) {
							gl = folderLabel(group.substring(StudioItems.TEX_GROUP.length()).replace('_', ' '));
						} else if (cat == CAT_WORN) {
							gl = Text.translatable("resourcepackstudio.worn." + group.substring(StudioItems.WORN.length() + 1)).getString();
						} else {
							gl = Text.translatable("resourcepackstudio.studio.group." + group).getString();
						}
						if (!gl.isEmpty()) {
							labels.add(gl);
							counts.add(null);
							idx.add(-1);
						}
					}
					labels.add(null);
					counts.add(null);
					idx.add(i);
				}
			}
		}
		int n = labels.size();
		this.rowLabel = labels.toArray(new String[0]);
		this.rowCount = counts.toArray(new String[0]);
		this.rowItem = new int[n];
		this.rowY = new int[n];
		this.rowH = new int[n];
		int y = 0;
		for (int i = 0; i < n; i++) {
			rowItem[i] = idx.get(i);
			if (i > 0 && isCatRow(rowItem[i])) {
				y += 8;
			} else if (i > 0 && rowItem[i] == -1 && !isCatRow(rowItem[i - 1])) {
				y += 6;
			}
			rowY[i] = y;
			rowH[i] = isCatRow(rowItem[i]) ? HEADER_ROW_H : rowItem[i] == -1 ? GROUP_H
				: isPackRow(rowItem[i]) ? PACK_ROW_H : ITEM_H;
			y += rowH[i];
		}
		this.sideHeight = y;
		if (resetScroll) {
			this.sideScroll = 0;
		}
	}

	@SuppressWarnings("unchecked")
	private void rebuild() {
		this.builtVersion = StudioIndex.version();
		// Nach der ersten Suche kommen die uebrigen Items dazu.
		if (StudioIndex.items() != items) {
			String keep = items.isEmpty() ? null : items.get(selected).id();
			this.items = StudioIndex.items();
			this.selected = indexOf(keep);
			buildNames();
			buildRows();
		}
		// Neue Suche: Die Liste der eigenen Packs kann sich geaendert haben.
		this.variants = new List[items.size()];
		this.itemCounts = new String[items.size()];
		for (int i = 0; i < items.size(); i++) {
			variants[i] = sources(items.get(i));
			itemCounts[i] = variants[i].isEmpty() ? "" : Integer.toString(variants[i].size());
		}
		FileText.clear();
		buildRows(false);
		refreshLabels();
	}

	/**
	 * Varianten zum Waehlen. Eigene, gebaute Packs sind Ergebnisse, keine
	 * Quellen - sie erscheinen nur, wenn ihre Textur gerade gewaehlt ist
	 * (alte Packs, deren Original es nicht mehr gibt).
	 */
	private static List<PackScanner.Variant> sources(StudioItem item) {
		List<PackScanner.Variant> all = StudioIndex.variants(item);
		PackScanner.Variant chosen = StudioIndex.selected(item);
		List<PackScanner.Variant> out = new ArrayList<>(all.size());
		for (PackScanner.Variant v : all) {
			if (!v.pack().own() || v.equals(chosen)) {
				out.add(v);
			}
		}
		return out;
	}

	/** Nach Waehlen oder Entfernen: Zaehler, und beim Bearbeiten die Liste unter dem Pack. */
	private void rebuildAfterPick() {
		if (editing != null && !packPage && StudioIndex.selected(items.get(selected)) != null) {
			this.addedLabel = itemNames[selected];
			this.addedAt = System.currentTimeMillis();
		}
		if (editing != null) {
			buildRows(false);
		}
		refreshLabels();
	}

	/** Texte, die von Auswahl und Ergebnis abhaengen. */
	private void refreshLabels() {
		PackScanner.Result r = StudioIndex.result();
		int packs = r == null ? 0 : r.packs().size();
		this.sideSub = editing != null
			? Text.translatable("resourcepackstudio.open.editing", editing.name()).getString()
			: Text.translatable("resourcepackstudio.studio.summary",
				packs, StudioIndex.selectionCount()).getString();
		this.createLabel = Text.translatable(editing != null
			? "resourcepackstudio.mine.save_changes" : "resourcepackstudio.create.button").getString();

		StudioItem cur = items.get(selected);
		this.headerTitle = cur.sound() ? cur.id().substring(StudioItems.SOUND_ID.length()) : itemNames[selected];
		boolean file = cur.file();
		int n = variants.length > selected ? variants[selected].size() : 0;
		String key = cur.sound() ? "resourcepackstudio.studio.count.sound" : "resourcepackstudio.studio.count";
		this.headerCount = Text.translatable(key + (n == 1 ? ".one" : ".many"), n).getString();
		PackScanner.Variant ch = StudioIndex.selected(cur);
		String notIn = Text.translatable("resourcepackstudio.studio.not_in_pack").getString();
		String absent = Text.translatable("resourcepackstudio.studio.file_absent").getString();
		String picked = ch == null
			? (editing != null || file ? notIn : vanillaLabel)
			: StudioIndex.isVanilla(ch) ? vanillaLabel : ch.pack().name();
		int versions = n + 1;
		String vc = Text.translatable("resourcepackstudio.studio.versions" + (versions == 1 ? ".one" : ".many"), versions).getString();
		this.headerSub = vc + "   \u00b7   " + Text.translatable("resourcepackstudio.studio.picked", picked).getString()
			+ (file ? "   \u00b7   " + cur.filePath() : "");

		// Karte 0 ist Vanilla, danach die Packs.
		int tw = colW - CARD_PAD * 2 - 2;
		List<PackScanner.Variant> vs = variants.length > selected ? variants[selected] : List.of();
		this.cardNames = new String[vs.size() + 1];
		this.cardFrom = new String[vs.size() + 1];
		cardNames[0] = Ui.fitSmall(this.textRenderer, file ? absent : vanillaLabel, tw);
		cardFrom[0] = file ? Text.translatable("resourcepackstudio.studio.game_default").getString() : "Minecraft";
		java.nio.file.Path drawings = EditorScreen.drawingsPack();
		for (int i = 0; i < vs.size(); i++) {
			PackScanner.Pack pk = vs.get(i).pack();
			cardNames[i + 1] = Ui.fitSmall(this.textRenderer, pk.name(), tw);
			String from;
			if (pk.path().equals(drawings)) {
				from = Text.translatable("resourcepackstudio.studio.from_drawings").getString();
			} else if (pk.own()) {
				from = Text.translatable("resourcepackstudio.studio.from_own").getString();
			} else if (pk.source().contains("/")) {
				from = pk.source().substring(pk.source().lastIndexOf('/') + 1);
			} else {
				from = pk.zip() ? ".zip" : Text.translatable("resourcepackstudio.format.folder").getString();
			}
			cardFrom[i + 1] = Ui.fitSmall(this.textRenderer, from, tw);
		}
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	public void close() {
		// Mit Bewegung zurueck - siehe ScaledScreen.closeAnimated.
		closeAnimated(() -> {
			if (this.client != null) {
				this.client.setScreen(this.parent);
			}
		});
	}

	/** Eine PNG aufs Fenster gezogen: im Namens-Dialog wird sie das Pack-Icon. */
	@Override
	public void onFilesDropped(List<java.nio.file.Path> paths) {
		if (dialog == Dialog.NAME && !paths.isEmpty()) {
			setIconMsg(icon.set(paths.get(0)));
		}
	}

	/** Vorschauen belegen Grafikspeicher - beim Verlassen freigeben. */
	@Override
	public void removed() {
		Textures.clear();
		SoundPreview.stop();
		icon.clear();
		lastItem = items.get(selected).id();
	}

	// ------------------------------------------------------------------
	// Zeichnen
	// ------------------------------------------------------------------

	@Override
	protected void renderScaled(DrawContext ctx, int mouseX, int mouseY, float delta) {
		// Reihenfolge wie im Hub - Bildschirmkopie ZUERST, sonst bricht das
		// Glas sich selbst.
		Backdrop.capture();

		if (builtVersion != StudioIndex.version()) {
			rebuild();
		}

		maybeBlur(ctx);
		ctx.fill(0, 0, this.width, this.height, Theme.SCRIM);

		// Liegt ein Dialog darueber, ist vom Studio nichts zu sehen - kein
		// Panel, keine Sidebar, keine Schrift. Nur Welt (abgedunkelt) und Dialog.
		if (dialog != shownDialog) {
			shownDialog = dialog;
			dialogAt = Anim.now();
		}
		if (dialog != Dialog.NONE) {
			ctx.fill(0, 0, this.width, this.height, 0x40000000);
			// Der Dialog waechst aus der Mitte, wie jedes Fenster von LumiLib.
			// Auch beim Wechsel zwischen Dialogen (Name, Arbeitet, Fertig) -
			// so sieht man, dass sich etwas getan hat.
			float t = Anim.easeOut(Anim.progress(dialogAt, Anim.PAGE_MS));
			var pose = ctx.getMatrices();
			pose.pushMatrix();
			if (t < 1.0F) {
				float k = 0.95F + 0.05F * t;
				float cx = this.width / 2.0F;
				float cy = this.height / 2.0F;
				pose.translate(cx, cy + (1.0F - t) * 6.0F);
				pose.scale(k, k);
				pose.translate(-cx, -cy);
			}
			try {
				renderDialog(ctx, mouseX, mouseY);
			} finally {
				pose.popMatrix();
			}
			return;
		}

		renderChrome(ctx, mouseX, mouseY);
		renderSidebar(ctx, mouseX, mouseY);
		renderStatus(ctx, mouseX, mouseY);
		renderContent(ctx, mouseX, mouseY);
	}

	private void renderCreateButton(DrawContext ctx, int mouseX, int mouseY) {
		boolean any = StudioIndex.selectionCount() > 0;
		boolean hover = any && Draw.inside(mouseX, mouseY, createX, createY, createW, BTN_H);
		Draw.hLine(ctx, sx + Metrics.PAD, createY - 5, sw - Metrics.PAD * 2, Theme.DIVIDER);
		int fill = !any ? Theme.FIELD : (hover ? hoverOf(Theme.TOGGLE_ON) : Theme.TOGGLE_ON);
		Surface.row(ctx, createX, createY, createW, BTN_H, fill);
		Ui.drawCenteredIn(ctx, this.textRenderer,
			Ui.bold(Ui.fitBold(this.textRenderer, createLabel, createW - 12)),
			createX + (createW - Math.min(Ui.widthBold(this.textRenderer, createLabel), createW - 12)) / 2,
			createY, BTN_H, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, any ? 0xFFFFFFFF : Theme.TEXT_FAINT);
	}

	/** Dialog oeffnen: Name eingeben. */
	/** Beim Bearbeiten wird gespeichert, nicht neu erstellt: gleicher Name, gleiches Format, altes Icon. */
	private boolean savingExisting;

	private void saveEditing() {
		if (editing == null) {
			openNameDialog();
			return;
		}
		this.nameField.reset(editing.name());
		this.asFolder = !editing.zip();
		this.icon.clear();
		this.savingExisting = true;
		startBuild();
	}

	private void openNameDialog() {
		this.savingExisting = false;
		this.nameField.reset(editing != null ? editing.name() : PackBuilder.defaultName());
		if (editing != null) {
			asFolder = !editing.zip();
		}
		this.formatLabel = Text.translatable("resourcepackstudio.format.label").getString();
		this.zipLabel = Text.translatable("resourcepackstudio.format.zip").getString();
		this.folderLabel = Text.translatable("resourcepackstudio.format.folder").getString();
		this.dialog = Dialog.NAME;
		this.dlgTitle = Text.translatable("resourcepackstudio.create.title").getString();
		this.dlgLine1 = Text.translatable("resourcepackstudio.create.name").getString();
		int n = StudioIndex.selectionCount();
		this.dlgLine2 = Text.translatable(n == 1 ? "resourcepackstudio.create.count.one"
			: "resourcepackstudio.create.count.many", n).getString();
		this.dlgLine3 = "";
		this.okLabel = Text.translatable("resourcepackstudio.create.create").getString();
		this.noLabel = Text.translatable("resourcepackstudio.create.cancel").getString();
		this.iconLabel = Text.translatable("resourcepackstudio.icon.label").getString();
		this.chooseLabel = Text.translatable("resourcepackstudio.icon.choose").getString();
		this.removeLabel = Text.translatable("resourcepackstudio.icon.remove").getString();
		setIconMsg(null);
	}

	/** null: normaler Hinweis. Sonst Uebersetzungsschluessel eines Fehlers. */
	private void setIconMsg(String errorKey) {
		this.iconMsgWarn = errorKey != null;
		this.iconMsg = Text.translatable(errorKey != null ? errorKey : "resourcepackstudio.icon.hint").getString();
	}

	private void onIconPicked(String errorKey) {
		setIconMsg(errorKey);
	}

	private void openClearDialog() {
		int n = StudioIndex.selectionCount();
		this.dialog = Dialog.CLEAR;
		this.dlgTitle = Text.translatable("resourcepackstudio.clear.title").getString();
		this.dlgLine1 = "";
		this.dlgLine2 = Text.translatable(n == 1 ? "resourcepackstudio.clear.desc.one"
			: "resourcepackstudio.clear.desc.many", n).getString();
		this.dlgLine3 = "";
		this.okLabel = Text.translatable("resourcepackstudio.clear.confirm").getString();
		this.noLabel = Text.translatable("resourcepackstudio.create.cancel").getString();
	}

	/** Dialog: eigenes Pack zum Bearbeiten waehlen. */
	private void openOpenDialog() {
		this.openPacks = StudioIndex.ownPacks();
		this.dialog = Dialog.OPEN;
		this.dlgTitle = Text.translatable("resourcepackstudio.open.title").getString();
		this.dlgLine1 = "";
		this.dlgLine2 = Text.translatable("resourcepackstudio.open.desc").getString();
		this.dlgLine3 = "";
		this.okLabel = "";
		this.noLabel = Text.translatable("resourcepackstudio.create.cancel").getString();
	}

	private void startBuild() {
		this.dialog = Dialog.WORKING;
		this.dlgTitle = Text.translatable("resourcepackstudio.create.working").getString();
		this.dlgLine1 = "";
		this.dlgLine2 = "";
		this.dlgLine3 = "";
		String name = nameField.effective();
		// Ein Pack, das gerade in Minecraft aktiv ist, haelt Windows fest -
		// es liesse sich nicht ersetzen, und das Studio legte ein neues an.
		// Deshalb: kurz abschalten, Minecraft laedt neu und gibt die Datei
		// frei, dann bauen, danach an derselben Stelle wieder einschalten.
		this.reenableAt = -1;
		if (editing != null && PackBuilder.replaces(name, editing) && this.client != null) {
			var m = this.client.getResourcePackManager();
			String fileName = editing.path().getFileName().toString();
			List<String> ids = new ArrayList<>(m.getEnabledIds());
			for (int i = 0; i < ids.size(); i++) {
				if (ids.get(i).startsWith("file/") && ids.get(i).endsWith(fileName)) {
					this.reenableAt = i;
					ids.remove(i);
					break;
				}
			}
			if (reenableAt >= 0) {
				m.setEnabledProfiles(ids);
				PackScanner.Pack replace = editing;
				var client = this.client;
				client.reloadResources().thenRun(() -> client.execute(() ->
					PackBuilder.build(name, icon.path(), asFolder, replace, this::onBuilt)));
				return;
			}
		}
		PackBuilder.build(name, icon.path(), asFolder, editing, this::onBuilt);
	}

	/** Stelle in der Liste aktiver Packs, an der das ersetzte Pack wieder eingeschaltet wird; -1 = keine. */
	private int reenableAt = -1;

	/** Das gebaute Pack dort einschalten, wo das alte war, und Minecraft neu laden lassen. */
	private void reenable(java.nio.file.Path file) {
		if (reenableAt < 0 || this.client == null || file == null) {
			return;
		}
		var m = this.client.getResourcePackManager();
		m.scanPacks();
		String fileName = file.getFileName().toString();
		String id = null;
		for (var p : m.getProfiles()) {
			if (p.getId().startsWith("file/") && p.getId().endsWith(fileName)) {
				id = p.getId();
				break;
			}
		}
		if (id != null) {
			List<String> ids = new ArrayList<>(m.getEnabledIds());
			ids.remove(id);
			ids.add(Math.min(reenableAt, ids.size()), id);
			m.setEnabledProfiles(ids);
			// refreshResourcePacks laedt nur neu, wenn sich die Liste in den
			// Optionen aendert. Dort stand das Pack aber nie heraus - also
			// in dem Fall selbst neu laden.
			List<String> before = new ArrayList<>(this.client.options.resourcePacks);
			this.client.options.refreshResourcePacks(m);
			if (before.equals(this.client.options.resourcePacks)) {
				this.client.reloadResources();
			}
		}
		reenableAt = -1;
	}

	private void onBuilt(PackBuilder.Built b) {
		this.built = b;
		if (savingExisting && b.ok()) {
			savingExisting = false;
			if (reenableAt >= 0) {
				reenable(b.file());
			}
			// Gespeichert, nicht erstellt: weiter an diesem Pack arbeiten.
			if (editing != null && !b.file().equals(editing.path())) {
				// Konnte nicht ersetzt werden (Datei gesperrt) - neuer Name.
				this.editing = null;
				this.packPage = false;
			}
			StudioIndex.rescan();
			refreshLabels();
			this.dialog = Dialog.DONE;
			this.dlgTitle = Text.translatable("resourcepackstudio.mine.saved_title").getString();
			this.dlgLine1 = b.name();
			this.dlgLine2 = Text.translatable("resourcepackstudio.create.saved",
				b.textures(), b.file().getFileName().toString()).getString();
			this.dlgLine3 = "";
			this.okLabel = "";
			this.noLabel = Text.translatable("resourcepackstudio.mine.ok").getString();
			return;
		}
		savingExisting = false;
		if (reenableAt >= 0) {
			// Wieder einschalten - das neue, falls gebaut, sonst das alte.
			reenable(b.ok() ? b.file() : (editing != null ? editing.path() : null));
		}
		if (b.ok()) {
			// Fertig: Auswahl leeren, damit das naechste Pack bei null beginnt.
			StudioIndex.clearSelection();
			this.editing = null;
			// Das neue Pack gleich in die Liste - es ist jetzt auch eine Quelle.
			StudioIndex.rescan();
			refreshLabels();
			this.dialog = Dialog.DONE;
			this.dlgTitle = Text.translatable("resourcepackstudio.create.done").getString();
			this.dlgLine1 = b.name();
			this.dlgLine2 = Text.translatable("resourcepackstudio.create.saved",
				b.textures(), b.file().getFileName().toString()).getString();
			this.dlgLine3 = Text.translatable("resourcepackstudio.create.enable.desc").getString();
			this.okLabel = Text.translatable("resourcepackstudio.create.enable").getString();
			this.noLabel = Text.translatable("resourcepackstudio.create.close").getString();
		} else {
			this.dialog = Dialog.ERROR;
			this.dlgTitle = Text.translatable("resourcepackstudio.create.failed").getString();
			this.dlgLine1 = b.error();
			this.dlgLine2 = Text.translatable("resourcepackstudio.studio.failed").getString();
			this.dlgLine3 = "";
			this.okLabel = "";
			this.noLabel = Text.translatable("resourcepackstudio.create.close").getString();
		}
	}

	/** Ein Knopf einer Zweier-Wahl: gewaehlt blau mit weisser Schrift, sonst wie ein Feld. */
	private void segment(DrawContext ctx, int x, int y, int w, String label, boolean on, int mouseX, int mouseY) {
		boolean hov = Draw.inside(mouseX, mouseY, x, y, w, BTN_H);
		int fill = on ? Theme.TOGGLE_ON : (hov ? Theme.FIELD_HOVER : Theme.FIELD);
		Surface.row(ctx, x, y, w, BTN_H, fill);
		int tw = Ui.width(this.textRenderer, label);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(label), x + (w - tw) / 2, y, BTN_H,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, on ? 0xFFFFFFFF : Theme.TEXT);
	}

	/**
	 * Ladekreis aus Punkten. Der Anteil "fertig" blau, der Rest blass -
	 * und ein heller Punkt laeuft immer im Kreis, damit man auch bei
	 * langsamen Dateien sieht, dass noch etwas passiert.
	 */
	private static void drawRing(DrawContext ctx, int cx, int cy, int r, float fraction) {
		int n = 32;
		int lit = Math.round(fraction * n);
		int spin = (int) ((Anim.now() / 60L) % n);
		for (int i = 0; i < n; i++) {
			double a = -Math.PI / 2.0 + i * (Math.PI * 2.0 / n);
			int x = cx + (int) Math.round(Math.cos(a) * r);
			int y = cy + (int) Math.round(Math.sin(a) * r);
			int c = i < lit ? Theme.TOGGLE_ON : Theme.DIVIDER;
			if (i == spin) {
				c = Anim.mix(c, 0xFFFFFFFF, 0.5F);
			}
			Draw.dot(ctx, x, y, 2, c);
		}
	}

	private void renderDialog(DrawContext ctx, int mouseX, int mouseY) {
		// Neue Ebene: Sonst laege die Schrift der Seite darunter UEBER der
		// Dialogflaeche - Minecraft zeichnet Text einer Ebene zuletzt.
		ctx.createNewRootLayer();

		int pad = 14;
		this.dlgW = Math.min(300, this.width - 40);
		int lineH = Ui.advance(Ui.BODY_H, Ui.BODY_D, 4);
		int labelH = Ui.SMALL_H + Ui.SMALL_D + 6;
		int iconRowH = Math.max(ICON_BOX, BTN_H + 3 + Ui.SMALL_H + Ui.SMALL_D);
		int h = pad + Ui.TITLE_H + Ui.TITLE_D + 12;
		if (dialog == Dialog.NAME) {
			h += labelH + BTN_H + 12                 // Name
				+ labelH + iconRowH + 12             // Icon: Feld links, Knopf + Hinweis rechts
				+ labelH + BTN_H;                    // Speichern als: .zip / Ordner
		} else if (dialog == Dialog.OPEN) {
			h += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 8)
				+ Math.max(1, Math.min(OPEN_MAX, openPacks.size())) * openRowH;
		} else if (dialog == Dialog.WORKING) {
			h += RING + 10 + Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 0);
		} else {
			if (!dlgLine1.isEmpty()) h += lineH;
			if (!dlgLine2.isEmpty()) h += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 6);
			if (!dlgLine3.isEmpty()) h += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 6) * 2;
		}
		if (dialog != Dialog.WORKING) {
			h += 16 + BTN_H;
		}
		h += pad;
		this.dlgH = h;
		// Mitte des Bildschirms - das grosse Panel ist ausgeblendet.
		this.dlgX = (this.width - dlgW) / 2;
		this.dlgY = (this.height - dlgH) / 2;

		Surface.shadowCard(ctx, dlgX, dlgY, dlgW, dlgH, 8, 3, Theme.SHADOW);
		Surface.card(ctx, dlgX - 1, dlgY - 1, dlgW + 2, dlgH + 2, Theme.DIVIDER);
		Surface.card(ctx, dlgX, dlgY, dlgW, dlgH, dialogFill());

		int x = dlgX + pad;
		int w = dlgW - pad * 2;
		int y = dlgY + pad;
		Ui.drawTop(ctx, this.textRenderer, Ui.title(Ui.fit(this.textRenderer, dlgTitle, w)),
			x, y, Ui.TOP_TITLE, Theme.TEXT);
		y += Ui.TITLE_H + Ui.TITLE_D + 12;

		if (dialog == Dialog.NAME) {
			Ui.drawTop(ctx, this.textRenderer, Ui.small(dlgLine1), x, y, Ui.TOP_SMALL, Theme.TEXT_MUTED);
			y += labelH;
			nameField.render(ctx, this.textRenderer, x, y, w, BTN_H, Theme.DIVIDER, Theme.FIELD, Theme.TEXT, Theme.TEXT_FAINT);
			y += BTN_H + 12;

			// Pack-Icon: Feld links, rechts "Bild waehlen" (+ "Entfernen") und
			// darunter der Hinweis bzw. Fehler.
			Ui.drawTop(ctx, this.textRenderer, Ui.small(iconLabel), x, y, Ui.TOP_SMALL, Theme.TEXT_MUTED);
			y += labelH;
			Surface.row(ctx, x - 1, y - 1, ICON_BOX + 2, ICON_BOX + 2, Theme.DIVIDER);
			Surface.row(ctx, x, y, ICON_BOX, ICON_BOX, Theme.FIELD);
			if (icon.texture() != null) {
				ctx.drawTexture(RenderPipelines.GUI_TEXTURED, icon.texture(), x + 2, y + 2, 0.0F, 0.0F,
					ICON_BOX - 4, ICON_BOX - 4, ICON_BOX - 4, ICON_BOX - 4);
			} else {
				// Leeres Feld: ein "+" statt einer weissen Flaeche.
				int c = ICON_BOX / 2;
				Draw.hLine(ctx, x + c - 5, y + c, 11, Theme.TEXT_FAINT);
				Draw.vLine(ctx, x + c, y + c - 5, 11, Theme.TEXT_FAINT);
			}
			int rx = x + ICON_BOX + 10;
			this.chooseX = rx;
			this.chooseY = y;
			this.chooseW = Ui.width(this.textRenderer, chooseLabel) + 24;
			boolean ch = !icon.choosing() && Draw.inside(mouseX, mouseY, chooseX, chooseY, chooseW, BTN_H);
			Surface.row(ctx, chooseX, chooseY, chooseW, BTN_H, ch ? Theme.FIELD_HOVER : Theme.FIELD);
			Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(chooseLabel), chooseX + 12, chooseY, BTN_H,
				Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, icon.choosing() ? Theme.TEXT_FAINT : Theme.TEXT);
			if (icon.path() != null) {
				this.removeX = chooseX + chooseW + 6;
				this.removeW = Ui.width(this.textRenderer, removeLabel) + 24;
				boolean rh = Draw.inside(mouseX, mouseY, removeX, chooseY, removeW, BTN_H);
				Surface.row(ctx, removeX, chooseY, removeW, BTN_H, rh ? Theme.FIELD_HOVER : Theme.FIELD);
				Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(removeLabel), removeX + 12, chooseY, BTN_H,
					Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, Theme.TEXT);
			} else {
				this.removeW = 0;
			}
			Ui.drawTop(ctx, this.textRenderer,
				Ui.small(Ui.fitSmall(this.textRenderer, iconMsg, x + w - rx)),
				rx, y + BTN_H + 3, Ui.TOP_SMALL, iconMsgWarn ? Theme.WARN : Theme.TEXT_FAINT);
			y += iconRowH + 12;

			// Speichern als: zwei Knoepfe nebeneinander, der gewaehlte blau.
			// Rechts daneben, ob das bearbeitete Pack ersetzt wird.
			Ui.drawTop(ctx, this.textRenderer, Ui.small(formatLabel), x, y, Ui.TOP_SMALL, Theme.TEXT_MUTED);
			y += labelH;
			this.formatY = y;
			this.formatW = Math.max(Ui.width(this.textRenderer, zipLabel), Ui.width(this.textRenderer, folderLabel)) + 24;
			this.zipX = x;
			this.folderX = x + formatW + 4;
			segment(ctx, zipX, y, formatW, zipLabel, !asFolder, mouseX, mouseY);
			segment(ctx, folderX, y, formatW, folderLabel, asFolder, mouseX, mouseY);
			if (PackBuilder.replaces(nameField.effective(), editing)) {
				int hx = folderX + formatW + 10;
				Ui.drawCenteredIn(ctx, this.textRenderer,
					Ui.small(Ui.fitSmall(this.textRenderer,
						Text.translatable("resourcepackstudio.open.replaces").getString(), x + w - hx)),
					hx, y, BTN_H, Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_FAINT);
			}
		} else if (dialog == Dialog.OPEN) {
			Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, dlgLine2, w)),
				x, y, Ui.TOP_SMALL, Theme.TEXT_MUTED);
			y += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 8);
			this.openListY = y;
			if (openPacks.isEmpty()) {
				Ui.drawCenteredIn(ctx, this.textRenderer, Ui.small(emptyLabel), x, y, openRowH,
					Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_FAINT);
			}
			for (int i = 0; i < Math.min(OPEN_MAX, openPacks.size()); i++) {
				PackScanner.Pack pk = openPacks.get(i);
				int ry = y + i * openRowH;
				boolean rh = Draw.inside(mouseX, mouseY, x - 4, ry, w + 8, openRowH);
				if (rh) {
					Surface.row(ctx, x - 4, ry, w + 8, openRowH, Theme.FIELD_HOVER);
				}
				String kind = Text.translatable(pk.zip() ? "resourcepackstudio.format.zip"
					: "resourcepackstudio.format.folder").getString();
				int kw = Ui.widthSmall(this.textRenderer, kind);
				Ui.drawCenteredIn(ctx, this.textRenderer,
					Ui.text(Ui.fit(this.textRenderer, pk.name(), w - kw - 12)), x, ry, openRowH,
					Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, Theme.TEXT);
				Ui.drawCenteredIn(ctx, this.textRenderer, Ui.small(kind), x + w - kw, ry, openRowH,
					Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_FAINT);
			}
		} else {
			if (!dlgLine1.isEmpty()) {
				Ui.drawTop(ctx, this.textRenderer, Ui.bold(Ui.fitBold(this.textRenderer, dlgLine1, w)),
					x, y, Ui.TOP_BODY, dialog == Dialog.ERROR ? Theme.WARN : Theme.TEXT);
				y += lineH;
			}
			if (!dlgLine2.isEmpty()) {
				Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, dlgLine2, w)),
					x, y, Ui.TOP_SMALL, Theme.TEXT_MUTED);
				y += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 6);
			}
			if (!dlgLine3.isEmpty()) {
				// Zwei Zeilen Platz: Hinweis, was "Enable pack now" tut.
				List<String> lines = Ui.wrap(this.textRenderer, dlgLine3, w);
				for (int i = 0; i < Math.min(2, lines.size()); i++) {
					Ui.drawTop(ctx, this.textRenderer, Ui.small(lines.get(i)), x, y, Ui.TOP_SMALL, Theme.TEXT_FAINT);
					y += Ui.advance(Ui.SMALL_H, Ui.SMALL_D, 6);
				}
			}
		}

		if (dialog == Dialog.WORKING) {
			// Ladekreis: Punkte im Kreis, die geschriebenen blau. Darunter
			// "120 / 340". Vor dem ersten Zaehlen dreht sich ein Bogen.
			int total = PackBuilder.progressTotal;
			int done = Math.min(total, PackBuilder.progressDone);
			drawRing(ctx, dlgX + dlgW / 2, y + RING / 2, RING / 2,
				total > 0 ? done / (float) total : 0.0F);
			y += RING + 10;
			String count = done + " / " + total;
			int tw = Ui.widthSmall(this.textRenderer, count);
			Ui.drawTop(ctx, this.textRenderer, Ui.small(count), dlgX + (dlgW - tw) / 2, y,
				Ui.TOP_SMALL, Theme.TEXT_MUTED);
			okW = noW = 0;
			return;
		}

		// Fusszeile: links (nur beim Erstellen) die Anzahl, rechts
		// [Abbrechen/Schliessen] [Hauptaktion].
		int by = dlgY + dlgH - pad - BTN_H;
		int right = dlgX + dlgW - pad;
		if (!okLabel.isEmpty()) {
			this.okW = Ui.widthBold(this.textRenderer, okLabel) + 24;
			this.okX = right - okW;
			this.okY = by;
			boolean hov = Draw.inside(mouseX, mouseY, okX, okY, okW, BTN_H);
			// Abwaehlen ist rot - es verwirft etwas. Alles andere blau.
			int fill = dialog == Dialog.CLEAR
				? (hov ? hoverOf(Theme.WARN) : Theme.WARN)
				: (hov ? hoverOf(Theme.TOGGLE_ON) : Theme.TOGGLE_ON);
			Surface.row(ctx, okX, okY, okW, BTN_H, fill);
			Ui.drawCenteredIn(ctx, this.textRenderer, Ui.bold(okLabel), okX + 12, okY, BTN_H,
				Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, 0xFFFFFFFF);
			right = okX - 8;
		} else {
			this.okW = 0;
		}
		this.noW = Ui.width(this.textRenderer, noLabel) + 24;
		this.noX = right - noW;
		this.noY = by;
		boolean hov = Draw.inside(mouseX, mouseY, noX, noY, noW, BTN_H);
		Surface.row(ctx, noX, noY, noW, BTN_H, hov ? Theme.FIELD_HOVER : Theme.FIELD);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(noLabel), noX + 12, noY, BTN_H,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, Theme.TEXT);

		if (dialog == Dialog.NAME && !dlgLine2.isEmpty()) {
			Ui.drawCenteredIn(ctx, this.textRenderer,
				Ui.small(Ui.fitSmall(this.textRenderer, dlgLine2, noX - 10 - x)), x, by, BTN_H,
				Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_FAINT);
		}
	}

	/** Klick, waehrend ein Dialog offen ist. Alles andere ist gesperrt. */
	private boolean dialogClick(double mx, double my) {
		if (dialog == Dialog.WORKING) {
			return true;
		}
		if (dialog == Dialog.OPEN) {
			int dx = dlgX + 14;
			int dw = dlgW - 28;
			for (int i = 0; i < Math.min(OPEN_MAX, openPacks.size()); i++) {
				if (Draw.inside(mx, my, dx - 4, openListY + i * openRowH, dw + 8, openRowH)) {
					PackScanner.Pack pk = openPacks.get(i);
					StudioIndex.openOwn(pk);
					this.editing = pk;
					this.dialog = Dialog.NONE;
					refreshLabels();
					return true;
				}
			}
		}
		if (dialog == Dialog.NAME) {
			if (Draw.inside(mx, my, zipX, formatY, formatW, BTN_H)) {
				asFolder = false;
				return true;
			}
			if (Draw.inside(mx, my, folderX, formatY, formatW, BTN_H)) {
				asFolder = true;
				return true;
			}
			if (!icon.choosing() && Draw.inside(mx, my, chooseX, chooseY, chooseW, BTN_H)) {
				icon.choose(this::onIconPicked);
				return true;
			}
			if (removeW > 0 && Draw.inside(mx, my, removeX, chooseY, removeW, BTN_H)) {
				icon.clear();
				setIconMsg(null);
				return true;
			}
		}
		if (okW > 0 && Draw.inside(mx, my, okX, okY, okW, BTN_H)) {
			if (dialog == Dialog.NAME) {
				startBuild();
			} else if (dialog == Dialog.CLEAR) {
				StudioIndex.clearSelection();
				this.editing = null;
				refreshLabels();
				dialog = Dialog.NONE;
			} else if (dialog == Dialog.DONE && built != null && built.file() != null) {
				PackBuilder.enable(built.file());
				dialog = Dialog.NONE;
			}
			return true;
		}
		if (noW > 0 && Draw.inside(mx, my, noX, noY, noW, BTN_H)) {
			dialog = Dialog.NONE;
			return true;
		}
		return true;
	}

	/** Wie im Hub: im Hauptmenue hat Vanilla schon geblurrt, in der Welt nicht. */
	private void maybeBlur(DrawContext ctx) {
		if (this.client == null || this.client.world == null) {
			return;
		}
		try {
			ctx.applyBlur();
		} catch (IllegalStateException ignored) {
		}
	}

	// ==================================================================
	// AUFBAU wie das LumiLib-Menue: Kopfleiste, Kategorien, Liste, Inhalt,
	// Statuszeile. Gezeichnet im Massstab der LumiLib-Seiten (1,35 bei
	// 1080p), damit Studio und Menue gleich gross wirken.
	// ==================================================================

	@Override
	protected float densityFactor() {
		return 0.675F;
	}

	@Override
	protected boolean integerScale() {
		return false;
	}

	private static final int TOP_H = 46;
	private static final int CAT_W = 168;
	private static final int LIST_W = 214;
	private static final int STATUS_H = 38;
	private static final int SIDE_PAD = 16;
	private static final int HEAD = 56;
	private static final int ITEM_H = 24;
	private static final int CATROW_H = 24;
	private static final int HEADER_ROW_H = 24;
	private static final Identifier STUDIO_ICON = Identifier.of(ResourcePackStudio.MOD_ID, "icon.png");

	private int statusY, catX, listX, colTop, colBottom;
	/** Gewaehlte Kategorie links - fuer die Sitzung gemerkt. */
	private static int activeCat = 0;
	/** Nur Eintraege, die mindestens ein Pack aendert. */
	private static boolean changedOnly;

	private record Hit(int x, int y, int w, int h, Runnable action) {}
	private final List<Hit> hits = new ArrayList<>();

	private int[] catCounts = new int[16];
	private int[] catChanged = new int[16];

	// Palette - dieselbe wie das LumiLib-Menue, hell und dunkel.
	private static int pc(int dark, int light) {
		return Theme.isDark() ? dark : light;
	}

	private static int cWin() { return pc(0xFF14171C, 0xFFF5F6F8); }
	private static int cBar() { return pc(0xFF101317, 0xFFFFFFFF); }
	private static int cLine() { return pc(0xFF22262D, 0xFFE5E8EC); }
	private static int cBorder() { return pc(0xFF262A32, 0xFFD8DCE2); }
	private static int cField() { return pc(0xFF1C2027, 0xFFF0F2F5); }
	private static int cFieldLine() { return pc(0xFF2A2F38, 0xFFDCE0E6); }
	private static int cCard() { return pc(0xFF1A1E24, 0xFFFFFFFF); }
	private static int cCardHover() { return pc(0xFF1E232B, 0xFFFAFBFC); }
	private static int cCardLine() { return pc(0xFF242931, 0xFFE3E6EB); }
	private static int cCardLineHover() { return pc(0xFF323844, 0xFFC8CDD5); }
	private static int cSel() { return pc(0xFF1F2430, 0xFFE8ECFB); }
	private static int cHover() { return pc(0xFF181C22, 0xFFF1F3F6); }
	private static int cText() { return pc(0xFFF1F3F7, 0xFF14171C); }
	private static int cBody() { return pc(0xFFC9CED8, 0xFF3A404A); }
	private static int cMuted() { return pc(0xFF8C94A1, 0xFF6A7280); }
	private static int cFaint() { return pc(0xFF5F6673, 0xFFA3AAB5); }
	private static int cAccent() { return Theme.TOGGLE_ON | 0xFF000000; }

	private static void rr(DrawContext ctx, int x, int y, int w, int h, int r, int argb) {
		if (w <= 0 || h <= 0) {
			return;
		}
		if (!Sdf.roundedRect(ctx, Sdf.Style.FLAT, x, y, w, h, r, argb)) {
			Draw.roundedRect(ctx, x, y, w, h, r, argb);
		}
	}

	private static void ic(DrawContext ctx, String name, float x, float y, float size, int argb) {
		com.lumitier.lumilib.client.gpu.SdfIcons.draw(ctx, name, x, y, size, argb);
	}

	private static final int[] DISPLAY = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14};
	private static final String[] CAT_ICONS = {"sword", "box", "shirt", "heart", "sparkles", "image", "cloud",
		"music", "shapes", "languages", "type", "code", "wrench", "puzzle", "file", "package"};

	/** Icon fuer eine Datei nach ihrer Endung. */
	private static String fileIcon(StudioItem it) {
		String p = it.filePath();
		if (p.endsWith(".png")) {
			return "image";
		}
		if (p.endsWith(".ogg")) {
			return "music";
		}
		if (p.contains("/lang/")) {
			return "languages";
		}
		if (p.contains("/font/")) {
			return "type";
		}
		if (p.endsWith(".json") || p.endsWith(".vsh") || p.endsWith(".fsh") || p.endsWith(".glsl")) {
			return "code";
		}
		return "file";
	}

	private static boolean textFile(StudioItem it) {
		String p = it.filePath();
		return !p.endsWith(".png") && !p.endsWith(".ogg");
	}

	private void layout() {
		float pwF = this.width * 0.81F;
		float phF = pwF * 0.57F;
		if (phF > this.height * 0.92F) {
			phF = this.height * 0.92F;
			pwF = phF / 0.57F;
		}
		this.pw = Math.round(pwF);
		this.ph = Math.round(phF);
		this.px = (this.width - this.pw) / 2;
		this.py = (this.height - this.ph) / 2;
		this.statusY = py + ph - STATUS_H;
		this.catX = px;
		this.listX = px + CAT_W;
		this.colTop = py + TOP_H + 12;
		this.colBottom = statusY - 8;
		// Die Liste ist die alte "Seitenleiste" - so passen Rollen und Klicks.
		this.sx = listX;
		this.sy = py + TOP_H;
		this.sw = LIST_W;
		this.sh = statusY - sy;
		this.sideTop = colTop + 30;
		this.sideBottom = colBottom;
		this.cx = listX + LIST_W + SIDE_PAD + 4;
		this.cy = py + TOP_H + SIDE_PAD;
		this.cw = px + pw - SIDE_PAD - 8 - cx;
		this.ch = statusY - cy;
		this.listTop = cy + HEAD + 18;
		this.listBottom = statusY - 8;
		this.cols = Math.max(1, (cw + CARD_GAP) / (CARD_MIN_W + CARD_GAP));
		this.colW = (cw - CARD_GAP * (cols - 1)) / cols;
	}

	private void renderChrome(DrawContext ctx, int mouseX, int mouseY) {
		this.hits.clear();
		int r = 10;
		Surface.shadowPanel(ctx, px, py, pw, ph, Theme.SHADOW_SPREAD, Theme.SHADOW_OFFSET, Theme.SHADOW);
		rr(ctx, px, py, pw, ph, r, cBorder());
		rr(ctx, px + 1, py + 1, pw - 2, ph - 2, r - 1, cWin());
		// Kopfleiste
		rr(ctx, px + 1, py + 1, pw - 2, TOP_H, r - 1, cBar());
		rr(ctx, px + 1, py + TOP_H - r, pw - 2, r, 0, cBar());
		ctx.fill(px + 1, py + TOP_H, px + pw - 1, py + TOP_H + 1, cLine());
		// Statuszeile
		rr(ctx, px + 1, statusY, pw - 2, STATUS_H - 1, r - 1, cBar());
		rr(ctx, px + 1, statusY, pw - 2, r, 0, cBar());
		ctx.fill(px + 1, statusY, px + pw - 1, statusY + 1, cLine());
		// Kategorien links, Linie rechts der Liste
		rr(ctx, px + 1, py + TOP_H + 1, CAT_W - 1, statusY - py - TOP_H - 1, 0, cBar());
		ctx.fill(px + CAT_W, py + TOP_H + 1, px + CAT_W + 1, statusY, cLine());
		ctx.fill(listX + LIST_W, py + TOP_H + 1, listX + LIST_W + 1, statusY, cLine());

		renderTopBar(ctx, mouseX, mouseY);
		renderCats(ctx, mouseX, mouseY);
	}

	private int iconBtn(DrawContext ctx, String icon, int x, int y, int s, boolean on, int mouseX, int mouseY,
	                    Runnable action) {
		boolean over = Draw.inside(mouseX, mouseY, x, y, s, s);
		rr(ctx, x, y, s, s, 6, over ? pc(0xFF262B34, 0xFFE6E9EE) : cField());
		ic(ctx, icon, x + (s - 13) / 2.0F, y + (s - 13) / 2.0F, 13, on ? cAccent() : over ? cText() : cMuted());
		this.hits.add(new Hit(x, y, s, s, action));
		return s;
	}

	private void renderTopBar(DrawContext ctx, int mouseX, int mouseY) {
		int mid = py + TOP_H / 2;
		int b = 26;
		int x = px + 10;
		iconBtn(ctx, "chev_left", x, mid - b / 2, b, false, mouseX, mouseY, this::close);
		x += b + 10;
		int is = 22;
		if (!Sdf.roundedTexture(ctx, STUDIO_ICON, x, mid - is / 2, is, is, 5, -1)) {
			ctx.drawTexture(RenderPipelines.GUI_TEXTURED, STUDIO_ICON, x, mid - is / 2, 0.0F, 0.0F, is, is, is, is);
		}
		x += is + 8;
		Text title = Ui.bold(sideTitle);
		Ui.drawCenteredLine(ctx, this.textRenderer, title, x, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, cText());
		x += Ui.widthBold(this.textRenderer, sideTitle) + 22;

		boolean mineOn = activeCat == CAT_MINE && search.text().isBlank();
		x = topTab(ctx, x, "grid", Text.translatable("resourcepackstudio.tab.browse").getString(), -1, !mineOn,
			mouseX, mouseY, () -> {
				if (activeCat == CAT_MINE) {
					activeCat = 0;
				}
				search.clear();
				buildRows(true);
				selectFirst();
			});
		topTab(ctx, x, "package", Text.translatable("resourcepackstudio.tab.mine").getString(), mine.size(), mineOn,
			mouseX, mouseY, () -> {
				activeCat = CAT_MINE;
				search.clear();
				buildRows(true);
			});

		int right = px + pw - 12;
		right -= b;
		iconBtn(ctx, "close", right, mid - b / 2, b, false, mouseX, mouseY, this::close);
		right -= 8 + b;
		boolean scanning = StudioIndex.scanning();
		iconBtn(ctx, scanning ? "spinner" : "refresh", right, mid - b / 2, b, scanning, mouseX, mouseY, () -> {
			if (!StudioIndex.scanning()) {
				StudioIndex.rescan();
			}
		});
		int fw = 230;
		right -= 12 + fw;
		this.searchY = mid - Metrics.SEARCH_H / 2;
		this.search.render(ctx, this.textRenderer, right, searchY, fw, Metrics.SEARCH_H, mouseX, mouseY);
	}

	private int topTab(DrawContext ctx, int x, String icon, String label, int count, boolean on,
	                   int mouseX, int mouseY, Runnable action) {
		Text t = Ui.text(label);
		String c = count > 0 ? Integer.toString(count) : null;
		int cwid = c == null ? 0 : Ui.widthSmall(this.textRenderer, c) + 10;
		int w = 10 + 13 + 7 + Ui.width(this.textRenderer, label) + (c == null ? 0 : 7 + cwid) + 10;
		boolean over = Draw.inside(mouseX, mouseY, x, py, w, TOP_H);
		int fg = on ? cText() : over ? cBody() : cMuted();
		int mid = py + TOP_H / 2;
		ic(ctx, icon, x + 10, mid - 6.5F, 13, fg);
		Ui.drawCenteredLine(ctx, this.textRenderer, t, x + 30, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, fg);
		if (c != null) {
			int bx = x + 30 + Ui.width(this.textRenderer, label) + 7;
			rr(ctx, bx, mid - 7, cwid, 14, 7, on ? (0x55 << 24 | (cAccent() & 0xFFFFFF)) : pc(0xFF232832, 0xFFEEF0F4));
			Ui.drawCenteredLine(ctx, this.textRenderer, Ui.small(c), bx + 5, mid, Ui.SMALL_H, Ui.SMALL_D,
				Ui.TOP_SMALL, on ? (Theme.isDark() ? 0xFFFFFFFF : cAccent()) : cMuted());
		}
		if (on) {
			ctx.fill(x + 8, py + TOP_H - 2, x + w - 8, py + TOP_H, cAccent());
		}
		this.hits.add(new Hit(x, py, w, TOP_H, action));
		return x + w + 4;
	}

	/** Nach dem Wechsel der Kategorie den ersten Eintrag zeigen. */
	private void selectFirst() {
		for (int row : rowItem) {
			if (row >= 0) {
				if (selected != row) {
					selected = row;
					lastItem = items.get(selected).id();
					scroll = 0;
					packPage = false;
					refreshLabels();
				}
				return;
			}
		}
	}

	private void renderCats(DrawContext ctx, int mouseX, int mouseY) {
		int x = catX + 8;
		int w = CAT_W - 16;
		Ui.drawTop(ctx, this.textRenderer, Ui.small(Text.translatable("resourcepackstudio.studio.categories").getString()),
			x + 6, colTop, Ui.TOP_SMALL, cMuted());
		int y = colTop + 16;
		boolean searching = !search.text().isBlank();
		// Kleine Fenster: Zeilen enger, damit alles ueber dem Ordner-Knopf bleibt.
		int n = 0;
		for (int cat : DISPLAY) {
			if (cat < CAT_MODELS || catCounts[cat] > 0) {
				n++;
			}
		}
		int avail = (colBottom - CATROW_H - 12) - y;
		int step = Math.max(14, Math.min(CATROW_H + 2, avail / Math.max(1, n)));
		int rh = step - 2;
		for (int cat : DISPLAY) {
			if (cat >= CAT_MODELS && catCounts[cat] == 0) {
				continue;
			}
			boolean on = !searching && activeCat == cat;
			boolean over = Draw.inside(mouseX, mouseY, x, y, w, rh);
			if (on) {
				rr(ctx, x, y, w, rh, 6, cSel());
				rr(ctx, x, y + rh / 4, 2, rh - rh / 2, 1, cAccent());
			} else if (over) {
				rr(ctx, x, y, w, rh, 6, cHover());
			}
			int mid = y + rh / 2;
			ic(ctx, CAT_ICONS[cat], x + 9, mid - 6.5F, 13, on ? cText() : cMuted());
			String count = Integer.toString(catCounts[cat]);
			Text ct = Ui.small(count);
			int cwid = Ui.widthSmall(this.textRenderer, count);
			Ui.drawCenteredLine(ctx, this.textRenderer, ct, x + w - 8 - cwid, mid, Ui.SMALL_H, Ui.SMALL_D,
				Ui.TOP_SMALL, cFaint());
			String label = Text.translatable(CAT_KEYS[cat]).getString();
			Ui.drawCenteredLine(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer, label, w - 34 - cwid - 10)),
				x + 30, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, on ? cText() : cBody());
			final int c = cat;
			this.hits.add(new Hit(x, y, w, rh, () -> {
				activeCat = c;
				search.clear();
				packPage = false;
				buildRows(true);
				selectFirst();
			}));
			y += step;
		}
		// Unten: Studio-Ordner
		int fy = colBottom - CATROW_H;
		ctx.fill(x + 4, fy - 6, x + w - 4, fy - 5, cLine());
		boolean over = Draw.inside(mouseX, mouseY, x, fy, w, CATROW_H);
		if (over) {
			rr(ctx, x, fy, w, CATROW_H, 6, cHover());
		}
		ic(ctx, "folder", x + 9, fy + CATROW_H / 2.0F - 6.5F, 13, over ? cText() : cMuted());
		Ui.drawCenteredLine(ctx, this.textRenderer,
			Ui.text(Text.translatable("resourcepackstudio.option.open_folder").getString()), x + 30,
			fy + CATROW_H / 2, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, over ? cText() : cBody());
		this.hits.add(new Hit(x, fy, w, CATROW_H, StudioScreen::openStudioFolder));
	}

	private static void openStudioFolder() {
		try {
			java.nio.file.Files.createDirectories(ResourcePackStudio.packsDir());
			net.minecraft.util.Util.getOperatingSystem().open(ResourcePackStudio.packsDir().toFile());
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not open {}", ResourcePackStudio.packsDir(), e);
		}
	}

	private int statusBtn(DrawContext ctx, String label, int right, boolean primary, boolean enabled,
	                      int mouseX, int mouseY, Runnable action) {
		Text t = primary ? Ui.bold(label) : Ui.text(label);
		int w = (primary ? Ui.widthBold(this.textRenderer, label) : Ui.width(this.textRenderer, label)) + 24;
		int h = 24;
		int x = right - w;
		int y = statusY + (STATUS_H - h) / 2;
		boolean over = enabled && Draw.inside(mouseX, mouseY, x, y, w, h);
		if (primary) {
			rr(ctx, x, y, w, h, 7, !enabled ? cField() : over ? hoverOf(cAccent()) : cAccent());
		} else {
			rr(ctx, x, y, w, h, 7, cFieldLine());
			rr(ctx, x + 1, y + 1, w - 2, h - 2, 6, over ? pc(0xFF262B34, 0xFFE6E9EE) : cField());
		}
		Ui.drawCenteredLine(ctx, this.textRenderer, t, x + 12, y + h / 2, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY,
			primary ? (enabled ? 0xFFFFFFFF : cFaint()) : cText());
		if (enabled) {
			this.hits.add(new Hit(x, y, w, h, action));
		}
		return w;
	}

	private void renderStatus(DrawContext ctx, int mouseX, int mouseY) {
		int mid = statusY + STATUS_H / 2;
		Ui.drawCenteredLine(ctx, this.textRenderer, Ui.small(sideSub), px + 16, mid, Ui.SMALL_H, Ui.SMALL_D,
			Ui.TOP_SMALL, cMuted());
		int right = px + pw - 14;
		boolean any = StudioIndex.selectionCount() > 0;
		right -= statusBtn(ctx, createLabel, right, true, any, mouseX, mouseY, () -> {
			this.search.setFocused(false);
			if (editing != null) {
				saveEditing();
			} else {
				openNameDialog();
			}
		}) + 8;
		if (any) {
			right -= statusBtn(ctx, clearLabel, right, false, true, mouseX, mouseY, () -> {
				this.search.setFocused(false);
				openClearDialog();
			}) + 8;
		}
		if (editing == null && !mine.isEmpty()) {
			statusBtn(ctx, Text.translatable("resourcepackstudio.open.button").getString(), right, false, true,
				mouseX, mouseY, () -> {
					this.search.setFocused(false);
					openOpenDialog();
				});
		}
	}

	/** Kopf eines Eintrags: grosses Vorschaubild, Name, Angaben, Knoepfe rechts. */
	private void renderHeader(DrawContext ctx, int mouseX, int mouseY) {
		StudioItem cur = items.get(selected);
		rr(ctx, cx, cy, HEAD, HEAD, 10, cCardLine());
		rr(ctx, cx + 1, cy + 1, HEAD - 2, HEAD - 2, 9, cCard());
		if (cur.file()) {
			PackScanner.Variant v = StudioIndex.selected(cur);
			if (!textFile(cur) && cur.filePath().endsWith(".png") && v != null) {
				Textures.Tex t = tex(cur, v, 0);
				if (t != null) {
					drawFitted(ctx, t, cx + 8, cy + 8, HEAD - 16, true);
				}
			} else {
				ic(ctx, fileIcon(cur), cx + (HEAD - 24) / 2.0F, cy + (HEAD - 24) / 2.0F, 24, cMuted());
			}
		} else {
			drawPreview(ctx, cur, StudioIndex.selected(cur), cx + 8, cy + 8, HEAD - 16);
		}
		int tx = cx + HEAD + 14;
		renderTools(ctx, mouseX, mouseY);
		int room = (toolEditW > 0 ? toolEditX - 12 : cx + cw) - tx;
		Ui.drawTop(ctx, this.textRenderer, Ui.title(fitTitle(headerTitle, room)), tx, cy + 10,
			Ui.TOP_TITLE, cText());
		if (StudioIndex.result() != null) {
			Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, headerSub, room)), tx,
				cy + 10 + Ui.TITLE_H + 9, Ui.TOP_SMALL, cMuted());
			String note = categoryNote(category(cur));
			if (note != null) {
				Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, note, room)), tx,
					cy + 10 + Ui.TITLE_H + 9 + Ui.SMALL_H + 7, Ui.TOP_SMALL, pc(0xFFE0A84A, 0xFFA86A10));
			}
		}
		String sec = Text.translatable("resourcepackstudio.studio.versions_title").getString();
		Text st = Ui.bold(sec);
		Ui.drawTop(ctx, this.textRenderer, st, cx, listTop, Ui.TOP_BODY, cText());
		Ui.drawTop(ctx, this.textRenderer,
			Ui.small(Text.translatable(cur.file() ? "resourcepackstudio.studio.versions_hint_file"
				: "resourcepackstudio.studio.versions_hint").getString()),
			cx + Ui.widthBold(this.textRenderer, sec) + 10, listTop + Ui.BODY_H - Ui.SMALL_H, Ui.TOP_SMALL, cFaint());
	}

	private String fitTitle(String s, int room) {
		if (Ui.widthTitle(this.textRenderer, s) <= room) {
			return s;
		}
		String e = "...";
		int n = s.length();
		while (n > 1 && Ui.widthTitle(this.textRenderer, s.substring(0, n) + e) > room) {
			n--;
		}
		return s.substring(0, n).stripTrailing() + e;
	}

	private static String categoryNote(int cat) {
		String key = switch (cat) {
			case 12 -> "resourcepackstudio.note.optifine";
			case 13 -> "resourcepackstudio.note.mods";
			case 11 -> "resourcepackstudio.note.shaders";
			case 9 -> "resourcepackstudio.note.lang";
			default -> null;
		};
		return key == null ? null : Text.translatable(key).getString();
	}

	/** Vorschau einer Datei in einer Karte (Bild, Sound oder die ersten Zeilen Text). */
	private void drawFileArt(DrawContext ctx, StudioItem item, PackScanner.Variant v, int x, int y, int w, int h) {
		if (v == null) {
			ic(ctx, "close", x + (w - 16) / 2.0F, y + (h - 16) / 2.0F, 16, cFaint());
			return;
		}
		String p = item.filePath();
		if (p.endsWith(".png")) {
			Textures.Tex t = tex(item, v, 0);
			if (t != null) {
				int s = Math.min(w, h) - 8;
				drawFitted(ctx, t, x + (w - s) / 2, y + (h - s) / 2, s, true);
			}
			return;
		}
		if (p.endsWith(".ogg")) {
			drawPlay(ctx, x + (w - PREVIEW) / 2, y + (h - PREVIEW) / 2, PREVIEW);
			return;
		}
		List<String> lines = FileText.lines(v, 6);
		int ly = y + 5;
		for (String l : lines) {
			if (ly + Ui.SMALL_H > y + h - 3) {
				break;
			}
			Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, l, w - 10)), x + 5, ly,
				Ui.TOP_SMALL, cMuted());
			ly += Ui.SMALL_H + 4;
		}
	}

	private static final int TEXT_LINES = 40;

	/** Unter den Karten: Inhalt der gewaehlten (oder ersten) Version einer Textdatei. */
	private int fileContentHeight(StudioItem item, List<PackScanner.Variant> vs) {
		if (!item.file() || !textFile(item) || vs.isEmpty()) {
			return 0;
		}
		return 16 + Ui.BODY_H + 10 + textLines(item, vs) * (Ui.SMALL_H + 5) + 12 + 16;
	}

	private PackScanner.Variant textVariant(StudioItem item, List<PackScanner.Variant> vs) {
		PackScanner.Variant v = StudioIndex.selected(item);
		return v == null || StudioIndex.isVanilla(v) ? vs.get(0) : v;
	}

	private int textLines(StudioItem item, List<PackScanner.Variant> vs) {
		return Math.max(1, FileText.lines(textVariant(item, vs), TEXT_LINES).size());
	}

	private void drawFileContent(DrawContext ctx, StudioItem item, List<PackScanner.Variant> vs, int y) {
		PackScanner.Variant v = textVariant(item, vs);
		y += 16;
		Ui.drawTop(ctx, this.textRenderer,
			Ui.bold(Text.translatable("resourcepackstudio.studio.content", v.pack().name()).getString()),
			cx, y, Ui.TOP_BODY, cText());
		y += Ui.BODY_H + 10;
		int h = textLines(item, vs) * (Ui.SMALL_H + 5) + 12;
		rr(ctx, cx, y, cw, h, 8, cCardLine());
		rr(ctx, cx + 1, y + 1, cw - 2, h - 2, 7, cCard());
		int ly = y + 8;
		for (String l : FileText.lines(v, TEXT_LINES)) {
			Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, l, cw - 20)), cx + 10, ly,
				Ui.TOP_SMALL, cBody());
			ly += Ui.SMALL_H + 5;
		}
	}


	private int lastMouseX, lastMouseY;

	private void renderSidebar(DrawContext ctx, int mouseX, int mouseY) {
		this.lastMouseX = mouseX;
		this.lastMouseY = mouseY;
		this.sideTip = null;
		int x = listX + 10;
		int w = LIST_W - 20;
		boolean searching = !search.text().isBlank();
		// Kopf: Name der Kategorie oder "Suchergebnisse", rechts Alle / Geaendert.
		String head = searching ? Text.translatable("resourcepackstudio.studio.results").getString()
			: Text.translatable(CAT_KEYS[activeCat]).getString();
		int pillsW = 0;
		if (!searching && activeCat != CAT_MINE) {
			String all = Text.translatable("resourcepackstudio.studio.filter.all").getString();
			String chg = Text.translatable("resourcepackstudio.studio.filter.changed").getString();
			int w2 = Ui.widthSmall(this.textRenderer, chg) + 14;
			int w1 = Ui.widthSmall(this.textRenderer, all) + 14;
			int ph2 = 18;
			int bx = x + w - w2;
			pill(ctx, chg, bx, colTop - 2, w2, ph2, changedOnly, mouseX, mouseY, () -> {
				changedOnly = true;
				buildRows(true);
				selectFirst();
			});
			bx -= w1 + 3;
			pill(ctx, all, bx, colTop - 2, w1, ph2, !changedOnly, mouseX, mouseY, () -> {
				changedOnly = false;
				buildRows(true);
				selectFirst();
			});
			pillsW = w1 + w2 + 3 + 8;
		}
		Ui.drawCenteredLine(ctx, this.textRenderer, Ui.bold(Ui.fitBold(this.textRenderer, head, w - pillsW)),
			x + 2, colTop + 7, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, cText());

		int maxScroll = Math.max(0, sideHeight - (sideBottom - sideTop));
		if (sideScroll > maxScroll) {
			sideScroll = maxScroll;
		}
		ctx.enableScissor(listX + 1, sideTop, listX + LIST_W, sideBottom);
		Sdf.clip(new ScreenRect(listX + 1, sideTop, LIST_W - 1, sideBottom - sideTop));
		boolean inList = mouseY >= sideTop && mouseY < sideBottom;
		for (int i = 0; i < rowItem.length; i++) {
			int ry = sideTop + rowY[i] - sideScroll;
			if (ry + rowH[i] < sideTop || ry > sideBottom) {
				continue;
			}
			int item = rowItem[i];
			boolean over = inList && Draw.inside(mouseX, mouseY, x, ry, w, rowH[i]);
			if (isPackRow(item)) {
				drawPackRow(ctx, i, mine.get(PACK_ROW - item), x, ry, w, over);
			} else if (item <= CAT_ROW) {
				drawCategoryRow(ctx, i, CAT_ROW - item, x, ry, w, over);
			} else if (item < 0) {
				Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, rowLabel[i], w - 8)),
					x + 6, ry + GROUP_H - Ui.SMALL_H - 5, Ui.TOP_SMALL, cFaint());
			} else {
				drawItemRow(ctx, item, x, ry, w, over);
			}
		}
		if (rowItem.length == 0) {
			Ui.drawTop(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer,
					changedOnly && !searching ? Text.translatable("resourcepackstudio.studio.none_changed").getString()
						: noMatchLabel, w)),
				x + 6, sideTop + 6, Ui.TOP_BODY, cFaint());
		}
		Sdf.clip(null);
		ctx.disableScissor();
		drawBar(ctx, sideBarX(), sideTop, sideBottom - sideTop, sideHeight, sideScroll,
			dragBar == BAR_SIDE || hoverBar(mouseX, mouseY, sideBarX(), sideTop, sideBottom - sideTop));
	}

	private void pill(DrawContext ctx, String label, int x, int y, int w, int h, boolean on, int mouseX, int mouseY,
	                  Runnable action) {
		boolean over = Draw.inside(mouseX, mouseY, x, y, w, h);
		if (on) {
			rr(ctx, x, y, w, h, h / 2, 0x40000000 | (cAccent() & 0xFFFFFF));
		} else if (over) {
			rr(ctx, x, y, w, h, h / 2, cHover());
		}
		Ui.drawCenteredLine(ctx, this.textRenderer, Ui.small(label), x + 7, y + h / 2, Ui.SMALL_H, Ui.SMALL_D,
			Ui.TOP_SMALL, on ? (Theme.isDark() ? 0xFFFFFFFF : cAccent()) : cMuted());
		this.hits.add(new Hit(x, y, w, h, action));
	}

	// Kleine Symbole, 9x9 - Pixel fuer Pixel wie im Editor.
	private static final String[] G_CLOSE = {"#.......#", ".#.....#.", "..#...#..", "...#.#...", "....#....",
		"...#.#...", "..#...#..", ".#.....#.", "#.......#"};
	private static final String[] G_UPLOAD = {"....#....", "...###...", "..#.#.#..", "....#....", "....#....",
		"....#....", "#.......#", "#.......#", "#########"};
	private static final String[] G_EDIT = {"......##.", ".....#..#", "....#..#.", "...#..#..", "..#..#...",
		".#..#....", "#..#.....", "##.......", "###......"};
	private static final int ICON_BTN = 15;

	/** Ein Symbol in einem kleinen Knopf; hell beim Ueberfahren. @return ob die Maus darauf ist */
	private boolean iconButton(DrawContext ctx, String[] g, int x, int y, int mx, int my, int colour, int hoverColour) {
		boolean h = Draw.inside(mx, my, x, y, ICON_BTN, ICON_BTN);
		if (h) {
			Surface.row(ctx, x, y, ICON_BTN, ICON_BTN, Theme.FIELD_HOVER);
		}
		int ox = x + (ICON_BTN - 9) / 2;
		int oy = y + (ICON_BTN - 9) / 2;
		int c = h ? hoverColour : colour;
		for (int r = 0; r < g.length; r++) {
			for (int k = 0; k < g[r].length(); k++) {
				if (g[r].charAt(k) == '#') {
					ctx.fill(ox + k, oy + r, ox + k + 1, oy + r + 1, c);
				}
			}
		}
		return h;
	}

	/** Kurzer Hinweis neben der Maus, nach allem anderen gezeichnet. */
	private String sideTip;
	private int sideTipX, sideTipY;

	/** Kachel mit dem Anfangsbuchstaben - steht fuer ein Pack (links und im Kopf der Pack-Seite). */
	private void packBadge(DrawContext ctx, String name, int x, int y, int size, boolean strong) {
		int base = Theme.TOGGLE_ON & 0x00FFFFFF;
		Surface.row(ctx, x, y, size, size, base | (strong ? 0x66000000 : 0x38000000));
		String letter = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
		int lw = Ui.widthBold(this.textRenderer, letter);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.bold(letter), x + (size - lw) / 2, y, size,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, 0xFFFFFFFF);
	}

	/** Ein eigenes Pack: Buchstabe, Name, darunter Anzahl und Format. Hervorgehoben, wenn es offen ist. */
	private void drawPackRow(DrawContext ctx, int row, PackScanner.Pack pk, int x, int y, int w, boolean hover) {
		boolean open = editing != null && editing.path().equals(pk.path());
		if (open) {
			rr(ctx, x, y, w, PACK_ROW_H, 6, cSel());
		} else if (hover) {
			rr(ctx, x, y, w, PACK_ROW_H, 6, cHover());
		}
		int bs = 20;
		packBadge(ctx, pk.name(), x + 6, y + (PACK_ROW_H - bs) / 2, bs, open);
		int tx = x + 6 + bs + 8;
		int tw = w - bs - 20;
		int n = open ? packEntries.size() : StudioIndex.ownCount(pk);
		String meta = (n < 0 ? "" : Text.translatable(n == 1 ? "resourcepackstudio.mine.count.one"
			: "resourcepackstudio.mine.count.many", n).getString() + "  ·  ") + (rowCount[row] == null ? "" : rowCount[row]);
		int top = y + (PACK_ROW_H - (Ui.BODY_H + 4 + Ui.SMALL_H)) / 2;
		Ui.drawTop(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer, rowLabel[row], tw)), tx, top,
			Ui.TOP_BODY, open ? cText() : cBody());
		Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, meta, tw)), tx,
			top + Ui.BODY_H + 4, Ui.TOP_SMALL, cFaint());
	}

	/** Bei der Suche: Kopf einer Kategorie mit Symbol und Anzahl. Klick springt in die Kategorie. */
	private void drawCategoryRow(DrawContext ctx, int row, int cat, int x, int y, int w, boolean hover) {
		if (hover) {
			rr(ctx, x, y, w, HEADER_ROW_H, 6, cHover());
		}
		int mid = y + HEADER_ROW_H / 2;
		ic(ctx, CAT_ICONS[cat], x + 6, mid - 6, 12, cMuted());
		String count = rowCount[row] == null ? "" : rowCount[row];
		int cwid = Ui.widthSmall(this.textRenderer, count);
		Ui.drawCenteredLine(ctx, this.textRenderer, Ui.small(count), x + w - 6 - cwid, mid,
			Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, cFaint());
		Ui.drawCenteredLine(ctx, this.textRenderer,
			Ui.bold(Ui.fitBold(this.textRenderer, rowLabel[row], w - 26 - cwid - 10)), x + 24, mid,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, cText());
	}

	private void drawItemRow(DrawContext ctx, int item, int x, int y, int w, boolean hover) {
		boolean sel = item == selected && !packPage;
		if (sel) {
			rr(ctx, x, y, w, ITEM_H, 6, cSel());
		} else if (hover) {
			rr(ctx, x, y, w, ITEM_H, 6, cHover());
		}
		int mid = y + ITEM_H / 2;
		StudioItem it = items.get(item);
		boolean snd = it.sound();
		int ix = x + 6;
		if (it.file()) {
			ic(ctx, fileIcon(it), ix + 2, mid - 6, 12, sel ? cText() : cMuted());
		} else if (snd) {
			ic(ctx, "music", ix + 2, mid - 6, 12, sel ? cText() : cMuted());
		} else {
			drawPreview(ctx, it, null, ix, mid - ITEM_ICON / 2, ITEM_ICON);
		}

		// Rechts: Anzahl der Versionen als Plakette, hervorgehoben, wenn eine gewaehlt ist.
		String count = itemCounts.length > item ? itemCounts[item] : "";
		int right = x + w - 6;
		boolean picked = StudioIndex.selected(it) != null;
		if (!count.isEmpty()) {
			Text ct = Ui.small(count);
			int bw = Math.max(16, Ui.widthSmall(this.textRenderer, count) + 9);
			right -= bw;
			rr(ctx, right, mid - 7, bw, 14, 7, picked ? (0x55000000 | (cAccent() & 0xFFFFFF)) : pc(0xFF232832, 0xFFEEF0F4));
			Ui.drawCenteredLine(ctx, this.textRenderer, ct, right + (bw - Ui.widthSmall(this.textRenderer, count)) / 2, mid,
				Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, picked ? (Theme.isDark() ? 0xFFFFFFFF : cAccent()) : cMuted());
			right -= 6;
		} else if (picked) {
			Draw.dot(ctx, right - 3, mid, 3, cAccent());
			right -= 10;
		}

		int tx = ix + ITEM_ICON + 8;
		String label = Ui.fit(this.textRenderer, itemNames[item], right - tx - 2);
		Ui.drawCenteredLine(ctx, this.textRenderer, Ui.text(label), tx, mid,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, sel ? cText() : cBody());
	}

	private void renderContent(DrawContext ctx, int mouseX, int mouseY) {
		if (packPage && editing != null) {
			renderPackPage(ctx, mouseX, mouseY);
			return;
		}
		if (activeCat == CAT_MINE && search.text().isBlank()) {
			// Meine Packs ohne offenes Pack: Hinweis statt eines fremden Eintrags.
			int mx = cx + cw / 2;
			int my = cy + (statusY - cy) / 2 - 40;
			rr(ctx, mx - 26, my - 26, 52, 52, 14, cField());
			ic(ctx, "package", mx - 12, my - 12, 24, cMuted());
			String t = Text.translatable(mine.isEmpty() ? "resourcepackstudio.mine.none_title"
				: "resourcepackstudio.mine.pick_title").getString();
			String sub = Text.translatable(mine.isEmpty() ? "resourcepackstudio.mine.none_sub"
				: "resourcepackstudio.mine.pick_sub").getString();
			Ui.drawTop(ctx, this.textRenderer, Ui.bold(t), mx - Ui.widthBold(this.textRenderer, t) / 2, my + 40,
				Ui.TOP_BODY, cText());
			Ui.drawTop(ctx, this.textRenderer, Ui.small(sub), mx - Ui.widthSmall(this.textRenderer, sub) / 2,
				my + 40 + Ui.BODY_H + 10, Ui.TOP_SMALL, cMuted());
			return;
		}
		boolean scanning = StudioIndex.scanning();
		PackScanner.Result r = StudioIndex.result();
		if (r == null || items.isEmpty()) {
			Ui.drawTop(ctx, this.textRenderer, Ui.title(headerTitle), cx, cy + 10, Ui.TOP_TITLE, cText());
			Ui.drawTop(ctx, this.textRenderer, Ui.text(scanning ? scanningLabel : failedLabel),
				cx, listTop + 4, Ui.TOP_BODY, cFaint());
			return;
		}
		renderHeader(ctx, mouseX, mouseY);

		StudioItem item = items.get(selected);
		List<PackScanner.Variant> vs = variants.length > selected ? variants[selected] : List.of();
		int cards = vs.size() + 1;
		int rows = (cards + cols - 1) / cols;
		int extra = vs.isEmpty() ? Ui.advance(Ui.BODY_H, Ui.BODY_D, 0) + 12 : 0;
		int fileH = fileContentHeight(item, vs);
		this.contentHeight = rows * (CARD_H + CARD_GAP) + extra + fileH + (editing != null ? EDIT_BAR_H + 8 : 0);
		int gt = gridTop();
		int maxScroll = Math.max(0, contentHeight - (listBottom - gt));
		if (scroll > maxScroll) {
			scroll = maxScroll;
		}
		PackScanner.Variant chosen = StudioIndex.selected(item);
		boolean inList = mouseY >= gt && mouseY < listBottom;

		if (item.sound()) {
			renderVolume(ctx, mouseX, mouseY);
		} else if (item.sky()) {
			renderSkyHint(ctx);
		}

		ctx.enableScissor(cx - 2, gt, cx + cw + 2, listBottom);
		Sdf.clip(new ScreenRect(cx - 2, gt, cw + 4, listBottom - gt));
		for (int i = 0; i < cards; i++) {
			int bx = cx + (i % cols) * (colW + CARD_GAP);
			int by = gt + (i / cols) * (CARD_H + CARD_GAP) - scroll;
			if (by + CARD_H < gt || by > listBottom) {
				continue;
			}
			boolean hover = inList && Draw.inside(mouseX, mouseY, bx, by, colW, CARD_H);
			PackScanner.Variant v = i == 0 ? null : vs.get(i - 1);
			boolean isChosen = v == null ? chosen == null || StudioIndex.isVanilla(chosen) : v.equals(chosen);
			drawCard(ctx, bx, by, item, v, i < cardNames.length ? cardNames[i] : "",
				i < cardFrom.length ? cardFrom[i] : "", isChosen, hover);
		}
		int after = gt + rows * (CARD_H + CARD_GAP) - scroll;
		if (vs.isEmpty()) {
			Ui.drawTop(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer, emptyLabel, cw)),
				cx, after + 4, Ui.TOP_BODY, cFaint());
		}
		if (fileH > 0) {
			drawFileContent(ctx, item, vs, after - CARD_GAP);
		}
		Sdf.clip(null);
		ctx.disableScissor();
		drawBar(ctx, contentBarX(), gt, listBottom - gt, contentHeight, scroll,
			dragBar == BAR_CONTENT || hoverBar(mouseX, mouseY, contentBarX(), gt, listBottom - gt));
		if (editing != null) {
			renderEditBar(ctx, mouseX, mouseY);
		}
	}

	// ---- Bildlaufleisten -------------------------------------------------
	//
	// Wie auf einer Webseite: ein schmaler Balken am Rand, nur wenn es mehr
	// gibt als hineinpasst. Ziehen am Griff scrollt, Klick daneben springt
	// dorthin.

	private static final int BAR_W = 4;
	private static final int BAR_NONE = 0;
	private static final int BAR_SIDE = 1;
	private static final int BAR_CONTENT = 2;
	private int dragBar = BAR_NONE;
	private double dragGrab;

	private int sideBarX() {
		return sx + sw - 7;
	}

	/** Im rechten Rand des Panels, neben den Karten. */
	private int contentBarX() {
		return cx + cw + 3;
	}

	private static int thumbH(int h, int total) {
		return Math.max(20, (int) ((long) h * h / Math.max(1, total)));
	}

	private static int thumbY(int top, int h, int total, int scroll) {
		int th = thumbH(h, total);
		int max = Math.max(1, total - h);
		return top + (int) ((long) (h - th) * Math.min(scroll, max) / max);
	}

	private static boolean hoverBar(int mx, int my, int x, int top, int h) {
		return Draw.inside(mx, my, x - 3, top, BAR_W + 6, h);
	}

	private static void drawBar(DrawContext ctx, int x, int top, int h, int total, int scroll, boolean active) {
		if (total <= h || h <= 0) {
			return;
		}
		// Aus der Palette: Schwarz auf Schwarz war im dunklen Thema
		// unsichtbar - man sah nicht, dass sich die Liste rollen laesst.
		Draw.roundedRect(ctx, x, top, BAR_W, h, 2, Theme.DIVIDER);
		Draw.roundedRect(ctx, x, thumbY(top, h, total, scroll), BAR_W, thumbH(h, total), 2,
			Anim.alpha(Theme.TEXT_FAINT, active ? 0.95F : 0.6F));
	}

	/** Klick auf eine Leiste: Griff festhalten, oder dorthin springen. */
	private boolean barClick(double mx, double my) {
		int gt = gridTop();
		if (sideHeight > sideBottom - sideTop && hoverBar((int) mx, (int) my, sideBarX(), sideTop, sideBottom - sideTop)) {
			dragBar = BAR_SIDE;
			grab(my, sideTop, sideBottom - sideTop, sideHeight, sideScroll);
			return true;
		}
		if (StudioIndex.result() != null && contentHeight > listBottom - gt
				&& hoverBar((int) mx, (int) my, contentBarX(), gt, listBottom - gt)) {
			dragBar = BAR_CONTENT;
			grab(my, gt, listBottom - gt, contentHeight, scroll);
			return true;
		}
		return false;
	}

	private void grab(double my, int top, int h, int total, int current) {
		int ty = thumbY(top, h, total, current);
		int th = thumbH(h, total);
		// Auf dem Griff: an dieser Stelle festhalten. Daneben: Griff mittig
		// unter die Maus.
		dragGrab = my >= ty && my < ty + th ? my - ty : th / 2.0;
		dragBarTo(my);
	}

	private void dragBarTo(double my) {
		if (dragBar == BAR_SIDE) {
			sideScroll = scrollFor(my, sideTop, sideBottom - sideTop, sideHeight);
		} else if (dragBar == BAR_CONTENT) {
			int gt = gridTop();
			scroll = scrollFor(my, gt, listBottom - gt, contentHeight);
		}
	}

	private int scrollFor(double my, int top, int h, int total) {
		int th = thumbH(h, total);
		double f = (my - dragGrab - top) / Math.max(1, h - th);
		return (int) Math.round(Math.max(0, Math.min(1, f)) * Math.max(0, total - h));
	}

	// ---- Lautstaerke der Sound-Vorschau ---------------------------------

	private static final int VOL_ROW = 26;
	private static final int VOL_TRACK_W = 140;
	private int volTrackX, volY;
	private boolean volDragging;

	/** Oberkante der Karten: bei Sounds unter der Lautstaerke-Zeile. */
	/** Zeile unter dem Titel ("2 Versionen, gewaehlt: Vanilla"). */
	private static final int SUB_H = Ui.SMALL_H + 10;
	/** Knopfzeile "Bearbeiten / PNG importieren". */
	private static final int TOOLS_H = 22 + 12;

	/** Oberkante unter Untertitel und Knoepfen - dort beginnen Lautstaerke, Himmel-Hinweis und Karten. */
	private int itemTop() {
		if (items.isEmpty()) {
			return listTop;
		}
		return listTop + Ui.BODY_H + 14;
	}

	private int gridTop() {
		if (items.isEmpty()) {
			return listTop;
		}
		StudioItem it = items.get(selected);
		int top = itemTop();
		return it.sound() ? top + VOL_ROW : it.sky() ? top + SKY_ROW : top;
	}

	private int toolEditX, toolImportX, toolY, toolEditW, toolImportW;
	private static final int TOOL_H = 22;

	/** Knoepfe rechts im Kopf: Bearbeiten (Stift), PNG importieren (Pfeil). */
	private void renderTools(DrawContext ctx, int mouseX, int mouseY) {
		this.toolEditW = 0;
		this.toolImportW = 0;
		StudioItem it = items.get(selected);
		if (!EditorScreen.editable(it) || it.file()) {
			return;
		}
		this.toolY = cy + (HEAD - TOOL_H) / 2;
		int right = cx + cw;
		if (it.parts().size() == 1) {
			String imp = Text.translatable(importing ? "resourcepackstudio.import.waiting" : "resourcepackstudio.import.card").getString();
			this.toolImportW = Ui.width(this.textRenderer, imp) + 40;
			this.toolImportX = right - toolImportW;
			toolButton(ctx, "upload", imp, toolImportX, toolY, toolImportW, false, mouseX, mouseY);
			right = toolImportX - 8;
		}
		String edit = Text.translatable("resourcepackstudio.mine.edit_short").getString();
		this.toolEditW = Ui.widthBold(this.textRenderer, edit) + 40;
		this.toolEditX = right - toolEditW;
		toolButton(ctx, "pencil", edit, toolEditX, toolY, toolEditW, true, mouseX, mouseY);
	}

	private void toolButton(DrawContext ctx, String icon, String label, int x, int y, int w, boolean primary,
	                        int mx, int my) {
		boolean h = Draw.inside(mx, my, x, y, w, TOOL_H);
		int fg;
		if (primary) {
			rr(ctx, x, y, w, TOOL_H, 7, h ? hoverOf(cAccent()) : cAccent());
			fg = 0xFFFFFFFF;
		} else {
			rr(ctx, x, y, w, TOOL_H, 7, cFieldLine());
			rr(ctx, x + 1, y + 1, w - 2, TOOL_H - 2, 6, h ? pc(0xFF262B34, 0xFFE6E9EE) : cField());
			fg = cText();
		}
		ic(ctx, icon, x + 12, y + (TOOL_H - 12) / 2.0F, 12, fg);
		Ui.drawCenteredLine(ctx, this.textRenderer, primary ? Ui.bold(label) : Ui.text(label), x + 30, y + TOOL_H / 2,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, fg);
	}


	// ---- Hinweis bei Himmeln ---------------------------------------------

	private static final int SKY_ROW = 26;
	/** Die Version von Skyboxify, mit der wir Himmel getestet haben. */
	private static final String SKYBOXIFY = "3.4";

	/**
	 * Unter dem Titel: ob die Himmel im Spiel zu sehen sein werden. Das
	 * entscheidet nicht das Pack, sondern ob Skyboxify da ist - Minecraft
	 * selbst kennt keine eigenen Himmel.
	 */
	private void renderSkyHint(DrawContext ctx) {
		String installed = skyboxifyVersion();
		boolean ok = installed != null && installed.startsWith(SKYBOXIFY);
		String text = ok
			? Text.translatable("resourcepackstudio.sky.ok", SKYBOXIFY).getString()
			: installed == null
			? Text.translatable("resourcepackstudio.sky.needs", SKYBOXIFY).getString()
			: Text.translatable("resourcepackstudio.sky.wrong", SKYBOXIFY, installed).getString();
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer, text, cw)), cx, itemTop(), 20,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, ok ? Theme.TEXT_MUTED : Theme.WARN);
	}

	/** Installierte Skyboxify-Version, oder null ohne Skyboxify. */
	private static String skyboxifyVersion() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("skyboxify")
			.map(c -> c.getMetadata().getVersion().getFriendlyString())
			.orElse(null);
	}

	/** "Preview volume" mit Schieber, 0 bis 200 %. */
	private void renderVolume(DrawContext ctx, int mouseX, int mouseY) {
		String label = Text.translatable("resourcepackstudio.sound.volume").getString();
		int h = 20;
		this.volY = itemTop();
		int mid = volY + h / 2;
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.small(label), cx, volY, h,
			Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_MUTED);
		this.volTrackX = cx + Ui.widthSmall(this.textRenderer, label) + 12;
		float f = SoundPreview.volume() / SoundPreview.MAX_VOLUME;
		int filled = Math.round(VOL_TRACK_W * f);
		Draw.roundedRect(ctx, volTrackX, mid - 2, VOL_TRACK_W, 4, 2, Theme.TOGGLE_OFF);
		Draw.roundedRect(ctx, volTrackX, mid - 2, Math.max(4, filled), 4, 2, Theme.TOGGLE_ON);
		boolean hover = volDragging || Draw.inside(mouseX, mouseY, volTrackX - 6, volY, VOL_TRACK_W + 12, h);
		Draw.dot(ctx, volTrackX + filled, mid, hover ? 6 : 5, Theme.TOGGLE_KNOB);
		Draw.dot(ctx, volTrackX + filled, mid, hover ? 4 : 3, Theme.TOGGLE_ON);
		String pct = Math.round(SoundPreview.volume() * 100) + " %";
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.small(pct), volTrackX + VOL_TRACK_W + 12, volY, h,
			Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, Theme.TEXT_MUTED);
	}

	private void setVolumeFromMouse(double mx) {
		float f = (float) ((mx - volTrackX) / VOL_TRACK_W);
		SoundPreview.setVolume(Math.max(0.0F, Math.min(1.0F, f)) * SoundPreview.MAX_VOLUME);
	}

	@Override
	protected boolean scaledMouseDragged(Click click, double dx, double dy) {
		if (dragBar != BAR_NONE) {
			dragBarTo(click.y());
			return true;
		}
		if (volDragging) {
			setVolumeFromMouse(click.x());
			return true;
		}
		return super.scaledMouseDragged(click, dx, dy);
	}

	@Override
	protected boolean scaledMouseReleased(Click click) {
		volDragging = false;
		dragBar = BAR_NONE;
		return super.scaledMouseReleased(click);
	}

	/** Letzte Karte: "Selbst zeichnen" - ein Plus und die Beschriftung. */
	// ------------------------------------------------------------------
	// Seite eines eigenen Packs
	// ------------------------------------------------------------------

	private int pageCloseX, pageSaveX, pageBtnY, pageCloseW, pageSaveW;
	/** Auf der Pack-Seite gewaehlte Kachel (Index in packEntries), rechts im Detailbereich. */
	private int pageSel = 0;
	private static final int INSPECTOR_W = 176;
	/** Luft zwischen Kopf (mit Pack-Kachel) und den Kacheln darunter. */
	private static final int PAGE_GAP = 8;
	/** Knoepfe im Detailbereich: {x, y, w, h, Aktion}. */
	private final List<int[]> pageHits = new ArrayList<>();
	private static final int P_EDIT = 1, P_OTHER = 2, P_IMPORT = 3, P_REMOVE = 4;

	/** Spalten der Kacheln neben dem Detailbereich. */
	private int pageCols() {
		int gridW = cw - INSPECTOR_W - 12;
		return Math.max(1, (gridW + CARD_GAP) / (colW + CARD_GAP));
	}

	/**
	 * Kopf: Buchstabe, Name, Anzahl und Format; rechts Schliessen und
	 * Speichern. Links die Texturen im Pack als Kacheln (nur was drin ist,
	 * kein Vanilla), zuletzt "Textur hinzufuegen". Rechts die gewaehlte
	 * Textur gross, mit klar beschrifteten Knoepfen.
	 */
	private void renderPackPage(DrawContext ctx, int mouseX, int mouseY) {
		// Auf die Mitte der Grossbuchstaben des Titels ausgerichtet (gemessen:
		// Versalien von cy+13 bis cy+27), nicht auf die Kopfzeile.
		int bs = 20;
		packBadge(ctx, editing.name(), cx, cy + 20 - bs / 2, bs, true);
		int tx = cx + bs + 10;
		Ui.drawTop(ctx, this.textRenderer, Ui.title(editing.name()), tx, cy + 10, Ui.TOP_TITLE, Theme.TEXT);
		int n = packEntries.size();
		String meta = Text.translatable(n == 1 ? "resourcepackstudio.mine.count.one" : "resourcepackstudio.mine.count.many", n).getString()
			+ "   " + (editing.zip() ? ".zip" : Text.translatable("resourcepackstudio.format.folder").getString());
		Ui.drawTop(ctx, this.textRenderer, Ui.small(meta), tx + Ui.widthTitle(this.textRenderer, editing.name()) + 8,
			cy + 10 + Ui.TITLE_H - Ui.SMALL_H, Ui.TOP_SMALL, Theme.TEXT_FAINT);

		int bh = Metrics.SEARCH_H;
		this.pageBtnY = cy + (Metrics.TITLE_H - bh) / 2;
		String save = Text.translatable("resourcepackstudio.mine.save").getString();
		String close = Text.translatable("resourcepackstudio.mine.close").getString();
		this.pageSaveW = Ui.widthBold(this.textRenderer, save) + 24;
		this.pageSaveX = cx + cw - pageSaveW;
		this.pageCloseW = Ui.width(this.textRenderer, close) + 20;
		this.pageCloseX = pageSaveX - 6 - pageCloseW;
		boolean hs = Draw.inside(mouseX, mouseY, pageSaveX, pageBtnY, pageSaveW, bh);
		boolean hc = Draw.inside(mouseX, mouseY, pageCloseX, pageBtnY, pageCloseW, bh);
		Surface.row(ctx, pageCloseX, pageBtnY, pageCloseW, bh, hc ? Theme.FIELD_HOVER : Theme.FIELD);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(close), pageCloseX + 10, pageBtnY, bh,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, hc ? Theme.TEXT : Theme.TEXT_MUTED);
		Surface.row(ctx, pageSaveX, pageBtnY, pageSaveW, bh, hs ? hoverOf(Theme.TOGGLE_ON) : Theme.TOGGLE_ON);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.bold(save), pageSaveX + 12, pageBtnY, bh,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, 0xFFFFFFFF);

		if (pageSel >= n) {
			pageSel = n - 1;
		}
		int pc = pageCols();
		int tiles = n + 1;
		int rows = (tiles + pc - 1) / pc;
		this.contentHeight = PAGE_GAP + rows * (TILE_H + CARD_GAP);
		int maxScroll = Math.max(0, contentHeight - (listBottom - listTop));
		if (scroll > maxScroll) {
			scroll = maxScroll;
		}
		int gridR = cx + cw - INSPECTOR_W - 12;
		boolean inList = mouseY >= listTop && mouseY < listBottom && mouseX < gridR;
		ctx.enableScissor(cx, listTop, gridR, listBottom);
		Sdf.clip(new ScreenRect(cx, listTop, gridR - cx, listBottom - listTop));
		for (int i = 0; i < tiles; i++) {
			int x = cx + (i % pc) * (colW + CARD_GAP);
			int y = listTop + PAGE_GAP + (i / pc) * (TILE_H + CARD_GAP) - scroll;
			if (y + TILE_H < listTop || y > listBottom) {
				continue;
			}
			boolean hover = inList && Draw.inside(mouseX, mouseY, x, y, colW, TILE_H);
			if (i == n) {
				drawAddTile(ctx, x, y, hover);
				continue;
			}
			int item = packEntries.get(i);
			StudioItem it = items.get(item);
			PackScanner.Variant v = StudioIndex.selected(it);
			boolean sel = i == pageSel;
			// Genau wie die Karten der Versionen: Schatten, Glas, blauer Rand wenn gewaehlt.
			Surface.shadowCard(ctx, x, y, colW, TILE_H, 3, 2, Theme.SHADOW_CARD);
			int fill = sel ? Theme.ROW_SELECTED : hover ? Theme.CARD_HOVER : Theme.CARD;
			if (!Surface.glassCard(ctx, x, y, colW, TILE_H, fill)) {
				Surface.card(ctx, x, y, colW, TILE_H, fill);
			}
			if (sel) {
				Draw.roundedOutline(ctx, x, y, colW, TILE_H, 6, Theme.TOGGLE_ON);
			}
			drawPreview(ctx, it, v, x + (colW - PREVIEW) / 2, y + CARD_PAD, PREVIEW);
			String name = Ui.fitSmall(this.textRenderer, itemNames[item], colW - 8);
			int nw = Ui.widthSmall(this.textRenderer, name);
			Ui.drawTop(ctx, this.textRenderer, Ui.small(name), x + (colW - nw) / 2, y + CARD_PAD + PREVIEW + 6,
				Ui.TOP_SMALL, sel ? Theme.TEXT : Theme.TEXT_MUTED);
			String from = v == null ? "" : Ui.fitSmall(this.textRenderer, v.pack().name(), colW - 8);
			int fw = Ui.widthSmall(this.textRenderer, from);
			Ui.drawTop(ctx, this.textRenderer, Ui.small(from), x + (colW - fw) / 2,
				y + CARD_PAD + PREVIEW + 6 + Ui.SMALL_H + 4, Ui.TOP_SMALL, Theme.TEXT_FAINT);
		}
		Sdf.clip(null);
		ctx.disableScissor();
		drawBar(ctx, gridR + 3, listTop, listBottom - listTop, contentHeight, scroll,
			dragBar == BAR_CONTENT || hoverBar(mouseX, mouseY, gridR + 3, listTop, listBottom - listTop));

		renderInspector(ctx, gridR + 12, listTop + PAGE_GAP, INSPECTOR_W, listBottom - listTop - PAGE_GAP, mouseX, mouseY);
	}

	/** Rechts: die gewaehlte Textur gross, Name, Herkunft, und was man damit tun kann. */
	private void renderInspector(DrawContext ctx, int x, int y, int w, int h, int mx, int my) {
		pageHits.clear();
		if (!Surface.glassCard(ctx, x, y, w, h, Theme.CARD)) {
			Surface.card(ctx, x, y, w, h, Theme.CARD);
		}
		int p = 12;
		if (packEntries.isEmpty() || pageSel < 0) {
			List<String> lines = Ui.wrap(this.textRenderer,
				Text.translatable("resourcepackstudio.mine.empty_pack").getString(), w - p * 2);
			int ly = y + p;
			for (String l : lines) {
				Ui.drawTop(ctx, this.textRenderer, Ui.small(l), x + p, ly, Ui.TOP_SMALL, Theme.TEXT_MUTED);
				ly += Ui.SMALL_H + 5;
			}
			return;
		}
		int item = packEntries.get(pageSel);
		StudioItem it = items.get(item);
		PackScanner.Variant v = StudioIndex.selected(it);
		int big = Math.min(96, w - p * 2);
		Surface.row(ctx, x + (w - big) / 2 - 6, y + p, big + 12, big + 12, Theme.FIELD);
		drawPreview(ctx, it, v, x + (w - big) / 2, y + p + 6, big);
		int ty = y + p + big + 12 + 10;
		Ui.drawTop(ctx, this.textRenderer, Ui.bold(Ui.fitBold(this.textRenderer, itemNames[item], w - p * 2)),
			x + p, ty, Ui.TOP_BODY, Theme.TEXT);
		ty += Ui.BODY_H + 6;
		String from = v == null ? "" : Text.translatable("resourcepackstudio.mine.from", v.pack().name()).getString();
		Ui.drawTop(ctx, this.textRenderer, Ui.small(Ui.fitSmall(this.textRenderer, from, w - p * 2)),
			x + p, ty, Ui.TOP_SMALL, Theme.TEXT_FAINT);
		ty += Ui.SMALL_H + 12;

		int bw = w - p * 2;
		int bh = 20;
		if (EditorScreen.editable(it)) {
			inspectorButton(ctx, x + p, ty, bw, bh, "resourcepackstudio.mine.edit", true, false, mx, my, P_EDIT);
			ty += bh + 5;
		}
		inspectorButton(ctx, x + p, ty, bw, bh, "resourcepackstudio.mine.other", false, false, mx, my, P_OTHER);
		ty += bh + 5;
		if (EditorScreen.editable(it) && it.parts().size() == 1) {
			inspectorButton(ctx, x + p, ty, bw, bh, "resourcepackstudio.import.card", false, false, mx, my, P_IMPORT);
			ty += bh + 5;
		}
		inspectorButton(ctx, x + p, ty + 4, bw, bh, "resourcepackstudio.mine.remove", false, true, mx, my, P_REMOVE);
	}

	private void inspectorButton(DrawContext ctx, int x, int y, int w, int h, String key, boolean primary,
	                             boolean danger, int mx, int my, int action) {
		boolean hov = Draw.inside(mx, my, x, y, w, h);
		int fill = primary ? (hov ? hoverOf(Theme.TOGGLE_ON) : Theme.TOGGLE_ON) : hov ? Theme.FIELD_HOVER : Theme.FIELD;
		Surface.row(ctx, x, y, w, h, fill);
		String label = Ui.fit(this.textRenderer, Text.translatable(key).getString(), w - 10);
		int lw = primary ? Ui.widthBold(this.textRenderer, label) : Ui.width(this.textRenderer, label);
		int colour = primary ? 0xFFFFFFFF : danger ? (hov ? Theme.WARN : Anim.alpha(Theme.WARN, 0.8F)) : hov ? Theme.TEXT : Theme.TEXT_MUTED;
		Ui.drawCenteredIn(ctx, this.textRenderer, primary ? Ui.bold(label) : Ui.text(label), x + (w - lw) / 2, y, h,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, colour);
		pageHits.add(new int[] {x, y, w, h, action});
	}

	/** Letzte Kachel: gestrichelter Rahmen, Plus, "Textur hinzufuegen". */
	private void drawAddTile(DrawContext ctx, int x, int y, boolean hover) {
		int c = hover ? Theme.TOGGLE_ON : Theme.DIVIDER;
		for (int i = 0; i < colW; i += 6) {
			ctx.fill(x + i, y, x + Math.min(i + 3, colW), y + 1, c);
			ctx.fill(x + i, y + TILE_H - 1, x + Math.min(i + 3, colW), y + TILE_H, c);
		}
		for (int i = 0; i < TILE_H; i += 6) {
			ctx.fill(x, y + i, x + 1, y + Math.min(i + 3, TILE_H), c);
			ctx.fill(x + colW - 1, y + i, x + colW, y + Math.min(i + 3, TILE_H), c);
		}
		int cxm = x + colW / 2;
		int cym = y + CARD_PAD + PREVIEW / 2;
		int arm = PREVIEW / 5;
		int pc2 = hover ? Theme.TOGGLE_ON : Theme.TEXT_FAINT;
		ctx.fill(cxm - arm, cym - 1, cxm + arm + 1, cym + 1, pc2);
		ctx.fill(cxm - 1, cym - arm, cxm + 1, cym + arm + 1, pc2);
		String label = Ui.fitSmall(this.textRenderer, Text.translatable("resourcepackstudio.mine.add").getString(), colW - 8);
		int lw = Ui.widthSmall(this.textRenderer, label);
		Ui.drawTop(ctx, this.textRenderer, Ui.small(label), x + (colW - lw) / 2, y + CARD_PAD + PREVIEW + 6,
			Ui.TOP_SMALL, hover ? Theme.TEXT : Theme.TEXT_MUTED);
	}

	private boolean packPageClick(double mx, double my) {
		int bh = Metrics.SEARCH_H;
		if (Draw.inside(mx, my, pageSaveX, pageBtnY, pageSaveW, bh)) {
			saveEditing();
			return true;
		}
		if (Draw.inside(mx, my, pageCloseX, pageBtnY, pageCloseW, bh)) {
			this.editing = null;
			this.packPage = false;
			this.addHint = false;
			buildRows(false);
			refreshLabels();
			return true;
		}
		for (int[] h : pageHits) {
			if (!Draw.inside(mx, my, h[0], h[1], h[2], h[3]) || pageSel < 0 || pageSel >= packEntries.size()) {
				continue;
			}
			int item = packEntries.get(pageSel);
			StudioItem it = items.get(item);
			switch (h[4]) {
				case P_EDIT -> this.client.setScreen(new EditorScreen(this, it, StudioIndex.selected(it), itemNames[item]));
				case P_OTHER -> {
					// Zur Textur: dort eine andere Version waehlen. Unten fuehrt
					// eine Leiste zurueck zum Pack.
					this.packPage = false;
					this.selected = item;
					this.lastItem = it.id();
					this.scroll = 0;
					refreshLabels();
				}
				case P_IMPORT -> importImage(it);
				case P_REMOVE -> {
					StudioIndex.select(it, null);
					rebuildAfterPick();
				}
				default -> {
				}
			}
			return true;
		}
		int gridR = cx + cw - INSPECTOR_W - 12;
		if (!Draw.inside(mx, my, cx, listTop, gridR - cx, listBottom - listTop)) {
			return true;
		}
		int pc = pageCols();
		int n = packEntries.size();
		for (int i = 0; i <= n; i++) {
			int x = cx + (i % pc) * (colW + CARD_GAP);
			int y = listTop + PAGE_GAP + (i / pc) * (TILE_H + CARD_GAP) - scroll;
			if (!Draw.inside(mx, my, x, y, colW, TILE_H)) {
				continue;
			}
			if (i == n) {
				startAdding();
			} else {
				this.pageSel = i;
			}
			return true;
		}
		return true;
	}

	/**
	 * "Textur hinzufuegen": Items links aufklappen, die Pack-Seite verlassen.
	 * Unten im Inhalt steht dann eine Leiste, die sagt, was zu tun ist, und
	 * zurueck zum Pack fuehrt.
	 */
	private void startAdding() {
		this.packPage = false;
		this.addHint = true;
		this.addedLabel = null;
		expanded.add(CAT_ITEMS);
		buildRows(false);
		refreshLabels();
	}

	// ------------------------------------------------------------------
	// Leiste unten, solange ein Pack bearbeitet wird (ausserhalb der Pack-Seite)
	// ------------------------------------------------------------------

	private int editBarX, editBarY, editBarW, editBackX, editBackW, editAddX, editAddW;
	private static final int EDIT_BAR_H = 28;
	/** "Goldene Axt hinzugefuegt" - kurz nach einem Klick auf eine Version. */
	private String addedLabel;
	private long addedAt;

	private void renderEditBar(DrawContext ctx, int mouseX, int mouseY) {
		this.editBarX = cx;
		this.editBarW = cw;
		this.editBarY = listBottom - EDIT_BAR_H;
		Surface.row(ctx, editBarX, editBarY, editBarW, EDIT_BAR_H, Theme.PANEL | 0xFF000000);
		Draw.roundedOutline(ctx, editBarX, editBarY, editBarW, EDIT_BAR_H, 6, Theme.DIVIDER);
		packBadge(ctx, editing.name(), editBarX + 6, editBarY + (EDIT_BAR_H - 16) / 2, 16, true);

		String back = Text.translatable("resourcepackstudio.mine.back", editing.name()).getString();
		this.editBackW = Ui.widthBold(this.textRenderer, back) + 20;
		this.editBackX = editBarX + editBarW - editBackW - 5;
		int bh = EDIT_BAR_H - 8;
		boolean hb = Draw.inside(mouseX, mouseY, editBackX, editBarY + 4, editBackW, bh);
		Surface.row(ctx, editBackX, editBarY + 4, editBackW, bh, hb ? hoverOf(Theme.TOGGLE_ON) : Theme.TOGGLE_ON);
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.bold(back), editBackX + 10, editBarY + 4, bh,
			Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, 0xFFFFFFFF);

		// "Zu fett hinzufuegen" / "Aus fett nehmen" fuer das Item, das gerade offen ist.
		StudioItem cur = items.get(selected);
		boolean inPack = StudioIndex.selected(cur) != null;
		this.editAddW = 0;
		if (inPack || StudioIndex.canIncludeVanilla(cur)) {
			String add = Text.translatable(inPack ? "resourcepackstudio.mine.take_out" : "resourcepackstudio.mine.add_to",
				editing.name()).getString();
			this.editAddW = Ui.width(this.textRenderer, add) + 20;
			this.editAddX = editBackX - 6 - editAddW;
			boolean ha = Draw.inside(mouseX, mouseY, editAddX, editBarY + 4, editAddW, bh);
			Surface.row(ctx, editAddX, editBarY + 4, editAddW, bh, ha ? Theme.FIELD_HOVER : Theme.FIELD);
			Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(add), editAddX + 10, editBarY + 4, bh,
				Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, inPack ? (ha ? Theme.WARN : Theme.TEXT_MUTED) : (ha ? Theme.TEXT : Theme.TOGGLE_ON));
		}
		int msgRight = editAddW > 0 ? editAddX : editBackX;

		String msg;
		int colour;
		if (addedLabel != null && System.currentTimeMillis() - addedAt < 2500L) {
			msg = Text.translatable("resourcepackstudio.mine.added", addedLabel, editing.name()).getString();
			colour = Theme.OK;
		} else {
			msg = Text.translatable(addHint ? "resourcepackstudio.mine.add_hint" : "resourcepackstudio.mine.editing_hint",
				editing.name()).getString();
			colour = Theme.TEXT_MUTED;
		}
		int tx = editBarX + 6 + 16 + 8;
		Ui.drawCenteredIn(ctx, this.textRenderer, Ui.text(Ui.fit(this.textRenderer, msg, msgRight - tx - 8)),
			tx, editBarY, EDIT_BAR_H, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, colour);
	}

	private volatile boolean importing;

	/** PNG von der Festplatte waehlen - Dateifenster im eigenen Thread, wie beim Pack-Icon. */
	private void importImage(StudioItem cur) {
		if (importing) {
			return;
		}
		importing = true;
		Thread t = new Thread(() -> {
			String picked = null;
			try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
				org.lwjgl.PointerBuffer filters = stack.mallocPointer(1);
				filters.put(stack.UTF8("*.png"));
				filters.flip();
				picked = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(
					Text.translatable("resourcepackstudio.import.title").getString(), null, filters, "PNG image", false);
			} catch (Throwable e) {
				ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not open the file dialog.", e);
			}
			String p = picked;
			net.minecraft.client.MinecraftClient.getInstance().execute(() -> {
				importing = false;
				if (p != null) {
					EditorScreen.importPng(cur, java.nio.file.Path.of(p));
				}
			});
		}, "Resource Pack Studio - Import");
		t.setDaemon(true);
		t.start();
	}

	/** "Bild importieren": Pfeil nach oben aus einer Schale. */
	private void drawImportCard(DrawContext ctx, int x, int y, boolean hover) {
		int fill = hover ? Theme.CARD_HOVER : Theme.CARD;
		if (!Surface.glassCard(ctx, x, y, colW, CARD_H, fill)) {
			Surface.card(ctx, x, y, colW, CARD_H, fill);
		}
		Draw.roundedOutline(ctx, x, y, colW, CARD_H, 6, hover ? Theme.TOGGLE_ON : Theme.DIVIDER);
		int cxm = x + colW / 2;
		int cym = y + CARD_PAD + PREVIEW / 2;
		int arm = PREVIEW / 4;
		int c = hover ? Theme.TEXT : Theme.TEXT_FAINT;
		ctx.fill(cxm - 1, cym - arm, cxm + 1, cym + arm / 2, c);
		for (int i = 0; i < arm / 2 + 1; i++) {
			ctx.fill(cxm - i - 1, cym - arm + i, cxm + i + 1, cym - arm + i + 2, c);
		}
		ctx.fill(cxm - arm, cym + arm - 2, cxm + arm + 1, cym + arm, c);
		ctx.fill(cxm - arm, cym + arm / 2, cxm - arm + 2, cym + arm, c);
		ctx.fill(cxm + arm - 1, cym + arm / 2, cxm + arm + 1, cym + arm, c);
		String name = Text.translatable(importing ? "resourcepackstudio.import.waiting" : "resourcepackstudio.import.card").getString();
		int nw = Ui.widthSmall(this.textRenderer, name);
		Ui.drawTop(ctx, this.textRenderer, Ui.small(name), x + (colW - nw) / 2, y + CARD_PAD + PREVIEW + 6,
			Ui.TOP_SMALL, hover ? Theme.TEXT : Theme.TEXT_MUTED);
	}

	private void drawAddCard(DrawContext ctx, int x, int y, boolean hover) {
		int fill = hover ? Theme.CARD_HOVER : Theme.CARD;
		if (!Surface.glassCard(ctx, x, y, colW, CARD_H, fill)) {
			Surface.card(ctx, x, y, colW, CARD_H, fill);
		}
		Draw.roundedOutline(ctx, x, y, colW, CARD_H, 6, hover ? Theme.TOGGLE_ON : Theme.DIVIDER);
		int cxm = x + colW / 2;
		int cym = y + CARD_PAD + PREVIEW / 2;
		int arm = PREVIEW / 4;
		int c = hover ? Theme.TEXT : Theme.TEXT_FAINT;
		ctx.fill(cxm - arm, cym - 1, cxm + arm + 1, cym + 1, c);
		ctx.fill(cxm - 1, cym - arm, cxm + 1, cym + arm + 1, c);
		String name = Text.translatable("resourcepackstudio.editor.add").getString();
		int nw = Ui.widthSmall(this.textRenderer, name);
		Ui.drawTop(ctx, this.textRenderer, Ui.small(name), x + (colW - nw) / 2, y + CARD_PAD + PREVIEW + 6,
			Ui.TOP_SMALL, hover ? Theme.TEXT : Theme.TEXT_MUTED);
	}

	private void drawCard(DrawContext ctx, int x, int y, StudioItem item, PackScanner.Variant v,
	                      String name, String from, boolean chosen, boolean hover) {
		int line = chosen ? cAccent() : hover ? cCardLineHover() : cCardLine();
		rr(ctx, x, y, colW, CARD_H, 10, line);
		int in = chosen ? 2 : 1;
		rr(ctx, x + in, y + in, colW - in * 2, CARD_H - in * 2, 10 - in, hover && !chosen ? cCardHover() : cCard());
		// Bildflaeche oben, abgesetzt wie ein Feld.
		int ax = x + CARD_PAD;
		int ay = y + CARD_PAD;
		int aw = colW - CARD_PAD * 2;
		rr(ctx, ax, ay, aw, ART_H, 7, cField());
		if (item.file()) {
			drawFileArt(ctx, item, v, ax, ay, aw, ART_H);
		} else {
			drawPreview(ctx, item, v, ax + (aw - PREVIEW) / 2, ay + (ART_H - PREVIEW) / 2, PREVIEW);
		}
		int ty = ay + ART_H + 8;
		Ui.drawTop(ctx, this.textRenderer, Ui.small(name), x + CARD_PAD + 1, ty, Ui.TOP_SMALL,
			chosen ? cText() : cBody());
		Ui.drawTop(ctx, this.textRenderer, Ui.small(from), x + CARD_PAD + 1, ty + Ui.SMALL_H + 4, Ui.TOP_SMALL, cFaint());
		if (chosen) {
			// Haekchen oben rechts: auf einen Blick, welche gewaehlt ist.
			int s = 16;
			int bx = x + colW - CARD_PAD - s - 3;
			int by = y + CARD_PAD + 3;
			rr(ctx, bx, by, s, s, s / 2, cAccent());
			ic(ctx, "check", bx + 3, by + 3, 10, 0xFFFFFFFF);
		}
	}

	/**
	 * Vorschau eines Eintrags: flach als Bild, ein Block als Wuerfel.
	 *
	 * @param v Variante aus einem Pack, oder null fuer Vanilla. Hat das Pack
	 *          einen Teil nicht (oder ist er fremd, siehe Part.own), wird
	 *          dort das Vanilla-Bild gezeigt - genau so saehe es im Spiel aus.
	 */
	private static void drawPreview(DrawContext ctx, StudioItem item, PackScanner.Variant chosen,
	                                int x, int y, int size) {
		// Bewusst gewaehltes Vanilla sieht aus wie Vanilla.
		PackScanner.Variant v = StudioIndex.isVanilla(chosen) ? null : chosen;
		if (item.sound()) {
			drawPlay(ctx, x, y, size);
			return;
		}
		if (item.file()) {
			Textures.Tex t = v != null && item.filePath().endsWith(".png") ? tex(item, v, 0) : null;
			if (t != null) {
				drawFitted(ctx, t, x, y, size, true);
			} else if (item.filePath().endsWith(".ogg")) {
				drawPlay(ctx, x, y, size);
			} else {
				int s = Math.round(size * 0.45F);
				ic(ctx, fileIcon(item), x + (size - s) / 2.0F, y + (size - s) / 2.0F, s, cMuted());
			}
			return;
		}
		if (item.sky()) {
			// Vanilla hat keine Himmel-Bilder - dafuer ein schlichter
			// Verlauf, damit die Karte nicht leer aussieht.
			Textures.Tex t = v == null ? null : Textures.variant(v, 0);
			if (t != null) {
				drawFitted(ctx, t, x, y, size, false);
			} else if (v == null) {
				drawVanillaSky(ctx, x, y, size);
			}
			return;
		}
		if (item.hud()) {
			drawHud(ctx, item, v, x, y, size);
			return;
		}
		if (item.particle()) {
			// Die Einzelbilder nacheinander, wie im Spiel - so sieht man
			// den ganzen Ablauf. In der schmalen Liste links nur das erste
			// Bild: 80 zappelnde Symbole lenken ab.
			int n = item.parts().size();
			int frame = size > ITEM_ICON && n > 1
				? (int) ((System.currentTimeMillis() / PARTICLE_FRAME_MS) % n) : 0;
			Textures.Tex t = tex(item, v, frame);
			if (t == null && frame != 0) {
				// Bild laedt noch: das erste zeigen statt eines Lochs.
				t = tex(item, v, 0);
			}
			if (t != null) {
				drawFitted(ctx, t, x, y, size, true);
			}
			return;
		}
		if (item.texture()) {
			// Beliebige Textur: eingepasst, nicht verzerrt. Animierte
			// (Lava, Wasser, Feuer) liegen als Streifen untereinander -
			// davon nur das erste Bild.
			Textures.Tex t = tex(item, v, 0);
			if (t != null) {
				drawFitted(ctx, t, x, y, size, true);
			}
			return;
		}
		// Bringt das Pack ein eigenes 3D-Modell mit (3D-Streitkolben,
		// Kristalle ...), dieses zeigen - nicht das Bild flach.
		if (v != null && !item.cube()) {
			PackModels.Model model = PackModels.preview(item, v);
			if (model != null) {
				PackScanner.Pack pk = v.pack();
				drawBoxes(ctx, item, model.boxes(), i -> Textures.packEntry(pk, model.textures().get(i)), x, y, size);
				return;
			}
		}
		if (!item.cube() && item.modern().startsWith("entity/")) {
			// Faltbogen (Kiste, Bett, Schild ...): das ganze Bild, eingepasst.
			Textures.Tex t = tex(item, v, 0);
			if (t != null) {
				float sc = size / (float) Math.max(t.w(), t.h());
				int dw = Math.max(1, Math.round(t.w() * sc));
				int dh = Math.max(1, Math.round(t.h() * sc));
				ctx.drawTexture(RenderPipelines.GUI_TEXTURED, t.id(), x + (size - dw) / 2, y + (size - dh) / 2,
					0.0F, 0.0F, dw, dh, t.w(), t.h(), t.w(), t.h());
			}
			return;
		}
		if (!item.cube()) {
			Textures.Tex t = tex(item, v, 0);
			if (t != null) {
				int frame = Math.min(t.w(), t.h());
				// Flaches Item: Ebene 0 traegt tintindex 0 (Farn, Ranken, Leder).
				ctx.drawTexture(RenderPipelines.GUI_TEXTURED, t.id(), x, y, 0.0F, 0.0F,
					size, size, frame, frame, t.w(), t.h(), ItemDiscovery.tint(item.id(), 0));
			}
			// Ebene 1 (Leder-Overlay) ungefaerbt darueber - wie im Inventar.
			if (item.parts().size() > 1 && item.parts().get(1).modern().endsWith("_overlay")) {
				Textures.Tex o = tex(item, v, 1);
				if (o != null) {
					int frame = Math.min(o.w(), o.h());
					ctx.drawTexture(RenderPipelines.GUI_TEXTURED, o.id(), x, y, 0.0F, 0.0F,
						size, size, frame, frame, o.w(), o.h());
				}
			}
			return;
		}
		drawBoxes(ctx, item, item.boxes(), part -> tex(item, v, part), x, y, size);
	}

	/**
	 * HUD-Eintrag so, wie er im Spiel aussieht: Herzen als Reihe (drei volle,
	 * ein halbes), die Hotbar mit Auswahlrahmen auf dem ersten Platz, das
	 * Feuer der Ego-Sicht unten links und rechts. Alles andere: die Bilder
	 * nebeneinander.
	 *
	 * In der schmalen Liste links nur das erste Bild - eine Reihe aus vier
	 * Herzen waere dort zu klein, um etwas zu erkennen.
	 */
	private static void drawHud(DrawContext ctx, StudioItem item, PackScanner.Variant v, int x, int y, int size) {
		String key = item.id().substring(StudioItems.HUD_ID.length());
		Textures.Tex t0 = tex(item, v, 0);
		if (size <= ITEM_ICON || t0 == null) {
			if (t0 != null) {
				drawFitted(ctx, t0, x, y, size, true);
			}
			return;
		}
		if (key.startsWith("heart/") && !key.equals("heart/container")) {
			Textures.Tex half = item.parts().size() > 1 ? tex(item, v, 1) : t0;
			int cell = size / 4;
			int hy = y + (size - cell) / 2;
			for (int i = 0; i < 4; i++) {
				Textures.Tex t = i < 3 || half == null ? t0 : half;
				drawFitted(ctx, t, x + i * cell, hy, cell, true);
			}
			return;
		}
		if (key.equals("hotbar")) {
			// 182 x 22, auf die Breite eingepasst. Der Rahmen ist 24 x 23
			// und sitzt einen Pixel links ueber dem ersten Platz.
			float sc = size / (float) Math.max(1, t0.w());
			int hh = Math.max(1, Math.round(t0.h() * sc));
			int hy = y + (size - hh) / 2;
			ctx.drawTexture(RenderPipelines.GUI_TEXTURED, t0.id(), x, hy, 0.0F, 0.0F,
				size, hh, t0.w(), t0.h(), t0.w(), t0.h());
			Textures.Tex sel = item.parts().size() > 1 ? tex(item, v, 1) : null;
			if (sel != null) {
				int sw = Math.max(1, Math.round(sel.w() * sc));
				int sh = Math.max(1, Math.round(sel.h() * sc));
				ctx.drawTexture(RenderPipelines.GUI_TEXTURED, sel.id(), x - Math.round(sc), hy - Math.round(sc),
					0.0F, 0.0F, sw, sh, sel.w(), sel.h(), sel.w(), sel.h());
			}
			return;
		}
		if (key.equals("fire") || key.equals("soul_fire")) {
			// Wie in der Ego-Sicht: zwei Flammen unten, links und rechts.
			int f = size / 2;
			drawFitted(ctx, t0, x, y + size - f, f, true);
			drawFitted(ctx, t0, x + size - f, y + size - f, f, true);
			return;
		}
		int n = Math.min(4, item.parts().size());
		int cell = size / Math.max(1, n);
		for (int i = 0; i < n; i++) {
			Textures.Tex t = tex(item, v, i);
			if (t != null) {
				drawFitted(ctx, t, x + i * cell, y + (size - cell) / 2, cell, true);
			}
		}
	}

	/**
	 * Quader wie im Inventar. Projektion: Norden links, Osten rechts, oben
	 * oben. Ein voller Wuerfel fuellt genau size x size.
	 *
	 * @param texOf Bild zu Face.part - bei Bloecken der Teil des Eintrags,
	 *              bei Modellen aus Packs ein Bild aus deren Liste
	 */
	private static void drawBoxes(DrawContext ctx, StudioItem item, List<StudioItem.Box> boxes,
	                              java.util.function.IntFunction<Textures.Tex> texOf, int x, int y, int size) {
		for (StudioItem.Box b : boxes) {
			float k = size / 32.0F;
			float dx = b.x2() - b.x1();
			float dy = b.y2() - b.y1();
			float dz = b.z2() - b.z1();
			float ox = px(x, size, b.x1(), b.z1());
			float oy = py(y, size, b.x1(), b.y2(), b.z1());
			if (b.up() != null) {
				// Ecke hinten links (z2) als Ursprung, zweite Richtung nach
				// Norden. Andersherum waere die Flaeche gespiegelt - und
				// gespiegelte Flaechen wirft Minecraft beim Zeichnen weg
				// (deshalb fehlte die Oberseite).
				float tx = px(x, size, b.x1(), b.z2());
				float ty = py(y, size, b.x1(), b.y2(), b.z2());
				face(ctx, texOf.apply(b.up().part()), b.up(), tx, ty,
					dx * k, dx * k / 2, -dz * k, dz * k / 2, shade(item, b.up(), 0xFF));
			}
			if (b.north() != null) {
				face(ctx, texOf.apply(b.north().part()), b.north(), ox, oy,
					dx * k, dx * k / 2, 0, dy * k, shade(item, b.north(), 0xCF));
			}
			if (b.east() != null) {
				float ex = px(x, size, b.x2(), b.z1());
				float ey = py(y, size, b.x2(), b.y2(), b.z1());
				face(ctx, texOf.apply(b.east().part()), b.east(), ex, ey,
					dz * k, -dz * k / 2, 0, dy * k, shade(item, b.east(), 0xA8));
			}
		}
	}

	/**
	 * Bild eingepasst in ein Quadrat, Seitenverhaeltnis bleibt.
	 *
	 * @param frames ist das Bild ein senkrechter Streifen gleich grosser
	 *               Quadrate (Animation), nur das erste zeichnen
	 */
	private static void drawFitted(DrawContext ctx, Textures.Tex t, int x, int y, int size, boolean frames) {
		int sw = t.w();
		int sh = t.h();
		if (frames && sh > sw && sh % sw == 0) {
			sh = sw;
		}
		float sc = size / (float) Math.max(sw, sh);
		int dw = Math.max(1, Math.round(sw * sc));
		int dh = Math.max(1, Math.round(sh * sc));
		ctx.drawTexture(RenderPipelines.GUI_TEXTURED, t.id(), x + (size - dw) / 2, y + (size - dh) / 2,
			0.0F, 0.0F, dw, dh, sw, sh, t.w(), t.h());
	}

	/** Platzhalter fuer den normalen Himmel: Blau nach unten heller, mit Horizont. */
	private static void drawVanillaSky(DrawContext ctx, int x, int y, int size) {
		int pad = Math.max(1, size / 10);
		int x1 = x + pad;
		int y1 = y + pad;
		int x2 = x + size - pad;
		int y2 = y + size - pad;
		int horizon = y1 + (y2 - y1) * 2 / 3;
		ctx.fillGradient(x1, y1, x2, horizon, 0xFF5B8DE8, 0xFFA9C8F5);
		ctx.fillGradient(x1, horizon, x2, y2, 0xFFC4D9F7, 0xFF8FB0D8);
	}

	/** Seitenhelligkeit (0-255) mal Einfaerbung der Flaeche. */
	private static int shade(StudioItem item, StudioItem.Face f, int light) {
		// Getragene Ruestung: Teil 0 ist die Grundtextur - bei Leder grau im
		// Bild und im Spiel eingefaerbt. Das Overlay (Teil 1) bleibt ungefaerbt.
		int index = f.tint() >= 0 ? f.tint()
			: (f.part() == 0 && item.id().startsWith(StudioItems.WORN_ID) ? 0 : -1);
		int c = ItemDiscovery.tint(item.id(), index);
		int r = ((c >> 16) & 0xFF) * light / 255;
		int g = ((c >> 8) & 0xFF) * light / 255;
		int b = (c & 0xFF) * light / 255;
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	/** Bildschirm-x eines Modellpunkts (x Osten, z Sueden). */
	private static float px(int x0, int size, float x, float z) {
		return x0 + size / 2.0F + (z - 16 + x) * size / 32.0F;
	}

	/** Bildschirm-y eines Modellpunkts. */
	private static float py(int y0, int size, float x, float y, float z) {
		return y0 + size / 2.0F - (16 - x + z) * size / 64.0F + (16 - y) * size / 32.0F;
	}

	/** Abspielknopf: helle Flaeche mit Dreieck. Ein Klick auf die Karte waehlt und spielt. */
	private static void drawPlay(DrawContext ctx, int x, int y, int size) {
		int d = size - 8;
		int bx = x + 4;
		int by = y + 4;
		if (!Surface.glassCard(ctx, bx, by, d, d, Theme.FIELD_FOCUS)) {
			Surface.row(ctx, bx, by, d, d, Theme.FIELD_FOCUS);
		}
		// Dreieck nach rechts, Spalte fuer Spalte.
		int th = d / 2;
		int tx = bx + d / 2 - th / 4;
		int midY = by + d / 2;
		for (int i = 0; i < th / 2 + 1; i++) {
			int half = th / 2 - i;
			ctx.fill(tx + i, midY - half, tx + i + 1, midY + half + 1, Theme.TEXT);
		}
	}

	private static Textures.Tex tex(StudioItem item, PackScanner.Variant v, int part) {
		if (v != null && part < v.entries().size() && v.entries().get(part) != null) {
			Textures.Tex t = Textures.variant(v, part);
			// Laedt noch: lieber kurz Vanilla als ein Loch in der Vorschau.
			return t != null ? t : Textures.vanilla(item, part);
		}
		return Textures.vanilla(item, part);
	}

	/** Wiederverwendet - keine neue Matrix pro Flaeche und Bild. */
	private static final org.joml.Matrix3x2f FACE = new org.joml.Matrix3x2f();

	/**
	 * Eine Seite eines Quaders: der Bildausschnitt der Seite, verzerrt auf
	 * origin + u*(ax,ay) + v*(bx,by). Gezeichnet wird ein 16x16-Quadrat,
	 * daher /16. Animierte Bilder: nur das erste Einzelbild.
	 */
	private static void face(DrawContext ctx, Textures.Tex t, StudioItem.Face f, float ox, float oy,
	                         float ax, float ay, float bx, float by, int color) {
		if (t == null) {
			return;
		}
		int frame = Math.min(t.w(), t.h());
		float uMin = Math.min(f.u1(), f.u2());
		float vMin = Math.min(f.v1(), f.v2());
		int u = Math.round(uMin / 16.0F * t.w());
		int vv = Math.round(vMin / 16.0F * frame);
		int rw = Math.round(Math.abs(f.u2() - f.u1()) / 16.0F * t.w());
		int rh = Math.round(Math.abs(f.v2() - f.v1()) / 16.0F * frame);
		if (rw <= 0 || rh <= 0) {
			return;
		}
		// Gedrehter Ausschnitt: Ursprung und Richtungen mitdrehen. Nie
		// spiegeln - gespiegelte Flaechen wirft Minecraft beim Zeichnen weg.
		if (f.turn() == 1) {
			float nax = -bx, nay = -by;
			ox += bx;
			oy += by;
			bx = ax;
			by = ay;
			ax = nax;
			ay = nay;
		} else if (f.turn() == 2) {
			ox += ax + bx;
			oy += ay + by;
			ax = -ax;
			ay = -ay;
			bx = -bx;
			by = -by;
		} else if (f.turn() == 3) {
			float nbx = -ax, nby = -ay;
			ox += ax;
			oy += ay;
			ax = bx;
			ay = by;
			bx = nbx;
			by = nby;
		}
		ctx.getMatrices().pushMatrix();
		FACE.set(ax / 16.0F, ay / 16.0F, bx / 16.0F, by / 16.0F, ox, oy);
		ctx.getMatrices().mul(FACE);
		ctx.drawTexture(RenderPipelines.GUI_TEXTURED, t.id(), 0, 0, u, vv,
			16, 16, rw, rh, t.w(), t.h(), color);
		ctx.getMatrices().popMatrix();
	}

	// ------------------------------------------------------------------
	// Eingabe
	// ------------------------------------------------------------------

	@Override
	protected boolean scaledMouseClicked(Click click, boolean doubled) {
		if (super.scaledMouseClicked(click, doubled)) {
			return true;
		}
		if (click.button() != 0) {
			return false;
		}
		double mx = click.x();
		double my = click.y();

		if (dialog != Dialog.NONE) {
			return dialogClick(mx, my);
		}

		// Knoepfe der Kopf- und Statuszeile, Kategorien, Filter.
		for (Hit h : new ArrayList<>(hits)) {
			if (Draw.inside(mx, my, h.x(), h.y(), h.w(), h.h())) {
				h.action().run();
				return true;
			}
		}

		// Suchfeld: Klick hinein gibt den Fokus, Klick daneben nimmt ihn.
		if (this.search.mouseClicked(mx, my)) {
			return true;
		}

		// Bildlaufleisten vor den Zeilen - sie liegen am Rand darueber.
		if (barClick(mx, my)) {
			return true;
		}

		// Liste in der Mitte
		if (Draw.inside(mx, my, listX, sideTop, LIST_W, sideBottom - sideTop)) {
			int x = listX + 10;
			int w = LIST_W - 20;
			for (int i = 0; i < rowItem.length; i++) {
				int ry = sideTop + rowY[i] - sideScroll;
				if (!Draw.inside(mx, my, x, ry, w, rowH[i])) {
					continue;
				}
				if (isPackRow(rowItem[i])) {
					PackScanner.Pack pk = mine.get(PACK_ROW - rowItem[i]);
					if (editing == null || !editing.path().equals(pk.path())) {
						StudioIndex.openOwn(pk);
						this.editing = pk;
					}
					this.packPage = true;
					this.addHint = false;
					this.pageSel = 0;
					this.scroll = 0;
					buildRows(false);
					refreshLabels();
					return true;
				}
				if (rowItem[i] <= CAT_ROW) {
					// Suchergebnis-Kopf: in die Kategorie springen.
					activeCat = CAT_ROW - rowItem[i];
					search.clear();
					buildRows(true);
					selectFirst();
					return true;
				}
				if (rowItem[i] < 0) {
					return true;
				}
				if (packPage) {
					packPage = false;
					scroll = 0;
				}
				if (selected != rowItem[i]) {
					selected = rowItem[i];
					lastItem = items.get(selected).id();
					scroll = 0;
					refreshLabels();
				}
				return true;
			}
			return false;
		}

		if (packPage && editing != null) {
			return packPageClick(mx, my);
		}
		if (toolEditW > 0 && Draw.inside(mx, my, toolEditX, toolY, toolEditW, TOOL_H)) {
			StudioItem cur = items.get(selected);
			this.client.setScreen(new EditorScreen(this, cur, StudioIndex.selected(cur), itemNames[selected]));
			return true;
		}
		if (toolImportW > 0 && Draw.inside(mx, my, toolImportX, toolY, toolImportW, TOOL_H)) {
			importImage(items.get(selected));
			return true;
		}
		if (editing != null && Draw.inside(mx, my, editBarX, editBarY, editBarW, EDIT_BAR_H)) {
			if (editAddW > 0 && Draw.inside(mx, my, editAddX, editBarY, editAddW, EDIT_BAR_H)) {
				StudioItem cur = items.get(selected);
				if (StudioIndex.selected(cur) != null) {
					StudioIndex.select(cur, null);
					this.addedLabel = null;
					rebuildAfterPick();
				} else {
					// Die Textur, die gerade zu sehen ist: Vanilla.
					StudioIndex.select(cur, StudioIndex.vanillaVariant(cur));
					rebuildAfterPick();
				}
				return true;
			}
			if (Draw.inside(mx, my, editBackX, editBarY, editBackW, EDIT_BAR_H)) {
				this.packPage = true;
				this.addHint = false;
				this.scroll = 0;
				buildRows(false);
				refreshLabels();
			}
			return true;
		}


		// Karten
		// Lautstaerke-Schieber (nur bei Sounds)
		if (StudioIndex.result() != null && items.get(selected).sound()
				&& Draw.inside(mx, my, volTrackX - 6, volY, VOL_TRACK_W + 12, 20)) {
			volDragging = true;
			setVolumeFromMouse(mx);
			return true;
		}

		int gt = gridTop();
		if (StudioIndex.result() != null && Draw.inside(mx, my, cx, gt, cw, listBottom - gt)) {
			List<PackScanner.Variant> vs = variants.length > selected ? variants[selected] : List.of();
			boolean canDraw = false;
			boolean canImport = false;
			int cards = vs.size() + 1;
			for (int i = 0; i < cards; i++) {
				int bx = cx + (i % cols) * (colW + CARD_GAP);
				int by = gt + (i / cols) * (CARD_H + CARD_GAP) - scroll;
				if (Draw.inside(mx, my, bx, by, colW, CARD_H)) {
					StudioItem cur = items.get(selected);
					if (canImport && i == cards - 1) {
						importImage(cur);
						return true;
					}
					if (canDraw && i == cards - 1 - (canImport ? 1 : 0)) {
						// Zeichnen: mit dem, was gerade gewaehlt ist, als Vorlage.
						this.client.setScreen(new EditorScreen(this, cur, StudioIndex.selected(cur), itemNames[selected]));
						return true;
					}
					PackScanner.Variant v = i == 0 ? null : vs.get(i - 1);
					// Sound: Klick waehlt UND spielt ab - egal wo auf der Karte.
					if (cur.file() && v != null && cur.filePath().endsWith(".ogg")) {
						SoundPreview.playVariant(v);
					}
					if (cur.sound()) {
						if (v == null) {
							SoundPreview.playVanilla(cur);
						} else {
							SoundPreview.playVariant(v);
						}
					}
					// Beim Bearbeiten eines eigenen Packs heisst Vanilla: die
					// Vanilla-Textur kommt ins Pack. Sonst: nichts gewaehlt.
					if (v == null && editing != null && StudioIndex.canIncludeVanilla(cur)) {
						v = StudioIndex.vanillaVariant(cur);
					}
					StudioIndex.select(cur, v);
					rebuildAfterPick();
					return true;
				}
			}
		}
		return false;
	}

	@Override
	protected boolean scaledMouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (dialog != Dialog.NONE) {
			return true;
		}
		int step = (int) (vertical * 18);
		if (mouseX < cx - SIDE_PAD) {
			int max = Math.max(0, sideHeight - (sideBottom - sideTop));
			sideScroll = Math.max(0, Math.min(max, sideScroll - step));
			return true;
		}
		int max = Math.max(0, contentHeight - (listBottom - (packPage ? listTop : gridTop())));
		scroll = Math.max(0, Math.min(max, scroll - step));
		return true;
	}

	@Override
	public boolean keyPressed(KeyInput input) {
		// Strg+V selbst erkennen, fuer beide Felder - zusaetzlich zu
		// Minecrafts isPaste() wird direkt nachgesehen, ob Strg gedrueckt ist.
		if (pasteKey(input)) {
			String clip = this.client == null ? null : this.client.keyboard.getClipboard();
			if (dialog == Dialog.NAME) {
				nameField.paste(clip);
				return true;
			}
			if (dialog == Dialog.NONE && search.focused() && clip != null) {
				String clean = clip.replaceAll("\\p{Cntrl}+", " ");
				clean.codePoints().forEach(cp -> search.charTyped(new CharInput(cp, 0)));
				buildRows();
				return true;
			}
		}
		if (dialog != Dialog.NONE) {
			int key = input.getKeycode();
			if (key == GLFW.GLFW_KEY_ESCAPE) {
				if (dialog != Dialog.WORKING) {
					dialog = Dialog.NONE;
				}
				return true;
			}
			if (dialog == Dialog.NAME) {
				if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
					startBuild();
					return true;
				}
				nameField.keyPressed(input);
			}
			// Nichts durchlassen: Tasten gehoeren dem Dialog, nicht dem
			// Suchfeld darunter.
			return true;
		}
		// Das Suchfeld zuerst. Escape leert es bzw. nimmt den Fokus - erst
		// ein weiteres Escape schliesst das Studio.
		String before = search.text();
		if (this.search.keyPressed(input)) {
			if (!before.equals(search.text())) {
				buildRows();
			}
			return true;
		}
		return super.keyPressed(input);
	}

	/** V mit Strg - ueber die Tastenbits ODER den Zustand der Strg-Tasten. */
	private boolean pasteKey(KeyInput input) {
		if (input.key() != GLFW.GLFW_KEY_V || this.client == null) {
			return false;
		}
		boolean ctrl = (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0
			|| InputUtil.isKeyPressed(this.client.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
			|| InputUtil.isKeyPressed(this.client.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL);
		return ctrl;
	}

	@Override
	public boolean charTyped(CharInput input) {
		if (dialog != Dialog.NONE) {
			if (dialog == Dialog.NAME) {
				nameField.charTyped(input);
			}
			return true;
		}
		if (this.search.charTyped(input)) {
			buildRows();
			return true;
		}
		return super.charTyped(input);
	}
}
