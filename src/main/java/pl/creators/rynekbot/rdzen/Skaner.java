package pl.creators.rynekbot.rdzen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Steruje oknem rynku. Klika TYLKO przyciski: "Następna strona", "Poprzednia strona", sortowanie i "Filtruj według ...".
 * Przed każdym kliknięciem sprawdza nazwę przycisku, więc nie może nic kupić.
 */
public final class Skaner {
	private enum Stan { WOLNY, CZEKA, PAUZA }

	private enum Akcja { OTWORZ, NASTEPNA, POPRZEDNIA, FILTR, SORTOWANIE }

	private static final int NA_STRONIE_SZUKANIE = 36;
	private static final int NA_STRONIE_RYNEK = 35;
	private static final long SPOKOJ = 100;
	private static final long SPOKOJ_PUSTE = 400;
	private static final int MAKS_PONOWIEN = 2;
	private static final int MAKS_STRON_SZYBKIEGO = 3;
	private static final Pattern ODMOWA = Pattern.compile("poczekaj|odczekaj|zbyt szybko|za szybko|wolniej|musisz czekac|nastepn\\w* komend");

	private final Gra gra;
	private final Konfig konfig;
	private final Dziennik dziennik;
	private final Sledzik sledzik;
	private final Tempo tempo = new Tempo();

	private boolean dziala;
	private String status = "Zatrzymany";
	private Stan stan = Stan.WOLNY;
	private long nastepnaAkcja;
	private int nieudaneZRzedu;

	// cykl: lista źródeł do przeczytania
	private final Deque<Zrodlo> kolejka = new ArrayDeque<>();
	private final Set<String> zepsuteFiltry = new HashSet<>();
	private final Map<String, Integer> bledyFiltrow = new LinkedHashMap<>();
	/** Czy jakikolwiek filtr już zadziałał w tej sesji. */
	private boolean filtrDzialal;
	private boolean bezFiltrow;
	/** Serwer pokazuje przycisk następnej strony także na ostatniej stronie. */
	private boolean przyciskZawsze;
	private boolean trwaCykl;
	private long nastepnyCykl;
	private boolean pilny;
	private long poczatekCyklu;
	private int zrodelWCyklu;
	private int stronWCyklu;
	private int ofertWCyklu;
	private int nieudanychWCyklu;
	private long nastepnySzybki;

	// komendy: serwer nie pozwala wysyłać ich jedna po drugiej
	private long ostatniaKomenda;
	private long odstepKomend = 1_200;

	// bieżące zadanie; zrodlo == null oznacza szybki skan całego rynku
	private Zrodlo zrodlo;
	private long poczatek;
	private long poczatekStrony;

	// oczekiwanie na odpowiedź serwera
	private Akcja akcja;
	private long wyslano;
	private boolean zmierzone;
	private int ponowien;
	private long zamknieteOd;
	private int przedSync;
	private int staryTytul = Integer.MIN_VALUE;
	private int przedStrona;
	private int przedSlot;
	private String przedOpcje;
	private String przedOferty;
	private String ostatniOdcisk;
	private long spokojOd;
	private long zmianaOd;

	// czytanie stron
	private int strona;
	private int stron;
	private int przeczytanych;
	private int klikniecOpcji;
	private int ostatniPrzycisk;
	private boolean odwrocPrzycisk;
	private int ofertRazem;
	private int bezCeny;
	private int niepelnychStron;
	private Map<Przedmiot, List<Oferta>> zebrane = new LinkedHashMap<>();
	private final Set<String> strefaSzybka = new HashSet<>();
	private Set<String> poprzedniSzybki = Set.of();
	private int nieudaneSortowania;

	public int cykli;
	public int szybkich;
	public long ostatniCyklMs;

	public Skaner(Gra gra, Konfig konfig, Dziennik dziennik, Sledzik sledzik) {
		this.gra = gra;
		this.konfig = konfig;
		this.dziennik = dziennik;
		this.sledzik = sledzik;
	}

	public boolean dziala() {
		return dziala;
	}

	public String status() {
		return status;
	}

	public Tempo tempo() {
		return tempo;
	}

	/** Czy otwarte teraz okno należy do bota. */
	public boolean wTrakcieSkanu() {
		return dziala && stan != Stan.WOLNY;
	}

	public String postep() {
		return trwaCykl ? "Źródło " + (zrodelWCyklu - kolejka.size()) + " z " + zrodelWCyklu : "";
	}

	private List<Zrodlo> plan() {
		return bezFiltrow ? Zrodlo.planSzukania(konfig.przedmioty) : Zrodlo.plan(konfig.przedmioty, zepsuteFiltry);
	}

