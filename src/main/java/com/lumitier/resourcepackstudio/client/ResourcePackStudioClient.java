package com.lumitier.resourcepackstudio.client;

import com.lumitier.resourcepackstudio.ResourcePackStudio;

import java.nio.file.Files;

/**
 * Einstieg.
 *
 * Nach dem Start im Hintergrund alle Packs durchsuchen (StudioIndex) und das
 * Studio im LumiLib-Hub anmelden. Der Bericht scan-report.txt wird
 * weiterhin geschrieben - praktisch, wenn ein Pack fehlt.
 */
@net.neoforged.fml.common.Mod(value = "resourcepackstudio", dist = net.neoforged.api.distmarker.Dist.CLIENT)
public final class ResourcePackStudioClient {

	public ResourcePackStudioClient(net.neoforged.bus.api.IEventBus modBus, net.neoforged.fml.ModContainer container) {
		try {
			Files.createDirectories(ResourcePackStudio.packsDir());
		} catch (Exception e) {
			ResourcePackStudio.LOGGER.warn("[Resource Pack Studio] Could not create {}",
				ResourcePackStudio.packsDir(), e);
		}

		// ERST WENN DAS SPIEL STEHT: Die Suche liest Minecrafts eigene
		// Item-Dateien, um alle Items zu finden. Beim Laden der Mods ist
		// das Standard-Pack dafuer noch nicht sicher bereit.
		// NeoForge hat kein "Client gestartet"-Ereignis wie Fabric. Der
		// erste Tick kommt erst, wenn das Spiel steht - dort einmal suchen.
		final boolean[] scanned = { false };
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
			(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
				if (!scanned[0]) {
					scanned[0] = true;
					StudioIndex.rescan();
				}
			});

		try {
			LumiLibCompat.register();
		} catch (Throwable e) {
			ResourcePackStudio.LOGGER.error("[Resource Pack Studio] Could not register with LumiLib.", e);
		}
	}
}
