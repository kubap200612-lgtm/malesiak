package pl.creators.rynekbot.rdzen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Steruje oknem rynku. Ma dwa zajęcia:
 * <ul>
 * <li>PILNOWANIE - bez przerwy odświeża najnowsze oferty całego rynku,</li>
 * <li>ANALIZA - od najtańszych czyta oferty obserwowanych przedmiotów; raz na jakiś czas czyta wszystkie strony.</li>
 * </ul>
 * Klika TYLKO przyciski: zmianę strony, sortowanie, "Filtruj według ..." i "Zrestartuj ustawienia". Przed każdym
 * kliknięciem sprawdza nazwę przycisku, więc nie może nic kupić.
 */
public final class Skaner {
	private enum Stan { WOLNY, CZEKA, PAUZA }

	private enum Akcja { OTWORZ, NASTEPNA, POPRZEDNIA, FILTR, SORTOWANIE, RESET }

	/** Jedno zadanie analizy: skąd czytać i czy do samego końca. */
	private record Zadanie(Zrodlo zrodlo, boolean calosc) {
	}

	/** Oferta, której zniknięcie zauważono na liście najnowszych i czeka na potwierdzenie. */
	private record Podejrzana(Przedmiot p, Oferta o, String klucz, String starsza, long od) {
	}

	private record Widziana(Przedmiot p, Oferta o) {
	}

	private static final int NA_STRONIE_SZUKANIE = 36;
	private static final int NA_STRONIE_RYNEK = 35;
	private static final long SPOKOJ = 100;
	private static final long SPOKOJ_PUSTE = 400;
	private static final int MAKS_PONOWIEN = 2;
	/** Ile najtańszych ofert przedmiotu wystarczy do poznania ceny. */
	static final int ILE_NAJTANSZYCH = 15;
	/** Ile stron pełnych odczytów najwyżej w jednym cyklu, żeby nie zabierały czasu pilnowaniu. */
	private static final int BUDZET_CALOSCI = 80;
	private static final long KAWALEK_ANALIZY = 20_000;
	private static final long KAWALEK_PILNOWANIA = 20_000;
	/** Najmniejszy odstęp między odświeżeniami przy pilnowaniu. */
	private static final long ODSTEP_PILNOWANIA = 400;
	private static final long SESJA_PILNOWANIA = 60_000;
	/** Oferta tańsza od rynku o co najmniej tyle trafia do dziennika jako okazja. */
	private static final double PROG_OKAZJI = 0.85;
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
	private int awarie;

	// ----- analiza
	private final Deque<Zadanie> kolejka = new ArrayDeque<>();
	private final Set<String> zepsuteFiltry = new HashSet<>();
	private final Map<String, Integer> bledyFiltrow = new HashMap<>();
	private final Map<String, Long> ostatniaCalosc = new HashMap<>();
	private final Map<String, Integer> stronZrodla = new HashMap<>();
	private boolean filtrDzialal;
	private boolean bezFiltrow;
	/** Serwer pokazuje przycisk następnej strony także na ostatniej stronie. */
	private boolean przyciskZawsze;
	private boolean trwaCykl;
	private boolean pilny;
	private long nastepnyCykl;
	private long poczatekCyklu;
	private long czasAnalizy;
	private int zadanWCyklu;
	private int calychWCyklu;
	private int stronWCyklu;
	private int ofertWCyklu;
	private int nieudanychWCyklu;
	private long poczatekKawalka;
	private boolean wAnalizie;

	// ----- komendy: serwer nie pozwala wysyłać ich jedna po drugiej
	private long ostatniaKomenda;
	private long odstepKomend = 1_200;

	// ----- bieżące zadanie; null = pilnowanie najnowszych
	private Zadanie zadanie;
	private Zrodlo zrodlo;
	private long poczatek;
	private long poczatekStrony;

	// ----- oczekiwanie na odpowiedź serwera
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

	// ----- ustawianie filtra i sortowania
	private int klikniecFiltra;
	private int klikniecSortowania;
	private boolean musiKliknacFiltr;
	private boolean resetProbowany;
	private boolean bezSortowania;
	private int ostatniPrzycisk;
	private boolean odwrocPrzycisk;

	// ----- czytanie stron
	private int strona;
	private int stron;
	private int przeczytanych;
	private int ofertRazem;
	private int bezCeny;
	private int niepelnychStron;
	private double ostatniaCena;
	private boolean zlaKolejnosc;
	private Map<Przedmiot, List<Oferta>> zebrane = new LinkedHashMap<>();

	// ----- pilnowanie
	private long pilnujDo;
	private long pilnowanieOd;
	private long nastepnePilnowanie;
	private int bledyPilnowania;
	private int odczytow;
	private int noweNaRynku;
	/** Nowe oferty zauważone na pierwszej stronie po samym przerzuceniu stron, bez otwierania rynku od nowa. */
	private int noweZPrzerzucania;
	private int noweMoje;
	private int szybkichZnikniec;
	private int luk;
	private boolean stronyNieOdswiezaja;
	/** Rynek otwieramy na nowo tylko po to, żeby odświeżyć listę - to nadal ta sama sesja. */
	private boolean ciagDalszy;
	private long ostatniOdczyt;
	private int noweWPoprzedniej = -1;
	private int odczytowWPoprzedniej;
	private final LinkedHashSet<String> znaneKlucze = new LinkedHashSet<>();
	private List<String> poprzedniaLista = List.of();
	private final Map<String, Widziana> mojeNaLiscie = new HashMap<>();
	private List<Podejrzana> podejrzane = new ArrayList<>();

