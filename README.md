# RynekBot 0.1.2 (Minecraft 1.21.4, Fabric)

Obserwator rynku `/ah`. Zbiera dane do jednego pliku. **Ta wersja niczego nie kupuje ani nie wystawia.**

## Budowanie na GitHubie
1. Utwórz nowe, puste repozytorium.
2. Wrzuć do niego całą zawartość tego folderu, także folder `.github`.
3. Wejdź w zakładkę **Actions**, otwórz ostatni build i pobierz **RynekBot** z sekcji Artifacts.
4. Rozpakuj i wrzuć plik `.jar` do `mods` razem z Fabric API.

## Klawisze (można zmienić w ustawieniach sterowania)
- **B** - dodaj przedmiot pod kursorem (w oknie `/ah` lub w ekwipunku)
- **J** - panel
- **K** - start / stop

## Co robi bot
- **Pilnowanie:** przez większość czasu odświeża najnowsze oferty całego `/ah` i porównuje ich ceny z rynkiem.
- **Analiza cen:** co kilka minut czyta oferty przedmiotów od najtańszych i kończy, gdy zna już najniższe ceny.
- **Całość:** co kilkanaście minut czyta wszystkie strony, żeby policzyć popyt.

## Ustawienia w panelu (J)
- **Ceny co X min**, **Całość co X min** - jak często robić analizy.
- **Najnowsze: tak/nie** - pilnowanie najnowszych ofert.
- **Tempo: wg pingu** - bot sam mierzy odpowiedź serwera. Można też ustawić stałą przerwę między stronami (+0 do +500 ms).
- **Edytuj** przy przedmiocie - skąd brać oferty (filtr / wyszukiwarka), własna fraza, zgodność zaklęć, usuwanie.

## Dane
Plik: `.minecraft/config/rynekbot/rynek-dane.txt`. Plik `rynek-dane-0.1.txt` to stare dane z pierwszej wersji.

| Linia | Znaczenie |
|---|---|
| `NOWA` | pojawiła się oferta |
| `ZNIKLA` | oferta zniknęła; `typ` to WYGASLA, MOZE_WYGASLA, PONOWNIE_WYSTAWIONA albo KUPIONA_LUB_WYCOFANA |
| `OKAZJA` | nowa oferta co najmniej 15% poniżej rynku (tylko zapis, bez kupowania) |
| `SKAN` | odczyt jednego filtra lub wyszukiwania |
| `CYKL` | podsumowanie analizy, w tym liczba sprawdzonych i pominiętych przedmiotów |
| `PILNOWANIE` | podsumowanie sesji pilnowania najnowszych ofert |
| `SPRZEDAZ` | wiadomość z czatu o Twojej sprzedaży |
| `SUROWE` | dokładny opis przykładowej oferty lub przycisku |
| `BLAD`, `ODMOWA` | czego nie udało się odczytać albo co odrzucił serwer |

Autor: CreatorS
