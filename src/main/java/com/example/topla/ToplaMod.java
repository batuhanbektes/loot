package com.example.topla;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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

	private static final int VARSAYILAN_YARICAP = 8;
	private static final int VARSAYILAN_ARALIK = 10;
	private static final String VARSAYILAN_HEDEF = "Green Candy";

	private static boolean aktif = false;
	private static UUID sahipUuid = null;
	private static ResourceLocation merkezBoyut = null;
	private static Vec3 merkezNokta = null;

	private static int yaricap = VARSAYILAN_YARICAP;
	private static int aralikTick = VARSAYILAN_ARALIK;
	private static String hedefEsya = VARSAYILAN_HEDEF;
	private static boolean tumEsyalar = false;

	private static int sayacTick = 0;
	private static int beklemeSonrasiCezasi = 0;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			dispatcher.register(Commands.literal("topla")
				.then(Commands.literal("baslat").executes(ctx -> {
					ServerPlayer oyuncu = ctx.getSource().getPlayerOrException();
					aktif = true;
					sahipUuid = oyuncu.getUUID();
					merkezBoyut = oyuncu.level().dimension().location();
					merkezNokta = oyuncu.position();
					sayacTick = 0;
					beklemeSonrasiCezasi = 0;

					oyuncu.sendSystemMessage(Component.literal(
						String.format(Locale.ROOT,
							"[Topla] Başlatıldı. Merkez: (%.1f, %.1f, %.1f) | Yarıçap: %d | Aralık: %d | Hedef: %s",
							merkezNokta.x, merkezNokta.y, merkezNokta.z, yaricap, aralikTick, hedefOzeti()
						)
					));
					return 1;
				}))
				.then(Commands.literal("durdur").executes(ctx -> {
					aktif = false;
					ctx.getSource().sendSystemMessage(Component.literal("[Topla] Durduruldu."));
					return 1;
				}))
				.then(Commands.literal("durum").executes(ctx -> {
					String merkezStr = merkezNokta == null
						? "yok"
						: String.format(Locale.ROOT, "%.1f, %.1f, %.1f (%s)", merkezNokta.x, merkezNokta.y, merkezNokta.z, merkezBoyut);
					ctx.getSource().sendSystemMessage(Component.literal(
						String.format(Locale.ROOT,
							"[Topla] Durum: %s | Merkez: %s | Yarıçap: %d | Aralık: %d | Hedef: %s",
							aktif ? "AKTİF" : "PASİF", merkezStr, yaricap, aralikTick, hedefOzeti()
						)
					));
					return 1;
				}))
				.then(Commands.literal("yaricap")
					.then(Commands.argument("deger", IntegerArgumentType.integer(1, 32))
						.executes(ctx -> {
							yaricap = IntegerArgumentType.getInteger(ctx, "deger");
							ctx.getSource().sendSystemMessage(Component.literal("[Topla] Yarıçap: " + yaricap));
							return 1;
						})))
				.then(Commands.literal("aralik")
					.then(Commands.argument("tick", IntegerArgumentType.integer(1, 200))
						.executes(ctx -> {
							aralikTick = IntegerArgumentType.getInteger(ctx, "tick");
							ctx.getSource().sendSystemMessage(Component.literal("[Topla] Aralık: " + aralikTick + " tick"));
							return 1;
						})))
				.then(Commands.literal("hedef")
					.then(Commands.argument("esya", StringArgumentType.greedyString())
						.executes(ctx -> {
							hedefEsya = StringArgumentType.getString(ctx, "esya").trim();
							tumEsyalar = false;
							ctx.getSource().sendSystemMessage(Component.literal("[Topla] Hedef: " + hedefEsya));
							return 1;
						})))
				.then(Commands.literal("hepsi").executes(ctx -> {
					tumEsyalar = true;
					ctx.getSource().sendSystemMessage(Component.literal("[Topla] Hedef: tüm eşyalar."));
					return 1;
				}))
			)
		);

		ServerTickEvents.END_SERVER_TICK.register(this::sunucuTick);
	}

	private void sunucuTick(MinecraftServer server) {
		if (!aktif || sahipUuid == null || merkezNokta == null || merkezBoyut == null) {
			return;
		}

		if (beklemeSonrasiCezasi > 0) {
			beklemeSonrasiCezasi--;
			return;
		}

		sayacTick++;
		if (sayacTick < aralikTick) {
			return;
		}
		sayacTick = 0;

		ServerPlayer oyuncu = server.getPlayerList().getPlayer(sahipUuid);
		if (oyuncu == null || !oyuncu.isAlive() || oyuncu.hasDisconnected()) {
			return;
		}

		if (!oyuncu.level().dimension().location().equals(merkezBoyut)) {
			return;
		}

		// SkyBlock benzeri dikey farklar için Y penceresini genişlet
		ServerLevel seviye = oyuncu.serverLevel();
		AABB alan = new AABB(
			merkezNokta.x - yaricap, merkezNokta.y - 8.0, merkezNokta.z - yaricap,
			merkezNokta.x + yaricap, merkezNokta.y + 8.0, merkezNokta.z + yaricap
		);

		List<ItemEntity> adaylar = seviye.getEntitiesOfClass(ItemEntity.class, alan, entity ->
			entity.isAlive()
				&& !entity.hasPickUpDelay()
				&& esyaUygunMu(entity.getItem())
		).stream().sorted(Comparator.comparingDouble(oyuncu::distanceToSqr)).toList();

		if (adaylar.isEmpty()) {
			return;
		}

		ItemEntity hedef = adaylar.getFirst();
		if (!envanterdeYerVarMi(oyuncu, hedef.getItem())) {
			return;
		}

		// Hypixel gibi uzak sunucularda teleportTo/discard kullanma; yalnızca yerel/LAN ve menzil içindeyse dene
		boolean uzakSunucu = server.isDedicatedServer() || (server.getSingleplayerProfile() == null);
		if (uzakSunucu) {
			// İsteğe bağlı: yalnızca durum/uyarı (spam önlemek için aralıklı)
			return;
		}

		// LAN/yerel modda doğrudan ışınlanma yerine yalnızca yakındaki eşyayı normal pickup akışına bırak
		if (oyuncu.distanceToSqr(hedef) <= 4.0) {
			ItemStack kopya = hedef.getItem().copy();
			if (oyuncu.getInventory().add(kopya)) {
				hedef.discard();
				beklemeSonrasiCezasi = ThreadLocalRandom.current().nextInt(2, 7);
			} else if (!kopya.isEmpty()) {
				hedef.setItem(kopya);
			}
		}
	}

	private boolean esyaUygunMu(ItemStack stack) {
		if (stack.isEmpty()) {
			return false;
		}
		if (tumEsyalar) {
			return true;
		}

		String aranan = normalizeEt(hedefEsya);
		String gorunenAd = normalizeEt(stack.getHoverName().getString());
		String kayitAdi = normalizeEt(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());

		if (gorunenAd.contains(aranan) || kayitAdi.contains(aranan)) {
			return true;
		}

		// Özel eşyalarda lore satırlarında da eşleşme ara
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore != null) {
			for (Component satir : lore.lines()) {
				if (normalizeEt(satir.getString()).contains(aranan)) {
					return true;
				}
			}
		}
		return false;
	}

	private String normalizeEt(String metin) {
		return metin.replaceAll("§[0-9a-fk-or]", "")
			.toLowerCase(Locale.ROOT)
			.trim();
	}

	private boolean envanterdeYerVarMi(ServerPlayer oyuncu, ItemStack gelen) {
		var inv = oyuncu.getInventory();
		for (int i = 0; i < 36; i++) {
			ItemStack slot = inv.getItem(i);
			if (slot.isEmpty()) {
				return true;
			}
			if (ItemStack.isSameItemSameComponents(slot, gelen) && slot.getCount() < slot.getMaxStackSize()) {
				return true;
			}
		}
		return false;
	}

	private String hedefOzeti() {
		return tumEsyalar ? "hepsi" : "\"" + hedefEsya + "\"";
	}
}
