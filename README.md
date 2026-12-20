# Odjezdy na hodinky (PID → Android → Redmi Watch 5)

Android aplikace pro cestování po síti PID (Praha a Středočeský kraj). Hlídá vaše pravidelné spoje,
ukazuje živé odjezdy a zpoždění, hledá spojení a důležité informace posílá jako upozornění do telefonu.
Odtud je Mi Fitness (nebo jiná aplikace hodinek) přepošle na chytré hodinky, např. Redmi Watch 5.

**Stažení:** nejnovější APK je vždy v [Releases](../../releases/latest) (soubor `Odjezdy-1.x.apk`).

## Co umí

### Hlídané spoje (hlavní funkce)
- Libovolný počet hlídaných spojů. U každého nastavíte:
  - zastávku (vyhledá se podle názvu),
  - čas odjezdu a dny v týdnu,
  - linku, směr („Jede přes / do“) a vyloučené cíle,
  - kolik minut předem začít hlídat.
- Spoj s přestupy přidáte jedním klepnutím: najděte ho v záložce Spojení a v detailu dejte „Hlídat tento spoj“. Každý úsek se přidá samostatně.
- Hlídání se spouští samo (přesný budík, funguje i po restartu telefonu).
- **Přestupy:** když přidáte spojení s přestupem, úseky se propojí. Když první spoj nabere takové zpoždění, že přestup nestihnete, přijde upozornění „Přestup … asi nestihneš“ s náhradním spojem. Když se zpoždění zmenší, přijde zpráva, že to zase stihnete.
- **Sdílení spoje:** u spoje dejte „Sdílet“. Kamarád naskenuje QR kód nebo otevře odkaz a spoj se mu přidá. Funguje i „Přidat sdílený spoj“ ze zkopírované zprávy.
- Ve státní svátky (včetně Velikonoc) se nehlídá, u každého spoje lze vypnout. „Přeskočit dnešek“ a „Dovolená…“ do zvoleného data jsou na úvodní obrazovce, přeskočit jde i z upozornění. Hlídání se pak samo vrátí.
- Volitelný čas cesty na zastávku: upozornění i úvodní obrazovka ukážou „Vyraz v 6:12 (za 7 min)“, a když už to nestihnete, nabídnou další spoj.
- Upozornění ukazuje:
  - skutečný odjezd se zpožděním,
  - kolej nebo nástupiště (už v titulku),
  - stručný důvod zpoždění z mimořádností PID.
- Zpoždění zná dřív, než se vlak objeví na odjezdové tabuli:
  - z živé polohy vlaku,
  - u vlaků, které ve stanici začínají, odhadem podle zpoždění přijíždějící soupravy.
- Upozornění chodí jen když je co říct, aby hodinky zbytečně nevibrovaly:
  - začátek hlídání,
  - 10 minut před odjezdem,
  - zrušení spoje (s náhradním spojem), nová nebo změněná kolej, zpoždění změněné o 3 a více minut.
  - Připomenutí i práh zpoždění jdou změnit v Nastavení.
- Když se 3× po sobě nepodaří načíst data, přijde jedno varování místo tichého selhání.
- Upozornění zůstávají v historii hodinek. Volitelně lze místo toho přepisovat jednu zprávu na spoj (Nastavení → „Přepisovat jednu zprávu“). Kdykoli je jde poslat i ručně tlačítkem „Poslat na hodinky“.

### Domovská obrazovka a widget
- Karta nejbližšího hlídaného spoje: odjezd, zpoždění, kolej, mimořádnosti na lince a další vlaky.
- Detail vlaku: poloha na mapě, projeté zastávky a zpoždění po trase.
- Widget na plochu ve světlém, tmavém nebo průhledném vzhledu.

### Vyhledávání spojení
- Vlastní vyhledávač spojení PID: vlaky, metro, tramvaje, autobusy i přestupy pěšky.
  - Jízdní řád PID se stahuje každý den, hledá se přímo v telefonu.
  - K nalezeným spojům se doplňují živá zpoždění a koleje.
- Hledání z „Moje poloha“, výběr data a času, historie hledání.
- Detail spojení:
  - jednotlivé úseky a přestupy,
  - odkazy na jízdenky (PID Lítačka, Můj vlak ČD),
  - poslání na hodinky.
- Živá odjezdová tabule každé zastávky.
- Spojení mimo PID se otevřou v IDOS.

### Okolí
- Odjezdy z nejbližších zastávek podle GPS, i jako dlaždice v rychlém nastavení.

