package com.lumitier.resourcepackstudio.client;

import com.lumitier.lumilib.client.Draw;
import com.lumitier.lumilib.client.Surface;
import com.lumitier.lumilib.client.Theme;
import com.lumitier.lumilib.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * Eingabefeld fuer den Pack-Namen im LumiLib-Look.
 *
 * Bewusst einfach: Schreibmarke immer am Ende, Backspace loescht, Strg+V
 * fuegt ein. Mehr braucht ein Name nicht. Leer zeigt es den Platzhalter (den Namen, der
 * dann benutzt wird).
 */
final class NameField {

	static final int MAX = 48;

	private final StringBuilder text = new StringBuilder();
	private String placeholder = "";

	String text() {
		return text.toString();
	}

	/** Der getippte Name, oder - leer gelassen - der Platzhalter, der dann benutzt wird. */
	String effective() {
		String t = text.toString().trim();
		return t.isEmpty() ? placeholder : t;
	}

	void reset(String placeholder) {
		this.text.setLength(0);
		this.placeholder = placeholder;
	}

	void render(GuiGraphicsExtractor ctx, Font tr, int x, int y, int w, int h) {
		if (!Surface.glassCard(ctx, x, y, w, h, Theme.FIELD_FOCUS)) {
			Surface.row(ctx, x, y, w, h, Theme.FIELD_FOCUS);
		}
		drawText(ctx, tr, x, y, w, h, Theme.TEXT, Theme.TEXT_FAINT);
	}

	/** Mit eigenen Farben - fuer den dunklen Dialog. Flaeche: deckend, kein Glas. */
	void render(GuiGraphicsExtractor ctx, Font tr, int x, int y, int w, int h,
	            int edge, int fill, int textColour, int placeholderColour) {
		Surface.row(ctx, x - 1, y - 1, w + 2, h + 2, edge);
		Surface.row(ctx, x, y, w, h, fill);
		drawText(ctx, tr, x, y, w, h, textColour, placeholderColour);
	}

	private void drawText(GuiGraphicsExtractor ctx, Font tr, int x, int y, int w, int h,
	                      int textColour, int placeholderColour) {
		int tx = x + 8;
		int mid = y + h / 2;
		int room = w - 16;
		if (text.length() == 0) {
			Ui.drawCenteredLine(ctx, tr, Ui.text(Ui.fit(tr, placeholder, room)),
				tx, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, placeholderColour);
			// Cursor VOR dem Platzhalter - der Platzhalter ist kein Text.
		} else {
			String shown = Ui.fit(tr, text.toString(), room);
			Ui.drawCenteredLine(ctx, tr, Ui.text(shown),
				tx, mid, Ui.BODY_H, Ui.BODY_D, Ui.TOP_BODY, textColour);
			tx += Ui.width(tr, shown);
		}
		if ((System.currentTimeMillis() / 500) % 2 == 0) {
			int cx = text.length() == 0 ? x + 6 : Math.min(tx + 1, x + w - 8);
			Draw.vLine(ctx, cx,
				mid - (Ui.BODY_H + Ui.BODY_D) / 2, Ui.BODY_H + Ui.BODY_D, textColour);
		}
	}

	/** @return true, wenn die Taste verbraucht wurde. */
	boolean keyPressed(KeyEvent input) {
		// Strg+V: Zeilenumbrueche und Steuerzeichen werden zu Leerzeichen,
		// abgeschnitten wird bei der Hoechstlaenge.
		if (input.isPaste()) {
			paste(Minecraft.getInstance().keyboardHandler.getClipboard());
			return true;
		}
		if (input.input() == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) {
			if (text.length() > 0) {
				text.setLength(text.length() - 1);
			}
			return true;
		}
		return false;
	}

	/** Text einfuegen - Zeilenumbrueche werden zu Leerzeichen, gekuerzt auf MAX. */
	void paste(String clip) {
		if (clip == null) {
			return;
		}
		String clean = clip.replaceAll("\\p{Cntrl}+", " ").strip();
		int room = MAX - text.length();
		text.append(clean, 0, Math.max(0, Math.min(room, clean.length())));
	}

	boolean charTyped(CharacterEvent input) {
		if (!input.isAllowedChatCharacter()) {
			return false;
		}
		String s = input.codepointAsString();
		if (s == null || s.isEmpty() || text.length() + s.length() > MAX) {
			return false;
		}
		text.append(s);
		return true;
	}
}
