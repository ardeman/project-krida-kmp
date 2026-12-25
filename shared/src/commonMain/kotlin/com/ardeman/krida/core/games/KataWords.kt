package com.ardeman.krida.core.games

/** Languages a Kata Berantai room accepts words in. */
object KataLang {
    const val ID = "id"
    const val EN = "en"
    /** Words of either language count; used by quick match, where strangers may not share one. */
    const val BOTH = "both"
    val ALL = listOf(ID, EN, BOTH)
}

/** One category with its word list per language. */
class KataCategory internal constructor(val id: String, val title: PenyusupText, idWords: String, enWords: String) {
    internal val indonesian = split(idWords)
    internal val english = split(enWords)

    /** Accepted words of [lang], by [KataWords.key]. */
    private val byLang: Map<String, Map<String, String>> by lazy {
        mapOf(
            KataLang.ID to index(indonesian),
            KataLang.EN to index(english),
            KataLang.BOTH to index(indonesian + english),
        )
    }

    fun words(lang: String): Map<String, String> = byLang[lang] ?: byLang.getValue(KataLang.BOTH)

    private companion object {
        fun split(words: String) = words.split(',').map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }
        fun index(words: List<String>) = words.associateBy(KataWords::key)
    }
}

/**
 * The words Kata Berantai accepts, shipped with the app so a game needs no internet and the
 * host decides the same way on Android and iOS. A real word that is not listed is refused
 * without a penalty. Entries are base forms: singular in English, no affix play in Indonesian.
 */
object KataWords {
    const val MAX_WORD_LENGTH: Int = 40

    /** Letters only, lower case, so "Nasi Goreng", "nasi-goreng" and "nasigoreng" are one word. */
    fun key(word: String): String = buildString {
        for (c in word.take(MAX_WORD_LENGTH).lowercase()) {
            when (c) {
                in 'a'..'z' -> append(c)
                'é', 'è', 'ê', 'ë' -> append('e')
                'á', 'à', 'â', 'ä', 'ã', 'å' -> append('a')
                'í', 'ì', 'î', 'ï' -> append('i')
                'ó', 'ò', 'ô', 'ö', 'õ' -> append('o')
                'ú', 'ù', 'û', 'ü' -> append('u')
                'ñ' -> append('n')
                'ç' -> append('c')
                else -> Unit
            }
        }
    }

    fun byId(id: String): KataCategory? = ALL.firstOrNull { it.id == id }