	/** Źródło, z którego bot weźmie oferty przedmiotu przy obecnych ustawieniach. */
	public String opisZrodla(Przedmiot p) {
		for (Zrodlo z : plan()) if (z.przedmioty.contains(p)) return z.opis();
		return "";
	}

	public void start(long teraz) {
		if (dziala) return;
		if (konfig.przedmioty.isEmpty()) {
			status = "Najpierw dodaj przedmiot";
			return;
		}
		dziala = true;
		stan = Stan.WOLNY;
		kolejka.clear();
		trwaCykl = false;
		nastepnaAkcja = teraz;
		nastepnyCykl = teraz;
		nastepnySzybki = teraz;
		nieudaneZRzedu = 0;
		nieudaneSortowania = 0;
		zepsuteFiltry.clear();
		bledyFiltrow.clear();
		bezFiltrow = false;
		filtrDzialal = false;
		przyciskZawsze = false;
		for (Przedmiot p : konfig.przedmioty) p.sprawdzony = p.bezFiltra = false;
		poprzedniSzybki = Set.of();
		tempo.ping(gra.ping());
		status = "Start";
		dziennik.linia("START", teraz, null, "przedmiotow=" + konfig.przedmioty.size(), "co_minut=" + konfig.cyklMinuty,
				"tempo=" + konfig.tempo, "ping=" + gra.ping());
	}

	public void stop(long teraz, String powod) {
		if (!dziala) return;
		boolean mojeOkno = stan != Stan.WOLNY && gra.widok() != null;
		dziala = false;
		stan = Stan.WOLNY;
		status = "Zatrzymany" + (powod.isEmpty() ? "" : " (" + powod + ")");
		dziennik.linia("STOP", teraz, null, "powod=" + (powod.isEmpty() ? "uzytkownik" : powod));
		dziennik.zrzuc();
		if (mojeOkno) gra.zamknij();
	}

	/** Wiadomość z czatu - szukamy tylko informacji, że komenda została odrzucona. */
	public void czat(String wiadomosc, long teraz) {
		boolean poKomendzie = teraz - ostatniaKomenda < 2_000;
		if (!dziala || !poKomendzie && (stan != Stan.CZEKA || teraz - wyslano > 1_500)) return;
		if (wiadomosc.length() > 150 || !ODMOWA.matcher(Tekst.norm(wiadomosc)).find()) return;
		dziennik.linia("ODMOWA", teraz, null, "tresc=" + wiadomosc, "akcja=" + akcja, "odstep=" + odstepKomend);
		if (akcja == Akcja.OTWORZ) odstepKomend = Math.min(6_000, odstepKomend + 500);
		else tempo.zgubione();
	}

	public void tick(long teraz) {
		if (!dziala) return;
		if (!gra.polaczony()) {
			stan = Stan.WOLNY;
			stop(teraz, "rozłączono");
			return;
		}
		switch (stan) {
			case WOLNY -> wolny(teraz);
			case CZEKA -> czeka(teraz);
			case PAUZA -> pauza(teraz);
		}
	}

	// ---------- wybór zadania ----------

	private void wolny(long teraz) {
		if (teraz < nastepnaAkcja) return;
		if (gra.cosOtwarte()) {
			Widok w = gra.widok();
			if (w != null && ostatniaKomenda > 0 && teraz - ostatniaKomenda < 15_000 && znajdz(w, Akcja.SORTOWANIE) != null) {
				gra.zamknij(); // spóźnione okno po naszej komendzie, serwer miał laga
				return;
			}
			status = "Czekam, aż zamkniesz okno";
			return;
		}
		if (!trwaCykl && teraz >= nastepnyCykl) zacznijCykl(teraz);
		if (trwaCykl && kolejka.isEmpty()) zakonczCykl(teraz);
		boolean szybki = !trwaCykl && konfig.szybkiSkan && nastepnySzybki <= teraz;
		if (!trwaCykl && !szybki) {
			status = "Następny skan za " + Math.max(0, (nastepnyCykl - teraz + 999) / 1000) + " s";
			return;
		}
		if (teraz - ostatniaKomenda < odstepKomend) return;
		zrodlo = szybki ? null : kolejka.poll();
		zacznijZrodlo(teraz);
		status = opisZadania();
		ponowien = 0;
		otworz(teraz);
	}

	private void otworz(long teraz) {
		ostatniaKomenda = teraz;
		gra.komenda(zrodlo == null || zrodlo.toFiltr() ? konfig.komendaRynku : konfig.komendaSzukania + " " + zrodlo.fraza);
		przedSync = Integer.MIN_VALUE;
		staryTytul = Integer.MIN_VALUE;
		oczekuj(Akcja.OTWORZ, teraz);
	}

