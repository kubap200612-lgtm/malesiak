package pl.creators.rynekbot.mc;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import pl.creators.rynekbot.rdzen.Konfig;
import pl.creators.rynekbot.rdzen.Przedmiot;
import pl.creators.rynekbot.rdzen.Tekst;
import pl.creators.rynekbot.rdzen.Tempo;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Główny panel: lista przedmiotów i ustawienia. */
public final class EkranPanel extends Screen {
	private static final int WIERSZ = 24;
	private static final int[] MINUTY = {1, 2, 3, 5, 10};
	private static final int[] MINUTY_CALOSC = {10, 15, 20, 30, 60};
	private static final int[] TEMPA = {Tempo.AUTO, 0, 50, 100, 150, 200, 300, 500};

	private final RynekBot bot;
	private final List<ItemStack> ikony = new ArrayList<>();
	private int strona;
	private int lewo;
	private int szer;
	private int naStronie;

	public EkranPanel(RynekBot bot) {
		super(Text.literal("RynekBot " + RynekBot.WERSJA));
		this.bot = bot;
	}

	@Override
	protected void init() {
		Konfig k = bot.konfig;
		szer = Math.min(400, width - 20);
		lewo = (width - szer) / 2;
		naStronie = Math.max(1, (height - 44 - 84) / WIERSZ);
		int stron = Math.max(1, (k.przedmioty.size() + naStronie - 1) / naStronie);
		strona = Math.max(0, Math.min(strona, stron - 1));

		ikony.clear();
		for (Przedmiot p : k.przedmioty) {
			Identifier id = Identifier.tryParse(p.id);
			ikony.add(id == null ? ItemStack.EMPTY : new ItemStack(Registries.ITEM.get(id)));
		}
		for (int i = 0; i < naStronie; i++) {
			int nr = strona * naStronie + i;
			if (nr >= k.przedmioty.size()) break;
			Przedmiot p = k.przedmioty.get(nr);
			przycisk("Edytuj", lewo + szer - 54, 40 + i * WIERSZ, 50, () -> otworz(new EkranPrzedmiot(bot, p)));
		}

		int y = height - 74;
		if (stron > 1) {
			przycisk("<", lewo, y, 20, () -> zmienStrone(-1));
			przycisk(">", lewo + 24, y, 20, () -> zmienStrone(1));
		}
		int pol = (szer - 8) / 3;
		y = height - 50;
		int cw = (szer - 12) / 4;
		przycisk("Ceny co " + k.cyklMinuty + " min", lewo, y, cw, () -> {
			k.cyklMinuty = nastepna(MINUTY, k.cyklMinuty);
			zapisz();
		});
		przycisk("Całość co " + k.caloscMinuty + " min", lewo + cw + 4, y, cw, () -> {
			k.caloscMinuty = nastepna(MINUTY_CALOSC, k.caloscMinuty);
			zapisz();
		});
		przycisk("Najnowsze: " + (k.najnowsze ? "tak" : "nie"), lewo + 2 * (cw + 4), y, cw, () -> {
			k.najnowsze = !k.najnowsze;
			zapisz();
		});
		przycisk(k.tempo == Tempo.AUTO ? "Tempo: wg pingu" : "Tempo: +" + k.tempo + " ms", lewo + 3 * (cw + 4), y, cw, () -> {
			k.tempo = nastepna(TEMPA, k.tempo);
			zapisz();
		});
		y = height - 26;
		przycisk(bot.skaner.dziala() ? "Zatrzymaj" : "Start", lewo, y, pol, () -> {
			MinecraftClient mc = client;
			bot.przelacz(mc);
			if (bot.skaner.dziala()) close();
			else clearAndInit();
		});
		przycisk("Otwórz folder z danymi", lewo + pol + 4, y, pol, this::otworzFolder);
		przycisk("Zamknij", lewo + 2 * (pol + 4), y, pol, this::close);
	}

	private void przycisk(String tekst, int x, int y, int w, Runnable akcja) {
		addDrawableChild(ButtonWidget.builder(Text.literal(tekst), b -> akcja.run()).dimensions(x, y, w, 20).build());
	}

	private void otworz(Screen ekran) {
		if (client != null) client.setScreen(ekran);
	}

	private void zmienStrone(int o) {
		strona += o;
		clearAndInit();
	}

	private void zapisz() {
		bot.zapiszUstawienia();
		clearAndInit();
	}

	private static int nastepna(int[] wartosci, int teraz) {
		for (int w : wartosci) if (w > teraz) return w;
		return wartosci[0];
	}

	private void otworzFolder() {
		bot.dziennik.zrzuc();
		try {
			Files.createDirectories(bot.folder);
		} catch (IOException ignored) {
			// folder i tak spróbujemy otworzyć
		}
		Util.getOperatingSystem().open(bot.folder.toFile());
	}

	@Override
	public void render(DrawContext ctx, int mysX, int mysY, float delta) {
		super.render(ctx, mysX, mysY, delta);
		Konfig k = bot.konfig;
		ctx.drawTextWithShadow(textRenderer, title, lewo, 10, 0xFF7CE38B);
		ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(bot.skaner.status() + "   |   " + bot.tempo(), szer), lewo, 23, 0xFFD0D0D0);
		if (k.przedmioty.isEmpty()) {
			ctx.drawTextWithShadow(textRenderer, "Brak przedmiotów.", lewo, 48, 0xFFFFFFFF);
			ctx.drawTextWithShadow(textRenderer, "Otwórz /ah, najedź na ofertę i naciśnij B.", lewo, 62, 0xFFD0D0D0);
		}
		for (int i = 0; i < naStronie; i++) {
			int nr = strona * naStronie + i;
			if (nr >= k.przedmioty.size()) break;
			Przedmiot p = k.przedmioty.get(nr);
			int y = 40 + i * WIERSZ;
			ctx.fill(lewo, y - 1, lewo + szer - 58, y + 21, 0x90101418);
			if (nr < ikony.size()) ctx.drawItem(ikony.get(nr), lewo + 3, y + 2);
			int miejsce = szer - 58 - 28;
			ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(p.pelnaNazwa(), miejsce), lewo + 24, y + 1, 0xFFFFFFFF);
			boolean problem = p.ostatniSkan > 0 && bot.sledzik.aktywnych(p) == 0;
			ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(opis(p), miejsce), lewo + 24, y + 11,
					problem ? 0xFFFF9B8A : 0xFFA8B0B8);
		}
		if (bot.dziennik.bledy > 0) {
			ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth("Błędy: " + bot.dziennik.bledy + ", ostatni: "
					+ bot.dziennik.ostatniBlad, szer - 54), lewo + 54, height - 68, 0xFFFF9B8A);
		}
	}

	private String opis(Przedmiot p) {
		int znane = bot.sledzik.aktywnych(p);
		if (p.ostatniSkan == 0) return (znane > 0 ? "Znane oferty: " + znane : "Czeka na pierwszy skan") + " - " + bot.skaner.opisZrodla(p);
		if (znane == 0) return "Brak ofert, " + RynekBot.temu(p.ostatniSkan) + " (" + bot.skaner.opisZrodla(p) + ")";
		return znane + " ofert, od " + Tekst.kwota(p.najtaniejZaSztuke) + "/szt., zniknęło " + p.zniklo + ", " + RynekBot.temu(p.ostatniSkan);
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
