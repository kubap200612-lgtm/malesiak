package pl.creators.rynekbot.rdzen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Skąd brać oferty: filtr w oknie /ah albo jedno słowo w /ah search. Jedno źródło obsługuje naraz wszystkie
 * pasujące przedmioty, dzięki czemu te same strony nie są czytane wiele razy.
 */
public final class Zrodlo {
	public static final String WSZYSTKO = "wszystko";
	/** Wyszukiwarka serwera oddaje najwyżej 2000 wyników, czyli 56 stron. */
	static final int LIMIT_STRON_SZUKANIA = 56;

	/** Początek nazwy kategorii z ikony "Filtruj według ..."; null = szukanie. */
	final String kategoria;
	/** Początek nazwy opcji z listy w opisie ikony. */
	final String opcja;
	/** Słowo do /ah search; null = filtr. */
	final String fraza;
	final List<Przedmiot> przedmioty = new ArrayList<>();

	private Zrodlo(String kategoria, String opcja, String fraza) {
		this.kategoria = kategoria;
		this.opcja = opcja;
		this.fraza = fraza;
	}

	static Zrodlo filtr(String kategoria, String opcja) {
		return new Zrodlo(kategoria, opcja, null);
	}

	static Zrodlo szukanie(String fraza) {
		return new Zrodlo(null, null, Tekst.norm(fraza));
	}

	public boolean toFiltr() {
		return kategoria != null;
	}

	public String klucz() {
		return toFiltr() ? "filtr:" + kategoria + ">" + opcja : "szukaj:" + fraza;
	}

	public String opis() {
		if (!toFiltr()) return "szukanie \"" + fraza + "\"";
		return "filtr " + NAZWY.getOrDefault(kategoria, kategoria) + (opcja.equals(WSZYSTKO) ? "" : " > " + NAZWY.getOrDefault(opcja, opcja));
	}

	private static final Map<String, String> NAZWY = Map.ofEntries(Map.entry("narzedzi", "Narzędzia"), Map.entry("uzbrojen", "Uzbrojenie"),
			Map.entry("ksiag", "Księgi"), Map.entry("specjaln", "Specjalne"), Map.entry("miecz", "Miecze"), Map.entry("kilof", "Kilofy"),
			Map.entry("lopat", "Łopaty"), Map.entry("siekier", "Siekiery"), Map.entry("motyk", "Motyki"), Map.entry("luk", "Łuki"),
			Map.entry("trojz", "Trójzęby"), Map.entry("helm", "Hełmy"), Map.entry("napiersn", "Napierśniki"), Map.entry("spodni", "Spodnie"),
			Map.entry("but", "Buty"), Map.entry("elytr", "Elytry"), Map.entry("serc", "Serca"), Map.entry("klucz", "Klucze"),
			Map.entry("otruc", "Otrucie"), Map.entry("niepodpal", "Niepodpalanie"), Map.entry("regener", "Regeneracja"),
			Map.entry("pospiech", "Pośpiech"), Map.entry("szybkosc", "Szybkość"), Map.entry("spowoln", "Spowolnienie"),
			Map.entry("wytrzym", "Wytrzymałość"), Map.entry("wampir", "Wampiryzm"), Map.entry("unik", "Unik"),
			Map.entry("obrazen", "Krytyczne"), Map.entry("ulaskaw", "Ułaskawienie"));

	/** Numer modelu księgi specjalnej -> opcja filtra (odczytane z danych serwera). */
	private static final Map<Integer, String> KSIEGI = Map.ofEntries(Map.entry(1, "otruc"), Map.entry(2, "niepodpal"), Map.entry(4, "regener"),
			Map.entry(5, "pospiech"), Map.entry(6, "szybkosc"), Map.entry(7, "spowoln"), Map.entry(9, "wytrzym"),
			Map.entry(10, "wampir"), Map.entry(11, "unik"), Map.entry(12, "obrazen"), Map.entry(24, "ulaskaw"));

	private static final Set<String> NIC_NIE_MOWIA = Set.of("anarchiczny", "anarchiczna", "anarchiczne", "dodatkowe", "zaklety",
			"zakleta", "zaklete", "wzmocniona", "wzmocniony", "wzmocnione", "minecraft", "skrzynki", "skrzyni");