	private String opisZadania() {
		return zrodlo == null ? "Szybki skan rynku" : "Skanuję: " + zrodlo.opis();
	}

	private void zacznijCykl(long teraz) {
		trwaCykl = true;
		poczatekCyklu = teraz;
		stronWCyklu = 0;
		ofertWCyklu = 0;
		nieudanychWCyklu = 0;
		kolejka.clear();
		kolejka.addAll(plan());
		zrodelWCyklu = kolejka.size();
		tempo.nowyCykl();
	}

	private void zakonczCykl(long teraz) {
		trwaCykl = false;
		cykli++;
		ostatniCyklMs = teraz - poczatekCyklu;
		nastepnyCykl = pilny ? teraz : Math.max(teraz + 3_000, poczatekCyklu + konfig.cyklMinuty * 60_000L);
		pilny = false;
		dziennik.linia("CYKL", teraz, null, "zrodel=" + zrodelWCyklu, "nieudanych=" + nieudanychWCyklu, "stron=" + stronWCyklu,
				"ofert=" + ofertWCyklu, "ms=" + ostatniCyklMs, "ping=" + gra.ping(), "odpowiedz_ms=" + tempo.odpowiedzMs(),
				"przerwa_ms=" + tempo.przerwa(konfig.tempo), "strona_ms=" + tempo.naStroneMs());
	}

	/** Po dodaniu lub zmianie przedmiotu nie czekamy na zaplanowany cykl. */
	public void zmienionoPrzedmioty() {
		nastepnyCykl = 0;
		pilny = trwaCykl;
	}

	private void zacznijZrodlo(long teraz) {
		poczatek = teraz;
		poczatekStrony = teraz;
		strona = 0;
		stron = 0;
		przeczytanych = 0;
		klikniecOpcji = 0;
		odwrocPrzycisk = false;
		ofertRazem = 0;
		bezCeny = 0;
		niepelnychStron = 0;
		zebrane = new LinkedHashMap<>();
		strefaSzybka.clear();
	}

	// ---------- czekanie na odpowiedź ----------

	private void oczekuj(Akcja a, long teraz) {
		akcja = a;
		stan = Stan.CZEKA;
		wyslano = teraz;
		zmierzone = false;
		zamknieteOd = 0;
		ostatniOdcisk = null;
		zmianaOd = 0;
	}

	private void czeka(long teraz) {
		Widok w = gra.widok();
		if (w == null) {
			if (akcja != Akcja.OTWORZ || zmierzone) {
				if (sprawdzZamkniecie(teraz)) return;
			}
			if (teraz - wyslano > Math.max(tempo.limit(), akcja == Akcja.OTWORZ ? 2_500 : 0)) brakOdpowiedzi(null, teraz);
			return;
		}
		zamknieteOd = 0;
		int[] nr = numer(w);
		if (!odpowiedzial(w, nr)) {
			if (teraz - wyslano > tempo.limit()) brakOdpowiedzi(w, teraz);
			return;
		}
		if (!zmierzone) {
			zmierzone = true;
			if ((akcja == Akcja.FILTR || akcja == Akcja.SORTOWANIE) && w.syncId() == przedSync) {
				staryTytul = w.syncId();
				nr = null;
			}
			tempo.odpowiedz(teraz - wyslano);
			if (akcja == Akcja.OTWORZ && ponowien == 0) odstepKomend = Math.max(1_200, odstepKomend - 20);
		}
		if ((akcja == Akcja.FILTR || akcja == Akcja.SORTOWANIE) && !opcjaUstawiona(w)) {
			// po drodze do właściwej opcji nie trzeba czekać na oferty
			ustawOpcje(w, teraz);
			return;
		}
		if (gotowa(w, nr, teraz)) strona(w, nr, teraz);
	}

	/** Strona z tytułu albo null, gdy opcję zmieniono bez otwierania okna na nowo i tytuł jest jeszcze stary. */
	private int[] numer(Widok w) {
		return w.syncId() == staryTytul ? null : Parser.strona(w.tytul());
	}

	private boolean odpowiedzial(Widok w, int[] nr) {
		return switch (akcja) {
			case OTWORZ -> w.syncId() != przedSync && (nr != null || znajdz(w, Akcja.SORTOWANIE) != null);
			case NASTEPNA, POPRZEDNIA -> nr != null && przedStrona > 0 ? nr[0] != przedStrona : !odcisk(w).equals(przedOferty);
			case FILTR, SORTOWANIE -> {
				Pozycja p = znajdz(w, akcja);
				yield p != null && !stanPrzycisku(p).equals(przedOpcje);
			}
		};
	}

