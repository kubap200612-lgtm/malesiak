package pl.creators.rynekbot.rdzen;

/**
 * @param cena       cena za całą ofertę
 * @param wystawiono chwila wystawienia w ms albo 0, gdy nieznana
 * @param reszta     dokładnie to, co pokazał serwer w "Wygaśnie za ...", w ms; 0 = podał datę wystawienia
 * @param cechy      zmienne właściwości z opisu, np. "Dodatkowe obrażenia 45%"
 */
public record Oferta(String nick, int ilosc, double cena, long wystawiono, long reszta, String zaklecia,
		String cechy, boolean swoja) {
	/** Czas policzony z "Wygaśnie za ..." to najpóźniejsza możliwa chwila wystawienia. */
	boolean wzgledny() {
		return reszta > 0;
	}

	public double zaSztuke() {
		return cena / Math.max(1, ilosc);
	}

	String grupa() {
		return nick + "|" + ilosc + "|" + Tekst.liczba(cena) + "|" + zaklecia + "|" + cechy;
	}
}