    val ALL: List<KataCategory> = listOf(
        KataCategory(
            "food", PenyusupText("Makanan & minuman", "Food & drinks"),
            """
            abon, acar, agar-agar, air, arem-arem, asinan, ayam bakar, ayam geprek, ayam goreng, bakpao, bakpia, bakso,
            bakwan, bandrek, batagor, bebek goreng, bihun, bika ambon, bir pletok, biskuit, bolu, bubur, bubur ayam, bumbu,
            burger, cakwe, cendol, cilok, cimol, cireng, cokelat, combro, cuka, dadar gulung, dawet, dendeng, dodol, donat,
            emping, empal, es campur, es krim, es teh, es teler, fu yung hai, gado-gado, garam, geplak, getuk, gudeg, gula,
            gulai, hamburger, havermut, ikan bakar, jamu, jeli, jus, kaldu, karedok, kari, kastengel, keju, kecap, kembang gula, kentang goreng,
            kerak telor, keripik, kerupuk, ketan, ketoprak, ketupat, klepon, kolak, kopi, kue, kuah, kue cubit, kue lapis,
            kwetiau, lalapan, lapis legit, lemper, lontong, lotek, lumpia, madu, makaroni, martabak, mentega, mi, mi ayam,
            mi goreng, minyak, nagasari, nasi, nasi goreng, nasi kuning, nasi uduk, nastar, nugget, odading, oncom, onde-onde,
            opor, oseng-oseng, otak-otak, pai, pastel, pecel, pempek, pepes, perkedel, permen, petis, piza, pukis, puding,
            putu, rawon, rempeyek, rendang, risol, rengginang, roti, roti bakar, rujak, sagu, salad, sambal, santan, sate,
            sayur asem, sayur lodeh, seblak, semur, serabi, sereal, sirop, siomay, sop, sop buntut, sosis, soto, spageti,
            susu, tahu, tape, teh, tekwan, telur, tempe, tepung, terasi, tiwul, tongseng, tumpeng, tumis kangkung, uli,
            urap, wajik, wedang jahe, wedang ronde, yoghurt, yangko
            """,
            """
            apple pie, bacon, bagel, baguette, barbecue, beef, biscuit, bread, broth, brownie, burger, burrito, butter,
            cake, candy, caramel, cereal, cheese, cheesecake, chicken, chips, chocolate, chowder, cider, cocoa, coffee,
            cookie, cracker, cream, crepe, croissant, cupcake, curry, custard, doughnut, dumpling, egg, eclair, eggnog,
            enchilada, espresso, falafel, fish, fondue, french fries, fried rice, fudge, garlic bread, gelato, gingerbread,
            granola, gravy, gumbo, ham, hamburger, honey, hot dog, hummus, ice cream, iced tea, icing, jam, jelly, jerky,
            juice, kebab, ketchup, kimchi, lamb, lasagna, latte, lemonade, lollipop, macaroni, maple syrup, marshmallow,
            mayonnaise, meatball, milk, milkshake, mousse, muffin, mustard, nachos, noodle, nougat, nugget, oatmeal, oil,
            omelette, onion ring, pancake, pasta, pastry, peanut butter, pepper, pickle, pie, pizza, popcorn, porridge,
            pretzel, pudding, quesadilla, quiche, ramen, ravioli, rice, risotto, roll, salad, salami, salsa, salt,
            sandwich, sauce, sausage, scone, smoothie, soda, sorbet, soup, spaghetti, steak, stew, sugar, sundae, sushi,
            syrup, taco, tart, tea, tiramisu, toast, toffee, tofu, tortilla, truffle, tuna, udon, vanilla, vinegar,
            waffle, water, wrap, yogurt, ziti
            """,
        ),
        KataCategory(
            "animals", PenyusupText("Hewan", "Animals"),
            """
            anjing, anoa, angsa, ayam, babi, babirusa, badak, bajing, bandeng, bangau, banteng, bebek, bekantan, belalang,
            belibis, belut, beo, beruang, beruk, biawak, buaya, bulus, bunglon, burung hantu, cacing, camar, capung, cecak,
            cendrawasih, citah, cucak rawa, cumi-cumi, domba, elang, entok, gagak, gajah, gurame, gurita, garengpung,
            harimau, hiu, iguana, ikan, itik, jalak, jangkrik, jerapah, kadal, kakaktua, kalajengking, kalkun, kambing,
            kancil, kanguru, kasuari, katak, kecoak, keledai, kelelawar, kelinci, kelomang, kepik, kepiting, kera, kerang,
            kerapu, kerbau, kijang, koala, kodok, komodo, kuau, kucing, kuda, kuda laut, kuda nil, kukang, kumbang,
            kunang-kunang, kupu-kupu, kura-kura, kutu, labi-labi, laba-laba, lalat, landak, lebah, lele, lintah, lobster,
            luwak, lumba-lumba, lutung, macan, maleo, marmut, merak, merpati, monyet, mujair, musang, nila, nuri,
            nyamuk, orang utan, orong-orong, oposum, panda, pari, paus, pelikan, penguin, penyu, perkutut, piton, puma,
            puyuh, rajawali, rakun, rayap, rubah, rusa, salamander, sapi, semut, serigala, siamang, siput, singa, tapir,
            tarsius, tawon, teripang, tenggiri, teri, tikus, tokek, tongkol, trenggiling, tuna, tupai, 
            ubur-ubur, udang, ular, ulat, undur-undur, unta, walang sangit, walet, wereng, yuyu, zebra
            """,
            """
            albatross, alligator, alpaca, ant, anteater, antelope, armadillo, baboon, badger, bat, bear, beaver, bee, beetle,
            bird, bison, buffalo, butterfly, camel, canary, cat, caterpillar, catfish, chameleon, cheetah, chicken, chimpanzee,
            chipmunk, clam, cobra, cockroach, cod, cow, coyote, crab, crane, cricket, crocodile, crow, deer, dog, dolphin,
            donkey, dove, dragonfly, duck, eagle, earthworm, echidna, eel, egret, elephant, elk, emu, falcon, ferret, finch,
            firefly, fish, flamingo, flea, fly, fox, frog, gazelle, gecko, gibbon, giraffe, goat, goldfish, goose, gorilla,
            grasshopper, hamster, hare, hawk, hedgehog, hen, heron, hippopotamus, hornet, horse, hummingbird, hyena, ibis,
            iguana, impala, insect, jackal, jaguar, jellyfish, kangaroo, kingfisher, kiwi, koala, komodo dragon, ladybug,
            lemur, leopard, lion, lizard, llama, lobster, lynx, macaw, magpie, manatee, mantis, meerkat, mole, mongoose,
            monkey, moose, mosquito, moth, mouse, mule, narwhal, newt, nightingale, numbat, ocelot, octopus, okapi, opossum,
            orangutan, orca, ostrich, otter, owl, ox, oyster, panda, panther, parrot, peacock, pelican, penguin, pig,
            pigeon, platypus, polar bear, porcupine, puma, quail, quokka, rabbit, raccoon, rat, raven, reindeer, rhinoceros,
            robin, rooster, salamander, salmon, scorpion, seahorse, seal, shark, sheep, shrimp, skunk, sloth, snail, snake,
            sparrow, spider, squid, squirrel, starfish, stork, swan, tapir, tarantula, termite, tiger, toad, toucan, trout,
            tuna, turkey, turtle, urchin, viper, vulture, wallaby, walrus, wasp, weasel, whale, wolf, wombat, woodpecker,
            worm, yak, yellowjacket, zebra
            """,
        ),
        KataCategory(
            "plants", PenyusupText("Buah, sayur & tanaman", "Fruit, vegetables & plants"),
            """
            alang-alang, alpukat, anggrek, anggur, apel, aren, asam jawa, asparagus, aster, bakau, bambu, bawang merah,
            bawang putih, bayam, belimbing, bengkuang, beringin, bit, blewah, bluberi, bonsai, brokoli, buncis, bunga matahari,
            cabai, cempaka, cempedak, cendana, cengkih, ceri, cincau, cokelat, dahlia, daun bawang, daun salam, delima,
            duku, durian, edelweis, enau, eceng gondok, gambas, gandum, ganggang, gaharu, genjer, hanjuang, hortensia, ilalang, iris, jagung, jahe, jambu,
            jamur, jati, jengkol, jeruk, jeruk nipis, kacang hijau, kacang panjang, kacang tanah, kaktus, kamboja, kangkung,
            kapas, kapulaga, karet, katuk, kayu manis, kecombrang, kedelai, kedondong, kelapa, kelapa sawit, kelengkeng,
            kelor, kemangi, kemiri, kenanga, kencur, kentang, kersen, kesemek, ketimun, ketumbar, kiwi, kol, kopi, kumis kucing,
            kunyit, kurma, labu, labu siam, lada, lemon, lengkuas, leci, lidah buaya, lobak, lontar, lumut, mahoni, mangga,
            manggis, markisa, matoa, mawar, melati, melinjo, melon, mengkudu, mentimun, merica, nanas, nangka, buah naga,
            nilam, nipah, okra, oyong, padi, pakcoy, pala, palem, pandan, pakis, pare, pepaya, persik, petai, pinang, pinus,
            pir, pisang, plum, putri malu, rambutan, rosela, rotan, rumput, rumput laut, sagu, salak, sawi, sawo, selada,
            seledri, semangka, serai, sengon, singkong, sirih, sirsak, srikaya, stroberi, sukun, talas, tebu, teh, temulawak,
            tembakau, teratai, terung, tomat, tulip, tauge, ubi, ubi jalar, ulin, vanili, wijen, wortel, waru, zaitun, zukini
            """,
            """
            acacia, almond, aloe vera, apple, apricot, artichoke, asparagus, aster, avocado, bamboo, banana, banyan, barley,
            basil, bean, beet, birch, blackberry, blueberry, broccoli, cabbage, cactus, cantaloupe, carnation, carrot, cashew,
            cassava, cauliflower, cedar, celery, cherry, chestnut, chili, cinnamon, clove, clover, coconut, corn, cotton,
            cranberry, cucumber, daffodil, dahlia, daisy, dandelion, date, dill, dragon fruit, durian, edamame, eggplant,
            elderberry, elm, endive, eucalyptus, fennel, fern, fig, garlic, geranium, ginger, grape, grapefruit, grass, guava,
            hazelnut, hibiscus, horseradish, hyacinth, hydrangea, iris, ivy, jackfruit, jasmine, juniper, kale, kiwi, kumquat,
            lavender, leek, lemon, lemongrass, lentil, lettuce, lilac, lily, lime, lotus, lychee, mandarin, mango, mangosteen,
            mangrove, maple, marigold, melon, mint, moss, mulberry, mushroom, mustard, nectarine, nettle, nutmeg, oak, oat,
            okra, oleander, olive, onion, orange, orchid, oregano, palm, papaya, parsley, parsnip, passion fruit, pea, peach,
            peanut, pear, pecan, pepper, persimmon, pine, pineapple, pistachio, plum, pomegranate, poppy, potato, pumpkin,
            quince, quinoa, radish, raspberry, reed, rhubarb, rice, rose, rosemary, rubber tree, saffron, sage, seaweed, sesame,
            shallot, snake fruit, soybean, spinach, squash, starfruit, strawberry, sugarcane, sunflower, sweet potato,
            tamarind, tangerine, taro, thyme, tomato, tulip, turmeric, turnip, ube, vanilla, violet, walnut, wasabi,
            watercress, watermelon, wheat, willow, yam, yarrow, yew, yucca, zucchini
            """,
        ),
        KataCategory(
            "places", PenyusupText("Negara & kota", "Countries & cities"),
            """
            aceh, afganistan, afrika selatan, albania, aljazair, ambon, amerika serikat, amsterdam, argentina, arab saudi,
            athena, australia, austria, balikpapan, bandung, bandar lampung, banda aceh, bangkok, bangladesh, banjarmasin,
            banyuwangi, barcelona, batam, batu, beijing, bekasi, belanda, belgia, bengkulu, berlin, blitar, bogor, brasil,
            brunei, bukittinggi, cilacap, cilegon, cimahi, cirebon, denmark, denpasar, depok, dili, doha, dubai, dumai,
            ekuador, estonia, etiopia, fiji, filipina, finlandia, garut, ghana, gorontalo, gresik, guatemala, hanoi, haiti,
            hongaria, hong kong, india, indonesia, inggris, irak, iran, irlandia, islandia, istanbul, italia, jakarta, jamaika,
            jambi, jayapura, jember, jepang, jepara, jerman, kairo, kamboja, kanada, karawang, kebumen, kediri, kendari, kenya,
            klaten, kolombia, korea selatan, korea utara, kroasia, kuala lumpur, kuba, kudus, kupang, kuwait, lampung, laos,
            latvia, lebanon, libia, lisabon, lituania, lombok, london, lumajang, madagaskar, madiun, madrid, magelang,
            makassar, malang, malaysia, maladewa, mali, manado, manila, manokwari, maroko, mataram, medan, meksiko, merauke,
            mesir, mojokerto, mongolia, moskwa, myanmar, namibia, nepal, nigeria, norwegia, oman, osaka, oslo, padang, pakistan,
            palangka raya, palembang, palestina, palu, panama, papua nugini, paraguay, paris, pekalongan, pekanbaru, peru,
            polandia, pontianak, portugal, praha, prancis, purwokerto, qatar, roma, rumania, rusia, sabang, salatiga, samarinda,
            selandia baru, semarang, senegal, seoul, serang, serbia, sidoarjo, singapura, singkawang, slovenia, solo, somalia,
            sorong, spanyol, sri lanka, sudan, sukabumi, surabaya, surakarta, suriah, swedia, swiss, sydney, taiwan, tangerang,
            tanzania, tarakan, tasikmalaya, tegal, ternate, thailand, timor leste, tokyo, tunisia, turki, ubud, uganda, ukraina,
            uni emirat arab, uruguay, uzbekistan, vatikan, venezuela, vietnam, wina, wonosobo, yaman, yogyakarta, yordania,
            yunani, zambia, zimbabwe
            """,
            """
            afghanistan, albania, algeria, amsterdam, angola, argentina, armenia, athens, atlanta, auckland, australia, austria,
            azerbaijan, bahamas, bahrain, bangkok, bangladesh, barbados, barcelona, beijing, belarus, belgium, belize, benin,
            berlin, bhutan, bolivia, boston, botswana, brazil, brunei, brussels, budapest, bulgaria, cairo, cambodia, cameroon,
            canada, cape town, chad, chicago, chile, china, colombia, copenhagen, costa rica, croatia, cuba, cyprus, dallas,
            delhi, denmark, denver, doha, dominica, dubai, dublin, ecuador, edinburgh, egypt, el salvador, england, eritrea,
            estonia, ethiopia, fiji, finland, florence, france, gabon, gambia, geneva, georgia, germany, ghana, glasgow,
            greece, grenada, guatemala, guinea, guyana, haiti, hanoi, havana, helsinki, honduras, hong kong, houston, hungary,
            iceland, india, indonesia, iran, iraq, ireland, israel, istanbul, italy, jakarta, jamaica, japan, jerusalem, jordan,
            kazakhstan, kenya, kiribati, kuwait, kyoto, kyrgyzstan, laos, latvia, lebanon, lesotho, liberia, libya, lima,
            lisbon, lithuania, london, los angeles, luxembourg, madagascar, madrid, malawi, malaysia, maldives, mali, malta,
            manila, mauritius, melbourne, mexico, miami, milan, moldova, monaco, mongolia, montenegro, montreal, morocco,
            moscow, mozambique, mumbai, munich, myanmar, nairobi, namibia, naples, nauru, nepal, netherlands, new york,
            new zealand, nicaragua, niger, nigeria, north korea, norway, oman, osaka, oslo, ottawa, oxford, pakistan, palau,
            palestine, panama, paraguay, paris, perth, peru, philippines, poland, portugal, prague, qatar, quebec, rome,
            romania, russia, rwanda, samoa, san francisco, saudi arabia, scotland, seattle, senegal, seoul, serbia, shanghai,
            singapore, slovakia, slovenia, somalia, south africa, south korea, spain, sri lanka, stockholm, sudan, suriname,
            sweden, switzerland, sydney, syria, taiwan, tajikistan, tanzania, thailand, togo, tokyo, tonga, toronto, tunisia,
            turkey, turkmenistan, uganda, ukraine, united kingdom, united states, uruguay, utrecht, uzbekistan, vancouver,
            vanuatu, venezuela, venice, vienna, vietnam, wales, warsaw, washington, wellington, yemen, yokohama, york, zagreb,
            zambia, zimbabwe, zurich
            """,
        ),
        KataCategory(
            "things", PenyusupText("Benda di rumah & sekolah", "Things at home & school"),
            """
            alarm, amplop, asbak, atap, baki, baju, bangku, bantal, baskom, baterai, bel, benang, bendera, bola, boneka, botol,
            buku, bingkai, bor, cangkir, celana, celengan, cermin, cobek, colokan, congklak, corong, cincin, dandang, dapur,
            dasi, dinding, dipan, dispenser, dompet, dus, ember, engsel, eskalator, ensiklopedia, foto, gantungan, garasi,
            garpu, gayung, gelang, gelas, gembok, gergaji, genteng, gitar, globe, gorden, guling, gunting, handuk, helm, hanger,
            ijazah, jam, jarum, jaket, jas hujan, jendela, jemuran, kabel, kaca, kacamata, kaleng, kalender, kalkulator,
            kalung, kamera, kamus, kantong, kapur, karpet, kartu, kasur, kaus, kemoceng, kemeja, keranjang, keran, kertas, keset,
            kipas, kipas angin, kloset, koin, komik, kompor, komputer, koper, koran, korek api, kotak, kresek, kuali, kulkas,
            kunci, kursi, kuas, lampu, lantai, laptop, lap, layar, lem, lemari, lilin, loker, lonceng, magnet, majalah, mangkuk,
            martil, masker, meja, meja belajar, mikrofon, mistar, mug, nampan, novel, obeng, obor, oven, paku, palu, panci,
            papan tulis, parang, payung, pel, penggaris, penghapus, pena, pensil, penjepit, peniti, peta,
            piala, piano, piring, pintu, pisau, pot, pulpen, radio, rak, rak buku, ransel, rapor, remote, rice cooker, sabuk,
            sabun, sajadah, saklar, sampo, sandal, sapu, sapu lidi, sarung, selang, selimut, selotip, sendok, senter, sepatu,
            seprai, serbet, seragam, setrika, sikat, sikat gigi, sisir, sofa, sorban, spidol, spons, stapler, stoples, sumpit,
            surat, taplak, tangga, tas, tablet, teko, telepon, televisi, tempat tidur, termos, tikar, tinta, tirai, tisu, toples,
            topi, tudung saji, ulekan, uang, vas, vas bunga, wadah, wajan, wastafel, wayang, yoyo
            """,
            """
            alarm clock, apron, armchair, atlas, backpack, bag, ball, basket, bathtub, battery, bed, bell, belt, bench, blanket,
            blender, book, bookcase, bottle, bowl, box, broom, brush, bucket, bulb, cabinet, calculator, calendar, camera, candle,
            card, carpet, ceiling, chair, chalk, chalkboard, clock, coat, coin, comb, comic, compass, computer, couch, crayon,
            cup, cupboard, curtain, cushion, desk, dictionary, dish, dishwasher, doll, door, doorbell, drawer, dresser, drill,
            dustbin, earphone, easel, envelope, eraser, extension cord, fan, faucet, flag, flashlight, flask, floor, folder, fork,
            frame, fridge, frying pan, furniture, garage, glass, globe, glove, glue, guitar, hairbrush, hairdryer, hammer, hanger,
            hat, headphone, heater, helmet, highlighter, hook, ink, iron, ironing board, jacket, jar, jigsaw, jug, kettle, key,
            keyboard, knife, knob, ladder, ladle, lamp, laptop, lightbulb, locker, lock, magazine, magnet, map, marker, mat,
            matchbox, mattress, microwave, mirror, mop, mug, nail, napkin, needle, newspaper, notebook, oven, padlock, paint,
            paintbrush, pan, paper, paperclip, pen, pencil, pencil case, phone, piano, picture, pillow, pin, plate, plug, pot,
            poster, printer, quilt, radio, rake, razor, refrigerator, remote, ribbon, roof, rope, rug, ruler, scale, scarf,
            schoolbag, scissors, screen, screwdriver, shampoo, sharpener, sheet, shelf, shoe, shower, sink, soap, sofa, spatula,
            sponge, spoon, stapler, stool, stove, switch, table, tablecloth, tablet, tape, teapot, telephone, television, textbook,
            thermometer, thermos, tile, tissue, toaster, toilet, toothbrush, towel, toy, trash can, tray, umbrella, uniform,
            utensil, vacuum cleaner, vase, violin, wall, wallet, wardrobe, washing machine, watch, watering can, whiteboard,
            window, xylophone, yarn, yo-yo, zipper
            """,
        ),
        KataCategory(
            "jobs", PenyusupText("Pekerjaan", "Jobs"),
            """
            admin, agen, ahli gizi, aktor, aktris, akuntan, analis, animator, apoteker, arkeolog, arsitek, artis, asisten,
            astronaut, astronom, atlet, badut, bankir, barista, bidan, bupati, buruh, camat, chef, dalang, desainer,
            detektif, dirigen, direktur, dokter, dokter gigi, dokter hewan, dosen, editor, ekonom, fotografer, gubernur, guru,
            guru besar, hakim, ilmuwan, ilustrator, insinyur, instruktur, jaksa, joki, juru kamera, juru masak, juru parkir, jurnalis,
            kapten, karyawan, kasir, kepala kepala sekolah, komedian, komikus, komposer, konsultan, koki, kondektur, kuli,
            kurir, lurah, manajer, mandor, masinis, mekanik, menteri, model, montir, muazin, musisi, nakhoda, nelayan,
            notaris, novelis, operator, pakar, pandai besi, pawang, pedagang, pegawai, pelatih, pelaut, pelawak, pelayan, pelukis,
            pemadam kebakaran, pemahat, pemandu wisata, pembalap, pembantu, pembawa acara, pemburu, pemulung, penari, pendeta,
            peneliti, penerbang, penerjemah, pengacara, pengrajin, pengusaha, penjahit, penjaga toko, penulis, penyair, penyanyi,
            penyiar, perancang busana, perawat, pesulap, petani, peternak, petinju, pilot, polisi, pramugari, pramusaji, presenter,
            presiden, produser, programmer, psikolog, psikiater, pustakawan, reporter, resepsionis, salesman, satpam, sejarawan,
            sekretaris, seniman, sopir, sopir bus, sutradara, teknisi, tentara, teller, terapis, tukang becak, tukang cukur,
            tukang kayu, tukang kebun, tukang las, tukang ojek, ustaz, wali kota, wartawan, wasit, youtuber
            """,
            """
            accountant, actor, actress, acrobat, analyst, animator, archaeologist, architect, artist, assistant, astronaut,
            astronomer, athlete, author, babysitter, baker, banker, barber, barista, biologist, blacksmith, bricklayer, builder,
            bus driver, butcher, butler, carpenter, cashier, chef, chemist, clerk, cleaner, clown, coach, comedian, composer,
            conductor, cook, courier, dancer, dentist, designer, detective, developer, director, diver, doctor, driver, economist,
            editor, electrician, engineer, entrepreneur, farmer, film director, firefighter, fisherman, flight attendant, florist,
            gardener, geologist, governor, guard, guide, hairdresser, historian, housekeeper, illustrator, inspector, interpreter,
            inventor, janitor, jeweler, jockey, journalist, judge, juggler, king, knight, lawyer, lecturer, librarian, lifeguard,
            locksmith, magician, manager, mayor, mechanic, midwife, miner, minister, model, musician, nanny, nurse, nutritionist,
            officer, operator, optician, painter, paramedic, pharmacist, photographer, physicist, pianist, pilot, plumber, poet,
            police officer, politician, porter, postman, president, professor, programmer, psychologist, queen, ranger,
            receptionist, referee, reporter, researcher, sailor, salesperson, scientist, sculptor, secretary, security guard,
            shepherd, singer, soldier, surgeon, tailor, taxi driver, teacher, technician, therapist, trainer, translator, tutor,
            umpire, usher, undertaker, veterinarian, vlogger, waiter, waitress, weaver, web designer, welder, writer, youtuber,
            yoga teacher, zookeeper, zoologist
            """,
        ),
        KataCategory(
            "sports", PenyusupText("Olahraga & permainan", "Sports & games"),
            """
            adu panco, aikido, anggar, angkat besi, arung jeram, atletik, balap karung, balap mobil, balap motor, balap sepeda,
            balok, basket, bekel, biliar, bisbol, boling, bola basket, bola tangan, bola voli, bulu tangkis, catur, congklak,
            dakon, dayung, domino, egrang, engklek, futsal, galasin, gaple, gasing, gobak sodor, golf,
            gulat, gundu, halma, hoki, hulahop, ice skating, jalan cepat, jalan santai, judo, jungkat-jungkit, karambol, karate,
            kartu, kasti, kelereng, kempo, ketapel, kriket, kungfu, lari, lari estafet, layang-layang, lempar cakram,
            lempar lembing, lompat jauh, lompat galah, lompat tali, lompat tinggi, loncat indah, ludo, maraton, memanah, menembak,
            menyelam, monopoli, mancing, muay thai, naik gunung, oray-orayan, otopet, panahan, panjat pinang,
            panjat tebing, paralayang, pencak silat, petak umpet, pingpong, polo, polisi maling, puzzle, renang, rugbi, rubik,
            selancar, senam, sepak bola, sepak takraw, sepatu roda, sepeda, silat, ski, skuas, sumo, sudoku, taekwondo, tarik tambang,
            tebak kata, teka-teki silang, tenis, tenis meja, terjun payung, tinju, tolak peluru, trampolin, triatlon, uno,
            ular tangga, ular naga, voli, wushu, woodball, yoga, yoyo
            """,
            """
            aerobics, aikido, air hockey, archery, arm wrestling, athletics, backgammon, badminton, ballet, baseball, basketball,
            battleship, biathlon, billiards, bingo, blackjack, bobsled, bowling, boxing, bridge, bungee jumping, canoeing, checkers,
            chess, climbing, cricket, croquet, crossword, curling, cycling, darts, decathlon, discus, diving, dodgeball, dominoes,
            equestrian, esports, fencing, field hockey, figure skating, fishing, football, frisbee, futsal, go, go-kart, golf,
            gymnastics, handball, hang gliding, hide and seek, high jump, hiking, hockey, hopscotch, horse racing, hula hoop,
            hurdles, ice hockey, ice skating, jenga, jogging, judo, juggling, jump rope, karate, karting, kayaking, kendo,
            kickball, kickboxing, kite flying, kung fu, lacrosse, long jump, ludo, luge, mahjong, marathon, marbles, monopoly,
            motocross, netball, ninjutsu, orienteering, paddling, paintball, parachuting, paragliding, parkour, pickleball,
            pinball, ping pong, poker, pole vault, polo, pool, puzzle, racing, rafting, relay, roller skating, rowing,
            rugby, running, sailing, scrabble, scuba diving, shooting, shot put, skateboarding, skating, skiing, skipping, skydiving,
            snooker, snorkeling, snowboarding, soccer, softball, solitaire, squash, sudoku, sumo, surfing, swimming, table tennis,
            taekwondo, tag, tennis, tetris, trampoline, triathlon, tug of war, ultimate frisbee, uno, volleyball, walking, water polo,
            weightlifting, windsurfing, wrestling, wushu, yachting, yahtzee, yoga, zumba
            """,
        ),
        KataCategory(
            "nature", PenyusupText("Alam & cuaca", "Nature & weather"),
            """
            abu vulkanik, air, air terjun, akar, alam, angin, angin topan, angkasa, api, arus, asap, asteroid, awan, badai, bahari,
            banjir, batu, batu bara, beku, bintang, bintang jatuh, bukit, bulan, bulan purnama, bumi, cahaya, cuaca, danau, daratan,
            daun, debu, delta, desa, dingin, embun, emas, es, erosi, fajar, fosil, galaksi, gambut, gas, gelombang, gempa bumi,
            gerhana, gerimis, gletser, goa, gua, gunung, gurun, guntur, guruh, halilintar, hawa, hujan, hujan es, hutan, iklim,
            intan, jurang, jeram, jupiter, kabut, karang, kawah, kemarau, kerikil, kilat, kolam, komet, kutub, ladang, lahar,
            langit, laut, lava, lembah, lembap, longsor, lumpur, lereng, magma, mars, matahari, mata air, mendung, merkurius,
            meteor, mineral, muara, musim, musim dingin, musim gugur, musim hujan, musim semi, neptunus, nikel, oase, ombak,
            ozon, padang pasir, padang rumput, palung, panas, pantai, pasang, pasir, pegunungan, pelangi, petir, planet, pohon,
            pulau, puncak, puting beliung, rawa, rimba, rembulan, sabana, salju, samudra, satelit, saturnus, sawah, selat, semak,
            senja, siang, stepa, suhu, sumur, sungai, surya, tanah, tanah liat, tanjung, tata surya, tebing, telaga, teluk, tornado,
            topan, tsunami, tundra, udara, uap, uranus, venus, waduk, wilayah
            """,
            """
            air, altitude, amber, antarctica, arctic, ash, asteroid, atmosphere, aurora, autumn, avalanche, bay, beach, blizzard,
            boulder, breeze, brook, canyon, cave, clay, cliff, climate, cloud, coal, coast, cold, comet, coral, crater, creek,
            crystal, dawn, daylight, desert, dew, diamond, downpour, drizzle, drought, dune, dusk, dust, earth, earthquake, eclipse,
            ecosystem, emerald, equator, erosion, estuary, evening, field, fire, flood, fog, forest, fossil, frost, galaxy, geyser,
            glacier, gold, granite, grassland, gravel, gust, hail, heat, heatwave, hill, horizon, humidity, hurricane, ice, iceberg,
            icicle, island, jungle, jupiter, knoll, lagoon, lake, land, landslide, lava, leaf, lightning, limestone, magma, marble, marsh,
            mars, meadow, mercury, meteor, mineral, mist, monsoon, moon, moonlight, mountain, mud, nebula, neptune, night, north pole,
            oasis, ocean, orbit, ore, oxygen, ozone, peak, pebble, peninsula, planet, plain, plateau, pluto, pond, prairie, quartz,
            quicksand, rain, rainbow, rainforest, reef, ridge, river, rock, ruby, sand, sandstorm, satellite, saturn, savanna, sea,
            season, shore, silver, sky, snow, snowflake, soil, solar system, spring, star, steam, stone, storm, stream, summer, sun,
            sunlight, sunrise, sunset, swamp, temperature, thunder, thunderstorm, tide, tornado, tree, tsunami, tundra, twilight,
            typhoon, universe, uranus, valley, venus, volcano, water, waterfall, wave, weather, wetland, whirlpool, wildfire, wind,
            winter, wood, zenith
            """,
        ),
    )
}