	/** Czy strona jest wczytana w całości. Pełna strona oznacza, że nie trzeba na nic czekać. */
	private boolean gotowa(Widok w, int[] nr, long teraz) {
		if (zmianaOd == 0) zmianaOd = teraz;
		int ofert = 0;
		for (Pozycja p : w.pozycje()) if (toOferta(w, p)) ofert++;
		boolean poZmianieOpcji = akcja == Akcja.FILTR || akcja == Akcja.SORTOWANIE;
		if (!poZmianieOpcji && nr != null && nr[0] < nr[1] && ofert >= naStronie()) return true;
		String oferty = odcisk(w);
		if (!oferty.equals(ostatniOdcisk)) {
			ostatniOdcisk = oferty;
			spokojOd = teraz;
		}
		// po kliknięciu filtra przez chwilę mogą być jeszcze stare oferty
		if (poZmianieOpcji && oferty.equals(przedOferty) && teraz - zmianaOd < 600) return false;
		boolean podejrzana = nr != null && nr[0] < nr[1] && ofert < naStronie();
		long spokoj = ofert == 0 ? SPOKOJ_PUSTE : podejrzana ? 3 * SPOKOJ : SPOKOJ;
		return teraz - spokojOd >= spokoj || teraz - zmianaOd > 2_500;
	}

	private int naStronie() {
		return zrodlo != null && !zrodlo.toFiltr() ? NA_STRONIE_SZUKANIE : NA_STRONIE_RYNEK;
	}

	private void brakOdpowiedzi(Widok w, long teraz) {
		if (akcja == Akcja.OTWORZ && teraz - ostatniaKomenda < odstepKomend) return;
		if (akcja != Akcja.OTWORZ) tempo.zgubione();
		if (ponowien < MAKS_PONOWIEN) {
			ponowien++;
			if (akcja == Akcja.OTWORZ) {
				if (w != null) {
					nieudany(teraz, "to nie wygląda na okno rynku", w.tytul());
					return;
				}
				odstepKomend = Math.min(6_000, odstepKomend + 300);
				otworz(teraz);
				return;
			}
			if (akcja == Akcja.FILTR && ponowien == MAKS_PONOWIEN) odwrocPrzycisk = !odwrocPrzycisk;
			if (w != null && w.syncId() == przedSync) {
				// ten sam przycisk w tym samym oknie; gra mogła go chwilowo ukryć po poprzednim kliknięciu
				int przycisk = akcja == Akcja.FILTR && odwrocPrzycisk ? 1 - ostatniPrzycisk : ostatniPrzycisk;
				gra.kliknij(w.syncId(), przedSlot, przycisk);
				oczekuj(akcja, teraz);
				return;
			}
		}
		if (akcja == Akcja.NASTEPNA && w != null && strona == stron) {
			przyciskZawsze = true;
			dalejPelny(w, teraz);
			return;
		}
		nieudany(teraz, switch (akcja) {
			case OTWORZ -> "rynek się nie otworzył";
			case FILTR -> "filtr nie zareagował";
			case SORTOWANIE -> "sortowanie nie zareagowało";
			default -> "strona się nie zmieniła";
		}, "strona " + strona + "/" + stron + ", limit " + tempo.limit() + " ms");
	}

	/** Zwraca true, gdy przerwano skan. */
	private boolean sprawdzZamkniecie(long teraz) {
		if (zamknieteOd == 0) zamknieteOd = teraz;
		if (teraz - zamknieteOd < 700) return false;
		if (zrodlo != null) kolejka.addFirst(zrodlo);
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + 15_000;
		status = "Okno zamknięte - wrócę za 15 s";
		return true;
	}

	// ---------- klikanie ----------

	private void zaplanuj(Widok w, Akcja a, long teraz) {
		akcja = a;
		stan = Stan.PAUZA;
		zamknieteOd = 0;
		ponowien = 0;
		nastepnaAkcja = teraz + tempo.przerwa(konfig.tempo);
		if (nastepnaAkcja <= teraz) klik(w, teraz);
	}

	private void pauza(long teraz) {
		Widok w = gra.widok();
		if (w == null) {
			sprawdzZamkniecie(teraz);
			return;
		}
		if (teraz >= nastepnaAkcja) klik(w, teraz);
	}

