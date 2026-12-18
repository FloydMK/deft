# Deft CZ 0.2 pro Android

Experimentální offline ovládání hlasem. Návrh míří na Galaxy S25 s Androidem 15 nebo novějším. Minimum je Android 13. APK obsahuje kód pro arm64 a x86_64 a model Fluid Speech Pro INT8. Počítej s přibližně 882 MB pro instalační soubor a dalšími 802 MB pro model v soukromém úložišti aplikace. Při instalaci je potřeba místo i na dočasné soubory.

Jde o samostatnou nativní variantu ve forku Deftu. Z původního projektu přebírá vzor služby na popředí, ze související knihovny Bedda Tech adaptuje ovládání Androidu. Rozpoznávání řeči, omezený seznam povelů a české rozhraní jsou nové. Původní aplikace Expo zůstává samostatná. Tato varianta neobsahuje Gemmu, Sico-GUI, cloud nebo plánovač. Každé podržení zpracuje nejvýše jeden povel.

## První zkouška

1. Začni bez služby přístupnosti. V režimu **Jen vyzkoušet** můžeš otestovat psaný povel i bez mikrofonu. Psát nemusíš. Systémová klávesnice má vlastní pravidla zpracování údajů.
2. Pro hlas stiskni **Spustit hlas** a povol mikrofon. Oznámení nabízí další možnost vypnutí. První spuštění kontroluje a rozbaluje přiložené soubory. Při chybě se hlas vypne.
3. Po načtení podrž **Podrž a mluv**, řekni „Otevři kalkulačku“ a pusť. Zkontroluj přepis a přiřazený povel. Porovnej také „Neotvírej galerii“ a „Smaž všechno“. V tomto režimu se aplikace telefonu neovládají.
4. Jen pokud chceš provádět povely, zapni v nastavení přístupnosti **Deft CZ** a po návratu zvol **Zapnout ovládání**. Pokud Android přístup blokuje, zastav zkoušku a zkontroluj původ souboru a podpis. [Co znamenají omezená nastavení](https://support.google.com/android/answer/12623953?hl=cs).
5. V otevřené aplikaci podrž plovoucí **Hlas**. Pusť po jednom povelu. **Stop** ukončí relaci, **Zrušit** zahodí čekající povel. Uživatel nemůže odvolat již předanou akci. Hlasové „Stop“ funguje jako vlastní povel, není to trvale poslouchající přerušení.
6. Zkontroluj skutečný výsledek na displeji. Po testu stiskni **Stop** a vypni Deft CZ v přístupnosti. Zhasnutí displeje nebo 10 minut nečinnosti ukončí hlasovou relaci. Oprávnění přístupnosti se tím neodebere.

## Co lze říct

| Účel | Příklady |
|---|---|
| Navigace | „Domů“, „Vrať se zpátky“, „Poslední aplikace“, „Zobraz oznámení“, „Rychlé nastavení“ |
| Spuštění aplikace | „Otevři kalkulačku“, „Spusť Spotify“, „Otevři Mapy“, „Otevři galerii“, „Otevři Todoist“, „Otevři Kalendář“, „Otevři Google kalendář“ |
| Systémová obrazovka | „Otevři nastavení“, „Otevři nastavení Bluetooth“, „Otevři nastavení Wi-Fi“, „Otevři nastavení zvuku“ |
| Posun | „Dolů“, „Nahoru“, „Posuň stránku dolů“ |
| Hledání | „Otevři vyhledávání“ vyžaduje potvrzení a jediné přesně označené tlačítko |
| Poznámka | „Napiš zítra koupit čaj“ vyžaduje potvrzení a stejné prázdné pole v Samsung Notes, Keep nebo Obsidianu |
| Ukončení | „Stop“, „Zastav“ nebo viditelné tlačítko **Stop** |

[Povely a podporované aplikace](src/main/java/org/deftoffline/cs/Commands.kt) používají pevné názvy balíčků. Posun a hledání mají vlastní kratší seznam. Chybějící cíle, dvě možnosti a neznámé věty se odmítají. Čeština při přepisu nemusí být vždy rozpoznána a model může přeslechnout zápor. Povel vyslovuj v klidném prostředí. Nezkoušej s bankou, pracovními údaji ani správci hesel.

## Soukromí a hranice

Aplikace nemá INTERNET, systémové rozpoznávání, vzdálenou zálohu, snímky obrazovky, souřadnicová gesta ani libovolné klikání. Zvuk má limit 8 sekund a zpracovává se v paměti. Aplikace sama nevede historii přepisů. Služba přístupnosti má z principu široké oprávnění. Kód pro vybrané akce ověřuje okno, prohledává aktuální prvky a odmítá změnu cíle. Přepis vložený do jiné aplikace podléhá jejím vlastním pravidlům včetně případné synchronizace. Spuštěná aplikace může používat internet.

## Sestavení

Použité prostředí tvoří JDK 17, Gradle 8.14.3, Android SDK 36, AGP 8.11.0, Kotlin 2.1.20 a Python 3. Z tohoto adresáře spusť následující příkazy.

```text
python prepare.py
gradle testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease
python verify_apk.py build/outputs/apk/debug/DeftOffline-debug.apk <adresář-build-tools-36.0.0> --test-build
```

První příprava na počítači potřebuje síť pro stažení ověřených vstupů a případně nástrojů Gradlu. S naplněnou mezipamětí lze použít Gradle s volbou `--offline`. Telefon nepotřebuje nic stahovat. Release APK musí jeho vydavatel samostatně podepsat a spustit nad ním stejnou kontrolu bez `--test-build`. Podpisový klíč do repozitáře nepatří.

Test `Smoke` načte model a kontroluje ticho. Pro porovnání lze do ignorovaného adresáře `src/androidTest/assets` vložit vlastní soubory `cz1.pcm` atd. (16 kHz, mono, signed PCM16 little endian), volitelně také soubory [Whisper Base INT8](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/tree/bb53ee204431c90d314c1cc08d28d23e5b7927cc) pojmenované `base-encoder.int8.onnx`, `base-decoder.int8.onnx` a `base-tokens.txt`. Obsah testovacího APK patří pouze do izolovaného emulátoru. Při volání testu bez parametrů slouží přepisy pouze k vyhodnocení. Výslovný test akcí `actions=qa-emulator` vyžaduje prázdný emulátor x86_64 v režimu letadlo, zapnutou testovací službu po startu instrumentace, „Domů“ v cz1 a „Otevři nastavení“ v cz7. Nekopíruj do testů soukromé nahrávky.

[Licence a původ součástí](NOTICE.md)
