package pl.creators.rynekbot.rdzen;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pamięta oferty między skanami i zapisuje tylko zmiany: NOWA i ZNIKLA. */
public final class Sledzik {
	/** Tekst "Wygaśnie za ..." na serwerze potrafi stać w miejscu, ale nigdy nie rośnie. */
	private static final long LUZ = 5_000;

	static final class Stan {
		final Oferta o;
		final long pierwszy;
		long ostatni;
		long brakOd;
		int skanow = 1;
		boolean uzyta;
		/** Dokładna chwila wystawienia albo 0. */
		long dokladnie;
		/** Najpóźniejsza możliwa chwila wystawienia albo 0. */
		long najpozniej;
		/** Ostatnio pokazany czas do wygaśnięcia (tylko dla czasu względnego). */
		long reszta;

		Stan(Oferta o, long pierwszy) {
			this.o = o;
			this.pierwszy = pierwszy;
			this.ostatni = pierwszy;
			czas(o);
		}

		private void czas(Oferta z) {
			if (z.wystawiono() == 0) return;
			if (z.wzgledny()) {
				reszta = z.reszta();
				najpozniej = najpozniej == 0 ? z.wystawiono() : Math.min(najpozniej, z.wystawiono());
			} else {
				dokladnie = z.wystawiono();
			}
		}

		void widziana(Oferta z, long teraz) {
			ostatni = teraz;
			brakOd = 0;
			skanow++;
			czas(z);
		}

		long start() {
			return dokladnie > 0 ? dokladnie : najpozniej > 0 ? najpozniej : pierwszy;
		}
	}

	private final Dziennik dziennik;
	private final Map<String, List<Stan>> aktywne = new HashMap<>();
	public int nowych;
	public int znikniec;

	public Sledzik(Dziennik dziennik) {
		this.dziennik = dziennik;
	}

	public int aktywnych(Przedmiot p) {
		return aktywne.getOrDefault(p.klucz, List.of()).size();
	}

	/** Usuwa przedmiot z pamięci bez zapisywania zniknięć. */
	public void zapomnij(Przedmiot p, long teraz) {
		aktywne.remove(p.klucz);
		dziennik.linia("USUNIETY", teraz, p);
	}

	/**
	 * @param doCeny oferty tańsze niż ta kwota (za całość) na pewno zostały przeczytane, więc ich brak coś znaczy;
	 *               0 = nic nie wiadomo, nieskończoność = przeczytano wszystkie strony
	 * @return nowe oferty
	 */
	public List<Oferta> skan(Przedmiot p, List<Oferta> widziane, long teraz, double doCeny, String zrodlo) {
		List<Stan> znane = aktywne.computeIfAbsent(p.klucz, k -> new ArrayList<>());
		Map<String, List<Stan>> grupy = new HashMap<>();
		for (Stan s : znane) grupy.computeIfAbsent(s.o.grupa(), k -> new ArrayList<>()).add(s);
		Map<String, List<Oferta>> teSame = new LinkedHashMap<>();
		for (Oferta o : widziane) teSame.computeIfAbsent(o.grupa(), k -> new ArrayList<>()).add(o);
		List<Oferta> nowe = new ArrayList<>();
		for (Map.Entry<String, List<Oferta>> e : teSame.entrySet()) {
			List<Oferta> oferty = e.getValue();
			List<Stan> g = grupy.getOrDefault(e.getKey(), new ArrayList<>());
			if (!g.isEmpty()) {
				for (int poziom = 0; poziom < 4 && !oferty.isEmpty(); poziom++) polacz(g, oferty, teraz, poziom);
			}
			oferty.sort(Comparator.comparingLong(Oferta::wystawiono));
			for (Oferta o : oferty) {
				znane.add(new Stan(o, teraz));
				nowe.add(o);
				zapiszNowa(p, o, teraz, zrodlo);
			}
		}
		nowych += nowe.size();
		if (doCeny > 0) znikniecia(p, znane, teraz, doCeny);
		return nowe;
	}

