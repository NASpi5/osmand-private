package net.osmand.plus.mine.search

/**
 * What the places of a kind are to have, as people ask for it: "dog friendly pubs", "cafes with wifi near me", "24 hour pharmacy".
 *
 * [words] is how the title of a search says it, behind the kind and where: typed again, they mean the same. [before] and [after]
 * are what else people say for it, ahead of the kind and behind it. [isOfFood]: nobody asks for it but where one eats and drinks.
 * [other]: what they say behind the kind in Italian, Spanish, French, German and Portuguese: "farmacia aperta", "pizza sin gluten".
 */
enum class Wish(val words: String, before: String = "", after: String = "", internal val isOfFood: Boolean = false, other: String = "") {
	OPEN_NOW("open now", after = "that are open, that is open, thats open, open right now",
		other = each("aperto/aperta/aperti/aperte", "ora", "adesso", "oggi", "in questo momento") + ", di turno, " +
			each("abierto/abierta/abiertos/abiertas", "ahora", "ahora mismo", "hoy") + ", de guardia, " +
			each("ouvert/ouverte/ouverts/ouvertes", "maintenant", "aujourdhui") + ", de garde, geöffnet, geoffnet, offen, jetzt geöffnet, " +
			"jetzt geoffnet, jetzt offen, heute geöffnet, heute geoffnet, heute offen, notdienst, " + each("aberto/aberta/abertos/abertas", "agora", "hoje")),
	OPEN_LATE("open late", "late night, late opening", "open at night, open till late, open until late, late night",
		other = "di notte, notturno, notturna, notturni, notturne, aperto di notte, aperta di notte, aperti di notte, aperte di notte, aperto fino a tardi, " +
			"aperti fino a tardi, de noche, nocturno, nocturna, abierto de noche, abierta de noche, abiertos de noche, de nuit, ouvert la nuit, ouverte la nuit, " +
			"nachts, nachts geöffnet, nachts geoffnet, a noite, à noite, aberto a noite, aberto à noite"),
	OPEN_ALWAYS("open 24 hours", "24 hour, 24 hours, 24hr, 24 hr, 24h, 24 7, 24/7, all night",
		"24 hours, 24 7, 24/7, open 24 7, open 24/7, open all night, all night",
		other = "24 ore, 24 ore su 24, h24, h 24, 24h, 24/24, " + each("aperto/aperta/aperti/aperte", "24 ore", "24 ore su 24", "h24", "24h", "tutta la notte", "sempre") +
			", 24 horas, las 24 horas, " + each("abierto/abierta/abiertos/abiertas/aberto/aberta", "24 horas", "las 24 horas", "24h", "toda la noche", "toda a noite") +
			", 24 heures, 24h/24, 24 heures sur 24, " + each("ouvert/ouverte/ouverts/ouvertes", "24 heures", "24h/24", "24h", "24 heures sur 24", "toute la nuit") +
			", 24 stunden, rund um die uhr, 24 stunden geöffnet, 24 stunden geoffnet, 24 stunden offen, die ganze nacht"),
	FREE("for free", "free, kostenlose, kostenloser, kostenloses", "that are free, that is free, free of charge, free entry",
		other = "gratis, gratuito, gratuita, gratuiti, gratuite, libero, libera, liberi, libere, a ingresso libero, a ingresso gratuito, ingresso libero, " +
			"ingresso gratuito, gratuitos, gratuitas, entrada gratis, entrada libre, con entrada gratis, gratuit, gratuits, gratuites, entree gratuite, entrée gratuite, " +
			"entree libre, entrée libre, kostenlos, umsonst, mit freiem eintritt, eintritt frei, grátis"),
	OUTDOOR("with outdoor seating", after = "with a garden, with garden, with gardens, with beer garden, with a beer garden, with terrace, " +
		"with a terrace, with outside seating, with seating outside, with tables outside, with outdoor space, outdoor seating", isOfFood = true,
		other = "con giardino, con terrazza, con terrazzo, con dehors, con tavoli allaperto, con tavolini allaperto, con tavoli fuori, con posti allaperto, " +
			"con terraza, con jardin, con jardín, con mesas afuera, avec terrasse, avec une terrasse, avec jardin, en terrasse, mit terrasse, mit garten, " +
			"mit biergarten, com esplanada, com terraco, com terraço, com jardim"),
	WIFI("with wifi", after = "with wi-fi, with free wifi, with free wi-fi, with internet",
		other = "con wifi, con wi-fi, con il wifi, con wifi gratis, con wifi gratuito, con internet, avec wifi, avec wi-fi, avec le wifi, avec internet, " +
			"mit wlan, mit wifi, mit internet, com wifi, com wi-fi, com internet"),
	MUSIC("with live music", "live music", "with music, live music", isOfFood = true,
		other = "con musica, con musica dal vivo, musica dal vivo, con musica live, con musica en vivo, con música en vivo, musica en vivo, música en vivo, " +
			"avec musique, avec musique live, avec de la musique, mit musik, mit livemusik, mit live musik, com musica, com música, com musica ao vivo, com música ao vivo"),
	DOGS("where dogs are allowed", "dog friendly, dog-friendly",
		"dog friendly, dog-friendly, that allow dogs, that welcome dogs, that are dog friendly, with a dog, with my dog",
		other = "con cane, con cani, con il cane, con i cani, con un cane, che accetta cani, che accettano cani, che accetta i cani, che accettano i cani, " +
			"che ammettono cani, dove sono ammessi i cani, dove portare il cane, con perro, con perros, que acepta perros, que aceptan perros, que admiten perros, " +
			"avec chien, avec un chien, avec son chien, qui accepte les chiens, qui acceptent les chiens, mit hund, mit hunden, com cao, com cão, com caes, com cães, " +
			"que aceitam caes, que aceitam cães"),
	WHEELCHAIR("with wheelchair access", "wheelchair accessible, wheelchair friendly, accessible, step free",
		"wheelchair accessible, with step free access, with disabled access, for wheelchairs",
		other = "accessibile, accessibili, accessibile ai disabili, accessibili ai disabili, per disabili, per i disabili, accesible, accesibles, para discapacitados, " +
			"para minusvalidos, para minusválidos, accessibles, accessible aux handicapes, accessible aux handicapés, pour handicapes, pour handicapés, " +
			"rollstuhlgerecht, barrierefrei, acessivel, acessível, para deficientes"),
	VEGETARIAN("with vegetarian options", "vegetarian friendly, veggie friendly, vegetarian, veggie, vegetarische, vegetarisches, vegetarischer",
		"with vegetarian food, vegetarian options, for vegetarians", true,
		other = "vegetariano, vegetariana, vegetariani, vegetariane, vegetarianos, vegetarianas, per vegetariani, para vegetarianos, con opzioni vegetariane, " +
			"con piatti vegetariani, con opciones vegetarianas, vegetarien, végétarien, vegetarienne, végétarienne, vegetariens, végétariens, vegetariennes, " +
			"végétariennes, vegetarisch"),
	VEGAN("with vegan options", "vegan friendly, vegan, vegane, veganes, veganer", "with vegan food, vegan options, for vegans", true,
		other = "vegan, vegano, vegana, vegani, vegane, veganos, veganas, per vegani, para veganos, con opzioni vegane, con piatti vegani, con opciones veganas, " +
			"vegans, vegetalien, végétalien, vegetalienne, végétalienne"),
	GLUTEN_FREE("with gluten free options", "gluten free, gluten-free, glutenfreie, glutenfreies, glutenfreier", "with gluten free food, gluten free options", true,
		other = "gluten free, senza glutine, per celiaci, sin gluten, para celiacos, para celíacos, sans gluten, glutenfrei, ohne gluten, sem gluten, sem glúten"),
	HALAL("with halal food", "halal", "halal, that are halal", true),
	TAKEAWAY("with takeaway", after = "that do takeaway, for takeaway, to take away, to go, takeaway, takeout", isOfFood = true,
		other = "da asporto, dasporto, asporto, da portare via, para llevar, a emporter, à emporter, zum mitnehmen, para levar, para viagem"),
	DELIVERY("with delivery", after = "that deliver, that delivers, delivery", isOfFood = true,
		other = "a domicilio, con consegna, con consegna a domicilio, consegna a domicilio, che consegna, che consegnano, con entrega a domicilio, " +
			"con reparto, a domicile, à domicile, en livraison, livraison, livraison a domicile, livraison à domicile, avec livraison, lieferdienst, " +
			"mit lieferung, mit lieferdienst, com entrega, ao domicilio, ao domicílio"),
	COVERED("under a roof", "covered, sheltered, überdachte, überdachter", "with a roof, under cover, that are covered, that is covered",
		other = "coperto, coperta, coperti, coperte, al coperto, cubierto, cubierta, cubiertos, cubiertas, couvert, couverte, couverts, couvertes, " +
			"überdacht, uberdacht, coberto, coberta"),
	BABY_CHANGING("with baby changing", after = "with changing table, with a changing table, with baby change",
		other = "con fasciatoio, con cambiador, avec table a langer, avec table à langer, mit wickeltisch, com fraldario");

