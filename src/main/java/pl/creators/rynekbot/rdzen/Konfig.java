package pl.creators.rynekbot.rdzen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class Konfig {
	private static final int WERSJA = 3;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public List<Przedmiot> przedmioty = new ArrayList<>();
	public int wersja = WERSJA;
	/** Co ile minut sprawdzać najtańsze oferty każdego przedmiotu. */
	public int cyklMinuty = 2;
	/** Co ile minut czytać wszystkie strony, do liczenia popytu. */
	public int caloscMinuty = 15;
	/** Czy przez resztę czasu pilnować najnowszych ofert. */
	public boolean najnowsze = true;
	/** Przerwa między stronami w ms albo Tempo.AUTO. */
	public int tempo = Tempo.AUTO;
	public int maksStron = 200;
	public String komendaRynku = "ah";
	public String komendaSzukania = "ah search";

	public static Konfig wczytaj(Path plik) {
		if (Files.exists(plik)) {
			try {
				String json = Files.readString(plik, StandardCharsets.UTF_8);
				Konfig k = GSON.fromJson(json, Konfig.class);
				if (k != null) {
					if (k.przedmioty == null) k.przedmioty = new ArrayList<>();
					k.przedmioty.removeIf(p -> p == null || p.id == null || p.klucz == null);
					if (!json.contains("\"wersja\"")) {
						k.maksStron = 200;
						k.przedmioty.forEach(Przedmiot::przeniesZ01);
					}
					k.wersja = WERSJA;
					k.tempo = Math.max(Tempo.AUTO, k.tempo);
					k.cyklMinuty = Math.max(1, k.cyklMinuty);
					k.caloscMinuty = Math.max(k.cyklMinuty, k.caloscMinuty);
					return k;
				}
			} catch (IOException | RuntimeException e) {
				try {
					Files.move(plik, plik.resolveSibling("ustawienia-uszkodzone.json"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
					// zaczynamy od pustych ustawień
				}
			}
		}
		return new Konfig();
	}

	public void zapisz(Path plik) throws IOException {
		Files.createDirectories(plik.getParent());
		Path tmp = plik.resolveSibling(plik.getFileName() + ".tmp");
		Files.writeString(tmp, GSON.toJson(this), StandardCharsets.UTF_8);
		Files.move(tmp, plik, StandardCopyOption.REPLACE_EXISTING);
	}
}
