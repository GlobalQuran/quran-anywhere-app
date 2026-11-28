# -*- coding: utf-8 -*-
"""Store pages for iPhone / iPad (next version) and Google Play, in every app language each store offers.
   python3 store/phones/listing.py   -> checks the length limits, writes ios.json and play.json next to this file.
   Built on the Mac texts in ../mac-1.1/listing.py (same words); only the opening line differs, the keyboard-shortcut line is
   dropped, and Google Play also gets a short description and the three languages the App Store does not have.
   Translations are not reviewed by native speakers."""
import json, os, runpy, sys

HERE = os.path.dirname(os.path.abspath(__file__))
mac = runpy.run_path(os.path.join(HERE, "..", "mac-1.1", "listing.py"))
L, description, SHORTCUTS = mac["L"], mac["description"], mac["SHORTCUTS"]

# store locale: (opening line, Google Play short description)
P = {
"en-US": ("Global Quran is a calm, beautiful Quran reader for your phone, tablet and computer.",
          "Read and listen to the Quran with tajweed colours. Text and audio work offline."),
"ar-SA": ("Global Quran قارئ هادئ وجميل للقرآن الكريم على الهاتف والجهاز اللوحي والحاسوب.",
          "اقرأ القرآن واستمع إليه بألوان التجويد. النص والصوت يعملان دون إنترنت."),
"bn-BD": ("Global Quran আপনার ফোন, ট্যাবলেট ও কম্পিউটারের জন্য একটি শান্ত, সুন্দর কুরআন রিডার।",
          "তাজবীদের রঙে কুরআন পড়ুন ও শুনুন। লেখা ও অডিও অফলাইনেও চলে।"),
"zh-Hans": ("Global Quran 是一款宁静、优美的《古兰经》阅读器，适用于手机、平板和电脑。",
            "带诵读规则颜色阅读和聆听《古兰经》，经文和音频可离线使用。"),
"cs": ("Global Quran je klidná a krásná čtečka Koránu pro telefon, tablet i počítač.",
       "Čtěte a poslouchejte Korán s barvami tadžvídu. Text i zvuk fungují offline."),
"nl-NL": ("Global Quran is een rustige, mooie Koranlezer voor je telefoon, tablet en computer.",
          "Lees en beluister de Koran met tadjwiedkleuren. Tekst en audio werken offline."),
"fr-FR": ("Global Quran est un lecteur du Coran calme et élégant pour téléphone, tablette et ordinateur.",
          "Lisez et écoutez le Coran avec les couleurs du tajwid. Texte et audio hors ligne"),
"de-DE": ("Global Quran ist ein ruhiger, schöner Koran-Reader für Smartphone, Tablet und Computer.",
          "Koran lesen und hören mit Tadschwid-Farben. Text und Audio auch offline."),
"hi": ("Global Quran आपके फ़ोन, टैबलेट और कंप्यूटर के लिए एक शांत, सुंदर क़ुरआन रीडर है।",
       "तजवीद के रंगों के साथ क़ुरआन पढ़ें और सुनें। पाठ और ऑडियो ऑफ़लाइन भी।"),
"id": ("Global Quran adalah pembaca Al-Qur'an yang tenang dan indah untuk ponsel, tablet, dan komputer.",
       "Baca dan dengar Al-Qur'an dengan warna tajwid. Teks dan audio bisa luring."),
"it": ("Global Quran è un lettore del Corano calmo ed elegante per telefono, tablet e computer.",
       "Leggi e ascolta il Corano con i colori del tajwid. Testo e audio anche offline."),
"ja": ("Global Quran は、スマートフォン、タブレット、パソコンで使える、静かで美しいクルアーンリーダーです。",
       "タジュウィードの色分けでクルアーンを読んで聴く。本文と音声はオフライン対応。"),
"ko": ("Global Quran은 휴대폰, 태블릿, 컴퓨터에서 쓰는 차분하고 아름다운 꾸란 리더입니다.",
       "타즈위드 색상으로 꾸란을 읽고 들으세요. 본문과 오디오는 오프라인 지원."),
"ms": ("Global Quran ialah pembaca Al-Quran yang tenang dan indah untuk telefon, tablet dan komputer.",
       "Baca dan dengar Al-Quran dengan warna tajwid. Teks dan audio boleh luar talian."),
"ml-IN": ("Global Quran, ഫോണിനും ടാബ്‌ലെറ്റിനും കമ്പ്യൂട്ടറിനുമുള്ള ശാന്തവും മനോഹരവുമായ ഒരു ഖുർആൻ റീഡറാണ്.",
          "തജ്‌വീദ് നിറങ്ങളോടെ ഖുർആൻ വായിക്കൂ, കേൾക്കൂ. പാഠവും ഓഡിയോയും ഓഫ്‌ലൈനിലും."),
"no": ("Global Quran er en rolig og vakker koranleser for telefon, nettbrett og datamaskin.",
       "Les og lytt til Koranen med tajwid-farger. Tekst og lyd virker uten nett."),
"pl": ("Global Quran to spokojny, piękny czytnik Koranu na telefon, tablet i komputer.",
       "Czytaj i słuchaj Koranu z kolorami tadżwidu. Tekst i dźwięk działają offline."),
"pt-BR": ("O Global Quran é um leitor do Alcorão calmo e bonito para celular, tablet e computador.",
          "Leia e ouça o Alcorão com as cores do tajwid. Texto e áudio funcionam offline."),
"ro": ("Global Quran este un cititor al Coranului, liniștit și frumos, pentru telefon, tabletă și computer.",
       "Citește și ascultă Coranul cu culorile tajwidului. Text și audio offline."),
"ru": ("Global Quran — спокойное и красивое приложение для чтения Корана на телефоне, планшете и компьютере.",
       "Читайте и слушайте Коран с цветами таджвида. Текст и аудио работают без сети."),
"es-ES": ("Global Quran es un lector del Corán sereno y bonito para teléfono, tableta y ordenador.",
          "Lee y escucha el Corán con los colores del tayuid. Texto y audio sin conexión."),
"sv": ("Global Quran är en lugn och vacker koranläsare för mobil, surfplatta och dator.",
       "Läs och lyssna på Koranen med tajwid-färger. Text och ljud fungerar offline."),
"ta-IN": ("Global Quran உங்கள் கைபேசி, டேப்லெட், கணினிக்கான அமைதியான, அழகிய குர்ஆன் வாசிப்பான்.",
          "தஜ்வீத் நிறங்களுடன் குர்ஆனை வாசிக்கவும் கேட்கவும். இணையமின்றியும் இயங்கும்."),
"th": ("Global Quran คือโปรแกรมอ่านอัลกุรอานที่สงบและสวยงาม สำหรับโทรศัพท์ แท็บเล็ต และคอมพิวเตอร์",
       "อ่านและฟังอัลกุรอานพร้อมสีตัจวีด ใช้ข้อความและเสียงแบบออฟไลน์ได้"),
"tr": ("Global Quran; telefon, tablet ve bilgisayarınız için sade ve güzel bir Kur'an okuyucusudur.",
       "Kur'an'ı tecvid renkleriyle okuyun ve dinleyin. Metin ve ses çevrimdışı çalışır."),
"ur-PK": ("Global Quran فون، ٹیبلٹ اور کمپیوٹر کے لیے قرآن پڑھنے کی ایک پرسکون اور خوبصورت ایپ ہے۔",
          "تجوید کے رنگوں کے ساتھ قرآن پڑھیں اور سنیں۔ متن اور آڈیو آف لائن بھی۔"),
}

