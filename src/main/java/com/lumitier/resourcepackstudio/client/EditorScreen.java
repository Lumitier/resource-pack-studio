package com.lumitier.resourcepackstudio.client;

import com.lumitier.lumilib.client.Draw;
import com.lumitier.lumilib.client.ScaledScreen;
import com.lumitier.lumilib.client.Surface;
import com.lumitier.lumilib.client.Theme;
import com.lumitier.lumilib.client.Ui;
import com.lumitier.resourcepackstudio.ResourcePackStudio;
import com.lumitier.resourcepackstudio.scan.PackScanner;
import com.lumitier.resourcepackstudio.scan.StudioItem;
import com.mojang.blaze3d.platform.NativeImage;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

/**
 * Pixel-Editor fuer Texturen.
 *
 * AUFBAU (wie in gaengigen Malprogrammen):
 *   links   Werkzeugleiste: Stift, Radierer, Linie, Rechteck, Ellipse,
 *           Fuellen, Farbe aufnehmen, Verschieben; darunter Pinselgroesse
 *           und "gefuellt" fuer Formen.
 *   Mitte   Zeichenflaeche mit Zoom (Mausrad, zum Mauszeiger hin),
 *           Verschieben (mittlere Maustaste oder Leertaste + Ziehen),
 *           Pixelraster ab 6-fachem Zoom, Spiegeln an der Mittelachse.
 *           Darunter die Bilder (Partikel-Animation, Bloecke mit mehreren
 *           Seiten, animierte Texturen) und eine Statuszeile.
 *   rechts  Farben: Feld fuer Saettigung/Helligkeit, Farbton, Deckkraft,
 *           Hex-Eingabe, Haupt- und Zweitfarbe (Links-/Rechtsklick), die
 *           Farben im Bild, zuletzt benutzte; darunter Aufloesung,
 *           "Unsichtbar machen" (Partikel ausschalten), Abbrechen/Speichern.
 *
 * TASTEN: B Stift, E Radierer, L Linie, R Rechteck, O Ellipse, G Fuellen,
 * I Farbe, M Verschieben, X Farben tauschen, [ und ] Pinselgroesse,
 * # Raster, Strg+Z/Strg+Y rueckgaengig/wiederholen, Strg+S speichern,
 * Shift bei Formen: Quadrat/Kreis/45 Grad, Shift beim Fuellen: alle
 * Pixel dieser Farbe, Alt+Klick: Farbe aufnehmen.
 *
 * WOHIN: ins Pack "My Drawings" im Ordner des Studios. Das Studio durchsucht
 * es wie jedes andere Pack - die Zeichnung ist danach eine Variante, die
 * sich waehlen und ins eigene Pack bauen laesst.
 */
public final class EditorScreen extends ScaledScreen {

	/** Name des Packs, in dem die Zeichnungen landen. */
	public static final String DRAWINGS = "My Drawings";

	private static final int[] SIZES = {16, 32, 64, 128, 256, 512};
	private static final float[] ZOOMS = {0.25F, 0.5F, 1, 2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64};

	private enum Tool {
		PEN(com.mojang.blaze3d.platform.InputConstants.KEY_B, "B"), ERASER(com.mojang.blaze3d.platform.InputConstants.KEY_E, "E"), LINE(com.mojang.blaze3d.platform.InputConstants.KEY_L, "L"),
		RECT(com.mojang.blaze3d.platform.InputConstants.KEY_R, "R"), ELLIPSE(com.mojang.blaze3d.platform.InputConstants.KEY_O, "O"), FILL(com.mojang.blaze3d.platform.InputConstants.KEY_G, "G"),
		PICK(com.mojang.blaze3d.platform.InputConstants.KEY_I, "I"), MOVE(com.mojang.blaze3d.platform.InputConstants.KEY_M, "M");

		final int key;
		final String keyName;

		Tool(int key, String keyName) {
			this.key = key;
			this.keyName = keyName;
		}

		boolean shape() {
			return this == LINE || this == RECT || this == ELLIPSE;
		}
	}

	// ------------------------------------------------------------------
	// Zustand
	// ------------------------------------------------------------------

	private final Screen parent;
	private final StudioItem item;
	private final String title;

	/** Die Bilder: je Teil eins, oder je Bild einer animierten Textur. */
	private final List<NativeImage> frames = new ArrayList<>();
	private final List<String> frameNames = new ArrayList<>();
	/** Animierte Textur (Bilder untereinander): beim Speichern wieder zusammensetzen. */
	private final boolean strip;
	/** Die .png.mcmeta der Quelle (Animation), oder null. */
	private final byte[] stripMeta;
	private int frame;

	/** Was auf dem Bildschirm zu sehen ist: eine Kopie des aktuellen Bilds. */
	private NativeImage view;
	private DynamicTexture viewTexture;
	private final Identifier viewId = Identifier.fromNamespaceAndPath(ResourcePackStudio.MOD_ID, "editor/canvas");
	private boolean viewDirty = true;

	private NativeImage sv;
	private DynamicTexture svTexture;
	private final Identifier svId = Identifier.fromNamespaceAndPath(ResourcePackStudio.MOD_ID, "editor/sv");
	private float svHue = -1.0F;

	private Tool tool = Tool.PEN;
	private int brush = 1;
	private boolean filledShapes;
	private boolean mirror;
	private boolean grid = true;

	private int primary = 0xFF000000;
	private int secondary = 0x00000000;
	private float hue, sat, val;
	private final Deque<Integer> recent = new ArrayDeque<>();
	private int[] imageColours = new int[0];
	private boolean coloursDirty = true;

	private record Snap(int frame, int w, int h, int[] px) {}

	private final Deque<List<Snap>> undo = new ArrayDeque<>();
	private final Deque<List<Snap>> redo = new ArrayDeque<>();
	private static final int UNDO_MAX = 60;

	// Ziehen
	private boolean painting;
	private int paintColour;
	private int startPx, startPy, lastPx = -1, lastPy = -1;
	private int[] dragBase;
	private boolean panning;
	private boolean spaceDown;
	private int dragSv = 0; // 1 Feld, 2 Farbton, 3 Deckkraft

	// Ansicht
	private float zoom = 8;
	private float panX, panY;
	private boolean fitted;

	// Hex-Eingabe
	private boolean hexFocus;
	private final StringBuilder hexText = new StringBuilder();

	private String message = "";
	private boolean messageWarn;

	// Lage aus dem letzten Bild
	private int vx, vy, vw, vh; // Zeichenbereich
	private int px, py, pw, ph; // ganzes Fenster
	private final List<int[]> hits = new ArrayList<>(); // {x, y, w, h, action}
	private String tooltip;
	private int tooltipX, tooltipY;

	private static final int SV = 128;
	/** Farbfeld-Eingabe: 0 keins, 1 R, 2 G, 3 B (HEX hat hexFocus). */
	private int rgbField;
	private final StringBuilder rgbText = new StringBuilder();
	/** Woher das Bild beim Oeffnen kam, und wo es liegt - fuer die Kopfzeile. */
	private String sourceName = "Minecraft";
	private String pathLabel = "";

	public EditorScreen(Screen parent, StudioItem item, PackScanner.Variant start, String name) {
		super(Component.translatable("resourcepackstudio.editor.title"));
		this.parent = parent;
		this.item = item;
		this.title = name;

		if (item.file() && (start == null || StudioIndex.isVanilla(start))) {
			// Lose Datei ohne Vanilla-Vorlage: mit dem Bild aus dem ersten Pack anfangen,
			// nicht mit einer leeren Flaeche.
			start = firstVariant(item);
		}
		this.sourceName = start == null || StudioIndex.isVanilla(start) ? "Minecraft" : start.pack().name();
		if (item.file()) {
			String p = item.filePath();
			this.pathLabel = p.contains("/") ? p.substring(0, p.lastIndexOf('/')) : p;
		} else if (!item.parts().isEmpty()) {
			String m = item.parts().get(0).modern();
			this.pathLabel = "assets/minecraft/textures/" + (m.contains("/") ? m.substring(0, m.lastIndexOf('/')) : m);
		}
		List<StudioItem.Part> parts = item.parts();
		boolean isStrip = false;
		byte[] meta = null;
		for (int i = 0; i < parts.size(); i++) {
			NativeImage img = loadPart(item, start, i);
			if (img == null) {
				img = blank(16, 16);
			}
			String label = parts.size() == 1 ? "" : partLabel(parts.get(i).modern(), i);
			int w = img.getWidth();
			int h = img.getHeight();
			if (parts.size() == 1 && h > w && h % w == 0) {
				// Animiert: Bilder untereinander. Einzeln bearbeiten, beim
				// Speichern wieder zusammensetzen - samt Animationsdatei.
				isStrip = true;
				meta = readSource(item, start, 0, ".mcmeta");
				for (int f = 0; f < h / w; f++) {
					NativeImage part = new NativeImage(w, w, true);
					for (int y = 0; y < w; y++) {
						for (int x = 0; x < w; x++) {
							part.setPixel(x, y, img.getPixel(x, f * w + y));
						}
					}
					frames.add(part);
					frameNames.add(Integer.toString(f + 1));
				}
				img.close();
			} else {
				frames.add(img);
				frameNames.add(label);
			}
		}
		this.strip = isStrip;
		this.stripMeta = meta;
		setPrimary(0xFF000000);

		this.sv = new NativeImage(SV, SV, true);
		this.svTexture = new DynamicTexture(() -> "Resource Pack Studio colour field", sv);
		Minecraft.getInstance().getTextureManager().register(svId, svTexture);
	}

	private static PackScanner.Variant firstVariant(StudioItem item) {
		PackScanner.Result r = StudioIndex.result();
		List<PackScanner.Variant> vs = r == null ? null : r.variants().get(item);
		return vs == null || vs.isEmpty() ? null : vs.get(0);
	}

	/** "particle/explosion_3" -> "4" (Partikel), "block/oak_log_top" -> "oak log top". */
	private String partLabel(String modern, int index) {
		if (item.particle()) {
			return Integer.toString(index + 1);
		}
		String n = modern.substring(modern.lastIndexOf('/') + 1).replace('_', ' ');
		return n.isEmpty() ? Integer.toString(index + 1) : n;
	}

	/**
	 * Was laesst sich bearbeiten? Alles, was aus Bildern besteht - Items,
	 * Bloecke (jede Seite einzeln), Partikel (jedes Bild der Animation),
	 * HUD, Texturen. Nicht: Sounds und Himmel (ganze Ordner).
	 */
	public static boolean editable(StudioItem item) {
		// Lose Dateien: nur Bilder (z. B. OptiFine-CIT, Texturen anderer Mods).
		// Modelle, Texte und Shader sind kein Fall fuer einen Pixel-Editor.
		if (item.file()) {
			return item.filePath().toLowerCase(java.util.Locale.ROOT).endsWith(".png");
		}
		return !item.sound() && !item.sky() && !item.parts().isEmpty();
	}

