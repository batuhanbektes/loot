package com.example.topla;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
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

public class ToplaMod implements ModInitializer {

	// Çalışma durumu
	private static boolean aktif = false;
	private static UUID sahipUuid = null;
	private static Identifier merkezBoyut = null;
	private static Vec3 merkezNokta = null;

	// Ayarlar (varsayılan değerler)
	private static int yaricap = 8;
	private static int aralikTick = 10;
	private static String hedefEsya = "Green Candy";
	private static boolean tumEsyalar = false;

	// Sayaçlar
	private static int sayacTick = 0;
	private static int ekBekleme = 0;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			dispatcher.register(Commands.literal("topla")
				.then(Commands.literal("baslat").executes(ctx -> {
					ServerPlayer oyuncu = ctx.getSource().getPlayerOrException();
					aktif = true;
					sahipUuid = oyuncu.getUUID();
					merkezBoyut = oyuncu.level().dimension().identifier();
					merkezNokta = oyuncu.position();
					sayacTick = 0;
					ekBekleme = 0;
					return mesaj(ctx, "Başlatıldı. " + durumOzeti());
				}))
				.then(Commands.literal("durdur").executes(ctx -> {
					aktif = false;
					return mesaj(ctx, "Durduruldu.");
				}))
				.then(Commands.literal("durum").executes(ctx -> mesaj(ctx, durumOzeti())))
				.then(Commands.literal("yaricap")
					.then(Commands.argument("deger", IntegerArgumentType.integer(1, 32))
						.executes(ctx -> {
							yaricap = IntegerArgumentType.getInteger(ctx, "deger");
							return mesaj(ctx, "Yarıçap: " + yaricap);
						})))
				.then(Commands.literal("aralik")
					.then(Commands.argument("tick", IntegerArgumentType.integer(1, 200))
						.executes(ctx -> {
							aralikTick = IntegerArgumentType.getInteger(ctx, "tick");
							return mesaj(ctx, "Aralık: " + aralikTick + " tick");
						})))
				.then(Commands.literal("hedef")
					.then(Commands.argument("esya", StringArgumentType.greedyString())
						.executes(ctx -> {
							hedefEsya = StringArgumentType.getString(ctx, "esya").trim();
							tumEsyalar = false;
							return mesaj(ctx, "Hedef: " + hedefEsya);
						})))
				.then(Commands.literal("hepsi").executes(ctx -> {
					tumEsyalar = true;
					return mesaj(ctx, "Hedef: tüm eşyalar.");
				}))
			)
		);

		ServerTickEvents.END_SERVER_TICK.register(this::sunucuTick);

		// Dünyadan çıkınca toplamayı kapat, başka dünyaya taşınmasın
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> aktif = false);
	}

	private static int mesaj(CommandContext<CommandSourceStack> ctx, String metin) {
		ctx.getSource().sendSystemMessage(Component.literal("[Topla] " + metin));
		return 1;
	}

	private static String durumOzeti() {
		String merkez = merkezNokta == null
			? "yok"
			: String.format(Locale.ROOT, "%.1f, %.1f, %.1f (%s)",
				merkezNokta.x, merkezNokta.y, merkezNokta.z, merkezBoyut);
		return "Durum: " + (aktif ? "AKTİF" : "PASİF")
			+ " | Merkez: " + merkez
			+ " | Yarıçap: " + yaricap
			+ " | Aralık: " + aralikTick
			+ " | Hedef: " + (tumEsyalar ? "hepsi" : hedefEsya);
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
