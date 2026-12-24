package pl.creators.rynekbot.mc;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import pl.creators.rynekbot.rdzen.Przedmiot;

/** Ustawienia jednego przedmiotu. */
public final class EkranPrzedmiot extends Screen {
	private static final String[] ZAKLECIA = {"ważne takie same", "wszystkie takie same", "dowolne"};
	private static final String[] SKAD = {"bot wybiera", "filtr w /ah", "wyszukiwarka"};

	private final RynekBot bot;
	private final Przedmiot przedmiot;
	private String wpisane;
	private boolean potwierdz;
	private int lewo;

	public EkranPrzedmiot(RynekBot bot, Przedmiot przedmiot) {
		super(Text.literal(przedmiot.pelnaNazwa()));
		this.bot = bot;
		this.przedmiot = przedmiot;
		this.wpisane = przedmiot.fraza;
	}

	@Override
	protected void init() {
		lewo = width / 2 - 130;
		int y = height / 2 - 50;
		TextFieldWidget pole = new TextFieldWidget(textRenderer, lewo, y, 260, 20, Text.literal("Szukana nazwa"));
		pole.setMaxLength(80);
		pole.setText(wpisane);
		pole.setChangedListener(t -> wpisane = t);
		addDrawableChild(pole);
		przycisk("Skąd oferty: " + SKAD[przedmiot.skad], lewo, y + 26, 260, () -> {
			przedmiot.skad = (przedmiot.skad + 1) % SKAD.length;
			clearAndInit();
		});
		przycisk("Zaklęcia: " + ZAKLECIA[przedmiot.trybZaklec], lewo, y + 48, 260, () -> {
			przedmiot.trybZaklec = (przedmiot.trybZaklec + 1) % ZAKLECIA.length;
			clearAndInit();
		});
		przycisk(potwierdz ? "Kliknij, by usunąć" : "Usuń przedmiot", lewo, y + 78, 128, () -> {
			if (potwierdz) {
				bot.usun(przedmiot);
				if (client != null) client.setScreen(new EkranPanel(bot));
			} else {
				potwierdz = true;
				clearAndInit();
			}
		});
		przycisk("Gotowe", lewo + 132, y + 78, 128, this::close);
	}

	private void przycisk(String tekst, int x, int y, int w, Runnable akcja) {
		addDrawableChild(ButtonWidget.builder(Text.literal(tekst), b -> akcja.run()).dimensions(x, y, w, 20).build());
	}

	@Override
	public void render(DrawContext ctx, int mysX, int mysY, float delta) {
		super.render(ctx, mysX, mysY, delta);
		int y = height / 2 - 50;
		ctx.drawTextWithShadow(textRenderer, title, lewo, y - 42, 0xFF7CE38B);
		ctx.drawTextWithShadow(textRenderer, "Teraz: " + bot.skaner.opisZrodla(przedmiot), lewo, y - 28, 0xFFA8B0B8);
		ctx.drawTextWithShadow(textRenderer, "Własna fraza do /ah search (puste = bot dobiera):", lewo, y - 13, 0xFFD0D0D0);
	}

	@Override
	public void close() {
		przedmiot.fraza = wpisane.trim();
		bot.zapiszUstawienia();
		bot.skaner.zmienionoPrzedmioty();
		if (client != null) client.setScreen(new EkranPanel(bot));
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