	private static NativeImage blank(int w, int h) {
		NativeImage img = new NativeImage(w, h, true);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				img.setPixel(x, y, 0);
			}
		}
		return img;
	}

	// ------------------------------------------------------------------
	// Laden und Speichern
	// ------------------------------------------------------------------

	private static NativeImage loadPart(StudioItem item, PackScanner.Variant v, int part) {
		byte[] data = readSource(item, v, part, "");
		if (data == null) {
			return null;
		}
		try {
			return NativeImage.read(data);
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not read the image for {}", item.id(), e);
			return null;
		}
	}

	/**
	 * Datei eines Teils aus dem gewaehlten Pack, sonst aus Vanilla. suffix ""
	 * fuer das Bild, ".mcmeta" fuer seine Animationsdatei.
	 */
	private static byte[] readSource(StudioItem item, PackScanner.Variant v, int part, String suffix) {
		if (StudioIndex.isVanilla(v)) {
			v = null;
		}
		try {
			if (v != null && part < v.entries().size() && v.entries().get(part) != null) {
				String entry = v.entries().get(part) + suffix;
				if (v.pack().zip()) {
					try (ZipFile zip = new ZipFile(v.pack().path().toFile())) {
						ZipEntry e = zip.getEntry(entry);
						if (e != null) {
							try (InputStream in = zip.getInputStream(e)) {
								return in.readAllBytes();
							}
						}
					}
				} else {
					Path p = v.pack().path().resolve(entry);
					if (Files.isRegularFile(p)) {
						return Files.readAllBytes(p);
					}
				}
				if (!suffix.isEmpty()) {
					return null;
				}
			}
			Identifier id = vanillaId(item, part, suffix);
			IoSupplier<InputStream> in = id == null ? null : Minecraft.getInstance().getVanillaPackResources().fullResources()
				.getResource(PackType.CLIENT_RESOURCES, id);
			if (in != null) {
				try (InputStream s = in.get()) {
					return s.readAllBytes();
				}
			}
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not load {} for {}", suffix, item.id(), e);
		}
		return null;
	}

	/** Wo das Spiel selbst das Bild hat - bei losen Dateien direkt aus dem Pfad. */
	private static Identifier vanillaId(StudioItem item, int part, String suffix) {
		if (item.file()) {
			// "assets/<namespace>/<pfad>" -> namespace:pfad
			String p = item.filePath();
			int slash = p.indexOf('/', 7);
			if (!p.startsWith("assets/") || slash < 0) {
				return null;
			}
			return Identifier.tryParse(p.substring(7, slash) + ":" + p.substring(slash + 1) + suffix);
		}
		return Identifier.withDefaultNamespace("textures/" + item.parts().get(part).modern() + ".png" + suffix);
	}

	/** Pfad der Zeichnung im Pack "My Drawings" (erster Teil). */
	public static Path drawingFile(StudioItem item) {
		return drawingFile(item, 0);
	}

	private static Path drawingFile(StudioItem item, int part) {
		if (item.file()) {
			// Lose Datei: genau derselbe Pfad wie im Quell-Pack, damit die
			// Mod (OptiFine-Ersatz, andere Mod) sie dort wiederfindet.
			return drawingsPack().resolve(item.filePath());
		}
		return drawingsPack().resolve("assets/minecraft/textures/" + item.parts().get(part).modern() + ".png");
	}

	public static Path drawingsPack() {
		return ResourcePackStudio.packsDir().resolve(DRAWINGS);
	}

	/** Das Pack "My Drawings" anlegen, falls es noch keins gibt. */
	public static Path ensureDrawingsPack() throws java.io.IOException {
		Path pack = drawingsPack();
		Files.createDirectories(pack);
		Path meta = pack.resolve("pack.mcmeta");
		if (!Files.isRegularFile(meta)) {
			Files.writeString(meta, "{\n  \"pack\": {\n    \"description\": \"Drawings made in Resource Pack Studio\",\n"
				+ "    \"min_format\": " + PackBuilder.PACK_FORMAT + ",\n    \"max_format\": " + PackBuilder.PACK_FORMAT
				+ "\n  }\n}\n", StandardCharsets.UTF_8);
		}
		return pack;
	}

	/**
	 * Eine PNG von der Festplatte als Bild fuer diesen Eintrag uebernehmen -
	 * landet wie eine Zeichnung in "My Drawings". @return Fehler-Schluessel
	 * oder null.
	 */
	public static String importPng(StudioItem item, Path file) {
		try {
			byte[] data = Files.readAllBytes(file);
			try (NativeImage img = NativeImage.read(data)) {
				if (img.getWidth() < 1 || img.getHeight() < 1) {
					return "resourcepackstudio.icon.not_png";
				}
			}
			Path pack = ensureDrawingsPack();
			Path target = drawingFile(item, 0);
			Files.createDirectories(target.getParent());
			Files.write(target, data);
			StudioIndex.selectAfterScan(item.id(), pack);
			StudioIndex.rescan();
			return null;
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not import {}", file, e);
			return "resourcepackstudio.icon.not_png";
		}
	}

	private void save() {
		try {
			Path pack = ensureDrawingsPack();
			if (strip) {
				int w = frames.get(0).getWidth();
				try (NativeImage joined = new NativeImage(w, w * frames.size(), true)) {
					for (int f = 0; f < frames.size(); f++) {
						NativeImage src = frames.get(f);
						for (int y = 0; y < w; y++) {
							for (int x = 0; x < w; x++) {
								joined.setPixel(x, f * w + y, src.getPixel(x, y));
							}
						}
					}
					Path file = drawingFile(item, 0);
					Files.createDirectories(file.getParent());
					joined.writeToFile(file);
					if (stripMeta != null) {
						Files.write(file.resolveSibling(file.getFileName() + ".mcmeta"), stripMeta);
					}
				}
			} else {
				for (int i = 0; i < frames.size(); i++) {
					Path file = drawingFile(item, i);
					Files.createDirectories(file.getParent());
					frames.get(i).writeToFile(file);
				}
			}
			StudioIndex.selectAfterScan(item.id(), pack);
			StudioIndex.rescan();
			Minecraft.getInstance().gui.setScreen(parent);
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.error("[Resource Pack Studio] Could not save the drawing.", e);
			message = Component.translatable("resourcepackstudio.editor.save_failed").getString();
			messageWarn = true;
		}
	}

	@Override
	public void removed() {
		var tm = Minecraft.getInstance().getTextureManager();
		tm.release(viewId);
		tm.release(svId);
		for (NativeImage img : frames) {
			img.close();
		}
		frames.clear();
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private NativeImage cur() {
		return frames.get(frame);
	}

	// ------------------------------------------------------------------
	// Farben
	// ------------------------------------------------------------------

	private void setPrimary(int argb) {
		this.primary = argb;
		float[] hsv = toHsv(argb);
		// Grau hat keinen Farbton - den alten behalten, sonst springt der Regler.
		if (hsv[1] > 0.0F && hsv[2] > 0.0F) {
			this.hue = hsv[0];
		}
		this.sat = hsv[1];
		this.val = hsv[2];
		if (!hexFocus) {
			hexText.setLength(0);
			hexText.append(hex(argb));
		}
	}

	private void fromHsv() {
		int a = primary >>> 24;
		this.primary = (a << 24) | (hsvToRgb(hue, sat, val) & 0xFFFFFF);
		if (!hexFocus) {
			hexText.setLength(0);
			hexText.append(hex(primary));
		}
	}

	private static String hex(int argb) {
		int a = argb >>> 24;
		return a == 255 ? String.format("%06X", argb & 0xFFFFFF) : String.format("%06X%02X", argb & 0xFFFFFF, a);
	}

	private static float[] toHsv(int argb) {
		float r = ((argb >> 16) & 255) / 255.0F;
		float g = ((argb >> 8) & 255) / 255.0F;
		float b = (argb & 255) / 255.0F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float d = max - min;
		float h = 0.0F;
		if (d > 0.0F) {
			if (max == r) {
				h = ((g - b) / d) % 6.0F;
			} else if (max == g) {
				h = (b - r) / d + 2.0F;
			} else {
				h = (r - g) / d + 4.0F;
			}
			h /= 6.0F;
			if (h < 0.0F) {
				h += 1.0F;
			}
		}
		return new float[] {h, max == 0.0F ? 0.0F : d / max, max};
	}

	private static int hsvToRgb(float h, float s, float v) {
		float hh = (h % 1.0F) * 6.0F;
		int i = (int) Math.floor(hh);
		float f = hh - i;
		float p = v * (1 - s);
		float q = v * (1 - s * f);
		float t = v * (1 - s * (1 - f));
		float r, g, b;
		switch (i) {
			case 0 -> { r = v; g = t; b = p; }
			case 1 -> { r = q; g = v; b = p; }
			case 2 -> { r = p; g = v; b = t; }
			case 3 -> { r = p; g = q; b = v; }
			case 4 -> { r = t; g = p; b = v; }
			default -> { r = v; g = p; b = q; }
		}
		return 0xFF000000 | (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
	}

	private void remember(int c) {
		if ((c >>> 24) == 0) {
			return;
		}
		recent.remove(c);
		recent.addFirst(c);
		while (recent.size() > 10) {
			recent.removeLast();
		}
	}

	/** Die Farben im aktuellen Bild, haeufigste zuerst, hoechstens 30. */
	private void collectColours() {
		NativeImage img = cur();
		java.util.HashMap<Integer, Integer> count = new java.util.HashMap<>();
		int step = Math.max(1, (img.getWidth() * img.getHeight()) / 65536);
		int i = 0;
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				if (i++ % step != 0) {
					continue;
				}
				int c = img.getPixel(x, y);
				if ((c >>> 24) != 0) {
					count.merge(c, 1, Integer::sum);
				}
			}
		}
		this.imageColours = count.entrySet().stream()
			.sorted((a, b) -> b.getValue() - a.getValue())
			.limit(30)
			.mapToInt(java.util.Map.Entry::getKey)
			.toArray();
		coloursDirty = false;
	}

	// ------------------------------------------------------------------
	// Zeichnen auf den Bildschirm
	// ------------------------------------------------------------------

	private void syncView() {
		NativeImage img = cur();
		var tm = Minecraft.getInstance().getTextureManager();
		if (view == null || view.getWidth() != img.getWidth() || view.getHeight() != img.getHeight()) {
			// Andere Groesse: neue Textur. destroyTexture schliesst auch das alte Bild.
			tm.release(viewId);
			view = new NativeImage(img.getWidth(), img.getHeight(), true);
			viewTexture = new DynamicTexture(() -> "Resource Pack Studio editor", view);
			tm.register(viewId, viewTexture);
		}
		view.copyFrom(img);
		viewTexture.upload();
		viewDirty = false;
	}

	private void syncSv() {
		if (svHue == hue) {
			return;
		}
		for (int y = 0; y < SV; y++) {
			for (int x = 0; x < SV; x++) {
				sv.setPixel(x, y, hsvToRgb(hue, x / (SV - 1.0F), 1.0F - y / (SV - 1.0F)));
			}
		}
		svTexture.upload();
		svHue = hue;
	}

	private void fit() {
		NativeImage img = cur();
		float best = ZOOMS[0];
		for (float z : ZOOMS) {
			if (img.getWidth() * z <= vw - 24 && img.getHeight() * z <= vh - 24) {
				best = z;
			}
		}
		zoom = best;
		panX = (vw - img.getWidth() * zoom) / 2.0F;
		panY = (vh - img.getHeight() * zoom) / 2.0F;
	}

	// ------------------------------------------------------------------
	// Aufbau wie das Studio: Kopfleiste, Werkzeuge links, Zeichenflaeche,
	// Farben rechts. Im Massstab der LumiLib-Seiten (1,35 bei 1080p).
	// ------------------------------------------------------------------

	@Override
	protected float densityFactor() {
		return 0.675F;
	}

	/** Gehoert zu einem Block in der Welt? Partikel und HUD nicht, auch wenn sie Blockbilder benutzen. */
	private static boolean blockTexture(StudioItem it) {
		return !it.particle() && !it.hud()
			&& it.parts().stream().anyMatch(p -> p.modern().startsWith("block/"));
	}

	@Override
	protected boolean integerScale() {
		return false;
	}

	private static final int TOP_H = 46;
	private static final int TOOLS_W = 56;
	private static final int RIGHT_W = 244;
	private static final int TOOL_SZ = 36;
	private static final int CTRL = 28;
	private static final int BTN_H = 28;
	private static final int GAP = 6;
	private static final int PAD = 16;

	private int bodyTop;
	private int toolX, toolY;
	private int rightX, rightW;
	/** Farbwaehler: Feld, Farbton, Deckkraft - Zeichnen und Ziehen aus einer Quelle. */
	private int svX, svY, svW, svH, hueX, hueY, hueW, alX, alY, alW;
	/** Hinweis am Werkzeug: Text und Taste, nach allem anderen gezeichnet. */
	private String tipKey;

	private static int stageBg() {
		return StudioScreen.pc(0xFF0E1014, 0xFFE9ECF1);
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
		this.px = (this.width - pw) / 2;
		this.py = (this.height - ph) / 2;
		this.bodyTop = py + TOP_H + 1;
		this.toolX = px + 1;
		this.toolY = bodyTop + 10;
		this.rightW = RIGHT_W;
		this.rightX = px + pw - 1 - rightW;
		this.vx = px + TOOLS_W + 1;
		this.vy = bodyTop;
		this.vw = rightX - 1 - vx;
		this.vh = py + ph - 1 - vy;
	}

	@Override
	protected void renderScaled(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
		hits.clear();
		tooltip = null;
		tipKey = null;
		if (viewDirty) {
			syncView();
		}
		if (coloursDirty) {
			collectColours();
		}
		syncSv();
		if (this.minecraft != null && this.minecraft.level != null) {
			try {
				ctx.blurBeforeThisStratum();
			} catch (IllegalStateException ignored) {
			}
		}
		ctx.fill(0, 0, this.width, this.height, Theme.SCRIM);
		layout();
		if (!fitted) {
			fit();
			fitted = true;
		}

		renderChrome(ctx);
		renderTop(ctx, mouseX, mouseY);
		renderTools(ctx, mouseX, mouseY);
		renderCanvas(ctx, mouseX, mouseY);
		renderStageBar(ctx, mouseX, mouseY);
		renderRight(ctx, mouseX, mouseY);
		drawTooltip(ctx);
	}

	private void renderChrome(GuiGraphicsExtractor ctx) {
		int r = 10;
		Surface.shadowPanel(ctx, px, py, pw, ph, Theme.SHADOW_SPREAD, Theme.SHADOW_OFFSET, Theme.SHADOW);
		StudioScreen.rr(ctx, px, py, pw, ph, r, StudioScreen.cBorder());
		StudioScreen.rr(ctx, px + 1, py + 1, pw - 2, ph - 2, r - 1, stageBg());
		// Kopfleiste
		StudioScreen.rr(ctx, px + 1, py + 1, pw - 2, TOP_H, r - 1, StudioScreen.cBar());
		StudioScreen.rr(ctx, px + 1, py + TOP_H - r, pw - 2, r, 0, StudioScreen.cBar());
		// Werkzeuge links, Farben rechts - unten mit den runden Ecken des Fensters
		int bh = py + ph - 1 - bodyTop;
		StudioScreen.rr(ctx, px + 1, bodyTop, TOOLS_W, bh, r - 1, StudioScreen.cBar());
		StudioScreen.rr(ctx, px + 1, bodyTop, TOOLS_W, bh - r, 0, StudioScreen.cBar());
		StudioScreen.rr(ctx, px + 1 + TOOLS_W - r, bodyTop, r, bh, 0, StudioScreen.cBar());
		StudioScreen.rr(ctx, rightX, bodyTop, rightW, bh, r - 1, StudioScreen.cBar());
		StudioScreen.rr(ctx, rightX, bodyTop, rightW, bh - r, 0, StudioScreen.cBar());
		StudioScreen.rr(ctx, rightX, bodyTop, r, bh, 0, StudioScreen.cBar());
		// Punkte im Hintergrund der Zeichenflaeche
		int dot = StudioScreen.pc(0xFF1B1F26, 0xFFD5DAE1);
		for (int y = vy + 11; y < vy + vh - 4; y += 22) {
			for (int x = vx + 11; x < vx + vw - 4; x += 22) {
				ctx.fill(x, y, x + 1, y + 1, dot);
			}
		}
		ctx.fill(px + 1, py + TOP_H, px + pw - 1, py + TOP_H + 1, StudioScreen.cLine());
		ctx.fill(px + TOOLS_W, bodyTop, px + TOOLS_W + 1, py + ph - 1, StudioScreen.cLine());
		ctx.fill(rightX - 1, bodyTop, rightX, py + ph - 1, StudioScreen.cLine());
	}

	/** Knopf nur mit Symbol. state: 0 normal, 1 an (Akzent), 2 aus (gesperrt). */
	private void iconButton(GuiGraphicsExtractor ctx, String icon, int x, int y, int s, int state, boolean bg, String tip,
	                        int mx, int my, int action) {
		boolean hov = state != 2 && Draw.inside(mx, my, x, y, s, s);
		if (state == 1) {
			StudioScreen.rr(ctx, x, y, s, s, 7, (StudioScreen.cAccent() & 0xFFFFFF) | (Theme.isDark() ? 0x40000000 : 0x26000000));
		} else if (hov || bg) {
			StudioScreen.rr(ctx, x, y, s, s, 7, hov ? StudioScreen.pc(0xFF262B34, 0xFFE6E9EE) : StudioScreen.cField());
		}
		int fg = state == 1 ? StudioScreen.pc(0xFF9DB0FF, StudioScreen.cAccent())
			: state == 2 ? StudioScreen.cFaint() : hov ? StudioScreen.cText() : StudioScreen.cMuted();
		int is = Math.round(s * 0.55F);
		StudioScreen.ic(ctx, icon, x + (s - is) / 2.0F, y + (s - is) / 2.0F, is, fg);
		if (state != 2) {
			hits.add(new int[] {x, y, s, s, action});
		}
		if (hov && tip != null) {
			tip(tip, x + s / 2, y + s + 6);
		}
	}

	private void renderTop(GuiGraphicsExtractor ctx, int mx, int my) {
		int mid = py + TOP_H / 2;
		int x = px + 10;
		iconButton(ctx, "chev_left", x, mid - 13, 26, 0, true, null, mx, my, 30);
		x += 26 + 12;

		// Name, darunter der Pfad, daneben die Groesse
		NativeImage img = cur();
		String size = img.getWidth() + " × " + img.getHeight();
		int chipW = Ui.widthSmall(this.font, size) + 14;
		int nameW = Math.min(Ui.widthBold(this.font, title), 260);
		int nameTop = mid - (Ui.BODY_H + 5 + Ui.SMALL_H) / 2;
		Ui.drawTop(ctx, this.font, Ui.bold(Ui.fitBold(this.font, title, nameW)), x, nameTop,
			Ui.TOP_BODY, StudioScreen.cText());
		Ui.drawTop(ctx, this.font, Ui.small(Ui.fitSmall(this.font, pathLabel, 300)), x,
			nameTop + Ui.BODY_H + 5, Ui.TOP_SMALL, StudioScreen.cMuted());
		int cx = x + nameW + 10;
		int chipH = Ui.SMALL_H + 8;
		int chipY = nameTop + (Ui.BODY_H - chipH) / 2;
		StudioScreen.rr(ctx, cx, chipY, chipW, chipH, 5, StudioScreen.cFieldLine());
		StudioScreen.rr(ctx, cx + 1, chipY + 1, chipW - 2, chipH - 2, 4, StudioScreen.cField());
		Ui.drawCenteredLine(ctx, this.font, Ui.small(size), cx + 7, chipY + chipH / 2, Ui.SMALL_H, Ui.SMALL_D,
			Ui.TOP_SMALL, StudioScreen.cBody());

		// Mitte: Rueckgaengig/Wiederholen | Raster/Spiegeln | Zoom
		String zt = Math.round(zoom * 100) + " %";
		int zoomW = CTRL * 2 + 52;
		int total = CTRL * 2 + 4 + 17 + CTRL * 2 + 4 + 17 + zoomW + 6 + CTRL;
		int gx = Math.max(cx + chipW + 20, px + (pw - total) / 2);
		int y = mid - CTRL / 2;
		iconButton(ctx, "undo2", gx, y, CTRL, undo.isEmpty() ? 2 : 0, false, key("undo") + "  (" + key("ctrl") + "+Z)", mx, my, 13);
		gx += CTRL + 4;
		iconButton(ctx, "redo2", gx, y, CTRL, redo.isEmpty() ? 2 : 0, false, key("redo") + "  (" + key("ctrl") + "+Y)", mx, my, 12);
		gx += CTRL + 8;
		ctx.fill(gx, mid - 10, gx + 1, mid + 10, StudioScreen.cLine());
		gx += 9;
		iconButton(ctx, "grid3", gx, y, CTRL, grid ? 1 : 0, false, key("grid") + "  (#)", mx, my, 11);
		gx += CTRL + 4;
		iconButton(ctx, "mirror", gx, y, CTRL, mirror ? 1 : 0, false, key("mirror"), mx, my, 10);
		gx += CTRL + 8;
		ctx.fill(gx, mid - 10, gx + 1, mid + 10, StudioScreen.cLine());
		gx += 9;
		StudioScreen.rr(ctx, gx, y, zoomW, CTRL, 7, StudioScreen.cFieldLine());
		StudioScreen.rr(ctx, gx + 1, y + 1, zoomW - 2, CTRL - 2, 6, StudioScreen.cField());
		iconButton(ctx, "minus", gx, y, CTRL, 0, false, null, mx, my, 40);
		int zw = Ui.widthSmall(this.font, zt);
		Ui.drawCenteredLine(ctx, this.font, Ui.small(zt), gx + CTRL + (52 - zw) / 2, mid, Ui.SMALL_H, Ui.SMALL_D,
			Ui.TOP_SMALL, StudioScreen.cText());
		iconButton(ctx, "plus", gx + CTRL + 52, y, CTRL, 0, false, null, mx, my, 41);
		gx += zoomW + 6;
		iconButton(ctx, "fit", gx, y, CTRL, 0, true, key("fit") + "  (0)", mx, my, 42);

		// Rechts: Abbrechen, Speichern
		int right = px + pw - 12;
		String save = Component.translatable("resourcepackstudio.editor.save").getString();
		int sw = Ui.widthBold(this.font, save) + 40;
		right -= sw;
		boolean hs = Draw.inside(mx, my, right, mid - 14, sw, 28);
		StudioScreen.rr(ctx, right, mid - 14, sw, 28, 7, hs ? StudioScreen.hoverOf(StudioScreen.cAccent()) : StudioScreen.cAccent());
		StudioScreen.ic(ctx, "check", right + 12, mid - 6, 12, 0xFFFFFFFF);
		Ui.drawCenteredLine(ctx, this.font, Ui.bold(save), right + 29, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, 0xFFFFFFFF);
		hits.add(new int[] {right, mid - 14, sw, 28, 31});
		String cancel = Component.translatable("resourcepackstudio.create.cancel").getString();
		int cw = Ui.width(this.font, cancel) + 28;
		right -= 8 + cw;
		ghost(ctx, right, mid - 14, cw, 28, null, cancel, mx, my, 30);
	}

	/** Knopf mit Rahmen, optional mit Symbol. */
	private void ghost(GuiGraphicsExtractor ctx, int x, int y, int w, int h, String icon, String label, int mx, int my, int action) {
		boolean hov = Draw.inside(mx, my, x, y, w, h);
		StudioScreen.rr(ctx, x, y, w, h, 7, StudioScreen.cFieldLine());
		StudioScreen.rr(ctx, x + 1, y + 1, w - 2, h - 2, 6, hov ? StudioScreen.pc(0xFF262B34, 0xFFE6E9EE) : StudioScreen.cField());
		int lw = Ui.width(this.font, label);
		int cwid = lw + (icon == null ? 0 : 20);
		int tx = x + (w - cwid) / 2;
		if (icon != null) {
			StudioScreen.ic(ctx, icon, tx, y + (h - 13) / 2.0F, 13, StudioScreen.cMuted());
			tx += 20;
		}
		Ui.drawCenteredLine(ctx, this.font, Ui.text(label), tx, y + h / 2, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY,
			StudioScreen.cText());
		hits.add(new int[] {x, y, w, h, action});
	}

	private static String key(String k) {
		return Component.translatable("resourcepackstudio.editor." + k).getString();
	}

	private static final String[] TOOL_ICONS = {"pencil", "eraser", "line", "rect", "ellipse", "fill", "pipette", "move"};

	private void renderTools(GuiGraphicsExtractor ctx, int mx, int my) {
		Tool[] tools = Tool.values();
		int x = toolX + (TOOLS_W - TOOL_SZ) / 2;
		int y = toolY;
		for (int i = 0; i < tools.length; i++) {
			boolean on = tool == tools[i];
			boolean hov = Draw.inside(mx, my, x, y, TOOL_SZ, TOOL_SZ);
			if (on) {
				StudioScreen.rr(ctx, x, y, TOOL_SZ, TOOL_SZ, 9, StudioScreen.cAccent());
			} else if (hov) {
				StudioScreen.rr(ctx, x, y, TOOL_SZ, TOOL_SZ, 9, StudioScreen.cHover());
			}
			StudioScreen.ic(ctx, TOOL_ICONS[i], x + 9, y + 9, 18, on ? 0xFFFFFFFF : hov ? StudioScreen.cText() : StudioScreen.cMuted());
			if (hov) {
				tip(Component.translatable("resourcepackstudio.editor.tool." + tools[i].name().toLowerCase(Locale.ROOT)).getString(),
					x + TOOL_SZ + 8, y + TOOL_SZ / 2);
				tipKey = tools[i].keyName;
			}
			hits.add(new int[] {x, y, TOOL_SZ, TOOL_SZ, 100 + i});
			y += TOOL_SZ + 4;
		}
		y += 6;
		ctx.fill(toolX + 13, y, toolX + TOOLS_W - 13, y + 1, StudioScreen.cLine());
		y += 11;
		// Pinselgroesse: Vorschau-Punkt, darunter die Zahl; Klick oben groesser, unten kleiner.
		int bx = x;
		iconButton(ctx, "plus", bx + 6, y, 24, 0, false, null, mx, my, 20);
		y += 26;
		StudioScreen.rr(ctx, bx, y, TOOL_SZ, TOOL_SZ, 9, StudioScreen.cField());
		int d = Math.max(2, Math.min(20, 2 + brush * 2));
		Draw.roundedRect(ctx, bx + (TOOL_SZ - d) / 2, y + (TOOL_SZ - d) / 2, d, d, Math.min(2, d / 3), StudioScreen.cText());
		if (Draw.inside(mx, my, bx, y, TOOL_SZ, TOOL_SZ)) {
			tip(key("brush"), bx + TOOL_SZ + 8, y + TOOL_SZ / 2);
			tipKey = "[ ]";
		}
		y += TOOL_SZ + 3;
		String size = brush + " px";
		int sw = Ui.widthSmall(this.font, size);
		Ui.drawTop(ctx, this.font, Ui.small(size), toolX + (TOOLS_W - sw) / 2, y, Ui.TOP_SMALL, StudioScreen.cMuted());
		y += Ui.SMALL_H + 6;
		iconButton(ctx, "minus", bx + 6, y, 24, 0, false, null, mx, my, 21);
		y += 32;
		if (tool == Tool.RECT || tool == Tool.ELLIPSE) {
			ctx.fill(toolX + 13, y - 4, toolX + TOOLS_W - 13, y - 3, StudioScreen.cLine());
			y += 6;
			boolean hov = Draw.inside(mx, my, bx, y, TOOL_SZ, TOOL_SZ);
			if (filledShapes) {
				StudioScreen.rr(ctx, bx, y, TOOL_SZ, TOOL_SZ, 9, (StudioScreen.cAccent() & 0xFFFFFF) | (Theme.isDark() ? 0x40000000 : 0x26000000));
			} else if (hov) {
				StudioScreen.rr(ctx, bx, y, TOOL_SZ, TOOL_SZ, 9, StudioScreen.cHover());
			}
			StudioScreen.ic(ctx, filledShapes ? "rect_fill" : (tool == Tool.RECT ? "rect" : "ellipse"), bx + 10, y + 10, 16,
				filledShapes ? StudioScreen.pc(0xFF9DB0FF, StudioScreen.cAccent()) : StudioScreen.cMuted());
			if (hov) {
				tip(key("filled"), bx + TOOL_SZ + 8, y + TOOL_SZ / 2);
			}
			hits.add(new int[] {bx, y, TOOL_SZ, TOOL_SZ, 22});
		}
	}

	private void renderCanvas(GuiGraphicsExtractor ctx, int mx, int my) {
		NativeImage img = cur();
		int iw = img.getWidth();
		int ih = img.getHeight();
		int ox = vx + Math.round(panX);
		int oy = vy + Math.round(panY);
		int dw = Math.round(iw * zoom);
		int dh = Math.round(ih * zoom);
		ctx.enableScissor(vx, vy, vx + vw, vy + vh);
		// Rand und Schatten des Bilds
		ctx.fill(ox - 1, oy - 1, ox + dw + 1, oy + dh + 1, StudioScreen.pc(0xFF2A2F38, 0xFFC8CDD5));
		// Karomuster fuer Durchsichtiges.
		int cell = 8;
		int x0 = Math.max(ox, vx);
		int y0 = Math.max(oy, vy);
		int x1 = Math.min(ox + dw, vx + vw);
		int y1 = Math.min(oy + dh, vy + vh);
		int ca = StudioScreen.pc(0xFF2A2D33, 0xFFF3F4F6);
		int cb = StudioScreen.pc(0xFF33373E, 0xFFE1E4E9);
		for (int cy = y0 - ((y0 - oy) % cell); cy < y1; cy += cell) {
			for (int cx = x0 - ((x0 - ox) % cell); cx < x1; cx += cell) {
				boolean light = (((cx - ox) / cell) + ((cy - oy) / cell)) % 2 == 0;
				ctx.fill(Math.max(cx, x0), Math.max(cy, y0), Math.min(cx + cell, x1), Math.min(cy + cell, y1), light ? ca : cb);
			}
		}
		ctx.blit(RenderPipelines.GUI_TEXTURED, viewId, ox, oy, 0.0F, 0.0F, dw, dh, iw, ih, iw, ih);

		// Raster ab 6-fachem Zoom.
		if (grid && zoom >= 6) {
			int line = Theme.isDark() ? 0x26FFFFFF : 0x22000000;
			for (int x = 0; x <= iw; x++) {
				int sx = ox + Math.round(x * zoom);
				if (sx >= vx && sx < vx + vw) {
					ctx.fill(sx, Math.max(oy, vy), sx + 1, Math.min(oy + dh, vy + vh), line);
				}
			}
			for (int y = 0; y <= ih; y++) {
				int sy = oy + Math.round(y * zoom);
				if (sy >= vy && sy < vy + vh) {
					ctx.fill(Math.max(ox, vx), sy, Math.min(ox + dw, vx + vw), sy + 1, line);
				}
			}
		}
		if (mirror) {
			int mxl = ox + Math.round(iw * zoom / 2.0F);
			ctx.fill(mxl, Math.max(oy, vy), mxl + 1, Math.min(oy + dh, vy + vh), 0xC0F0B040);
		}

		// Pinsel unter der Maus: weiss mit dunklem Rand, auf jedem Grund sichtbar.
		int[] p = pixelAt(mx, my);
		if (p != null && !panning && !spaceDown) {
			int n = (tool == Tool.PEN || tool == Tool.ERASER) ? brush : 1;
			int off = (n - 1) / 2;
			int hx = ox + Math.round((p[0] - off) * zoom);
			int hy = oy + Math.round((p[1] - off) * zoom);
			int hs = Math.max(1, Math.round(n * zoom));
			Draw.roundedOutline(ctx, hx - 1, hy - 1, hs + 2, hs + 2, 0, 0x99000000);
			Draw.roundedOutline(ctx, hx, hy, hs, hs, 0, 0xFFFFFFFF);
		}
		ctx.disableScissor();
	}

	/** Unten ueber der Zeichenflaeche: Position und Farbe links, Bilder/Teile Mitte, Quelle rechts. */
	private void renderStageBar(GuiGraphicsExtractor ctx, int mx, int my) {
		int h = 26;
		int y = vy + vh - 12 - h;
		int[] p = pixelAt(mx, my);
		// Links
		String warn = message.isEmpty() ? null : message;
		int lx = vx + 12;
		if (warn != null) {
			pill(ctx, lx, y, Ui.widthSmall(this.font, warn) + 20, h);
			Ui.drawCenteredLine(ctx, this.font, Ui.small(warn), lx + 10, y + h / 2, Ui.SMALL_H, Ui.SMALL_D,
				Ui.TOP_SMALL, messageWarn ? Theme.WARN : StudioScreen.cBody());
		} else if (p != null) {
			int c = cur().getPixel(p[0], p[1]);
			String xs = Integer.toString(p[0]);
			String ys = Integer.toString(p[1]);
			String hs = (c >>> 24) == 0 ? "-" : "#" + hex(c).substring(0, 6);
			int w = 20 + 10 + Ui.widthSmall(this.font, xs) + 14 + 10 + Ui.widthSmall(this.font, ys) + 14
				+ 16 + Ui.widthSmall(this.font, hs);
			pill(ctx, lx, y, w, h);
			int tx = lx + 10;
			tx = label(ctx, "x", tx, y + h / 2, StudioScreen.cFaint()) + 4;
			tx = label(ctx, xs, tx, y + h / 2, StudioScreen.cText()) + 12;
			tx = label(ctx, "y", tx, y + h / 2, StudioScreen.cFaint()) + 4;
			tx = label(ctx, ys, tx, y + h / 2, StudioScreen.cText()) + 12;
			swatch(ctx, tx, y + h / 2 - 5, 10, c);
			label(ctx, hs, tx + 16, y + h / 2, StudioScreen.cText());
		}
		// Rechts: woher das Bild stammt
		String src = Component.translatable("resourcepackstudio.editor.source", sourceName).getString();
		int sw = Ui.widthSmall(this.font, src) + 20;
		pill(ctx, vx + vw - 12 - sw, y, sw, h);
		label(ctx, src, vx + vw - 12 - sw + 10, y + h / 2, StudioScreen.cMuted());

		// Mitte: Bilder einer Animation oder Teile eines Eintrags
		if (frames.size() > 1) {
			String lab = Component.translatable(item.particle() || strip
				? "resourcepackstudio.editor.frames" : "resourcepackstudio.editor.parts").getString();
			int lw = Ui.widthSmall(this.font, lab);
			int[] bw = new int[frames.size()];
			int total = 10 + lw + 8;
			for (int i = 0; i < frames.size(); i++) {
				bw[i] = Math.max(22, Ui.widthSmall(this.font, frameNames.get(i)) + 14);
				total += bw[i] + 3;
			}
			total += 7;
			int maxW = vw - 2 * 200;
			int fx = vx + (vw - Math.min(total, Math.max(120, maxW))) / 2;
			pill(ctx, fx, y, Math.min(total, Math.max(120, maxW)), h);
			label(ctx, lab, fx + 10, y + h / 2, StudioScreen.cMuted());
			int bx = fx + 10 + lw + 8;
			for (int i = 0; i < frames.size(); i++) {
				if (bx + bw[i] > fx + Math.min(total, Math.max(120, maxW)) - 4) {
					break;
				}
				boolean on = i == frame;
				boolean hov = Draw.inside(mx, my, bx, y + 3, bw[i], h - 6);
				if (on || hov) {
					Draw.roundedRect(ctx, bx, y + 3, bw[i], h - 6, 5, on ? StudioScreen.cAccent() : StudioScreen.cHover());
				}
				String n = frameNames.get(i);
				int nw = Ui.widthSmall(this.font, n);
				Ui.drawCenteredLine(ctx, this.font, Ui.small(n), bx + (bw[i] - nw) / 2, y + h / 2, Ui.SMALL_H,
					Ui.SMALL_D, Ui.TOP_SMALL, on ? 0xFFFFFFFF : StudioScreen.cBody());
				hits.add(new int[] {bx, y + 3, bw[i], h - 6, 300 + i});
				bx += bw[i] + 3;
			}
		}
	}

	/** Kleine Leiste ueber der Zeichenflaeche. Normale Flaechen - die liegen sicher ueber dem Bild. */
	private void pill(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
		Draw.roundedRect(ctx, x, y, w, h, 8, StudioScreen.pc(0xFF242931, 0xFFDCE0E6));
		Draw.roundedRect(ctx, x + 1, y + 1, w - 2, h - 2, 7, StudioScreen.pc(0xF2161A20, 0xF2FFFFFF));
	}

	private int label(GuiGraphicsExtractor ctx, String s, int x, int midY, int argb) {
		Ui.drawCenteredLine(ctx, this.font, Ui.small(s), x, midY, Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, argb);
		return x + Ui.widthSmall(this.font, s);
	}

	private void renderRight(GuiGraphicsExtractor ctx, int mx, int my) {
		int x = rightX + PAD;
		int w = rightW - PAD * 2;
		int y = bodyTop + PAD;

		// Farbe
		y = heading(ctx, x, y, w, Component.translatable("resourcepackstudio.editor.colour").getString(),
			key("alpha") + " " + Math.round((primary >>> 24) / 2.55F) + " %");
		this.svX = x;
		this.svY = y;
		this.svW = w;
		this.svH = 128;
		ctx.blit(RenderPipelines.GUI_TEXTURED, svId, svX, svY, 0.0F, 0.0F, svW, svH, SV, SV, SV, SV);
		Draw.roundedOutline(ctx, svX, svY, svW, svH, 0, StudioScreen.pc(0x33FFFFFF, 0x22000000));
		hits.add(new int[] {svX, svY, svW, svH, 400});
		int kx = svX + Math.round(sat * (svW - 1));
		int ky = svY + Math.round((1.0F - val) * (svH - 1));
		knob(ctx, kx, ky, 7, primary | 0xFF000000);
		y += svH + 12;

		// Farbton
		this.hueX = x;
		this.hueY = y;
		this.hueW = w;
		for (int i = 0; i < w; i++) {
			int c = hsvToRgb(i / (float) w, 1.0F, 1.0F);
			int inset = i == 0 || i == w - 1 ? 2 : i == 1 || i == w - 2 ? 1 : 0;
			ctx.fill(x + i, y + inset, x + i + 1, y + 10 - inset, c);
		}
		knob(ctx, x + Math.round(hue * (w - 1)), y + 5, 7, hsvToRgb(hue, 1.0F, 1.0F));
		hits.add(new int[] {x, y - 4, w, 18, 401});
		y += 10 + 12;

		// Deckkraft
		this.alX = x;
		this.alY = y;
		this.alW = w;
		for (int cx = 0; cx < w; cx += 5) {
			for (int row = 0; row < 2; row++) {
				ctx.fill(x + cx, y + row * 5, Math.min(x + cx + 5, x + w), y + row * 5 + 5,
					((cx / 5) + row) % 2 == 0 ? StudioScreen.pc(0xFF4A4E56, 0xFFFFFFFF) : StudioScreen.pc(0xFF2A2D33, 0xFFD5D9DF));
			}
		}
		for (int i = 0; i < w; i++) {
			int a = Math.round(i * 255.0F / (w - 1));
			ctx.fill(x + i, y, x + i + 1, y + 10, (a << 24) | (primary & 0xFFFFFF));
		}
		knob(ctx, x + Math.round((primary >>> 24) / 255.0F * (w - 1)), y + 5, 7, primary | 0xFF000000);
		hits.add(new int[] {x, y - 4, w, 18, 402});
		y += 10 + 14;

		// Vorher/Nachher (Zweit- und Hauptfarbe), HEX, R, G, B
		int fh = 30;
		int sw = 40;
		// Haupt- und Zweitfarbe als zwei eigene, glatte Felder (vorn gross, hinten klein versetzt).
		swatch(ctx, x + 12, y + 10, sw - 12, fh - 10, secondary);
		swatch(ctx, x, y, sw - 12, fh - 10, primary);
		hits.add(new int[] {x, y, sw, fh, 403});
		if (Draw.inside(mx, my, x, y, sw, fh)) {
			tip(key("swap") + "  (X)", x + sw / 2, y + fh + 6);
		}
		int fx = x + sw + 6;
		int fwAll = w - sw - 6;
		int unit = (fwAll - 3 * 5) * 10 / 47;
		int hexW = fwAll - 3 * 5 - unit * 3;
		String[] labels = {"HEX", "R", "G", "B"};
		int[] rgb = {(primary >> 16) & 0xFF, (primary >> 8) & 0xFF, primary & 0xFF};
		for (int i = 0; i < 4; i++) {
			int fw = i == 0 ? hexW : unit;
			boolean focus = i == 0 ? hexFocus : rgbField == i;
			boolean hov = Draw.inside(mx, my, fx, y, fw, fh);
			StudioScreen.rr(ctx, fx, y, fw, fh, 7, focus ? StudioScreen.cAccent() : StudioScreen.cFieldLine());
			StudioScreen.rr(ctx, fx + 1, y + 1, fw - 2, fh - 2, 6, hov && !focus ? StudioScreen.pc(0xFF262B34, 0xFFE6E9EE) : StudioScreen.cField());
			String v;
			if (i == 0) {
				v = "#" + hexText;
			} else {
				v = focus ? rgbText.toString() : Integer.toString(rgb[i - 1]);
			}
			if (focus && (System.currentTimeMillis() / 500) % 2 == 0) {
				v += "_";
			}
			int vw2 = Ui.widthSmall(this.font, v);
			Ui.drawCenteredLine(ctx, this.font, Ui.small(Ui.fitSmall(this.font, v, fw - 6)),
				fx + Math.max(3, (fw - vw2) / 2), y + fh / 2, Ui.SMALL_H, Ui.SMALL_D, Ui.TOP_SMALL, StudioScreen.cText());
			int lw = Ui.widthSmall(this.font, labels[i]);
			Ui.drawTop(ctx, this.font, Ui.small(labels[i]), fx + (fw - lw) / 2, y + fh + 4, Ui.TOP_SMALL,
				StudioScreen.cFaint());
			hits.add(new int[] {fx, y, fw, fh, 404 + i});
			fx += fw + 5;
		}
		y += fh + 4 + Ui.SMALL_H + 14;
		ctx.fill(rightX + 1, y, rightX + rightW - 1, y + 1, StudioScreen.cLine());
		y += 14;

		// Farben im Bild, zuletzt benutzt
		y = palette(ctx, x, y, w, "resourcepackstudio.editor.in_image", imageColours, 500, mx, my, true);
		int[] rec = recent.stream().mapToInt(Integer::intValue).toArray();
		if (rec.length > 0) {
			y = palette(ctx, x, y + 4, w, "resourcepackstudio.editor.recent", rec, 600, mx, my, false);
		}

		// Unten: Aufloesung und Aktionen
		int bottom = py + ph - 1 - PAD;
		int by = bottom - BTN_H;
		int half = (w - GAP) / 2;
		// Bloecke lassen sich nicht mit einem Klick unsichtbar machen: Freie
		// Sicht durch Gras oder Blaetter waere ein Vorteil gegenueber anderen.
		boolean canHide = !blockTexture(item);
		int clearW = canHide ? half : w;
		ghost(ctx, x, by, clearW, BTN_H, "trash", key("clear"), mx, my, 32);
		if (Draw.inside(mx, my, x, by, clearW, BTN_H)) {
			tip(key("clear.tip"), x + clearW / 2, by - 30);
		}
		if (canHide) {
			ghost(ctx, x + half + GAP, by, half, BTN_H, "droplet_off", key("hide"), mx, my, 33);
		}
		if (canHide && Draw.inside(mx, my, x + half + GAP, by, half, BTN_H)) {
			tip(Component.translatable(item.particle()
				? "resourcepackstudio.editor.hide.particle" : "resourcepackstudio.editor.hide.tip").getString(),
				x + half + GAP + half / 2, by - 30);
		}
		NativeImage img = cur();
		boolean square = !strip && frames.stream().allMatch(f -> f.getWidth() == f.getHeight());
		if (square) {
			int sh = 34;
			int sy = by - 10 - sh;
			StudioScreen.rr(ctx, x, sy, w, sh, 9, StudioScreen.cFieldLine());
			StudioScreen.rr(ctx, x + 1, sy + 1, w - 2, sh - 2, 8, StudioScreen.cField());
			int cw = (w - 6) / SIZES.length;
			for (int i = 0; i < SIZES.length; i++) {
				int cx = x + 3 + i * cw;
				boolean on = img.getWidth() == SIZES[i];
				boolean hov = Draw.inside(mx, my, cx, sy + 3, cw, sh - 6);
				if (on) {
					StudioScreen.rr(ctx, cx, sy + 3, cw, sh - 6, 6, StudioScreen.cAccent());
				} else if (hov) {
					StudioScreen.rr(ctx, cx, sy + 3, cw, sh - 6, 6, StudioScreen.pc(0xFF262B34, 0xFFE6E9EE));
				}
				String s = Integer.toString(SIZES[i]);
				Component t = on ? Ui.bold(s) : Ui.small(s);
				int tw = on ? Ui.widthBold(this.font, s) : Ui.widthSmall(this.font, s);
				if (on) {
					Ui.drawCenteredLine(ctx, this.font, t, cx + (cw - tw) / 2, sy + sh / 2, Ui.BODY_H, Ui.BODY_D,
						Ui.TOP_BODY, 0xFFFFFFFF);
				} else {
					Ui.drawCenteredLine(ctx, this.font, t, cx + (cw - tw) / 2, sy + sh / 2, Ui.SMALL_H, Ui.SMALL_D,
						Ui.TOP_SMALL, StudioScreen.cBody());
				}
				hits.add(new int[] {cx, sy + 3, cw, sh - 6, 700 + i});
			}
			heading(ctx, x, sy - Ui.BODY_H - 8, w, key("resolution"), key("resolution.sub"));
		}
	}

	/** Ueberschrift links, Zusatz rechts. Gibt die Oberkante des Inhalts darunter zurueck. */
	private int heading(GuiGraphicsExtractor ctx, int x, int y, int w, String left, String right) {
		Ui.drawTop(ctx, this.font, Ui.bold(left), x, y, Ui.TOP_BODY, StudioScreen.cText());
		if (right != null && !right.isEmpty()) {
			int rw = Ui.widthSmall(this.font, right);
			Ui.drawTop(ctx, this.font, Ui.small(right), x + w - rw, y + Ui.BODY_H - Ui.SMALL_H, Ui.TOP_SMALL,
				StudioScreen.cMuted());
		}
		return y + Ui.BODY_H + 10;
	}

	/** Runder Griff auf Farbfeld und Reglern: weisser Ring, innen die Farbe. Normale Flaechen, liegen ueber dem Verlauf. */
	/** Runder Griff als glatte Flaechen (vorher Pixel-Kreise mit Treppen). */
	private static void knob(GuiGraphicsExtractor ctx, int cx, int cy, int r, int fill) {
		StudioScreen.rr(ctx, cx - r - 1, cy - r, 2 * r + 2, 2 * r + 2, r + 1, 0x55000000);
		StudioScreen.rr(ctx, cx - r, cy - r, 2 * r, 2 * r, r, 0xFFFFFFFF);
		StudioScreen.rr(ctx, cx - r + 2, cy - r + 2, 2 * r - 4, 2 * r - 4, r - 2, 0xFF000000 | fill);
	}

	private int palette(GuiGraphicsExtractor ctx, int x, int y, int w, String key, int[] colours, int action, int mx, int my,
	                    boolean count) {
		y = heading(ctx, x, y, w, Component.translatable(key).getString(),
			count ? Component.translatable("resourcepackstudio.editor.colours", colours.length).getString() : null);
		int gap = 5;
		int per = 10;
		int cell = (w - gap * (per - 1)) / per;
		int rows = Math.min(3, (colours.length + per - 1) / per);
		for (int i = 0; i < Math.min(colours.length, rows * per); i++) {
			int cx = x + (i % per) * (cell + gap);
			int cy = y + (i / per) * (cell + gap);
			boolean sel = colours[i] == primary;
			if (sel) {
				StudioScreen.rr(ctx, cx - 3, cy - 3, cell + 6, cell + 6, 7, StudioScreen.cAccent());
				StudioScreen.rr(ctx, cx - 2, cy - 2, cell + 4, cell + 4, 6, StudioScreen.cBar());
			}
			swatch(ctx, cx, cy, cell, cell, colours[i]);
			hits.add(new int[] {cx, cy, cell, cell, action + i});
			if (Draw.inside(mx, my, cx, cy, cell, cell)) {
				tip("#" + hex(colours[i]), cx + cell / 2, cy + cell + 6);
			}
		}
		if (colours.length == 0) {
			return y;
		}
		return y + rows * (cell + gap) - gap + 14;
	}

	/** Farbfeld mit Karomuster darunter, damit man Durchsichtiges sieht. */
	private void swatch(GuiGraphicsExtractor ctx, int x, int y, int s, int argb) {
		swatch(ctx, x, y, s, s, argb);
	}

	/**
	 * Farbfeld mit glatten Ecken und feiner Linie - wie im LumiLib-Farbwaehler.
	 * Durchsichtige Farben: links die Farbe voll, rechts die echte Deckkraft
	 * ueber einem feinen, hellen Karo. Vorher: grobes 2x2-Karo unter dem
	 * ganzen Feld und eckige Kanten.
	 */
	private void swatch(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int argb) {
		if (w <= 0 || h <= 0) {
			return;
		}
		int r = Math.max(2, Math.min(5, Math.min(w, h) / 3));
		StudioScreen.rr(ctx, x - 1, y - 1, w + 2, h + 2, r + 1, StudioScreen.pc(0x2EFFFFFF, 0x26000000));
		if ((argb >>> 24) == 0xFF) {
			StudioScreen.rr(ctx, x, y, w, h, r, argb);
			return;
		}
		StudioScreen.rr(ctx, x, y, w, h, r, 0xFFFFFFFF);
		int half = w / 2;
		int in = r / 2 + 1;
		for (int row = 0; row * 3 < h - 2 * in; row++) {
			for (int col = 0; half + col * 3 < w - in; col++) {
				if ((row + col) % 2 == 1) {
					int cx = x + half + col * 3;
					int cy = y + in + row * 3;
					StudioScreen.rr(ctx, cx, cy, Math.min(3, x + w - in - cx), Math.min(3, y + h - in - cy), 0,
						0xFFD9D9D9);
				}
			}
		}
		StudioScreen.rr(ctx, x, y, w, h, r, argb);
		int solid = 0xFF000000 | argb;
		StudioScreen.rr(ctx, x, y, half, h, r, solid);
		StudioScreen.rr(ctx, x + half - r, y, r, h, 0, solid);
	}

	private void tip(String text, int x, int y) {
		this.tipKey = null;
		this.tooltip = text;
		this.tooltipX = x;
		this.tooltipY = y;
	}

	/**
	 * Hinweis: am Werkzeug rechts daneben (mit Taste), sonst zentriert unter dem
	 * Knopf. Glas wie im LumiLib-Menue - liegt sicher ueber Bild und Schrift.
	 */
	private void drawTooltip(GuiGraphicsExtractor ctx) {
		if (tooltip == null) {
			return;
		}
		int kw = tipKey == null ? 0 : Ui.widthSmall(this.font, tipKey) + 12 + 8;
		int tw = Ui.widthSmall(this.font, tooltip) + 20 + kw;
		int th = 26;
		boolean side = tooltipX < px + TOOLS_W + 20;
		int bx = side ? tooltipX : tooltipX - tw / 2;
		int by = side ? tooltipY - th / 2 : tooltipY;
		bx = Math.max(4, Math.min(bx, this.width - tw - 4));
		by = Math.max(4, Math.min(by, this.height - th - 4));
		if (!Surface.glassPanel(ctx, bx, by, tw, th, Theme.PANEL | 0xFF000000)) {
			Surface.panel(ctx, bx, by, tw, th, Theme.PANEL | 0xFF000000);
		}
		Surface.rimPanel(ctx, bx, by, tw, th, Theme.RIM);
		Ui.drawCenteredLine(ctx, this.font, Ui.small(tooltip), bx + 10, by + th / 2, Ui.SMALL_H, Ui.SMALL_D,
			Ui.TOP_SMALL, StudioScreen.cText());
		if (tipKey != null) {
			int kx = bx + tw - kw + 4;
			Draw.roundedRect(ctx, kx, by + 6, kw - 12, th - 12, 4, StudioScreen.pc(0xFF1A1E24, 0xFFEEF0F4));
			Ui.drawCenteredLine(ctx, this.font, Ui.small(tipKey), kx + 6, by + th / 2, Ui.SMALL_H, Ui.SMALL_D,
				Ui.TOP_SMALL, StudioScreen.cMuted());
		}
	}

	/** Bildpunkt unter der Maus, oder null ausserhalb des Bilds. */
	private int[] pixelAt(double mx, double my) {
		if (mx < vx || my < vy || mx >= vx + vw || my >= vy + vh) {
			return null;
		}
		int x = (int) Math.floor((mx - vx - Math.round(panX)) / zoom);
		int y = (int) Math.floor((my - vy - Math.round(panY)) / zoom);
		NativeImage img = cur();
		if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) {
			return null;
		}
		return new int[] {x, y};
	}

	/** Wie pixelAt, aber auch ausserhalb - fuer Formen, die ueber den Rand gezogen werden. */
	private int[] pixelAtLoose(double mx, double my) {
		NativeImage img = cur();
		int x = (int) Math.floor((mx - vx - Math.round(panX)) / zoom);
		int y = (int) Math.floor((my - vy - Math.round(panY)) / zoom);
		return new int[] {Math.max(0, Math.min(img.getWidth() - 1, x)), Math.max(0, Math.min(img.getHeight() - 1, y))};
	}

	// ------------------------------------------------------------------
	// Eingabe
	// ------------------------------------------------------------------

	private static boolean down(int key) {
		long win = Minecraft.getInstance().getWindow().handle();
		return com.mojang.blaze3d.platform.InputConstants.isKeyDown(key);
	}

	private static boolean shift() {
		return down(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT) || down(com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT);
	}

	private static boolean alt() {
		return down(com.mojang.blaze3d.platform.InputConstants.KEY_LALT) || down(com.mojang.blaze3d.platform.InputConstants.KEY_RALT);
	}

	@Override
	protected boolean scaledMouseClicked(MouseButtonEvent click, boolean doubled) {
		double mx = click.x();
		double my = click.y();
		int button = click.button();
		hexFocus = false;
		commitRgb();

		// Verschieben der Ansicht: mittlere Taste oder Leertaste.
		if (Draw.inside(mx, my, vx, vy, vw, vh)
				&& (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE || (spaceDown && button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT))) {
			panning = true;
			return true;
		}

		for (int i = hits.size() - 1; i >= 0; i--) {
			int[] h = hits.get(i);
			if (Draw.inside(mx, my, h[0], h[1], h[2], h[3])) {
				action(h[4], mx, my, button);
				return true;
			}
		}

		int[] p = pixelAt(mx, my);
		if (p == null || (button != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && button != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT)) {
			return super.scaledMouseClicked(click, doubled);
		}
		boolean right = button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
		NativeImage img = cur();
		if (tool == Tool.PICK || alt()) {
			int c = img.getPixel(p[0], p[1]);
			if (right) {
				secondary = c;
			} else {
				setPrimary(c);
			}
			return true;
		}
		paintColour = tool == Tool.ERASER ? 0 : right ? secondary : primary;
		pushUndo(List.of(frame));
		if (tool == Tool.FILL) {
			int from = img.getPixel(p[0], p[1]);
			if (shift()) {
				replaceAll(from, paintColour);
			} else {
				floodFill(p[0], p[1], from, paintColour);
				if (mirror) {
					floodFill(img.getWidth() - 1 - p[0], p[1], img.getPixel(img.getWidth() - 1 - p[0], p[1]), paintColour);
				}
			}
			changed();
			remember(paintColour);
			return true;
		}
		painting = true;
		startPx = p[0];
		startPy = p[1];
		lastPx = lastPy = -1;
		if (tool.shape() || tool == Tool.MOVE) {
			dragBase = pixels(img);
		}
		if (tool == Tool.PEN || tool == Tool.ERASER) {
			strokeTo(p[0], p[1]);
		} else if (tool.shape()) {
			drawShape(p[0], p[1]);
		}
		remember(paintColour);
		return true;
	}

	private void action(int a, double mx, double my, int button) {
		if (a >= 100 && a < 100 + Tool.values().length) {
			tool = Tool.values()[a - 100];
		} else if (a >= 300 && a < 300 + frames.size()) {
			frame = a - 300;
			viewDirty = true;
			coloursDirty = true;
		} else if (a == 400 || a == 401 || a == 402) {
			dragSv = a - 399;
			pickColour(mx, my);
		} else if (a == 403) {
			swapColours();
		} else if (a == 404) {
			hexFocus = true;
		} else if (a >= 405 && a <= 407) {
			rgbField = a - 404;
			rgbText.setLength(0);
		} else if (a >= 500 && a < 600) {
			pickPalette(imageColours, a - 500, button);
		} else if (a >= 600 && a < 700) {
			pickPalette(recent.stream().mapToInt(Integer::intValue).toArray(), a - 600, button);
		} else if (a >= 700 && a < 700 + SIZES.length) {
			resize(SIZES[a - 700]);
		} else {
			switch (a) {
				case 10 -> mirror = !mirror;
				case 11 -> grid = !grid;
				case 12 -> redo();
				case 13 -> undo();
				case 20 -> brush = Math.min(16, brush + 1);
				case 21 -> brush = Math.max(1, brush - 1);
				case 22 -> filledShapes = !filledShapes;
				case 40 -> zoomStep(-1);
				case 41 -> zoomStep(1);
				case 42 -> fit();
				case 30 -> onClose();
				case 31 -> save();
				case 32 -> {
					pushUndo(List.of(frame));
					clear(cur());
					changed();
				}
				case 33 -> {
					// Unsichtbar machen: alle Bilder durchsichtig. Bei einem
					// Partikel heisst das: im Spiel ausgeschaltet.
					List<Integer> all = new ArrayList<>();
					for (int i = 0; i < frames.size(); i++) {
						all.add(i);
					}
					pushUndo(all);
					for (NativeImage f : frames) {
						clear(f);
					}
					changed();
					message = Component.translatable("resourcepackstudio.editor.hidden").getString();
					messageWarn = false;
				}
				default -> {
				}
			}
		}
	}

	/** Zoom um die Mitte der Zeichenflaeche. */
	private void zoomStep(int dir) {
		int i = 0;
		while (i < ZOOMS.length - 1 && ZOOMS[i] < zoom) {
			i++;
		}
		int next = dir > 0 ? Math.min(ZOOMS.length - 1, ZOOMS[i] > zoom ? i : i + 1) : Math.max(0, i - 1);
		float ix = (vw / 2.0F - panX) / zoom;
		float iy = (vh / 2.0F - panY) / zoom;
		zoom = ZOOMS[next];
		panX = vw / 2.0F - ix * zoom;
		panY = vh / 2.0F - iy * zoom;
	}

	/** R, G oder B aus dem Eingabefeld uebernehmen und das Feld verlassen. */
	private void commitRgb() {
		if (rgbField == 0) {
			return;
		}
		applyRgb();
		rgbField = 0;
		rgbText.setLength(0);
	}

	private void applyRgb() {
		if (rgbField == 0 || rgbText.length() == 0) {
			return;
		}
		int v = Math.min(255, Integer.parseInt(rgbText.toString()));
		int shift = 16 - (rgbField - 1) * 8;
		setPrimary((primary & ~(0xFF << shift)) | (v << shift));
	}

	private void pickPalette(int[] colours, int i, int button) {
		if (i < 0 || i >= colours.length) {
			return;
		}
		if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
			secondary = colours[i];
		} else {
			setPrimary(colours[i]);
		}
		if (tool == Tool.ERASER || tool == Tool.PICK || tool == Tool.MOVE) {
			tool = Tool.PEN;
		}
	}

	private void swapColours() {
		int s = secondary;
		secondary = primary;
		setPrimary(s);
	}

	/** Farbfeld, Farbton oder Deckkraft unter der Maus uebernehmen. */
	private void pickColour(double mx, double my) {
		if (dragSv == 1) {
			sat = clamp01((float) (mx - svX) / (svW - 1));
			val = 1.0F - clamp01((float) (my - svY) / (svH - 1));
			fromHsv();
		} else if (dragSv == 2) {
			hue = Math.min(0.999F, clamp01((float) (mx - hueX) / (hueW - 1)));
			fromHsv();
		} else if (dragSv == 3) {
			int a = Math.round(clamp01((float) (mx - alX) / (alW - 1)) * 255);
			primary = (a << 24) | (primary & 0xFFFFFF);
			if (!hexFocus) {
				hexText.setLength(0);
				hexText.append(hex(primary));
			}
		}
		if (tool == Tool.ERASER || tool == Tool.PICK || tool == Tool.MOVE) {
			tool = Tool.PEN;
		}
	}

	private static float clamp01(float f) {
		return Math.max(0.0F, Math.min(1.0F, f));
	}

	@Override
	protected boolean scaledMouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (panning) {
			panX += (float) dx;
			panY += (float) dy;
			return true;
		}
		if (dragSv != 0) {
			pickColour(click.x(), click.y());
			return true;
		}
		if (painting) {
			int[] p = pixelAtLoose(click.x(), click.y());
			if (tool == Tool.PEN || tool == Tool.ERASER) {
				int[] q = pixelAt(click.x(), click.y());
				if (q != null) {
					strokeTo(q[0], q[1]);
				}
			} else if (tool.shape()) {
				drawShape(p[0], p[1]);
			} else if (tool == Tool.MOVE) {
				moveBy(p[0] - startPx, p[1] - startPy);
			}
			return true;
		}
		return super.scaledMouseDragged(click, dx, dy);
	}

	@Override
	protected boolean scaledMouseReleased(MouseButtonEvent click) {
		painting = false;
		panning = false;
		dragSv = 0;
		dragBase = null;
		lastPx = lastPy = -1;
		return super.scaledMouseReleased(click);
	}

	@Override
	protected boolean scaledMouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (!Draw.inside(mouseX, mouseY, vx, vy, vw, vh) || vertical == 0) {
			return super.scaledMouseScrolled(mouseX, mouseY, horizontal, vertical);
		}
		int i = 0;
		while (i < ZOOMS.length - 1 && ZOOMS[i] < zoom) {
			i++;
		}
		int next = vertical > 0 ? Math.min(ZOOMS.length - 1, i + 1) : Math.max(0, i - 1);
		if (vertical < 0 && ZOOMS[i] > zoom) {
			next = Math.max(0, i - 1);
		}
		float nz = ZOOMS[next];
		// Der Punkt unter der Maus bleibt stehen.
		float ix = (float) (mouseX - vx - panX) / zoom;
		float iy = (float) (mouseY - vy - panY) / zoom;
		zoom = nz;
		panX = (float) (mouseX - vx) - ix * zoom;
		panY = (float) (mouseY - vy) - iy * zoom;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		int key = input.key();
		boolean ctrl = input.hasControlDown();
		boolean sh = input.hasShiftDown();
		if (key == com.mojang.blaze3d.platform.InputConstants.KEY_TAB && (hexFocus || rgbField != 0)) {
			// Tab: HEX -> R -> G -> B -> HEX
			int at = hexFocus ? 0 : rgbField;
			if (hexFocus) {
				applyHex();
				hexFocus = false;
			} else {
				commitRgb();
			}
			int next = (at + (sh ? 3 : 1)) % 4;
			if (next == 0) {
				hexFocus = true;
			} else {
				rgbField = next;
				rgbText.setLength(0);
			}
			return true;
		}
		if (rgbField != 0) {
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) {
				if (rgbText.length() > 0) {
					rgbText.setLength(rgbText.length() - 1);
				}
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
				commitRgb();
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
				rgbField = 0;
				rgbText.setLength(0);
				return true;
			}
			return true;
		}
		if (hexFocus) {
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) {
				if (hexText.length() > 0) {
					hexText.setLength(hexText.length() - 1);
				}
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
				applyHex();
				hexFocus = false;
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
				hexFocus = false;
				hexText.setLength(0);
				hexText.append(hex(primary));
				return true;
			}
			if (input.isPaste()) {
				String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
				if (clip != null) {
					hexText.setLength(0);
					for (char c : clip.replace("#", "").trim().toCharArray()) {
						if (Character.digit(c, 16) >= 0 && hexText.length() < 8) {
							hexText.append(Character.toUpperCase(c));
						}
					}
					applyHex();
				}
				return true;
			}
		}
		if (ctrl && key == com.mojang.blaze3d.platform.InputConstants.KEY_Z) {
			if (sh) {
				redo();
			} else {
				undo();
			}
			return true;
		}
		if (ctrl && key == com.mojang.blaze3d.platform.InputConstants.KEY_Y) {
			redo();
			return true;
		}
		if (ctrl && key == com.mojang.blaze3d.platform.InputConstants.KEY_S) {
			save();
			return true;
		}
		if (!ctrl && !hexFocus) {
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_SPACE) {
				spaceDown = true;
				return true;
			}
			for (Tool t : Tool.values()) {
				if (t.key == key) {
					tool = t;
					return true;
				}
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_X) {
				swapColours();
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_LBRACKET) {
				brush = Math.max(1, brush - 1);
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RBRACKET) {
				brush = Math.min(16, brush + 1);
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_0 || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD0) {
				fit();
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_EQUALS || key == com.mojang.blaze3d.platform.InputConstants.KEY_ADD) {
				zoomStep(1);
				return true;
			}
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_MINUS || key == 333 /* Ziffernblock Minus */) {
				zoomStep(-1);
				return true;
			}
			if (frames.size() > 1 && (key == com.mojang.blaze3d.platform.InputConstants.KEY_LEFT || key == com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT)) {
				frame = (frame + (key == com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT ? 1 : frames.size() - 1)) % frames.size();
				viewDirty = true;
				coloursDirty = true;
				return true;
			}
		}
		return super.keyPressed(input);
	}

	@Override
	public boolean keyReleased(KeyEvent input) {
		if (input.key() == com.mojang.blaze3d.platform.InputConstants.KEY_SPACE) {
			spaceDown = false;
		}
		return super.keyReleased(input);
	}

	@Override
	public boolean charTyped(CharacterEvent input) {
		if (rgbField != 0) {
			String t = input.codepointAsString();
			if (t != null) {
				for (char c : t.toCharArray()) {
					if (Character.isDigit(c) && rgbText.length() < 3) {
						rgbText.append(c);
					}
				}
				applyRgb();
			}
			return true;
		}
		if (!hexFocus) {
			// "#" schaltet das Raster um.
			String s = input.codepointAsString();
			if ("#".equals(s)) {
				grid = !grid;
				return true;
			}
			return super.charTyped(input);
		}
		String s = input.codepointAsString();
		if (s != null) {
			for (char c : s.toCharArray()) {
				if (Character.digit(c, 16) >= 0 && hexText.length() < 8) {
					hexText.append(Character.toUpperCase(c));
				}
			}
			if (hexText.length() == 6 || hexText.length() == 8) {
				applyHex();
			}
		}
		return true;
	}

	private void applyHex() {
		String h = hexText.toString();
		try {
			if (h.length() == 6) {
				int rgb = Integer.parseInt(h, 16);
				boolean keep = hexFocus;
				hexFocus = true;
				setPrimary((primary & 0xFF000000) | rgb);
				hexFocus = keep;
			} else if (h.length() == 8) {
				long v = Long.parseLong(h, 16);
				int rgb = (int) (v >>> 8) & 0xFFFFFF;
				int a = (int) (v & 0xFF);
				boolean keep = hexFocus;
				hexFocus = true;
				setPrimary((a << 24) | rgb);
				hexFocus = keep;
			}
		} catch (NumberFormatException ignored) {
		}
	}

	// ------------------------------------------------------------------
	// Werkzeuge
	// ------------------------------------------------------------------

	private void changed() {
		viewDirty = true;
		coloursDirty = true;
		redo.clear();
		message = "";
	}

	private void plot(int x, int y, int c) {
		NativeImage img = cur();
		int n = (tool == Tool.PEN || tool == Tool.ERASER) ? brush : 1;
		int off = (n - 1) / 2;
		for (int dy = 0; dy < n; dy++) {
			for (int dx = 0; dx < n; dx++) {
				set(img, x - off + dx, y - off + dy, c);
				if (mirror) {
					set(img, img.getWidth() - 1 - (x - off + dx), y - off + dy, c);
				}
			}
		}
	}

	private static void set(NativeImage img, int x, int y, int c) {
		if (x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight()) {
			img.setPixel(x, y, c);
		}
	}

	/** Linie vom letzten Punkt - so entstehen beim schnellen Ziehen keine Luecken. */
	private void strokeTo(int x, int y) {
		if (lastPx < 0) {
			plot(x, y, paintColour);
		} else {
			line(lastPx, lastPy, x, y, paintColour);
		}
		lastPx = x;
		lastPy = y;
		changed();
	}

	private void line(int x0, int y0, int x1, int y1, int c) {
		int dx = Math.abs(x1 - x0);
		int dy = -Math.abs(y1 - y0);
		int sx = x0 < x1 ? 1 : -1;
		int sy = y0 < y1 ? 1 : -1;
		int err = dx + dy;
		while (true) {
			plot(x0, y0, c);
			if (x0 == x1 && y0 == y1) {
				break;
			}
			int e2 = 2 * err;
			if (e2 >= dy) {
				err += dy;
				x0 += sx;
			}
			if (e2 <= dx) {
				err += dx;
				y0 += sy;
			}
		}
	}

	/** Form vom Startpunkt bis (x, y): zuerst das Bild vom Anfang wiederherstellen. */
	private void drawShape(int x, int y) {
		NativeImage img = cur();
		restore(img, dragBase);
		int x0 = startPx;
		int y0 = startPy;
		if (shift()) {
			int dx = x - x0;
			int dy = y - y0;
			if (tool == Tool.LINE) {
				// Auf 0, 45 oder 90 Grad einrasten.
				if (Math.abs(dx) > 2 * Math.abs(dy)) {
					dy = 0;
				} else if (Math.abs(dy) > 2 * Math.abs(dx)) {
					dx = 0;
				} else {
					int m = Math.max(Math.abs(dx), Math.abs(dy));
					dx = Integer.signum(dx) * m;
					dy = Integer.signum(dy) * m;
				}
			} else {
				int m = Math.max(Math.abs(dx), Math.abs(dy));
				dx = (dx < 0 ? -1 : 1) * m;
				dy = (dy < 0 ? -1 : 1) * m;
			}
			x = x0 + dx;
			y = y0 + dy;
		}
		switch (tool) {
			case LINE -> line(x0, y0, x, y, paintColour);
			case RECT -> rect(Math.min(x0, x), Math.min(y0, y), Math.max(x0, x), Math.max(y0, y), paintColour);
			case ELLIPSE -> ellipse(Math.min(x0, x), Math.min(y0, y), Math.max(x0, x), Math.max(y0, y), paintColour);
			default -> {
			}
		}
		changed();
	}

	private void rect(int x0, int y0, int x1, int y1, int c) {
		for (int y = y0; y <= y1; y++) {
			for (int x = x0; x <= x1; x++) {
				if (filledShapes || y == y0 || y == y1 || x == x0 || x == x1) {
					plot(x, y, c);
				}
			}
		}
	}

	/** Ellipse im Rechteck: Pixel, deren Mitte innen liegt; Rand = innen mit Nachbar aussen. */
	private void ellipse(int x0, int y0, int x1, int y1, int c) {
		double cx = (x0 + x1) / 2.0 + 0.5;
		double cy = (y0 + y1) / 2.0 + 0.5;
		double rx = (x1 - x0 + 1) / 2.0;
		double ry = (y1 - y0 + 1) / 2.0;
		for (int y = y0; y <= y1; y++) {
			for (int x = x0; x <= x1; x++) {
				if (!inside(x, y, cx, cy, rx, ry)) {
					continue;
				}
				boolean edge = !inside(x - 1, y, cx, cy, rx, ry) || !inside(x + 1, y, cx, cy, rx, ry)
					|| !inside(x, y - 1, cx, cy, rx, ry) || !inside(x, y + 1, cx, cy, rx, ry);
				if (filledShapes || edge) {
					plot(x, y, c);
				}
			}
		}
	}

	private static boolean inside(int x, int y, double cx, double cy, double rx, double ry) {
		double dx = (x + 0.5 - cx) / rx;
		double dy = (y + 0.5 - cy) / ry;
		return dx * dx + dy * dy <= 1.0;
	}

	/** Flaeche gleicher Farbe fuellen, ohne Rekursion (512x512 waeren zu tief). */
	private void floodFill(int x0, int y0, int from, int to) {
		if (from == to) {
			return;
		}
		NativeImage img = cur();
		ArrayDeque<int[]> q = new ArrayDeque<>();
		q.add(new int[] {x0, y0});
		while (!q.isEmpty()) {
			int[] p = q.poll();
			int x = p[0];
			int y = p[1];
			if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight() || img.getPixel(x, y) != from) {
				continue;
			}
			img.setPixel(x, y, to);
			q.add(new int[] {x + 1, y});
			q.add(new int[] {x - 1, y});
			q.add(new int[] {x, y + 1});
			q.add(new int[] {x, y - 1});
		}
	}

	/** Shift + Fuellen: jede Stelle mit dieser Farbe, im ganzen Bild. */
	private void replaceAll(int from, int to) {
		NativeImage img = cur();
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				if (img.getPixel(x, y) == from) {
					img.setPixel(x, y, to);
				}
			}
		}
	}

	/** Verschieben mit Umlauf: Was rechts hinausgeht, kommt links wieder herein. */
	private void moveBy(int dx, int dy) {
		NativeImage img = cur();
		int w = img.getWidth();
		int h = img.getHeight();
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int sx = Math.floorMod(x - dx, w);
				int sy = Math.floorMod(y - dy, h);
				img.setPixel(x, y, dragBase[sy * w + sx]);
			}
		}
		changed();
	}

	private static void clear(NativeImage img) {
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				img.setPixel(x, y, 0);
			}
		}
	}

	private static int[] pixels(NativeImage img) {
		int w = img.getWidth();
		int h = img.getHeight();
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				out[y * w + x] = img.getPixel(x, y);
			}
		}
		return out;
	}

	private static void restore(NativeImage img, int[] px) {
		int w = img.getWidth();
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < w; x++) {
				img.setPixel(x, y, px[y * w + x]);
			}
		}
	}

	/** Aufloesung aller Bilder aendern - naechster Nachbar, scharfe Pixel. */
	private void resize(int size) {
		if (cur().getWidth() == size) {
			return;
		}
		List<Integer> all = new ArrayList<>();
		for (int i = 0; i < frames.size(); i++) {
			all.add(i);
		}
		pushUndo(all);
		for (int i = 0; i < frames.size(); i++) {
			NativeImage src = frames.get(i);
			NativeImage next = new NativeImage(size, size, true);
			for (int y = 0; y < size; y++) {
				for (int x = 0; x < size; x++) {
					next.setPixel(x, y, src.getPixel(x * src.getWidth() / size, y * src.getHeight() / size));
				}
			}
			src.close();
			frames.set(i, next);
		}
		changed();
		fit();
	}

	// ------------------------------------------------------------------
	// Rueckgaengig / Wiederholen
	// ------------------------------------------------------------------

	private List<Snap> snap(List<Integer> which) {
		List<Snap> out = new ArrayList<>();
		for (int i : which) {
			NativeImage img = frames.get(i);
			out.add(new Snap(i, img.getWidth(), img.getHeight(), pixels(img)));
		}
		return out;
	}

	private void pushUndo(List<Integer> which) {
		undo.push(snap(which));
		while (undo.size() > UNDO_MAX) {
			undo.removeLast();
		}
		redo.clear();
	}

	private void undo() {
		List<Snap> s = undo.poll();
		if (s != null) {
			redo.push(snap(s.stream().map(Snap::frame).toList()));
			apply(s);
		}
	}

	private void redo() {
		List<Snap> s = redo.poll();
		if (s != null) {
			undo.push(snap(s.stream().map(Snap::frame).toList()));
			apply(s);
		}
	}

	private void apply(List<Snap> snaps) {
		boolean resized = false;
		for (Snap s : snaps) {
			NativeImage img = frames.get(s.frame());
			if (img.getWidth() != s.w() || img.getHeight() != s.h()) {
				img.close();
				img = new NativeImage(s.w(), s.h(), true);
				frames.set(s.frame(), img);
				resized = true;
			}
			restore(img, s.px());
		}
		viewDirty = true;
		coloursDirty = true;
		if (resized) {
			fit();
		}
	}
}