	private void klik(Widok w, long teraz) {
		Pozycja cel = znajdz(w, akcja);
		if (cel == null) {
			nieudany(teraz, "nie widzę przycisku", akcja.name());
			return;
		}
		int[] nr = numer(w);
		przedSync = w.syncId();
		przedStrona = nr == null ? 0 : nr[0];
		przedSlot = cel.slot();
		przedOferty = odcisk(w);
		przedOpcje = stanPrzycisku(cel);
		ostatniPrzycisk = switch (akcja) {
			case SORTOWANIE -> 1;
			case FILTR -> odwrocPrzycisk ? 1 - przyciskZOpisu(cel) : przyciskZOpisu(cel);
			default -> 0;
		};
		gra.kliknij(w.syncId(), cel.slot(), ostatniPrzycisk);
		oczekuj(akcja, teraz);
	}

	/** Znajduje przycisk po nazwie. Oferta (coś z ceną) nigdy nie jest przyciskiem. */
	private Pozycja znajdz(Widok w, Akcja a) {
		for (Pozycja p : w.pozycje()) {
			boolean dol = dolnyRzad(w, p);
			if (a == Akcja.FILTR ? dol || p.slot() % 9 != 0 : !dol) continue;
			String n = Tekst.norm(p.nazwa());
			boolean to = switch (a) {
				case NASTEPNA -> n.contains("nastepna strona");
				case POPRZEDNIA -> n.contains("poprzednia strona");
				case SORTOWANIE -> n.contains("sortowanie");
				case FILTR -> zrodlo != null && zrodlo.toFiltr() && n.contains("filtruj") && zawieraSlowo(n, zrodlo.kategoria);
				case OTWORZ -> false;
			};
			if (to && Parser.cena(p.opis(), 1) < 0) return p;
		}
		return null;
	}

	private static boolean zawieraSlowo(String tekst, String poczatek) {
		for (String s : tekst.split("[^\\p{L}\\p{N}]+")) if (s.startsWith(poczatek)) return true;
		return false;
	}

	private static String stanPrzycisku(Pozycja p) {
		return p.nazwa() + p.opisStyl().get();
	}

	// ---------- filtry i sortowanie ----------

	private static final Pattern OPCJA = Pattern.compile("^\\W*[➤►▶➜→]\\s*(.+)$", Pattern.UNICODE_CHARACTER_CLASS);

	/** Opcje z listy w opisie przycisku; wartość true = wybrana, czyli podkreślona albo jedyna w innym kolorze. */
	static Map<String, Boolean> opcje(Pozycja p) {
		Map<String, Boolean> wynik = new LinkedHashMap<>();
		Map<String, String> kolory = new LinkedHashMap<>();
		List<String> style = p.opisStyl().get();
		for (int i = 0; i < p.opis().size(); i++) {
			Matcher m = OPCJA.matcher(Tekst.czysty(p.opis().get(i)));
			if (!m.matches()) continue;
			String s = i < style.size() ? style.get(i) : "";
			String nazwa = Tekst.norm(m.group(1));
			wynik.put(nazwa, s.contains(",u]"));
			kolory.put(nazwa, s.replaceAll("\\][^\\[]*", "]"));
		}
		if (!wynik.containsValue(true) && wynik.size() >= 3) {
			for (Map.Entry<String, String> e : kolory.entrySet()) {
				List<String> inne = new ArrayList<>(kolory.values());
				inne.remove(e.getValue());
				if (!inne.contains(e.getValue()) && inne.stream().distinct().count() == 1) wynik.put(e.getKey(), true);
			}
		}
		return wynik;
	}

	private String celOpcji() {
		return akcja == Akcja.SORTOWANIE ? "najnowsz" : zrodlo.opcja;
	}

	private boolean opcjaUstawiona(Widok w) {
		Pozycja p = znajdz(w, akcja);
		if (p == null) return false;
		String wybrana = null;
		int ile = 0;
		for (Map.Entry<String, Boolean> e : opcje(p).entrySet()) {
			if (e.getValue()) {
				wybrana = e.getKey();
				ile++;
			}
		}
		return ile == 1 && wybrana.startsWith(celOpcji());
	}

	private static int przyciskZOpisu(Pozycja p) {
		for (String l : p.opis()) {
			String n = Tekst.norm(l);
			if (n.contains("klik") && (n.contains("przelacz") || n.contains("wybra") || n.contains("zmien"))) {
				return n.contains("prawym") ? 1 : 0;
			}
		}
		return 0;
	}

