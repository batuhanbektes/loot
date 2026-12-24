package com.example.topla;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class ToplaMod implements ClientModInitializer {

	// Çalışma durumu
	private static volatile boolean aktif = false;
	private static volatile UUID sahipUuid = null;
	private static volatile Identifier merkezBoyut = null;
	private static volatile Vec3 merkezNokta = null;

	// Ayarlar (varsayılan değerler)
	private static volatile int yaricap = 8;
	private static volatile int aralikTick = 10;
	private static volatile String hedefEsya = "Green Candy";
	private static volatile boolean tumEsyalar = false;

	// Sayaçlar
	private static int sayacTick = 0;
	private static int ekBekleme = 0;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category kategori = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("topla", "ana"));
		KeyMapping menuTusu = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.topla.menu", GLFW.GLFW_KEY_K, kategori));
		KeyMapping acKapaTusu = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.topla.ackapa", GLFW.GLFW_KEY_J, kategori));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (menuTusu.consumeClick()) {
				client.gui.setScreen(new AyarEkrani());
			}
			while (acKapaTusu.consumeClick()) {
				acKapa(client);
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(this::sunucuTick);

		// Dünyadan çıkınca toplamayı kapat
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> aktif = false);
	}

	// Toplamayı bulunduğun noktayı merkez alarak başlatır veya durdurur
	private static void acKapa(Minecraft client) {
		if (client.player == null) {
			return;
		}
		MinecraftServer server = client.getSingleplayerServer();
		if (server == null) {
			bildir(client, "Yalnızca kendi dünyanda çalışır.");
			return;
		}
		if (aktif) {
			aktif = false;
			bildir(client, "Durduruldu.");
			return;
		}
		UUID kimlik = client.player.getUUID();
		server.execute(() -> {
			ServerPlayer oyuncu = server.getPlayerList().getPlayer(kimlik);
			if (oyuncu == null) {
				return;
			}
			sahipUuid = kimlik;
			merkezBoyut = oyuncu.level().dimension().identifier();
			merkezNokta = oyuncu.position();
			sayacTick = 0;
			ekBekleme = 0;
			aktif = true;
		});
		bildir(client, "Başlatıldı. Hedef: " + (tumEsyalar ? "hepsi" : hedefEsya));
	}

	private static void bildir(Minecraft client, String metin) {
		client.player.sendSystemMessage(Component.literal("[Topla] " + metin));
	}

	// Ayar ekranı
	private static class AyarEkrani extends Screen {
		private EditBox yaricapKutusu;
		private EditBox aralikKutusu;
		private EditBox hedefKutusu;
		private boolean hepsi = tumEsyalar;

		AyarEkrani() {
			super(Component.literal("Topla Ayarları"));
		}

		@Override
		protected void init() {
			int x = width / 2 - 100;
			int y = height / 2 - 90;
			addRenderableWidget(new StringWidget(x, y, 200, 12, title, font));
			yaricapKutusu = kutu(x, y + 18, "Yarıçap (1-32)", String.valueOf(yaricap));
			aralikKutusu = kutu(x, y + 50, "Aralık, tick (1-200)", String.valueOf(aralikTick));
			hedefKutusu = kutu(x, y + 82, "Hedef eşya", hedefEsya);
			addRenderableWidget(Button.builder(hepsiYazisi(), b -> {
				hepsi = !hepsi;
				b.setMessage(hepsiYazisi());
			}).bounds(x, y + 118, 200, 20).build());
			addRenderableWidget(Button.builder(Component.literal(aktif ? "Kaydet ve durdur" : "Kaydet ve başlat"), b -> {
				kaydet();
				acKapa(minecraft);
				onClose();
			}).bounds(x, y + 142, 200, 20).build());
			addRenderableWidget(Button.builder(Component.literal("Kaydet"), b -> {
				kaydet();
				onClose();
			}).bounds(x, y + 166, 200, 20).build());
		}

		private EditBox kutu(int x, int y, String etiket, String deger) {
			addRenderableWidget(new StringWidget(x, y, 200, 10, Component.literal(etiket), font));
			EditBox kutu = new EditBox(font, x, y + 11, 200, 18, Component.literal(etiket));
			kutu.setMaxLength(64);
			kutu.setValue(deger);
			return addRenderableWidget(kutu);
		}

		private Component hepsiYazisi() {
			return Component.literal("Tüm eşyalar: " + (hepsi ? "AÇIK" : "KAPALI"));
		}

		private void kaydet() {
			yaricap = sayi(yaricapKutusu, yaricap, 32);
			aralikTick = sayi(aralikKutusu, aralikTick, 200);
			String hedef = hedefKutusu.getValue().trim();
			if (!hedef.isEmpty()) {
				hedefEsya = hedef;
			}
			tumEsyalar = hepsi;
		}

		// Geçersiz girişte eski değeri korur, sınır dışını kırpar
		private static int sayi(EditBox kutu, int eski, int enFazla) {
			try {
				return Math.clamp(Integer.parseInt(kutu.getValue().trim()), 1, enFazla);
			} catch (NumberFormatException hata) {
				return eski;
			}
		}
	}

	private void sunucuTick(MinecraftServer server) {
		// Yalnızca kendi dünyanda / LAN'da çalışır
		if (!aktif || server.isDedicatedServer()) {
			return;
		}

		// İnsan benzeri rastgele ek gecikme
		if (ekBekleme > 0) {
			ekBekleme--;
			return;
		}
		if (++sayacTick < aralikTick) {
			return;
		}
		sayacTick = 0;

		// Oyuncu çevrimiçi, hayatta ve aynı boyutta olmalı
		ServerPlayer oyuncu = server.getPlayerList().getPlayer(sahipUuid);
		if (oyuncu == null || !oyuncu.isAlive() || oyuncu.isSpectator()) {
			return;
		}
		if (!oyuncu.level().dimension().identifier().equals(merkezBoyut)) {
			return;
		}

		ServerLevel seviye = oyuncu.level();
		AABB alan = new AABB(
			merkezNokta.x - yaricap, merkezNokta.y - 8.0, merkezNokta.z - yaricap,
			merkezNokta.x + yaricap, merkezNokta.y + 8.0, merkezNokta.z + yaricap
		);

		// Bekleme süresi bitmiş, hedefe uyan ve envantere sığan eşyalar
		List<ItemEntity> adaylar = seviye.getEntitiesOfClass(ItemEntity.class, alan, esya ->
			esya.isAlive()
				&& !esya.hasPickUpDelay()
				&& esyaUygunMu(esya.getItem())
				&& envanterdeYerVarMi(oyuncu, esya.getItem())
		);

		ItemEntity hedef = adaylar.stream()
			.min(Comparator.comparingDouble(oyuncu::distanceToSqr))
			.orElse(null);
		if (hedef == null) {
			return;
		}

		// Sığan kadarını al, kalanı yerde bırak
		ItemStack kopya = hedef.getItem().copy();
		if (oyuncu.getInventory().add(kopya)) {
			if (kopya.isEmpty()) {
				hedef.discard();
			} else {
				hedef.setItem(kopya);
			}
			ekBekleme = ThreadLocalRandom.current().nextInt(2, 7);
		}
	}

	private static boolean esyaUygunMu(ItemStack stack) {
		if (stack.isEmpty()) {
			return false;
		}
		if (tumEsyalar) {
			return true;
		}

		String aranan = sadelestir(hedefEsya);
		if (sadelestir(stack.getHoverName().getString()).contains(aranan)
				|| sadelestir(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).contains(aranan)) {
			return true;
		}

		// Özel eşyalar için açıklama (lore) satırlarına da bak
		ItemLore lore = stack.get(DataComponents.LORE);
		return lore != null && lore.lines().stream()
			.anyMatch(satir -> sadelestir(satir.getString()).contains(aranan));
	}

	private static String sadelestir(String metin) {
		return metin.replaceAll("§[0-9a-fk-or]", "").toLowerCase(Locale.ROOT).trim();
	}

	private static boolean envanterdeYerVarMi(ServerPlayer oyuncu, ItemStack gelen) {
		var envanter = oyuncu.getInventory();
		for (int i = 0; i < 36; i++) {
			ItemStack yuva = envanter.getItem(i);
			if (yuva.isEmpty()
					|| (ItemStack.isSameItemSameComponents(yuva, gelen) && yuva.getCount() < yuva.getMaxStackSize())) {
				return true;
			}
		}
		return false;
	}
}
