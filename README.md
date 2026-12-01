# GenCash (Paper 1.21.11) - podstawowy serwer generatorów kasy, całość po polsku

## Jak zbudować (bez instalowania czegokolwiek)
1. Utwórz repozytorium na GitHubie i wrzuć do niego CAŁĄ zawartość tego folderu (razem z `.github`).
2. Wejdź w zakładkę **Actions** → **Build GenCash** → po chwili pobierz artefakt **GenCash** (plik `GenCash-1.0.0.jar`).
   (Ręcznie: `mvn package` na komputerze z Javą 21.)

## Instalacja na serwerze
1. Wrzuć `GenCash-1.0.0.jar` do `plugins/` serwera Paper 1.21.11.
2. Wklej swoją mapę (folder świata) i uruchom serwer na tej mapie.
3. Wejdź na serwer, stań w miejscu spawnu i wpisz **`/gencash setup`** — gotowe.
   Plugin ustawia spawn, wybiera świat GenCash i włącza ochronę mapy (nikt nie może niczego stawiać/niszczyć poza generatorami, brak głodu, mobów i pogody).

## Komendy
| Komenda | Opis |
|---|---|
| `/gencash` | menu serwera |
| `/sklep` | kup generatory |
| `/kasa [gracz]`, `/portfel` | kasa i statystyki |
| `/ranga` | kup rangę (większy zysk, większy limit generatorów, prefix na czacie) |
| `/motyka` | ulepszanie motyki (prawy przycisk na generatorze = odbiór kasy z bonusem) |
| `/brush` (`/brushe`) | ulepszanie brusha (prawy przycisk = zbiera ze wszystkich generatorów w promieniu) |
| `/pay <gracz> <kwota>` | przelew |
| `/spawn`, `/top` | spawn, ranking |
| `/gencash setup` | (admin) ustaw spawn i świat po wklejeniu mapy |
| `/gencash daj <gracz> <poziom> [ilość]` | (admin) daj generator |
| `/gencash dajkase <gracz> <kwota>` | (admin) daj kasę |
| `/gencash ustawranga <gracz> <numer>` | (admin) ustaw rangę |
| `/gencash reload` | (admin) przeładuj config |

Uprawnienie administratora: `gencash.admin` (domyślnie OP).

## Jak działa gra
- Generator postawiony na ziemi produkuje kasę co kilka sekund (magazyn do ok. 1 godziny).
- Kliknij generator prawym przyciskiem: odbierz kasę, ulepsz (zmienia blok na lepszy) albo zabierz.
- Motyka i brush są w ekwipunku od wejścia (nie da się ich wyrzucić; zgubione odbierzesz w `/motyka` / `/brush`).
- Wszystkie ceny, poziomy, rangi i teksty zmienisz w `plugins/GenCash/config.yml`.