	private void ustawOpcje(Widok w, long teraz) {
		Pozycja p = znajdz(w, akcja);
		if (p == null) {
			nieudany(teraz, "nie widzę przycisku", akcja + " " + (zrodlo == null ? "" : zrodlo.opis()));
			return;
		}
		Map<String, Boolean> lista = opcje(p);
		dziennik.probka(teraz, "opcje " + Tekst.norm(p.nazwa()) + " " + lista.entrySet().stream().filter(Map.Entry::getValue)
				.map(Map.Entry::getKey).toList(), p);
		boolean jest = lista.keySet().stream().anyMatch(o -> o.startsWith(celOpcji()));
		if (!jest || klikniecOpcji >= lista.size() + 3) {
			nieudany(teraz, jest ? "nie udało się ustawić opcji" : "nie ma takiej opcji", celOpcji() + " w " + lista);
			return;
		}
		klikniecOpcji++;
		status = zrodlo == null ? "Szybki skan: ustawiam sortowanie" : "Ustawiam: " + zrodlo.opis();
		zaplanuj(w, akcja, teraz);
	}

	// ---------- czytanie strony ----------

	private static boolean dolnyRzad(Widok w, Pozycja p) {
		return w.sloty() > 9 && p.slot() >= w.sloty() - 9;
	}

	private static boolean toOferta(Widok w, Pozycja p) {
		return !dolnyRzad(w, p) && !p.opis().isEmpty() && Parser.cena(p.opis(), p.ilosc()) >= 0;
	}

	private static String odcisk(Widok w) {
		StringBuilder b = new StringBuilder();
		for (Pozycja p : w.pozycje()) {
			if (toOferta(w, p)) b.append(p.slot()).append(p.id()).append(p.ilosc()).append(p.opis()).append('\n');
		}
		return b.toString();
	}

	private Oferta oferta(Pozycja p, long teraz) {
		double cena = Parser.cena(p.opis(), p.ilosc());
		if (cena < 0) return null;
		String nick = Parser.sprzedawca(p.opis());
		Parser.Czas c = Parser.wystawiono(p.opis(), teraz, dziennik.strefa());
		StringBuilder cechy = new StringBuilder();
		for (String l : p.opis()) {
			String s = Tekst.czysty(l);
			if (s.contains("Wystawi")) break;
			if (s.matches(".*\\d+ ?%.*") && s.length() < 60) cechy.append(cechy.isEmpty() ? "" : " + ").append(Dziennik.pole(s));
		}
		return new Oferta(nick, p.ilosc(), cena, c.ms(), c.wzgledny() ? Math.max(1_000, (c.ms() + Parser.DOBA - teraz + 500) / 1000 * 1000) : 0, p.zaklecia(), cechy.toString(), nick.equalsIgnoreCase(gra.mojNick()));
	}

	private void strona(Widok w, int[] nr, long teraz) {
		if (akcja == Akcja.OTWORZ && zrodlo != null && zrodlo.toFiltr()) {
			akcja = Akcja.FILTR;
			if (!opcjaUstawiona(w)) {
				ustawOpcje(w, teraz);
				return;
			}
		} else if (akcja == Akcja.OTWORZ && zrodlo == null) {
			akcja = Akcja.SORTOWANIE;
			if (!opcjaUstawiona(w)) {
				ustawOpcje(w, teraz);
				return;
			}
		}
		int oczekiwana = strona + 1;
		int jest = nr == null ? oczekiwana : nr[0];
		if (nr != null) stron = nr[1];
		if (jest > oczekiwana && znajdz(w, Akcja.POPRZEDNIA) != null) {
			zaplanuj(w, Akcja.POPRZEDNIA, teraz); // spóźniona odpowiedź i dwa kliknięcia - wracamy po pominiętą stronę
			return;
		}
		if (akcja == Akcja.FILTR) filtrDzialal = true;
		strona = jest;
		przeczytanych++;
		if (przeczytanych > 1) tempo.strona(teraz - poczatekStrony);
		poczatekStrony = teraz;
		for (Pozycja p : w.pozycje()) {
			if (dolnyRzad(w, p)) dziennik.probka(teraz, "przycisk " + Tekst.norm(p.nazwa()), p);
		}
		int ofert = czytajOferty(w, teraz);
		ofertRazem += ofert;
		if (nr != null && nr[0] < nr[1] && ofert < naStronie()) niepelnychStron++;
		if (zrodlo == null) dalejSzybki(w, teraz);
		else dalejPelny(w, teraz);
	}