	/** It is about when a place is open, not about what it has. */
	val isOfHours: Boolean get() = this == OPEN_NOW || this == OPEN_LATE || this == OPEN_ALWAYS

	internal val before: List<List<String>> = phrases(before)
	internal val after: List<List<String>> = phrases("$words, $after")
	internal val other: List<List<String>> = phrases(other)

	/** Those behind the kind that stand in no name: a "Lucky Star Takeaway" is a name. */
	internal val afterAll: List<List<String>> = (this.after + this.other).filter { it.size > 1 && it[0] in SAYING }.sortedByDescending { it.size }
}

/** What a wish begins with where it says so. */
private val SAYING = setOf("with", "that", "thats", "where", "for", "under", "open", "aperto", "aperta", "aperti", "aperte", "abierto", "abierta", "abiertos",
	"abiertas", "ouvert", "ouverte", "ouverts", "ouvertes", "jetzt", "heute", "aberto", "aberta", "abertos", "abertas")

/** Each of the [words] alone, and with each of the [ends] behind it: "aperta, aperta ora". */
private fun each(words: String, vararg ends: String): String = words.split('/').flatMap { word -> listOf(word) + ends.map { "$word $it" } }.joinToString()

/** The longest first: "open 24 hours" ends with "24 hours" as well. */
private fun phrases(all: String): List<List<String>> =
	all.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }.sortedByDescending { it.size }