for e in L.values():
    e["keywords"] = mac["fit_keywords"](e["keywords"])

def phone_description(loc):
    parts = L[loc]["description"].split("\n\n")
    parts[0] = P[loc][0]
    parts[1] = "\n".join(l for l in parts[1].split("\n") if l != "- " + SHORTCUTS[loc])
    return "\n\n".join(parts)

ios = {loc: dict(L[loc], description=phone_description(loc)) for loc in L}

# Google Play's own language codes
PLAY = {"en-US": "en-US", "ar-SA": "ar", "bn-BD": "bn-BD", "zh-Hans": "zh-CN", "cs": "cs-CZ", "nl-NL": "nl-NL", "fr-FR": "fr-FR",
        "de-DE": "de-DE", "hi": "hi-IN", "id": "id", "it": "it-IT", "ja": "ja-JP", "ko": "ko-KR", "ms": "ms", "ml-IN": "ml-IN",
        "no": "no-NO", "pl": "pl-PL", "pt-BR": "pt-BR", "ro": "ro", "ru": "ru-RU", "es-ES": "es-ES", "sv": "sv-SE",
        "ta-IN": "ta-IN", "th": "th", "tr": "tr-TR", "ur-PK": "ur"}
play = {PLAY[loc]: dict(title=L[loc]["name"], shortDescription=P[loc][1], fullDescription=ios[loc]["description"]) for loc in L}

