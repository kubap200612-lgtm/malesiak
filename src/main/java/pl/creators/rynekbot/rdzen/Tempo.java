package pl.creators.rynekbot.rdzen;

/** Dopasowuje szybkość klikania do pingu: przyspiesza, gdy serwer odpowiada, i zwalnia, gdy gubi kliknięcia. */
public final class Tempo {
	public static final int AUTO = -1;
	private static final int MAKS_PRZERWA = 400;

	private double srednia = 150;
	private double odchylenie = 60;
	private int przerwa = 50;
	private int dolna;
	private int dobrychZRzedu;
	private long probek;
	private double naStrone;

	/** Startowe oszacowanie z pingu na liście graczy. */
	public void ping(int ms) {
		if (probek == 0 && ms > 0 && ms < 2_000) {
			srednia = ms + 60;
			odchylenie = Math.max(40, ms / 2.0);
		}
	}

	void odpowiedz(long ms) {
		probek++;
		double r = ms - srednia;
		srednia += r / 8;
		odchylenie += (Math.abs(r) - odchylenie) / 4;
		if (++dobrychZRzedu >= 8) {
			dobrychZRzedu = 0;
			przerwa = Math.max(dolna, przerwa - 25);
		}
	}

	void zgubione() {
		dobrychZRzedu = 0;
		dolna = Math.min(150, przerwa / 2);
		przerwa = Math.min(MAKS_PRZERWA, przerwa + 50);
	}

	/** Po dłuższym czasie bez problemów można znowu spróbować szybciej. */
	void nowyCykl() {
		dolna = Math.max(0, dolna - 25);
	}

	void strona(long ms) {
		naStrone = naStrone == 0 ? ms : naStrone + (ms - naStrone) / 20;
	}

	long przerwa(int recznie) {
		return recznie >= 0 ? recznie : przerwa;
	}

	/** Ile czekać na odpowiedź, zanim uznamy kliknięcie za zgubione. */
	long limit() {
		return (long) Math.max(800, Math.min(6_000, 3 * srednia + 4 * odchylenie + 300));
	}

	public int odpowiedzMs() {
		return probek == 0 ? 0 : (int) srednia;
	}

	public int naStroneMs() {
		return (int) naStrone;
	}
}