	/** Łączy widziane oferty ze znanymi, od najpewniejszego dopasowania do najsłabszego. */
	private static void polacz(List<Stan> znane, List<Oferta> oferty, long teraz, int poziom) {
		Iterator<Oferta> it = oferty.iterator();
		while (it.hasNext()) {
			Oferta o = it.next();
			Stan naj = null;
			for (Stan s : znane) {
				boolean pasuje = switch (poziom) {
					case 0 -> o.wystawiono() == 0 ? s.start() == s.pierwszy && s.dokladnie == 0 && s.najpozniej == 0
							: !o.wzgledny() && s.dokladnie == o.wystawiono();
					case 1 -> o.wzgledny() && s.najpozniej > 0 && s.reszta == o.reszta();
					case 2 -> o.wzgledny() && s.najpozniej > 0 && o.reszta() < s.reszta;
					default -> o.wystawiono() > 0 && (o.wzgledny()
							? s.dokladnie > 0 && o.wystawiono() >= s.dokladnie - LUZ && s.najpozniej == 0
									&& o.reszta() <= s.dokladnie + Parser.DOBA - s.ostatni + 30 * 60_000L
							: s.dokladnie == 0 && s.najpozniej > 0 && o.wystawiono() <= s.najpozniej + LUZ);
				};
				if (pasuje && (naj == null || s.reszta < naj.reszta)) naj = s;
			}
			if (naj != null) {
				naj.widziana(o, teraz);
				znane.remove(naj);
				it.remove();
			}
		}
	}

	/** Oferta musi zniknąć w dwóch skanach z rzędu. */
	private void znikniecia(Przedmiot p, List<Stan> znane, long teraz, double doCeny) {
		List<Stan> zniknely = new ArrayList<>();
		for (Stan s : znane) {
			if (s.ostatni == teraz || s.o.cena() >= doCeny) continue;
			if (s.brakOd == 0) s.brakOd = teraz;
			else zniknely.add(s);
		}
		for (Stan s : zniknely) zapiszZnikla(p, s, znane, teraz, "");
		znane.removeAll(zniknely);
	}

	/**
	 * Oferta zniknęła z listy najnowszych, choć starsze od niej nadal tam są. Czas życia znamy wtedy co do sekundy.
	 */
	public boolean znikla(Przedmiot p, Oferta o, long brakOd, long teraz) {
		List<Stan> znane = aktywne.getOrDefault(p.klucz, List.of());
		Stan naj = null;
		for (Stan s : znane) if (s.o.grupa().equals(o.grupa()) && (naj == null || s.start() > naj.start())) naj = s;
		if (naj == null) return false;
		naj.brakOd = brakOd;
		zapiszZnikla(p, naj, znane, teraz, "skan=najnowsze");
		znane.remove(naj);
		return true;
	}

	/** Typowa cena za sztukę: środkowa z trzech najtańszych ofert różnych graczy. 0, gdy ofert jest za mało. */
	public double cenaRynkowa(Przedmiot p, Oferta bez) {
		Map<String, Double> naGracza = new HashMap<>();
		for (Stan s : aktywne.getOrDefault(p.klucz, List.of())) {
			if (s.o == bez || s.o.swoja() || s.brakOd > 0) continue;
			naGracza.merge(s.o.nick(), s.o.zaSztuke(), Math::min);
		}
		if (naGracza.size() < 4) return 0;
		return naGracza.values().stream().sorted().skip(1).findFirst().orElse(0.0);
	}

	private void zapiszZnikla(Przedmiot p, Stan s, List<Stan> znane, long teraz, String skan) {
		dziennik.linia("ZNIKLA", teraz, p, "nick=" + s.o.nick(), "ilosc=" + s.o.ilosc(), "cena=" + Tekst.liczba(s.o.cena()),
				"szt=" + Tekst.liczba(s.o.zaSztuke()), "wystawiono=" + dziennik.czas(s.o.wystawiono()),
				s.dokladnie == 0 ? "najpozniej=" + dziennik.czas(s.najpozniej) : "", "pierwszy=" + dziennik.czas(s.pierwszy), "ostatni=" + dziennik.czas(s.ostatni),
				"brak=" + dziennik.czas(s.brakOd), "skanow=" + s.skanow, "typ=" + typ(s, znane),
				reszta(s.o)[0], reszta(s.o)[1], reszta(s.o)[2], skan);
		znikniec++;
		p.zniklo++;
	}