	private int czytajOferty(Widok w, long teraz) {
		int ofert = 0;
		for (Pozycja p : w.pozycje()) {
			if (dolnyRzad(w, p)) continue;
			Oferta o = p.opis().isEmpty() ? null : oferta(p, teraz);
			if (o != null) {
				ofert++;
				if (zrodlo == null) strefaSzybka.add(p.id() + "|" + p.styl() + "|" + o.grupa() + "|" + (o.wzgledny() ? 0 : o.wystawiono()));
			}
			for (Przedmiot x : konfig.przedmioty) {
				if (!x.pasuje(p)) continue;
				if (o == null) {
					bezCeny++;
					dziennik.blad(teraz, x, "nie odczytano ceny", p.nazwa() + " | " + String.join(" | ", p.opis()));
					continue;
				}
				if (x.podpiszZ(p)) dziennik.linia("PODPIS", teraz, x);
				String opis = String.join(" | ", p.opis());
				dziennik.probka(teraz, "oferta " + x.klucz, p);
				if (o.nick().equals("?")) dziennik.blad(teraz, x, "nie odczytano nicku", opis);
				if (o.wystawiono() == 0) dziennik.blad(teraz, x, "nie odczytano czasu wystawienia", opis);
				else if (o.wystawiono() > teraz + 5 * 60_000) dziennik.blad(teraz, x, "czas wystawienia z przyszłości (inna strefa czasowa?)", opis);
				zebrane.computeIfAbsent(x, k -> new ArrayList<>()).add(o);
			}
		}
		return ofert;
	}

	private void dalejPelny(Widok w, long teraz) {
		status = opisZadania() + " (" + strona + "/" + (stron > 0 ? stron : "?") + ")";
		// tytuł okna bywa nieaktualny po zmianie filtra, więc liczy się też sam przycisk
		if (stron > strona || !przyciskZawsze && znajdz(w, Akcja.NASTEPNA) != null) {
			if (strona >= konfig.maksStron) {
				dziennik.blad(teraz, null, "za dużo stron, skan niepełny", zrodlo.opis() + " " + strona + "/" + stron);
				koniecZrodla(w, teraz, false);
			} else {
				zaplanuj(w, Akcja.NASTEPNA, teraz);
			}
			return;
		}
		boolean uciete = !zrodlo.toFiltr() && stron >= Zrodlo.LIMIT_STRON_SZUKANIA;
		if (uciete) dziennik.blad(teraz, null, "serwer pokazał tylko pierwsze 2000 wyników", zrodlo.opis());
		koniecZrodla(w, teraz, !uciete && bezCeny == 0 && niepelnychStron <= 1);
	}

	private void koniecZrodla(Widok w, long teraz, boolean pelny) {
		zapiszZrodlo(teraz, pelny);
		stronWCyklu += przeczytanych;
		ofertWCyklu += ofertRazem;
		nieudaneZRzedu = 0;
		Zrodlo nastepne = kolejka.peek();
		if (zrodlo.toFiltr() && nastepne != null && nastepne.toFiltr()) {
			// kolejny filtr ustawiamy w tym samym oknie, bez komendy i zamykania
			zrodlo = kolejka.poll();
			zacznijZrodlo(teraz);
			akcja = Akcja.FILTR;
			ustawOpcje(w, teraz);
			return;
		}
		zamknijISkoncz(teraz);
	}

	private void zapiszZrodlo(long teraz, boolean pelny) {
		int nowe = 0;
		StringBuilder lista = new StringBuilder();
		List<Przedmiot> doSprawdzenia = new ArrayList<>();
		for (Przedmiot p : zrodlo.przedmioty) {
			if (!konfig.przedmioty.contains(p)) continue; // usunięty w trakcie skanu
			List<Oferta> jego = zebrane.getOrDefault(p, List.of());
			nowe += sledzik.skan(p, jego, teraz, pelny, "pelny");
			lista.append(lista.isEmpty() ? "" : ",").append(p.klucz).append(':').append(jego.size());
			if (pelny && jego.isEmpty() && zrodlo.toFiltr() && !p.sprawdzony) {
				// może przedmiot leży w innej kategorii - raz sprawdzamy wyszukiwarką
				p.sprawdzony = true;
				doSprawdzenia.add(p);
			}
			if (pelny && !jego.isEmpty() && !zrodlo.toFiltr() && p.sprawdzony && !p.bezFiltra) {
				p.bezFiltra = true;
				dziennik.linia("BEZ_FILTRA", teraz, p, "powod=filtr go nie pokazuje, a wyszukiwarka tak");
			}
			if (pelny) {
				p.ostatniSkan = teraz;
				p.widocznych = jego.size();
				p.najtaniejZaSztuke = jego.stream().mapToDouble(Oferta::zaSztuke).min().orElse(0);
			}
		}
		for (Zrodlo z : Zrodlo.planSzukania(doSprawdzenia)) {
			kolejka.addLast(z);
			zrodelWCyklu++;
		}
		// inne obserwowane przedmioty, które trafiły się po drodze
		for (Map.Entry<Przedmiot, List<Oferta>> e : zebrane.entrySet()) {
			if (!zrodlo.przedmioty.contains(e.getKey())) nowe += sledzik.skan(e.getKey(), e.getValue(), teraz, false, "pelny");
		}
		dziennik.linia("SKAN", teraz, null, "zrodlo=" + zrodlo.klucz(), "strony=" + strona + "/" + stron, "pelny=" + (pelny ? "tak" : "nie"),
				"wszystkich=" + ofertRazem, "nowych=" + nowe, niepelnychStron > 0 ? "niepelnych_stron=" + niepelnychStron : "",
				"ms=" + (teraz - poczatek), "przedmioty=" + lista);
	}

