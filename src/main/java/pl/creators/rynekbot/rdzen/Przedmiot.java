package pl.creators.rynekbot.rdzen;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Obserwowany przedmiot (zapisywany w ustawieniach). */
public final class Przedmiot {
	public static final int SKAD_AUTO = 0;
	public static final int SKAD_FILTR = 1;
	public static final int SKAD_SZUKANIE = 2;
	public static final int ZAKL_WAZNE = 0;
	public static final int ZAKL_IDENTYCZNE = 1;
	public static final int ZAKL_DOWOLNE = 2;

	/** Zaklęcia, które prawie nie zmieniają ceny. */
	private static final Set<String> DROBNE = Set.of("mending", "unbreaking", "looting", "thorns", "vanishing_curse", "binding_curse");
	private static final Pattern MODEL = Pattern.compile("floats=\\[(\\d+)");

	public String klucz = "";
	public String nazwa = "";
	/** Dopisek odróżniający przedmioty o tej samej nazwie, np. "Wampiryzm I". */
	public String podpis = "";
	public String id = "";
	public String styl = "";
	public String zaklecia = "";
	public String dodatek = "";
	/** Własna fraza do /ah search; pusta = bot dobiera sam. */
	public String fraza = "";
	public int skad = SKAD_AUTO;
	public int trybZaklec = ZAKL_WAZNE;

	/** Pola z wersji 0.1, tylko do przeniesienia ustawień. */
	String szukaj;
	Boolean dokladneZaklecia;

	/** Filtr nie pokazał żadnej oferty, więc raz sprawdzono wyszukiwarką. */
	transient boolean sprawdzony;
	/** Wyszukiwarka znalazła oferty, których filtr nie pokazuje. */
	transient boolean bezFiltra;
	public transient long ostatniSkan;
	/** Liczba ofert z ostatniego odczytu wszystkich stron; -1 = jeszcze nie było. */
	public transient int widocznych = -1;
	/** Największy widziany pakiet. */
	transient int maksIlosc = 1;
	public transient int zniklo;
	public transient double najtaniejZaSztuke;

	public static Przedmiot z(Pozycja p) {
		Przedmiot w = new Przedmiot();
		w.nazwa = Tekst.czysty(p.nazwa());
		w.id = p.id();
		w.styl = p.styl();
		w.zaklecia = p.zaklecia();
		w.dodatek = p.dodatek();
		w.podpiszZ(p);
		w.klucz = Integer.toHexString((w.id + "|" + w.styl + "|" + w.zaklecia + "|" + w.dodatek).hashCode());
		return w;
	}

	/** Księgi specjalne nazywają się tak samo, ich rodzaj jest w pierwszej linii opisu. */
	boolean podpiszZ(Pozycja p) {
		if (!podpis.isEmpty() || !id.endsWith("enchanted_book") || p.opis().isEmpty()) return false;
		String s = Tekst.czysty(p.opis().get(0));
		if (s.isEmpty() || s.length() > 40) return false;
		podpis = s;
		return true;
	}

	public String pelnaNazwa() {
		return podpis.isEmpty() ? nazwa : nazwa + ": " + podpis;
	}

	int model() {
		Matcher m = MODEL.matcher(dodatek);
		return m.find() ? Integer.parseInt(m.group(1)) : -1;
	}

	void przeniesZ01() {
		if (szukaj != null && !szukaj.equals(domyslneSzukanie(nazwa))) fraza = szukaj;
		if (Boolean.FALSE.equals(dokladneZaklecia)) trybZaklec = ZAKL_DOWOLNE;
		szukaj = null;
		dokladneZaklecia = null;
	}

	/** Tak wersja 0.1 dobierała frazę. */
	private static String domyslneSzukanie(String nazwa) {
		String s = nazwa.replaceAll("[^\\p{L}\\p{N} '\\-+]", " ").replaceAll(" {2,}", " ").trim();
		return s.isEmpty() ? nazwa : s;
	}

	private static String wazne(String zaklecia) {
		StringBuilder b = new StringBuilder();
		for (String z : zaklecia.split(",")) {
			int i = z.indexOf(':');
			if (i > 0 && !DROBNE.contains(z.substring(0, i))) b.append(z).append(',');
		}
		return b.toString();
	}

	public boolean pasuje(Pozycja p) {
		if (!id.equals(p.id()) || !styl.equals(p.styl()) || !dodatek.equals(p.dodatek())) return false;
		return switch (trybZaklec) {
			case ZAKL_IDENTYCZNE -> zaklecia.equals(p.zaklecia());
			case ZAKL_DOWOLNE -> true;
			default -> zaklecia.equals(p.zaklecia()) || wazne(zaklecia).equals(wazne(p.zaklecia()));
		};
	}
}