	private static String typ(Stan x, List<Stan> znane) {
		long koniec = (x.dokladnie > 0 ? x.dokladnie : x.najpozniej) + Parser.DOBA;
		if (koniec > Parser.DOBA && x.brakOd + 60_000 >= koniec) return "WYGASLA";
		for (Stan y : znane) {
			if (y == x || y.uzyta || !y.o.nick().equals(x.o.nick()) || y.o.nick().equals("?") || y.o.ilosc() != x.o.ilosc()) continue;
			if (y.start() > x.start() && y.start() >= x.ostatni - 60_000 && y.start() <= x.brakOd + 180_000) {
				y.uzyta = true;
				return "PONOWNIE_WYSTAWIONA";
			}
		}
		// czas względny bywa nieaktualny, więc oferta mogła wygasnąć trochę wcześniej, niż wynika z tekstu
		if (x.dokladnie == 0 && x.najpozniej > 0 && koniec - x.brakOd < 3600_000L) return "MOZE_WYGASLA";
		return "KUPIONA_LUB_WYCOFANA";
	}

	private void zapiszNowa(Przedmiot p, Oferta o, long teraz, String zrodlo) {
		dziennik.linia("NOWA", teraz, p, "nick=" + o.nick(), "ilosc=" + o.ilosc(), "cena=" + Tekst.liczba(o.cena()),
				"szt=" + Tekst.liczba(o.zaSztuke()), "wystawiono=" + dziennik.czas(o.wystawiono()), o.wzgledny() ? "reszta=" + o.reszta() / 1000 : "",
				reszta(o)[0], reszta(o)[1], reszta(o)[2], zrodlo.isEmpty() ? "" : "skan=" + zrodlo);
	}

	/** Pola zapisywane tylko wtedy, gdy coś wnoszą - plik jest dzięki temu mniejszy. */
	private static String[] reszta(Oferta o) {
		return new String[] {o.zaklecia().isEmpty() ? "" : "zakl=" + o.zaklecia(), o.cechy().isEmpty() ? "" : "cechy=" + o.cechy(),
				o.swoja() ? "swoja=tak" : ""};
	}

	/** Po ponownym uruchomieniu gry odtwarza trwające oferty z pliku, żeby nie zapisać ich drugi raz. */
	public void wczytaj() throws IOException {
		if (!Files.exists(dziennik.plik())) return;
		var dekoder = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
				.onUnmappableCharacter(CodingErrorAction.REPLACE);
		try (BufferedReader r = new BufferedReader(new InputStreamReader(Files.newInputStream(dziennik.plik()), dekoder))) {
			String l;
			while ((l = r.readLine()) != null) {
				try {
					odtworz(l);
				} catch (RuntimeException ignored) {
					// urwana lub ręcznie zmieniona linia
				}
			}
		}
	}

	private void odtworz(String l) {
		boolean nowa = l.startsWith("NOWA;");
		boolean znikla = l.startsWith("ZNIKLA;");
		boolean skan = l.startsWith("SKAN;");
		if (!nowa && !znikla && !skan && !l.startsWith("USUNIETY;")) return;
		String[] c = l.split(";", -1);
		Map<String, String> pola = new HashMap<>();
		for (int i = 3; i < c.length; i++) {
			int r = c[i].indexOf('=');
			if (r > 0) pola.put(c[i].substring(0, r), c[i].substring(r + 1));
		}
		long kiedy = dziennik.zCzasu(c[1]);
		if (skan) {
			String pelny = pola.getOrDefault("pelny", "nie");
			double doCeny = pelny.equals("tak") ? Double.POSITIVE_INFINITY : Double.parseDouble(pola.getOrDefault("do", "0"));
			for (String k : pola.getOrDefault("przedmioty", "").split(",")) {
				for (Stan s : aktywne.getOrDefault(k.split(":")[0], List.of())) {
					if (s.ostatni == kiedy || s.o.cena() >= doCeny) continue;
					s.ostatni = kiedy;
					s.skanow++;
				}
			}
			return;
		}
		List<Stan> lista = aktywne.computeIfAbsent(pola.get("klucz"), k -> new ArrayList<>());
		if (nowa || znikla) {
			Oferta o = new Oferta(pola.get("nick"), Integer.parseInt(pola.get("ilosc")), Double.parseDouble(pola.get("cena")),
					dziennik.zCzasu(pola.get("wystawiono")), Long.parseLong(pola.getOrDefault("reszta", "0")) * 1000, pola.getOrDefault("zakl", ""),
					pola.getOrDefault("cechy", ""), "tak".equals(pola.get("swoja")));
			if (nowa) {
				lista.add(new Stan(o, kiedy));
			} else {
				for (int i = 0; i < lista.size(); i++) {
					if (lista.get(i).o.grupa().equals(o.grupa()) && lista.get(i).o.wystawiono() == o.wystawiono()) {
						lista.remove(i);
						break;
					}
				}
			}
		} else {
			lista.clear();
		}
	}
}
