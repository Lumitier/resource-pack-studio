package com.lumitier.resourcepackstudio.client;

import com.lumitier.resourcepackstudio.ResourcePackStudio;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;

/**
 * Dateifenster "PNG oeffnen" fuer 26.3.
 *
 * Bis 1.21.11 lief das ueber TinyFileDialogs aus LWJGL. 26.3 bringt diese
 * Bibliothek nicht mehr mit - dafuer SDL3, und SDL hat ein eigenes
 * Dateifenster. Das arbeitet mit einem Rueckruf: Das Fenster wird auf dem
 * Haupt-Thread geoeffnet, das Ergebnis kommt spaeter, wenn Minecraft die
 * SDL-Ereignisse abholt. Dort wird es wieder auf den Render-Thread gelegt.
 *
 * Es ist immer hoechstens ein Fenster offen. Rueckruf und Filter muessen
 * leben, bis SDL antwortet - deshalb die statischen Felder.
 */
final class FileDialog {

	private FileDialog() {}

	private static SDL_DialogFileCallback callback;
	private static SDL_DialogFileFilter.Buffer filters;
	private static ByteBuffer filterName;
	private static ByteBuffer filterPattern;

	/** onPicked bekommt den Pfad, oder null bei Abbruch/Fehler - auf dem Render-Thread. */
	static void openPng(Consumer<Path> onPicked) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			try {
				free();
				filterName = MemoryUtil.memUTF8("PNG image");
				filterPattern = MemoryUtil.memUTF8("png");
				filters = SDL_DialogFileFilter.calloc(1);
				filters.get(0).set(filterName, filterPattern);
				callback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
					String picked = null;
					// filelist: NULL = Fehler, erster Eintrag NULL = abgebrochen
					if (filelist != 0L) {
						long first = MemoryUtil.memGetAddress(filelist);
						if (first != 0L) {
							picked = MemoryUtil.memUTF8(first);
						}
					}
					String p = picked;
					mc.execute(() -> {
						free();
						onPicked.accept(p == null ? null : Path.of(p));
					});
				});
				SDLDialog.SDL_ShowOpenFileDialog(callback, 0L, mc.getWindow().handle(), filters,
					(CharSequence) null, false);
			} catch (Throwable t) {
				ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not open the file dialog.", t);
				free();
				onPicked.accept(null);
			}
		});
	}

	private static void free() {
		if (callback != null) {
			callback.free();
			callback = null;
		}
		if (filters != null) {
			filters.free();
			filters = null;
		}
		if (filterName != null) {
			MemoryUtil.memFree(filterName);
			filterName = null;
		}
		if (filterPattern != null) {
			MemoryUtil.memFree(filterPattern);
			filterPattern = null;
		}
	}
}