# the three the App Store does not have
def only_play(title, short, intro, sections, outro):
    return dict(title=title, shortDescription=short, fullDescription=description(intro, sections, outro))

play["bg"] = only_play(
 "Global Quran: чети и слушай",
 "Четете и слушайте Корана с цветовете на таджуида. Текст и звук и офлайн.",
 "Global Quran е спокоен и красив четец на Корана за телефон, таблет и компютър.",
 [("ЧЕТЕНЕ", ["Пълният арабски текст на страница в стил мусхаф, по желание с цветовете на таджуида (мад, гунна, калкаля и други)",
              "Над 90 превода, стих по стих, с транслитерация",
              "Четири начина: четене, разбиране (първо преводът), слушане и наизустяване",
              "Дневна и нощна тема, регулируем размер на текста"]),
  ("СЛУШАНЕ", ["Рецитация стих по стих с повторение за наизустяване", "Звучащият стих се откроява"]),
  ("ОФЛАЙН", ["Запазете която и да е от 114-те сури, текст и звук, за да четете и слушате без връзка",
              "Вижте и управлявайте мястото на офлайн библиотеката на едно място"]),
  ("НА ВАШИЯ ЕЗИК", ["Менюта на 29 езика", "Превод и, ако има, неговият запис според езика на устройството"]),
  ("ЗАПАЗВАНЕ И СИНХРОНИЗИРАНЕ (ПО ЖЕЛАНИЕ)", ["Запазвайте стихове и мястото, до което сте стигнали",
                                                "Влезте с Google, Apple или имейл, за да продължите на всяко устройство", "За четене не е нужно да влизате"]),
  ("ПОВЕРИТЕЛНОСТ", ["Без реклами. Без проследяване в други приложения и сайтове", "Анонимна статистика само с ваше разрешение",
                     "Изтрийте профила и данните си от самото приложение"])],
 "Global Quran е част от GlobalQuran.com, създаван и поддържан от 2006 г.")

play["fa"] = only_play(
 "Global Quran: خواندن و شنیدن",
 "قرآن را با رنگ‌های تجوید بخوانید و بشنوید. متن و صوت بدون اینترنت هم کار می‌کند.",
 "Global Quran قرآن‌خوانی آرام و زیبا برای تلفن، تبلت و رایانهٔ شماست.",
 [("خواندن", ["متن کامل عربی در صفحه‌ای به سبک مصحف، با رنگ‌های اختیاری تجوید (مد، غنه، قلقله و دیگر احکام)",
              "بیش از ۹۰ ترجمه، آیه به آیه، همراه با آوانویسی",
              "چهار روش: خواندن، فهمیدن (اول ترجمه)، شنیدن و حفظ",
              "پوستهٔ روز و شب و اندازهٔ قابل تنظیم متن"]),
  ("شنیدن", ["تلاوت آیه به آیه با تکرار برای حفظ", "آیهٔ در حال پخش برجسته می‌شود"]),
  ("بدون اینترنت", ["هر یک از ۱۱۴ سوره را، متن و صوت، ذخیره کنید و بدون اتصال بخوانید و بشنوید",
                    "فضای کتابخانهٔ آفلاین را در یک جا ببینید و مدیریت کنید"]),
  ("به زبان شما", ["منوها به ۲۹ زبان، با چیدمان راست‌به‌چپ و ارقام محلی", "ترجمه و، اگر موجود باشد، صوت آن بر پایهٔ زبان دستگاه"]),
  ("ذخیره و همگام‌سازی (اختیاری)", ["آیه‌ها و جایی که خوانده‌اید را ذخیره کنید",
                                    "با Google، Apple یا ایمیل وارد شوید تا در هر دستگاهی ادامه دهید", "برای خواندن نیازی به ورود نیست"]),
  ("حریم خصوصی", ["بدون تبلیغ. بدون ردیابی در برنامه‌ها یا سایت‌های دیگر", "آمار ناشناس استفاده فقط با اجازهٔ شما",
                  "حساب و داده‌هایتان را از داخل برنامه حذف کنید"])],
 "Global Quran بخشی از GlobalQuran.com است که از سال ۲۰۰۶ ساخته و نگهداری می‌شود.")