	// ---------- szybki skan ----------

	private void dalejSzybki(Widok w, long teraz) {
		boolean pierwszy = poprzedniSzybki.isEmpty();
		boolean wspolne = strefaSzybka.stream().anyMatch(poprzedniSzybki::contains);
		if (!pierwszy && !wspolne && strona < MAKS_STRON_SZYBKIEGO && strona < stron) {
			zaplanuj(w, Akcja.NASTEPNA, teraz);
			return;
		}
		int nowychNaRynku = 0;
		for (String k : strefaSzybka) if (!poprzedniSzybki.contains(k)) nowychNaRynku++;
		int nowe = 0;
		for (Map.Entry<Przedmiot, List<Oferta>> e : zebrane.entrySet()) nowe += sledzik.skan(e.getKey(), e.getValue(), teraz, false, "szybki");
		dziennik.linia("SZYBKI", teraz, null, "stron=" + przeczytanych, "ofert=" + ofertRazem,
				"nowych_na_rynku=" + (pierwszy ? "?" : nowychNaRynku), "nowych_moich=" + nowe,
				"ciaglosc=" + (pierwszy ? "?" : wspolne ? "tak" : "nie"), "ms=" + (teraz - poczatek));
		poprzedniSzybki = new HashSet<>(strefaSzybka);
		nastepnySzybki = poczatek + konfig.szybkiSkanSekundy * 1000L;
		nieudaneSortowania = 0;
		nieudaneZRzedu = 0;
		szybkich++;
		zamknijISkoncz(teraz);
	}

	// ---------- koniec zadania ----------

	private void zamknijISkoncz(long teraz) {
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + 50;
		gra.zamknij();
	}

	private void nieudany(long teraz, String opis, String szczegoly) {
		dziennik.blad(teraz, null, opis, (zrodlo == null ? "szybki skan" : zrodlo.opis()) + "; " + szczegoly);
		if (zrodlo == null) {
			nieudaneSortowania++;
			nastepnySzybki = teraz + (nieudaneSortowania >= 3 ? 30 * 60_000L : konfig.szybkiSkanSekundy * 1000L);
		} else {
			if (przeczytanych > 0) zapiszZrodlo(teraz, false);
			boolean filtr = zrodlo.toFiltr() && przeczytanych == 0 && akcja == Akcja.FILTR;
			if (filtr && !filtrDzialal) {
				// żaden filtr jeszcze nie zadziałał, więc od razu przechodzimy na wyszukiwarkę
				if (bledyFiltrow.merge("", 1, Integer::sum) >= 2) {
					bezFiltrow = true;
					dziennik.linia("FILTRY_WYLACZONE", teraz, null, "powod=" + opis);
					kolejka.clear();
					kolejka.addAll(plan());
					zrodelWCyklu = kolejka.size();
				} else {
					kolejka.addFirst(zrodlo);
				}
			} else if (filtr && bledyFiltrow.merge(zrodlo.klucz(), 1, Integer::sum) >= 2) {
				// filtr nie działa - te przedmioty przejmie wyszukiwarka
				zepsuteFiltry.add(zrodlo.klucz());
				dziennik.linia("FILTR_WYLACZONY", teraz, null, "zrodlo=" + zrodlo.klucz());
				for (Zrodlo z : Zrodlo.planSzukania(zrodlo.przedmioty)) kolejka.addLast(z);
			} else if (filtr) {
				kolejka.addFirst(zrodlo);
			} else {
				nieudanychWCyklu++;
			}
		}
		if (zrodlo == null || akcja != Akcja.FILTR) nieudaneZRzedu++;
		long czekaj = Math.min(60_000, 1_000L << Math.min(6, Math.max(0, nieudaneZRzedu - 1)));
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + czekaj;
		status = "Błąd: " + opis + " - czekam " + czekaj / 1000 + " s";
		if (gra.widok() != null) gra.zamknij();
	}
}