### Aplikace
- Statistika spolehlivosti hlídaného spoje za 30 dní (průměrné zpoždění, kolikrát včas, zrušení).
- Kontrola v Nastavení: upozornění, baterie, přesné budíky, platnost API klíče a poslední úspěšné hlídání každého spoje.
- Záloha a obnovení nastavení do souboru (API klíč jen na přání).
- Světlý, tmavý nebo systémový vzhled.
- Automatické aktualizace z GitHub Releases. Na Androidu 12+ se instalují na pozadí bez potvrzování, ale nikdy během hlídání spoje. V Nastavení jde funkce vypnout.

## Zdroje dat
- [Golemio API](https://api.golemio.cz) (odjezdové tabule PID, polohy vozidel). Vyžaduje vlastní API klíč zdarma z https://api.golemio.cz/api-keys, který se vloží v Nastavení aplikace.
- Jízdní řád [PID GTFS](https://data.pid.cz/PID_GTFS.zip). Každý den ho zpracuje GitHub Actions (`tools/build_timetable.py`) do kompaktního souboru v release „timetable“.
- Mimořádnosti PID: https://pid.cz/feed/rss-mimoradnosti/
- Seznam zastávek PID: https://data.pid.cz/stops/json/stops.json (CC BY)

PID nezveřejňuje přesný důvod zpoždění konkrétního vlaku. Aplikace proto ukazuje platné mimořádnosti na lince.

## Jak začít (návod pro nové uživatele)
Stručný návod je i přímo v aplikaci: **Nastavení → Návod**.

1. **Instalace.** V telefonu otevřete [poslední verzi](../../releases/latest) a stáhněte soubor `Odjezdy-1.x.apk`. Klepněte na něj a povolte instalaci z prohlížeče, telefon se na to sám zeptá. Další verze se pak instalují samy.
2. **API klíč Golemio (zdarma).** Živá data poskytuje [Golemio](https://api.golemio.cz), datová platforma hl. m. Prahy.
   - Na https://api.golemio.cz/api-keys se zaregistrujte e-mailem a potvrďte odkaz v e-mailu.
   - Přihlaste se a vygenerujte nový API klíč.
   - Klíč zkopírujte a vložte v aplikaci v **Nastavení → Data → API klíč Golemio**. Klíč je osobní, nikomu ho neposílejte.
3. **Hlídaný spoj.** V Nastavení upravte vzorový spoj nebo přidejte nový tlačítkem „+ Přidat hlídaný spoj“.
   - Vyberte zastávku podle názvu, čas odjezdu a dny.
   - U vlaku zadejte linku (např. `S9`) a do „Jede přes / do“ stanici, kam jedete.
   - Spoj zapněte přepínačem.
   - Spoj s přestupem najdete v záložce **Spojení**. V detailu dejte „Hlídat tento spoj“. Každý úsek se přidá sám a hlídá se i přestup: při zpoždění, kvůli kterému přestup nestihnete, přijde upozornění s náhradním spojem.
   - Spoj od kamaráda: naskenujte jeho QR kód (u spoje: Upravit → Sdílet), nebo otevřete odkaz. Když odkaz nejde otevřít, zkopírujte celou zprávu a dejte **Nastavení → Přidat sdílený spoj**.
4. **Běh na pozadí.** Povolte upozornění. V *Informace o aplikaci → Baterie* nastavte **Bez omezení** a povolte **automatické spouštění**. Bez toho systém hlídání po chvíli ukončí.
   - realme / OPPO / OnePlus: Baterie → Povolit aktivitu na pozadí + Automatické spouštění.
   - Xiaomi / Redmi / POCO: Spořič baterie → Bez omezení + Automatické spouštění.
   - Samsung: Baterie → Neomezeno a vyjmout aplikaci z „Uspávaných aplikací“.

   Jestli je vše v pořádku, ukáže **Nastavení → Kontrola**.
5. **Hodinky.** Každá zpráva zůstává v historii hodinek. Kdo chce jen poslední stav, zapne **Nastavení → Přepisovat jednu zprávu**. Aplikace posílá běžná upozornění. Na hodinky je přepošle jejich aplikace (Mi Fitness, Zepp, Galaxy Wearable, Garmin Connect…). Stačí v ní povolit upozornění z aplikace „Odjezdy“.

Aktualizace nikdy nemění uložené nastavení. Hlídané spoje, klíč i předvolby zůstávají. Pro jistotu lze nastavení zálohovat do souboru (Nastavení → Záloha nastavení).

Aplikace není oficiální aplikací PID ani ROPID. Používá veřejně dostupná otevřená data.

## Sestavení
- Každý push do `main` spustí jednotkové testy logiky hlídání (`app/src/test`), sestaví podepsané APK přes GitHub Actions a vydá ho jako nový release. Když test neprojde, nic se nevydá.
- Ručně: `./gradlew assembleDebug` (JDK 17, Android SDK 35).
- Požadavky: Android 11+ (minSdk 30).
