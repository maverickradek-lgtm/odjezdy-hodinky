# Odjezdy na hodinky (PID → Redmi Watch 5)

Android aplikace, která posílá odjezdy PID jako notifikaci do telefonu. Mi Fitness ji přepošle na Redmi Watch 5.

## Co umí
- **Sledované vlaky (hlavní funkce):** v pracovní dny automaticky 30 min před odjezdem začne hlídat
  - ráno S9 z Mirošovic u Prahy (6:25) do Prahy,
  - odpoledne S9 z Prahy hl. n. (16:51) do Mirošovic (vlaky končící ve Strančicích se vynechají).
  
  Každou minutu ukáže skutečný odjezd se zpožděním, kolej, další vlak a mimořádnosti PID na lince.
  Hodinky zavibrují jen při první zprávě a při změně zpoždění, koleje nebo zrušení.
- **Odjezdy podle polohy:** dlaždice „Odjezdy“ v rychlém nastavení nebo tlačítko v aplikaci.

## Zdroje dat
- Golemio PID Departure Boards API (`/v2/pid/departureboards`), potřebuje klíč z https://api.golemio.cz/api-keys
- Seznam zastávek PID: https://data.pid.cz/stops/json/stops.json (CC BY)
- Mimořádnosti PID: https://pid.cz/feed/rss-mimoradnosti/

PID neposkytuje důvod zpoždění konkrétního vlaku. Aplikace místo něj ukazuje platné mimořádnosti na lince.

## Nastavení v telefonu (Realme / realme UI)
1. Povolit polohu a notifikace.
2. Vložit API klíč Golemio a uložit.
3. Nastavení baterie aplikace: **Bez omezení** a povolit automatické spouštění (jinak systém hlídání zastaví).
4. Mi Fitness → Notifikace aplikací → zapnout „Odjezdy na hodinky“.

## Sestavení
`gradlew assembleDebug` (JDK 17, Android SDK 35) nebo otevřít složku v Android Studiu.