play["sw"] = only_play(
 "Global Quran: soma, sikiliza",
 "Soma na sikiliza Qur'ani kwa rangi za tajwidi. Maandishi na sauti nje ya mtandao",
 "Global Quran ni msomaji wa Qur'ani mtulivu na mzuri kwa simu, kompyuta kibao na kompyuta yako.",
 [("SOMA", ["Maandishi kamili ya Kiarabu kwenye ukurasa wa mtindo wa msahafu, na rangi za tajwidi ukitaka (madd, ghunnah, qalqalah na nyingine)",
            "Tafsiri zaidi ya 90, aya kwa aya, pamoja na unukuzi wa herufi",
            "Njia nne: Soma, Elewa (tafsiri kwanza), Sikiliza na Hifadhi moyoni",
            "Mandhari ya mchana na usiku, ukubwa wa maandishi unaobadilika"]),
  ("SIKILIZA", ["Usomaji wa aya kwa aya wenye kurudia kwa ajili ya kuhifadhi", "Fuatilia kila aya ikiangaziwa"]),
  ("NJE YA MTANDAO", ["Hifadhi sura yoyote kati ya 114, maandishi na sauti, usome na usikilize bila muunganisho",
                      "Angalia na usimamie nafasi ya maktaba ya nje ya mtandao mahali pamoja"]),
  ("LUGHA YAKO", ["Menyu katika lugha 29", "Tafsiri, na sauti yake pale ipo, kulingana na lugha ya kifaa chako"]),
  ("HIFADHI NA SAWAZISHA (HIARI)", ["Hifadhi aya na mahali ulipofika", "Ingia kwa Google, Apple au barua pepe uendelee kwenye kifaa chochote",
                                    "Huhitaji kuingia ili kusoma"]),
  ("FARAGHA", ["Hakuna matangazo. Hakuna ufuatiliaji kwenye programu au tovuti nyingine", "Takwimu za matumizi bila jina ukiruhusu tu",
               "Futa akaunti na data yako ndani ya programu"])],
 "Global Quran ni sehemu ya GlobalQuran.com, iliyojengwa na kutunzwa tangu 2006.")

bad = 0
for loc, e in ios.items():
    for k, n in mac["LIMITS"].items():
        if len(e[k]) > n: bad += 1; print(f"ios {loc} {k}: {len(e[k])} > {n}")
    if SHORTCUTS[loc] in e["description"] or e["description"].startswith(L[loc]["description"].split("\n\n")[0]):
        bad += 1; print(f"ios {loc}: still the Mac text")
for loc, e in play.items():
    for k, n in (("title", 30), ("shortDescription", 80), ("fullDescription", 4000)):
        if len(e[k]) > n: bad += 1; print(f"play {loc} {k}: {len(e[k])} > {n}: {e[k] if n <= 80 else ''}")
print(len(ios), "App Store languages,", len(play), "Google Play languages,", bad, "problems")
if not bad:
    for name, data in (("ios", ios), ("play", play)):
        json.dump(data, open(os.path.join(HERE, name + ".json"), "w"), ensure_ascii=False, indent=1)
sys.exit(1 if bad else 0)