	public int cykli;
	public long ostatniCyklMs;
	public int odczytowRazem;
	public int okazji;
	public String ostatniaOkazja = "";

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
		return trwaCykl ? "Analiza: " + (zadanWCyklu - kolejka.size()) + " z " + zadanWCyklu : "";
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
		zadanie = null;
		zrodlo = null;
		trwaCykl = false;
		pilny = false;
		nastepnaAkcja = teraz;
		nastepnyCykl = teraz;
		nastepnePilnowanie = teraz;
		pilnujDo = teraz;
		wAnalizie = false;
		nieudaneZRzedu = 0;
		awarie = 0;
		bledyPilnowania = 0;
		zepsuteFiltry.clear();
		bledyFiltrow.clear();
		bezFiltrow = false;
		filtrDzialal = false;
		przyciskZawsze = false;
		stronyNieOdswiezaja = false;
		noweWPoprzedniej = -1;
		for (Przedmiot p : konfig.przedmioty) {
			p.sprawdzony = p.bezFiltra = false;
			p.ostatniSkan = 0;
		}
		zapomnijListe();
		znaneKlucze.clear();
		tempo.ping(gra.ping());
		status = "Start";
		dziennik.linia("START", teraz, null, "przedmiotow=" + konfig.przedmioty.size(), "ceny_co_min=" + konfig.cyklMinuty,
				"calosc_co_min=" + konfig.caloscMinuty, "najnowsze=" + (konfig.najnowsze ? "tak" : "nie"), "tempo=" + konfig.tempo,
				"ping=" + gra.ping());
	}

	public void stop(long teraz, String powod) {
		if (!dziala) return;
		boolean mojeOkno = stan != Stan.WOLNY && gra.widok() != null;
		if (stan != Stan.WOLNY && zadanie == null) zapiszPilnowanie(teraz);
		dziala = false;
		stan = Stan.WOLNY;
		status = "Zatrzymany" + (powod.isEmpty() ? "" : " (" + powod + ")");
		dziennik.linia("STOP", teraz, null, "powod=" + (powod.isEmpty() ? "uzytkownik" : powod));
		dziennik.zrzuc();
		if (mojeOkno) gra.zamknij();
	}

	/** Błąd w kodzie nie zatrzymuje bota od razu: zamyka okno i próbuje dalej. */
	public void awaria(long teraz) {
		if (++awarie >= 5) {
			stop(teraz, "powtarzający się błąd programu");
			return;
		}
		stan = Stan.WOLNY;
		zadanie = null;
		zrodlo = null;
		nastepnaAkcja = teraz + 5_000;
		status = "Błąd programu - wracam za 5 s";
		if (gra.widok() != null) gra.zamknij();
	}

	/** Wiadomość z czatu - szukamy tylko informacji, że komenda lub kliknięcie zostały odrzucone. */
	public void czat(String wiadomosc, long teraz) {
		if (!dziala || stan != Stan.CZEKA || teraz - wyslano > 2_000) return;
		if (wiadomosc.length() > 150 || !ODMOWA.matcher(Tekst.norm(wiadomosc)).find()) return;
		dziennik.linia("ODMOWA", teraz, null, "tresc=" + wiadomosc, "akcja=" + akcja, "odstep=" + odstepKomend);
		if (akcja == Akcja.OTWORZ) odstepKomend = Math.min(6_000, odstepKomend + 500);
		else tempo.zgubione();
	}

	/** Po dodaniu lub zmianie przedmiotu nie czekamy na zaplanowaną analizę. */
	public void zmienionoPrzedmioty() {
		nastepnyCykl = 0;
		pilny = trwaCykl;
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

	// ---------- wybór zajęcia ----------

	private boolean pilnowanieDostepne(long teraz) {
		return konfig.najnowsze && teraz >= nastepnePilnowanie;
	}

	/** Czy teraz kolej na analizę. Analiza i pilnowanie zmieniają się co kilkanaście sekund. */
	private boolean kolejNaAnalize(long teraz) {
		if (!trwaCykl && teraz >= nastepnyCykl) zacznijCykl(teraz);
		if (trwaCykl && kolejka.isEmpty()) zakonczCykl(teraz);
		return !kolejka.isEmpty() && (teraz >= pilnujDo || !pilnowanieDostepne(teraz));
	}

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
		boolean analiza = kolejNaAnalize(teraz);
		if (!analiza && !pilnowanieDostepne(teraz)) {
			status = "Następna analiza za " + Math.max(0, (nastepnyCykl - teraz + 999) / 1000) + " s";
			return;
		}
		if (teraz - ostatniaKomenda < odstepKomend) return;
		if (analiza) {
			zacznij(kolejka.poll(), teraz, false);
		} else {
			zacznij(null, teraz, false);
		}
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

	/** @param wTymOknie true, gdy filtr zmieniamy w już otwartym oknie rynku */
	private void zacznij(Zadanie z, long teraz, boolean wTymOknie) {
		zadanie = z;
		zrodlo = z == null ? null : z.zrodlo();
		poczatek = teraz;
		poczatekStrony = teraz;
		strona = 0;
		stron = 0;
		przeczytanych = 0;
		klikniecFiltra = 0;
		klikniecSortowania = 0;
		musiKliknacFiltr = wTymOknie;
		resetProbowany = false;
		bezSortowania = false;
		odwrocPrzycisk = false;
		ofertRazem = 0;
		bezCeny = 0;
		niepelnychStron = 0;
		ostatniaCena = 0;
		zlaKolejnosc = false;
		zebrane = new LinkedHashMap<>();
		if (z != null && !wAnalizie) poczatekKawalka = teraz;
		wAnalizie = z != null;
		if (z == null && teraz - ostatniOdczyt > 10_000) zapomnijListe();
		if (z == null && !ciagDalszy) {
			pilnowanieOd = teraz;
			odczytow = 0;
			noweNaRynku = 0;
			noweZPrzerzucania = 0;
			noweMoje = 0;
			szybkichZnikniec = 0;
			luk = 0;
		}
		ciagDalszy = false;
		status = opisZadania();
	}

	private String opisZadania() {
		if (zadanie == null) return "Pilnuję najnowszych ofert";
		return (zadanie.calosc() ? "Czytam wszystko: " : "Sprawdzam ceny: ") + zrodlo.opis();
	}

	private void zacznijCykl(long teraz) {
		trwaCykl = true;
		poczatekCyklu = teraz;
		czasAnalizy = 0;
		stronWCyklu = 0;
		ofertWCyklu = 0;
		nieudanychWCyklu = 0;
		tempo.nowyCykl();
		kolejka.clear();
		kolejka.addAll(rozdziel(plan(), teraz));
		zadanWCyklu = kolejka.size();
	}

	/** Pełne odczyty rozkładamy na kilka cykli, zaczynając od najdawniej czytanych źródeł. */
	private List<Zadanie> rozdziel(List<Zrodlo> plan, long teraz) {
		List<Zrodlo> zalegle = new ArrayList<>(plan);
		zalegle.removeIf(z -> teraz - ostatniaCalosc.getOrDefault(z.klucz(), 0L) < konfig.caloscMinuty * 60_000L);
		zalegle.sort((a, b) -> Long.compare(ostatniaCalosc.getOrDefault(a.klucz(), 0L), ostatniaCalosc.getOrDefault(b.klucz(), 0L)));
		Set<String> cale = new HashSet<>();
		int budzet = BUDZET_CALOSCI;
		for (Zrodlo z : zalegle) {
			int koszt = stronZrodla.getOrDefault(z.klucz(), 10);
			if (!cale.isEmpty() && koszt > budzet) continue;
			cale.add(z.klucz());
			budzet -= koszt;
		}
		calychWCyklu = cale.size();
		List<Zadanie> wynik = new ArrayList<>();
		for (Zrodlo z : plan) wynik.add(new Zadanie(z, cale.contains(z.klucz())));
		return wynik;
	}

	private void zakonczCykl(long teraz) {
		trwaCykl = false;
		cykli++;
		ostatniCyklMs = teraz - poczatekCyklu;
		nastepnyCykl = pilny ? teraz : Math.max(teraz + 1_000, poczatekCyklu + konfig.cyklMinuty * 60_000L);
		pilny = false;
		StringBuilder pominiete = new StringBuilder();
		for (Przedmiot p : konfig.przedmioty) {
			if (p.ostatniSkan < poczatekCyklu) pominiete.append(pominiete.isEmpty() ? "" : ", ").append(p.pelnaNazwa());
		}
		dziennik.linia("CYKL", teraz, null, "zrodel=" + zadanWCyklu, "calych=" + calychWCyklu, "nieudanych=" + nieudanychWCyklu,
				"stron=" + stronWCyklu, "ofert=" + ofertWCyklu, "ms=" + ostatniCyklMs, "analiza_ms=" + czasAnalizy, "ping=" + gra.ping(),
				"odpowiedz_ms=" + tempo.odpowiedzMs(), "przerwa_ms=" + tempo.przerwa(konfig.tempo), "strona_ms=" + tempo.naStroneMs(),
				"sprawdzone=" + sprawdzonych() + "/" + konfig.przedmioty.size(), pominiete.isEmpty() ? "" : "pominiete=" + pominiete);
	}

	/** Ile przedmiotów bot już sprawdził od włączenia. */
	public int sprawdzonych() {
		int n = 0;
		for (Przedmiot p : konfig.przedmioty) if (p.ostatniSkan > 0) n++;
		return n;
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

	private static boolean ustawiajaca(Akcja a) {
		return a != Akcja.NASTEPNA && a != Akcja.POPRZEDNIA;
	}

	private void czeka(long teraz) {
		Widok w = gra.widok();
		if (w == null) {
			if ((akcja != Akcja.OTWORZ || zmierzone) && sprawdzZamkniecie(teraz)) return;
			if (teraz - wyslano > Math.max(tempo.limit(), akcja == Akcja.OTWORZ ? 2_500 : 0)) brakOdpowiedzi(null, teraz);
			return;
		}
		zamknieteOd = 0;
		int[] nr = numer(w);
		if (!zmierzone) {
			if (!odpowiedzial(w, nr)) {
				if (teraz - wyslano > tempo.limit()) brakOdpowiedzi(w, teraz);
				return;
			}
			zmierzone = true;
			tempo.odpowiedz(teraz - wyslano);
			if (akcja == Akcja.OTWORZ && ponowien == 0) odstepKomend = Math.max(1_200, odstepKomend - 20);
			if (ustawiajaca(akcja) && w.syncId() == przedSync) {
				staryTytul = w.syncId();
				nr = null;
			}
		}
		if (ustawiajaca(akcja)) {
			// po drodze do właściwego filtra i sortowania nie trzeba czekać na oferty
			Akcja brakuje = coUstawic(w);
			if (brakuje != null) {
				ustaw(w, brakuje, teraz);
				return;
			}
		}
		if (gotowa(w, nr, teraz)) strona(w, nr, teraz);
	}

	/** Strona z tytułu albo null, gdy opcję zmieniono bez otwierania okna na nowo i tytuł jest jeszcze stary. */
	private int[] numer(Widok w) {
		return w.syncId() == staryTytul ? null : Parser.strona(w.tytul());
	}

	private boolean odpowiedzial(Widok w, int[] nr) {
		return switch (akcja) {
			case OTWORZ -> w.syncId() != przedSync && znajdz(w, Akcja.SORTOWANIE) != null;
			case NASTEPNA, POPRZEDNIA -> nr != null && przedStrona > 0 ? nr[0] != przedStrona : !odcisk(w).equals(przedOferty);
			case FILTR, SORTOWANIE -> {
				Pozycja p = znajdz(w, akcja);
				yield p != null && !stanPrzycisku(p).equals(przedOpcje);
			}
			case RESET -> znajdz(w, Akcja.SORTOWANIE) != null && !filtrWlaczony(w);
		};
	}

	/** Czy strona jest wczytana w całości. Pełna strona oznacza, że nie trzeba na nic czekać. */
	private boolean gotowa(Widok w, int[] nr, long teraz) {
		if (zmianaOd == 0) zmianaOd = teraz;
		int ofert = 0;
		for (Pozycja p : w.pozycje()) if (toOferta(w, p)) ofert++;
		boolean zmianaOpcji = ustawiajaca(akcja) && akcja != Akcja.OTWORZ;
		if (!zmianaOpcji && nr != null && nr[0] < nr[1] && ofert >= naStronie()) return true;
		String oferty = odcisk(w);
		if (!oferty.equals(ostatniOdcisk)) {
			ostatniOdcisk = oferty;
			spokojOd = teraz;
		}
		// po kliknięciu filtra lub sortowania przez chwilę mogą być jeszcze stare oferty
		if (zmianaOpcji && oferty.equals(przedOferty) && teraz - zmianaOd < 600) return false;
		boolean podejrzana = nr != null && nr[0] < nr[1] && ofert < naStronie();
		long spokoj = ofert == 0 ? SPOKOJ_PUSTE : podejrzana ? 3 * SPOKOJ : SPOKOJ;
		return teraz - spokojOd >= spokoj || teraz - zmianaOd > 2_500;
	}

	private int naStronie() {
		return zrodlo != null && !zrodlo.toFiltr() ? NA_STRONIE_SZUKANIE : NA_STRONIE_RYNEK;
	}

	private void brakOdpowiedzi(Widok w, long teraz) {
		if (akcja == Akcja.OTWORZ) {
			if (teraz - ostatniaKomenda < odstepKomend) return;
			if (w != null) {
				nieudany(teraz, "to nie wygląda na okno rynku", w.tytul());
			} else if (ponowien < MAKS_PONOWIEN) {
				ponowien++;
				odstepKomend = Math.min(6_000, odstepKomend + 300);
				otworz(teraz);
			} else {
				nieudany(teraz, "rynek się nie otworzył", "odstęp komend " + odstepKomend + " ms");
			}
			return;
		}
		tempo.zgubione();
		if (ponowien < MAKS_PONOWIEN && w != null && w.syncId() == przedSync) {
			// ten sam przycisk w tym samym oknie; gra mogła go chwilowo ukryć po poprzednim kliknięciu
			ponowien++;
			if (akcja == Akcja.FILTR && ponowien == MAKS_PONOWIEN) {
				odwrocPrzycisk = !odwrocPrzycisk;
				ostatniPrzycisk = 1 - ostatniPrzycisk;
			}
			gra.kliknij(w.syncId(), przedSlot, ostatniPrzycisk);
			oczekuj(akcja, teraz);
			return;
		}
		if (akcja == Akcja.NASTEPNA && zrodlo != null && w != null && strona == stron) {
			przyciskZawsze = true;
			dalej(w, teraz);
			return;
		}
		if (akcja == Akcja.SORTOWANIE && zrodlo != null && w != null) {
			// bez sortowania też się da, tylko trzeba przeczytać wszystkie strony
			dziennik.blad(teraz, null, "sortowanie nie zareagowało", zrodlo.opis());
			bezSortowania = true;
			zmierzone = true;
			zmianaOd = 0;
			return;
		}
		if (akcja == Akcja.RESET && w != null) {
			zmierzone = true;
			zmianaOd = 0;
			return;
		}
		nieudany(teraz, switch (akcja) {
			case FILTR -> "filtr nie zareagował";
			case SORTOWANIE -> "sortowanie nie zareagowało";
			default -> "strona się nie zmieniła";
		}, "strona " + strona + "/" + stron + ", limit " + tempo.limit() + " ms");
	}

	/** Zwraca true, gdy przerwano skan. */
	private boolean sprawdzZamkniecie(long teraz) {
		if (zamknieteOd == 0) zamknieteOd = teraz;
		if (teraz - zamknieteOd < 700) return false;
		if (zadanie != null) kolejka.addFirst(zadanie);
		else zapiszPilnowanie(teraz);
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + 15_000;
		status = "Okno zamknięte - wrócę za 15 s";
		return true;
	}

	// ---------- klikanie ----------

	private void zaplanuj(Widok w, Akcja a, long teraz, long przerwa) {
		akcja = a;
		stan = Stan.PAUZA;
		zamknieteOd = 0;
		ponowien = 0;
		nastepnaAkcja = teraz + przerwa;
		if (przerwa <= 0) klik(w, teraz);
	}

	private void pauza(long teraz) {
		Widok w = gra.widok();
		if (w == null) {
			sprawdzZamkniecie(teraz);
			return;
		}
		zamknieteOd = 0;
		if (teraz >= nastepnaAkcja) klik(w, teraz);
	}

	private void klik(Widok w, long teraz) {
		Pozycja cel = znajdz(w, akcja);
		if (cel == null) {
			nieudany(teraz, "nie widzę przycisku", akcja.name() + ", strona " + strona + "/" + stron);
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
				case RESET -> n.contains("zrestartuj ustawienia");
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

	private static String wybrana(Pozycja p) {
		String w = null;
		for (Map.Entry<String, Boolean> e : opcje(p).entrySet()) {
			if (!e.getValue()) continue;
			if (w != null) return null;
			w = e.getKey();
		}
		return w;
	}

	/** Czy któryś filtr kategorii jest włączony (przy pilnowaniu mają być wszystkie oferty). */
	private static boolean filtrWlaczony(Widok w) {
		for (Pozycja p : w.pozycje()) {
			if (!dolnyRzad(w, p) && p.slot() % 9 == 0 && Tekst.norm(p.nazwa()).contains("filtruj") && wybrana(p) != null) return true;
		}
		return false;
	}

	private String cel(Akcja a) {
		return a == Akcja.FILTR ? zrodlo.opcja : zadanie == null ? "najnowsz" : "najnizsz";
	}

	/** Co jeszcze trzeba przełączyć, zanim zaczniemy czytać: najpierw filtr, potem sortowanie. */
	private Akcja coUstawic(Widok w) {
		if (zadanie == null && !resetProbowany && filtrWlaczony(w)) return Akcja.RESET;
		if (zrodlo != null && zrodlo.toFiltr() && (musiKliknacFiltr || !ustawiona(w, Akcja.FILTR))) return Akcja.FILTR;
		if (!bezSortowania && !ustawiona(w, Akcja.SORTOWANIE)) return Akcja.SORTOWANIE;
		return null;
	}

	private boolean ustawiona(Widok w, Akcja a) {
		Pozycja p = znajdz(w, a);
		String jest = p == null ? null : wybrana(p);
		return jest != null && jest.startsWith(cel(a));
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

	private void ustaw(Widok w, Akcja a, long teraz) {
		Pozycja p = znajdz(w, a);
		if (a == Akcja.RESET) {
			resetProbowany = true;
			if (p == null) {
				dziennik.blad(teraz, null, "przy pilnowaniu włączony jest filtr i nie widzę resetu", w.tytul());
				return; // w następnym ticku pominiemy reset
			}
			zaplanuj(w, a, teraz, tempo.przerwa(konfig.tempo));
			return;
		}
		if (p == null) {
			akcja = a;
			nieudany(teraz, "nie widzę przycisku", a + " " + opisZadania());
			return;
		}
		Map<String, Boolean> lista = opcje(p);
		dziennik.probka(teraz, "opcje " + Tekst.norm(p.nazwa()) + " [" + wybrana(p) + "]", p);
		boolean jest = lista.keySet().stream().anyMatch(o -> o.startsWith(cel(a)));
		int klikniec = a == Akcja.FILTR ? klikniecFiltra : klikniecSortowania;
		if (!jest || klikniec >= lista.size() + 3) {
			if (a == Akcja.SORTOWANIE && zadanie != null) {
				dziennik.blad(teraz, null, "nie udało się ustawić sortowania od najtańszych", lista.toString());
				bezSortowania = true;
				return;
			}
			akcja = a;
			nieudany(teraz, jest ? "nie udało się ustawić opcji" : "nie ma takiej opcji", cel(a) + " w " + lista);
			return;
		}
		if (a == Akcja.FILTR) {
			klikniecFiltra++;
			musiKliknacFiltr = false;
		} else {
			klikniecSortowania++;
		}
		status = opisZadania() + " - ustawiam " + (a == Akcja.FILTR ? "filtr" : "sortowanie");
		zaplanuj(w, a, teraz, tempo.przerwa(konfig.tempo));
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
		double cena = p.opis().isEmpty() ? -1 : Parser.cena(p.opis(), p.ilosc());
		if (cena < 0) return null;
		String nick = Parser.sprzedawca(p.opis());
		Parser.Czas c = Parser.wystawiono(p.opis(), teraz, dziennik.strefa());
		long reszta = c.wzgledny() ? Math.max(1_000, (c.ms() + Parser.DOBA - teraz + 500) / 1000 * 1000) : 0;
		StringBuilder cechy = new StringBuilder();
		for (String l : p.opis()) {
			String s = Tekst.czysty(l);
			if (s.contains("Wystawi")) break;
			if (s.matches(".*\\d+ ?%.*") && s.length() < 60) cechy.append(cechy.isEmpty() ? "" : " + ").append(Dziennik.pole(s));
		}
		return new Oferta(nick, p.ilosc(), cena, c.ms(), reszta, p.zaklecia(), cechy.toString(), nick.equalsIgnoreCase(gra.mojNick()));
	}

	/** Dopisuje ofertę do obserwowanych przedmiotów, do których pasuje. */
	private void dopasuj(Pozycja p, Oferta o, long teraz) {
		for (Przedmiot x : konfig.przedmioty) {
			if (!x.pasuje(p)) continue;
			String opis = String.join(" | ", p.opis());
			if (o == null) {
				bezCeny++;
				dziennik.blad(teraz, x, "nie odczytano ceny", p.nazwa() + " | " + opis);
				continue;
			}
			if (x.podpiszZ(p)) dziennik.linia("PODPIS", teraz, x);
			dziennik.probka(teraz, "oferta " + x.klucz, p);
			if (o.nick().equals("?")) dziennik.blad(teraz, x, "nie odczytano nicku", opis);
			if (o.wystawiono() == 0) dziennik.blad(teraz, x, "nie odczytano czasu wystawienia", opis);
			else if (o.wystawiono() > teraz + 5 * 60_000) dziennik.blad(teraz, x, "czas wystawienia z przyszłości (inna strefa czasowa?)", opis);
			x.maksIlosc = Math.max(x.maksIlosc, o.ilosc());
			zebrane.computeIfAbsent(x, k -> new ArrayList<>()).add(o);
		}
	}

	private void strona(Widok w, int[] nr, long teraz) {
		for (Pozycja p : w.pozycje()) {
			if (dolnyRzad(w, p)) dziennik.probka(teraz, "przycisk " + Tekst.norm(p.nazwa()), p);
		}
		if (zadanie == null) {
			obejrzyj(w, nr, teraz);
			return;
		}
		int oczekiwana = strona + 1;
		int jest = nr == null ? oczekiwana : nr[0];
		if (nr != null) stron = nr[1];
		if (jest > oczekiwana && znajdz(w, Akcja.POPRZEDNIA) != null) {
			// spóźniona odpowiedź i dwa kliknięcia - wracamy po pominiętą stronę
			zaplanuj(w, Akcja.POPRZEDNIA, teraz, tempo.przerwa(konfig.tempo));
			return;
		}
		if (zrodlo.toFiltr()) filtrDzialal = true;
		strona = jest;
		przeczytanych++;
		if (przeczytanych > 1) tempo.strona(teraz - poczatekStrony);
		poczatekStrony = teraz;
		int ofert = 0;
		for (Pozycja p : wKolejnosci(w)) {
			Oferta o = oferta(p, teraz);
			if (o != null) {
				ofert++;
				// strona mogła się przesunąć o jedną ofertę, dlatego porównujemy z małym zapasem
				if (o.cena() < ostatniaCena * 0.98 - 1) zlaKolejnosc = true;
				ostatniaCena = Math.max(ostatniaCena, o.cena());
			}
			dopasuj(p, o, teraz);
		}
		ofertRazem += ofert;
		if (nr != null && nr[0] < nr[1] && ofert < naStronie()) niepelnychStron++;
		dalej(w, teraz);
	}

	private static List<Pozycja> wKolejnosci(Widok w) {
		List<Pozycja> l = new ArrayList<>();
		for (Pozycja p : w.pozycje()) if (!dolnyRzad(w, p)) l.add(p);
		l.sort((a, b) -> Integer.compare(a.slot(), b.slot()));
		return l;
	}

	private boolean posortowane() {
		return !bezSortowania && !zlaKolejnosc;
	}

	private void dalej(Widok w, long teraz) {
		status = opisZadania() + " (" + strona + "/" + (stron > 0 ? stron : "?") + ")";
		// tytuł okna bywa nieaktualny po zmianie filtra, więc liczy się też sam przycisk
		boolean sa = stron > strona || !przyciskZawsze && znajdz(w, Akcja.NASTEPNA) != null;
		if (sa && !zadanie.calosc() && posortowane() && dosc()) {
			koniecZadania(w, teraz, ostatniaCena, false);
		} else if (sa && strona >= konfig.maksStron) {
			dziennik.blad(teraz, null, "za dużo stron, skan niepełny", zrodlo.opis() + " " + strona + "/" + stron);
			koniecZadania(w, teraz, 0, false);
		} else if (sa) {
			zaplanuj(w, Akcja.NASTEPNA, teraz, tempo.przerwa(konfig.tempo));
		} else {
			koniecZadania(w, teraz, Double.POSITIVE_INFINITY, true);
		}
	}

	/**
	 * Czy znamy już najtańsze oferty wszystkich przedmiotów. Lista idzie po cenie całej oferty, więc taniej za sztukę
	 * może być jeszcze tylko w dużym pakiecie - sprawdzamy, czy nawet największy pakiet nie wypadłby już drożej.
	 */
	private boolean dosc() {
		for (Przedmiot p : zrodlo.przedmioty) {
			if (p.widocznych >= 0 && p.widocznych < ILE_NAJTANSZYCH) continue; // rzadki - czytany w całości i pilnowany
			List<Oferta> l = zebrane.getOrDefault(p, List.of());
			if (l.size() < ILE_NAJTANSZYCH) return false;
			// dopóki nie znamy największych pakietów, nie wiemy, czy dalej nie leży coś tańszego za sztukę
			if (p.widocznych < 0 && l.stream().anyMatch(o -> o.ilosc() > 1)) return false;
			double prog = l.stream().mapToDouble(Oferta::zaSztuke).sorted().skip(ILE_NAJTANSZYCH - 1).findFirst().orElse(0);
			if (ostatniaCena / p.maksIlosc < prog) return false;
		}
		return true;
	}

	private void koniecZadania(Widok w, long teraz, double doCeny, boolean doKonca) {
		boolean uciete = !zrodlo.toFiltr() && stron >= Zrodlo.LIMIT_STRON_SZUKANIA;
		if (uciete) dziennik.blad(teraz, null, "serwer pokazał tylko pierwsze 2000 wyników", zrodlo.opis());
		if (uciete || bezCeny > 0 || niepelnychStron > 1) doCeny = 0;
		zapiszZadanie(teraz, doCeny);
		if (doKonca) {
			ostatniaCalosc.put(zrodlo.klucz(), teraz);
			stronZrodla.put(zrodlo.klucz(), strona);
		}
		stronWCyklu += przeczytanych;
		ofertWCyklu += ofertRazem;
		czasAnalizy += teraz - poczatek;
		nieudaneZRzedu = 0;
		if (teraz - poczatekKawalka >= KAWALEK_ANALIZY) pilnujDo = teraz + KAWALEK_PILNOWANIA;
		nastepneZajecie(w, teraz);
	}

	/** Po skończonym zadaniu: kolejny filtr ustawiamy w tym samym oknie, w innym przypadku otwieramy je na nowo. */
	private void nastepneZajecie(Widok w, long teraz) {
		boolean oknoRynku = zrodlo == null || zrodlo.toFiltr();
		if (kolejNaAnalize(teraz) && oknoRynku && kolejka.peek().zrodlo().toFiltr()) {
			zacznij(kolejka.poll(), teraz, true);
			ustaw(w, Akcja.FILTR, teraz);
			return;
		}
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + 50;
		gra.zamknij();
	}

	private void zapiszZadanie(long teraz, double doCeny) {
		boolean pelny = doCeny == Double.POSITIVE_INFINITY;
		int nowe = 0;
		StringBuilder lista = new StringBuilder();
		List<Przedmiot> doSprawdzenia = new ArrayList<>();
		for (Przedmiot p : zrodlo.przedmioty) {
			if (!konfig.przedmioty.contains(p)) continue; // usunięty w trakcie skanu
			List<Oferta> jego = zebrane.getOrDefault(p, List.of());
			nowe += sledzik.skan(p, jego, teraz, doCeny, "").size();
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
			if (doCeny > 0) p.ostatniSkan = teraz;
			if (pelny) p.widocznych = jego.size();
			if (doCeny > 0 && (pelny || !jego.isEmpty())) {
				p.najtaniejZaSztuke = jego.stream().mapToDouble(Oferta::zaSztuke).min().orElse(0);
			}
		}
		for (Zrodlo z : Zrodlo.planSzukania(doSprawdzenia)) {
			kolejka.addLast(new Zadanie(z, true));
			zadanWCyklu++;
		}
		// inne obserwowane przedmioty, które trafiły się po drodze
		for (Map.Entry<Przedmiot, List<Oferta>> e : zebrane.entrySet()) {
			if (!zrodlo.przedmioty.contains(e.getKey())) nowe += sledzik.skan(e.getKey(), e.getValue(), teraz, 0, "").size();
		}
		dziennik.linia("SKAN", teraz, null, "zrodlo=" + zrodlo.klucz(), "strony=" + strona + "/" + stron,
				"pelny=" + (pelny ? "tak" : doCeny > 0 ? "do_ceny" : "nie"), pelny || doCeny <= 0 ? "" : "do=" + Tekst.liczba(doCeny),
				"wszystkich=" + ofertRazem, "nowych=" + nowe, niepelnychStron > 0 ? "niepelnych_stron=" + niepelnychStron : "",
				posortowane() ? "" : "bez_sortowania=tak", "ms=" + (teraz - poczatek), "przedmioty=" + lista);
	}

	// ---------- pilnowanie najnowszych ofert ----------

	private void zapomnijListe() {
		poprzedniaLista = List.of();
		mojeNaLiscie.clear();
		podejrzane = new ArrayList<>();
	}

	private void obejrzyj(Widok w, int[] nr, long teraz) {
		int str = nr == null ? 1 : nr[0];
		stron = nr == null ? 0 : nr[1];
		odczytow++;
		odczytowRazem++;
		bledyPilnowania = 0;
		nieudaneZRzedu = 0;
		zebrane = new LinkedHashMap<>();
		List<String> lista = new ArrayList<>();
		Map<String, Widziana> moje = new HashMap<>();
		boolean wspolne = false;
		int nowe = 0;
		int dawneNowe = 0;
		boolean pierwszyOdczyt = znaneKlucze.isEmpty();
		for (Pozycja p : wKolejnosci(w)) {
			Oferta o = oferta(p, teraz);
			if (o != null) {
				String k = p.id() + "|" + p.styl() + "|" + o.grupa();
				lista.add(k);
				String zCzasem = k + "|" + (o.wzgledny() ? 0 : o.wystawiono());
				if (znaneKlucze.add(zCzasem)) {
					nowe++;
					if (!o.wzgledny() && o.wystawiono() > 0 && o.wystawiono() < ostatniOdczyt - 5_000) dawneNowe++;
				} else {
					wspolne = true;
				}
				for (Przedmiot x : konfig.przedmioty) if (x.pasuje(p)) moje.put(k, new Widziana(x, o));
			}
			dopasuj(p, o, teraz);
		}
		while (znaneKlucze.size() > 1_500) znaneKlucze.remove(znaneKlucze.iterator().next());

		if (odczytow == 1) {
			// po otwarciu na nowo sprawdzamy, czy samo przerzucanie stron pokazywało świeże oferty
			if (noweWPoprzedniej == 0 && odczytowWPoprzedniej >= 20 && dawneNowe >= 2 && !stronyNieOdswiezaja) {
				stronyNieOdswiezaja = true;
				dziennik.linia("PILNOWANIE_TRYB", teraz, null, "powod=przerzucanie stron nie odswieza listy, otwieram rynek od nowa");
			}
			if (!pierwszyOdczyt && !wspolne && !lista.isEmpty()) luk++;
		}
		if (!pierwszyOdczyt) noweNaRynku += nowe;
		if (odczytow > 1 && str == 1) noweZPrzerzucania += nowe;
		for (Map.Entry<Przedmiot, List<Oferta>> e : zebrane.entrySet()) {
			for (Oferta o : sledzik.skan(e.getKey(), e.getValue(), teraz, 0, "najnowsze")) {
				noweMoje++;
				sprawdzOkazje(e.getKey(), o, teraz);
			}
		}
		if (str == 1) sprawdzZnikniecia(lista, moje, teraz);
		ostatniOdczyt = teraz;
		status = opisZadania() + " (" + odczytow + " odczytów, " + noweNaRynku + " nowych)";

		if (teraz - pilnowanieOd >= SESJA_PILNOWANIA || kolejNaAnalize(teraz)) {
			noweWPoprzedniej = noweZPrzerzucania;
			odczytowWPoprzedniej = odczytow;
			zapiszPilnowanie(teraz);
			nastepneZajecie(w, teraz);
			return;
		}
		if (stronyNieOdswiezaja && str == 1) {
			ciagDalszy = true;
			stan = Stan.WOLNY;
			nastepnaAkcja = teraz + 50;
			gra.zamknij();
			return;
		}
		// przejście na drugą stronę i z powrotem wczytuje listę od nowa, bez komendy
		Akcja a = str > 1 ? Akcja.POPRZEDNIA : Akcja.NASTEPNA;
		if (znajdz(w, a) == null) {
			zapiszPilnowanie(teraz);
			nastepnePilnowanie = teraz + 5_000;
			nastepneZajecie(w, teraz);
			return;
		}
		zaplanuj(w, a, teraz, Math.max(ODSTEP_PILNOWANIA, tempo.przerwa(konfig.tempo)));
	}

	/**
	 * Na liście od najnowszych każda oferta stoi nad starszymi. Jeśli starsza jest nadal widoczna, a nowsza nie, to nowszą
	 * kupiono albo wycofano. Potwierdzamy to drugim odczytem.
	 */
	private void sprawdzZnikniecia(List<String> lista, Map<String, Widziana> moje, long teraz) {
		Set<String> sa = new HashSet<>(lista);
		for (Podejrzana x : podejrzane) {
			if (sa.contains(x.klucz()) || !sa.contains(x.starsza()) || !konfig.przedmioty.contains(x.p())) continue;
			if (sledzik.znikla(x.p(), x.o(), x.od(), teraz)) szybkichZnikniec++;
		}
		podejrzane = new ArrayList<>();
		String starsza = null;
		for (int i = poprzedniaLista.size() - 1; i >= 0; i--) {
			String k = poprzedniaLista.get(i);
			if (sa.contains(k)) {
				starsza = k;
			} else if (starsza != null && mojeNaLiscie.containsKey(k) && Collections.frequency(poprzedniaLista, k) == 1) {
				Widziana m = mojeNaLiscie.get(k);
				podejrzane.add(new Podejrzana(m.p(), m.o(), k, starsza, teraz));
			}
		}
		poprzedniaLista = lista;
		mojeNaLiscie.clear();
		mojeNaLiscie.putAll(moje);
	}

	private void sprawdzOkazje(Przedmiot p, Oferta o, long teraz) {
		if (o.swoja() || o.wystawiono() == 0 || teraz - o.wystawiono() > 3 * 60_000L) return;
		double rynek = sledzik.cenaRynkowa(p, o);
		if (rynek <= 0 || o.zaSztuke() > rynek * PROG_OKAZJI) return;
		okazji++;
		long zysk = Math.round((0.97 * rynek / Math.max(0.01, o.zaSztuke()) - 1) * 100);
		ostatniaOkazja = p.pelnaNazwa() + " po " + Tekst.kwota(o.zaSztuke()) + " (rynek " + Tekst.kwota(rynek) + ")";
		dziennik.linia("OKAZJA", teraz, p, "nick=" + o.nick(), "ilosc=" + o.ilosc(), "cena=" + Tekst.liczba(o.cena()),
				"szt=" + Tekst.liczba(o.zaSztuke()), "rynek=" + Tekst.liczba(rynek), "zysk_po_podatku_proc=" + zysk,
				o.cechy().isEmpty() ? "" : "cechy=" + o.cechy());
	}

	private void zapiszPilnowanie(long teraz) {
		ciagDalszy = false;
		if (odczytow == 0) return;
		dziennik.linia("PILNOWANIE", teraz, null, "odczytow=" + odczytow, "nowych_na_rynku=" + noweNaRynku, "nowych_moich=" + noweMoje,
				"znikniec=" + szybkichZnikniec, "luka=" + (luk > 0 ? "tak" : "nie"), "ms=" + (teraz - pilnowanieOd));
		odczytow = 0;
	}

	// ---------- błędy ----------

	private void nieudany(long teraz, String opis, String szczegoly) {
		dziennik.blad(teraz, null, opis, opisZadania() + "; " + szczegoly);
		if (zadanie == null) {
			zapiszPilnowanie(teraz);
			bledyPilnowania++;
			nastepnePilnowanie = teraz + Math.min(300_000L, 5_000L << Math.min(6, bledyPilnowania - 1));
		} else {
			boolean filtr = zrodlo.toFiltr() && przeczytanych == 0 && akcja == Akcja.FILTR;
			if (przeczytanych > 0) zapiszZadanie(teraz, 0);
			if (filtr && !filtrDzialal) {
				// żaden filtr jeszcze nie zadziałał, więc od razu przechodzimy na wyszukiwarkę
				if (bledyFiltrow.merge("", 1, Integer::sum) >= 2) {
					bezFiltrow = true;
					dziennik.linia("FILTRY_WYLACZONE", teraz, null, "powod=" + opis);
					kolejka.clear();
					kolejka.addAll(rozdziel(plan(), teraz));
					zadanWCyklu = kolejka.size();
				} else {
					kolejka.addFirst(zadanie);
				}
			} else if (filtr && bledyFiltrow.merge(zrodlo.klucz(), 1, Integer::sum) >= 2) {
				// ten filtr nie działa - te przedmioty przejmie wyszukiwarka
				zepsuteFiltry.add(zrodlo.klucz());
				dziennik.linia("FILTR_WYLACZONY", teraz, null, "zrodlo=" + zrodlo.klucz());
				for (Zrodlo z : Zrodlo.planSzukania(zrodlo.przedmioty)) kolejka.addLast(new Zadanie(z, true));
			} else if (filtr) {
				kolejka.addFirst(zadanie);
			} else {
				nieudanychWCyklu++;
			}
			if (!filtr) nieudaneZRzedu++;
		}
		long czekaj = zadanie == null ? 1_000 : Math.min(60_000, 1_000L << Math.min(6, Math.max(0, nieudaneZRzedu - 1)));
		stan = Stan.WOLNY;
		nastepnaAkcja = teraz + czekaj;
		status = "Błąd: " + opis + " - czekam " + czekaj / 1000 + " s";
		if (gra.widok() != null) gra.zamknij();
	}
}
