# RynekBot 0.1.1 (Minecraft 1.21.4, Fabric)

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

## Ustawienia w panelu (J)
- **Pełny skan** - co ile minut sprawdzać wszystkie przedmioty.
- **Szybki skan** - podgląd najnowszych ofert co 30 s, między pełnymi skanami.
- **Tempo: wg pingu** - bot sam mierzy odpowiedź serwera i dobiera szybkość. Można też ustawić stałą przerwę między stronami (+0 do +500 ms).
- **Edytuj** przy przedmiocie - skąd brać oferty (filtr / wyszukiwarka), własna fraza, zgodność zaklęć, usuwanie.

## Dane
Plik: `.minecraft/config/rynekbot/rynek-dane.txt`. Dane z wersji 0.1 są przenoszone do `rynek-dane-0.1.txt`.

| Linia | Znaczenie |
|---|---|
| `NOWA` | pojawiła się oferta |
| `ZNIKLA` | oferty nie było w dwóch pełnych skanach z rzędu; `typ` to WYGASLA, MOZE_WYGASLA, PONOWNIE_WYSTAWIONA albo KUPIONA_LUB_WYCOFANA |
| `SKAN` | odczyt jednego filtra lub wyszukiwania |
| `CYKL` | podsumowanie przejścia przez wszystkie przedmioty |
| `SZYBKI` | skan najnowszych ofert całego rynku |
| `SPRZEDAZ` | wiadomość z czatu o Twojej sprzedaży |
| `SUROWE` | dokładny opis przykładowej oferty lub przycisku |
| `BLAD`, `ODMOWA` | czego nie udało się odczytać albo co odrzucił serwer |

Autor: CreatorS