	/** Filtr dla przedmiotu albo null, gdy nie wiadomo, w której kategorii leży. */
	static Zrodlo filtrDla(Przedmiot p) {
		String id = p.id.substring(p.id.indexOf(':') + 1);
		String n = Tekst.norm(p.nazwa);
		if (id.endsWith("_sword")) return filtr("narzedzi", "miecz");
		if (id.endsWith("_pickaxe")) return filtr("narzedzi", "kilof");
		if (id.endsWith("_shovel")) return filtr("narzedzi", "lopat");
		if (id.endsWith("_axe")) return filtr("narzedzi", "siekier");
		if (id.endsWith("_hoe")) return filtr("narzedzi", "motyk");
		if (id.equals("bow")) return filtr("narzedzi", "luk");
		if (id.equals("trident")) return filtr("narzedzi", "trojz");
		if (id.equals("elytra")) return filtr("uzbrojen", "elytr");
		if (id.startsWith("diamond_") || id.startsWith("netherite_")) {
			if (id.endsWith("_helmet")) return filtr("uzbrojen", "helm");
			if (id.endsWith("_chestplate")) return filtr("uzbrojen", "napiersn");
			if (id.endsWith("_leggings")) return filtr("uzbrojen", "spodni");
			if (id.endsWith("_boots")) return filtr("uzbrojen", "but");
		}
		if (id.equals("enchanted_book")) return filtr("ksiag", KSIEGI.getOrDefault(p.model(), WSZYSTKO));
		if (id.equals("red_dye") && n.contains("serce")) return filtr("specjaln", "serc");
		if (id.equals("tripwire_hook") && n.contains("klucz")) return filtr("specjaln", "klucz");
		return null;
	}

	/**
	 * Jedno słowo zamiast całej nazwy. Serwer pokazuje wszystko, co pasuje do KTÓREGOKOLWIEK słowa, więc
	 * "Diamond Sword" zwraca też każdy diamentowy hełm. Szuka też po angielskiej nazwie materiału.
	 */
	static String slowo(Przedmiot p) {
		String id = p.id.substring(p.id.indexOf(':') + 1);
		String n = Tekst.norm(p.nazwa);
		if (n.contains("serce")) return "serce";
		if (n.contains("klucz")) return "klucz";
		boolean wlasnaNazwa = p.styl.contains("[") || p.styl.contains("§");
		if (!wlasnaNazwa || filtrDla(p) != null) {
			String[] c = id.split("_");
			return id.contains("_of_") ? c[0] : c[c.length - 1];
		}
		String naj = "";
		for (String s : n.split("[^\\p{L}\\p{N}]+")) {
			if (s.length() > naj.length() && !NIC_NIE_MOWIA.contains(s)) naj = s;
		}
		return naj.length() >= 3 ? naj : n;
	}

	private static void dopisz(List<Zrodlo> lista, Zrodlo z, Przedmiot p) {
		Zrodlo jest = lista.stream().filter(x -> x.klucz().equals(z.klucz())).findFirst().orElse(null);
		if (jest == null) lista.add(jest = z);
		jest.przedmioty.add(p);
	}

	/** Plan z samą wyszukiwarką. */
	static List<Zrodlo> planSzukania(List<Przedmiot> przedmioty) {
		List<Zrodlo> wynik = new ArrayList<>();
		for (Przedmiot p : przedmioty) dopisz(wynik, szukanie(p.fraza.isBlank() ? slowo(p) : p.fraza), p);
		return wynik;
	}

	/** Dzieli przedmioty na jak najmniej źródeł. {@code zepsute} to filtry, które nie zadziałały. */
	public static List<Zrodlo> plan(List<Przedmiot> przedmioty, Set<String> zepsute) {
		long roznychKsiag = przedmioty.stream().filter(p -> p.id.endsWith("enchanted_book") && p.skad != Przedmiot.SKAD_SZUKANIE)
				.map(p -> filtrDla(p).opcja).distinct().count();
		boolean wszystkieKsiegi = roznychKsiag > 6;
		List<Zrodlo> wynik = new ArrayList<>();
		for (Przedmiot p : przedmioty) {
			Zrodlo z = null;
			if (p.skad != Przedmiot.SKAD_SZUKANIE && !p.bezFiltra && (p.fraza.isBlank() || p.skad == Przedmiot.SKAD_FILTR)) {
				z = filtrDla(p);
				if (z != null && z.kategoria.equals("ksiag") && wszystkieKsiegi) z = filtr("ksiag", WSZYSTKO);
				if (z != null && zepsute.contains(z.klucz())) z = null;
			}
			if (z == null) z = szukanie(p.fraza.isBlank() ? slowo(p) : p.fraza);
			dopisz(wynik, z, p);
		}
		// najpierw filtry (jedno okno, bez komend), pogrupowane kategoriami
		wynik.sort((a, b) -> {
			if (a.toFiltr() != b.toFiltr()) return a.toFiltr() ? -1 : 1;
			return a.toFiltr() ? a.kategoria.compareTo(b.kategoria) : 0;
		});
		return wynik;
	}
}
