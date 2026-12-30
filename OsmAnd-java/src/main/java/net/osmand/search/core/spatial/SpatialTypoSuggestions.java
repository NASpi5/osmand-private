package net.osmand.search.core.spatial;

import java.io.IOException;
import java.text.Normalizer;
import java.util.Collections;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import net.osmand.binary.BinaryMapPoiReaderAdapter.PoiRegion;
import net.osmand.binary.NameIndexReader;
import net.osmand.binary.NameIndexReader.NameIndexReaderBytes;
import net.osmand.binary.NameIndexReader.NameIndexReaderMatcher;
import net.osmand.binary.NameIndexReader.PrefixNameValue;
import net.osmand.binary.OsmandOdb.AddressNameIndexDataAtom;
import net.osmand.binary.OsmandOdb.OsmAndAddressNameIndexData.AddressNameIndexData;
import net.osmand.binary.OsmandOdb.OsmAndPoiNameIndex.OsmAndPoiNameIndexData;
import net.osmand.binary.OsmandOdb.OsmAndPoiNameIndexDataAtom;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

/**
 * "Did you mean": the query with its misspelled words corrected. A complete word of at least MIN_LETTERS letters
 * that names at most MAX_OBJECTS objects is corrected to a word one edit away that names RATIO times as many objects
 * (any number when it names none). The rule was chosen on query logs and synthetic typos, see osmandapp/OsmAnd#5409.
 */
// Mapsand: public, as is soundOf(), for the names that the app has in memory
public class SpatialTypoSuggestions {

	// a shorter word has too many neighbours
	// Mapsand: 3, was 4, for "hyde prk". A word of three letters that is a name ("pub", "inn") names more than
	// MAX_OBJECTS objects and is left as it is
	static final int MIN_LETTERS = 3;
	// a word naming more objects is a real name
	static final int MAX_OBJECTS = 1;
	// a word naming one object is corrected only to a neighbour naming this many times more
	static final int RATIO = 300;
	// Mapsand: the same for one that is said like it
	static final int RATIO_SAID = 40;
	// Typos after the key letters are seen in the blocks the word was read from. A typo inside the key of the name
	// index puts the word into another block, so a word naming at most MAX_OBJECTS objects is looked up once more
	// with every one-edit variant of its first KEY_LETTERS letters. The key holds the first
	// charsToBuildPoiNameIndex / charsToBuildAddressNameIndex (4) code points of a word, see IndexCreatorSettings
	// in OsmAnd-tools (java-tools/OsmAndMapCreatorUtilities/src/main/java/net/osmand/obf/preparation/, options
	// --chars-build-poi-nameindex, --chars-build-addr-nameindex). KEY_LETTERS must be at least the longest key of
	// the opened maps: typos in the letters between the two lengths are not found; a shorter key only costs variants.
	static final int KEY_LETTERS = 4;
	// the maps are read nearest first until this many bytes of their name index are read for a word, so the
	// suggestion does not depend on the device speed
	static final int KEY_MAX_BYTES = 1024 * 1024;

	// a word this long may also be two edits away ("restaraunt"), from a name this common
	static final int TWO_EDITS_MIN_LETTERS = 7;
	static final int TWO_EDITS_MIN_OBJECTS = 20;
	// Mapsand: see suggestion()
	static final int OMITTED_WEIGHT = 8;
	// Mapsand: a word with fewer consonants, and the mark for its first vowel, is said like too many others
	static final int LEAST_SOUND = 4;
	static final int MOST_EDITS_SAID = 3;

	private final SpatialSearchContext ctx;
	// words one edit away from a token and the number of objects they name, counted while its atoms are read
	private final Map<SpatialSearchToken, Map<String, int[]>> neighbours = new IdentityHashMap<>();

	SpatialTypoSuggestions(SpatialSearchContext ctx) {
		this.ctx = ctx;
	}

	void clear() {
		neighbours.clear();
	}

	private boolean isCandidate(SpatialSearchToken t) {
		// Mapsand: a Chinese character is a word, and not a letter of one: the temple 清水寺 is no slip for the town 清水
		return ctx.settings.TYPO_SUGGESTION && !t.broad && t.wordNoDot.length() >= MIN_LETTERS
				&& SearchAlgorithms.letters(t.wordNoDot) == t.wordNoDot.length() && t.wordNoDot.codePoints().noneMatch(Character::isIdeographic);
	}

	/**
	 * The words of the name index blocks one edit away from the token (a word still being typed: its beginning). The
	 * blocks are the ones the token itself was read from, so only typos after its key letters are seen.
	 */
	void countNeighbours(SpatialSearchToken t, List<PrefixNameValue> prefixes) throws IOException {
		if (isCandidate(t)) {
			for (PrefixNameValue prefix : prefixes) {
				countNeighbours(t, prefix);
			}
		}
	}

	/**
	 * A word that names at most MAX_OBJECTS objects is looked up once more with a typo in its first letters: the
	 * blocks of the index keys those variants fall into are read and their words one edit away are counted.
	 */
	void readKeyNeighbours() throws IOException {
		for (SpatialSearchToken t : ctx.tokens) {
			if (!isCandidate(t) || t.atoms.size() > MAX_OBJECTS || t.hasPoiCategoryKeys()) {
				continue;
			}
			// every beginning of every variant: a key of the index table matches when it is one of them
			Set<String> beginnings = new HashSet<>();
			for (String v : keyVariants(typoKey(t.wordNoDot), KEY_LETTERS)) {
				for (int i = 1; i <= v.length(); i++) {
					beginnings.add(v.substring(0, i));
				}
			}
			// Mapsand: and the blocks of the names the word is said as, or is said much like
			for (String v : saidAs(typoKey(t.wordNoDot))) {
				for (int i = 1; i <= v.length(); i++) {
					beginnings.add(v.substring(0, i));
				}
			}
			String sound = soundOf(typoKey(t.wordNoDot));
			NameIndexReaderMatcher matcher = new NameIndexReaderMatcher(t.word) {
				@Override
				public boolean matchKey(String key) {
					String begun = typoKey(key);
					return beginnings.contains(begun) || sound.length() >= LEAST_SOUND && begun.length() > 2 && sound.startsWith(soundOf(begun));
				}
			};
			String query = "typo-key " + t.word;
			long bytes = 0;
			for (int fileInd : filesNearestFirst()) {
				if (ctx.isCancelled()) {
					return;
				}
				if (bytes > KEY_MAX_BYTES) {
					break;
				}
				for (NameIndexReader typoReader : ctx.internalFile.get(fileInd).typoReaders) {
					if (typoReader.poiRegion != null ? !ctx.settings.SEARCH_POI : !ctx.settings.SEARCH_ADDR) {
						continue;
					}
					typoReader.resetBytesStat();
					try {
						List<PrefixNameValue> prefixes = ctx.files.get(fileInd).readFullNameIndex(typoReader.setQuery(query, matcher));
						if (prefixes != null) {
							for (PrefixNameValue prefix : prefixes) {
								countNeighbours(t, prefix);
							}
						}
					} finally {
						NameIndexReaderBytes read = typoReader.getBytesStat();
						bytes += read.readTableBytes - read.skipTableBytes + read.readAtomBytes;
						typoReader.clearQuery();
						typoReader.clearPrefixes();
					}
				}
			}
		}
	}

	private List<Integer> filesNearestFirst() {
		List<Integer> order = new ArrayList<>();
		long[] dist = new long[ctx.files.size()];
		for (int i = 0; i < ctx.files.size(); i++) {
			order.add(i);
			dist[i] = Long.MAX_VALUE;
			if (ctx.location != null) {
				long x = MapUtils.get31TileNumberX(ctx.location.getLongitude()), y = MapUtils.get31TileNumberY(ctx.location.getLatitude());
				for (PoiRegion r : ctx.files.get(i).getPoiIndexes()) {
					long dx = Math.max(0, Math.max(r.getLeft31() - x, x - r.getRight31()));
					long dy = Math.max(0, Math.max(r.getTop31() - y, y - r.getBottom31()));
					dist[i] = Math.min(dist[i], dx * dx + dy * dy);
				}
			}
		}
		order.sort(Comparator.comparingLong(i -> dist[i]));
		return order;
	}

	private void countNeighbours(SpatialSearchToken t, PrefixNameValue prefix) throws IOException {
		AddressNameIndexData addrData = prefix.getAddr();
		OsmAndPoiNameIndexData poiData = addrData == null ? prefix.getPoi() : null;
		if (addrData == null && poiData == null) {
			return;
		}
		String typed = typoKey(t.wordNoDot);
		String sound = soundOf(typed);
		List<String> names = new ArrayList<>();
		String curSuffix = null;
		boolean any = false;
		for (String s : addrData != null ? addrData.getSuffixesDictionaryList() : poiData.getSuffixesDictionaryList()) {
			curSuffix = SearchAlgorithms.nameIndexDecodeDictionarySuffix(curSuffix, s);
			String name = typoKey(prefix.key + curSuffix);
			boolean near = name.indexOf(' ') == -1
					&& (isOneEdit(typed, name) || isTwoEdits(typed, name) || (t.incomplete && isOneEditPrefix(typed, name))
					|| saidAs(typed).contains(name) || isSaidAlike(typed, sound, name));
			names.add(near ? name : null);
			any |= near;
		}
		if (!any) {
			return;
		}
		Set<String> inAtom = new HashSet<>();
		if (addrData != null) {
			for (AddressNameIndexDataAtom a : addrData.getAtomList()) {
				countNeighbours(t, names, a.getSuffixesBitsetIndexList(), inAtom);
			}
		} else {
			for (OsmAndPoiNameIndexDataAtom a : poiData.getAtomsList()) {
				if (a.getPoiIndInBlockCount() > 0) {
					countNeighbours(t, names, a.getSuffixesBitsetIndexList(), inAtom);
				}
			}
		}
	}

	private void countNeighbours(SpatialSearchToken t, List<String> names, List<Integer> suffixBits, Set<String> inAtom) {
		inAtom.clear();
		for (int bit : suffixBits) {
			int ind = bit / 2 - 1;
			if (bit != 0 && bit % 2 == 0 && ind < names.size() && names.get(ind) != null && inAtom.add(names.get(ind))) {
				neighbours.computeIfAbsent(t, k -> new HashMap<>()).computeIfAbsent(names.get(ind), k -> new int[1])[0]++;
			}
		}
	}

	/**
	 * The input with its misspelled words corrected, null when there is none.
	 */
	String suggestion(String input, List<SpatialSearchToken> tokens) {
		List<SpatialSearchToken> ordered = new ArrayList<>(tokens);
		ordered.sort(Comparator.comparingInt(t -> t.originalOrder));
		// Mapsand: every misspelled word at once ("britsh musem"), so that two typos cost one more search, not two
		String corrected = null;
		for (SpatialSearchToken t : ordered) {
			Map<String, int[]> near = neighbours.get(t);
			if (!isCandidate(t) || near == null || t.hasPoiCategoryKeys()) {
				continue;
			}
			int objects = t.atoms.size();
			if (objects > MAX_OBJECTS) {
				continue;
			}
			// the word naming most objects; at a tie a word one edit away before a name whose beginning is (typing)
			String typed = typoKey(t.wordNoDot);
			String best = null;
			int bestCount = 0;
			long bestWeight = 0;
			boolean bestWhole = false;
			boolean bestSaid = false;
			for (Entry<String, int[]> e : near.entrySet()) {
				int c = e.getValue()[0];
				boolean said = saidAs(typed).contains(e.getKey()) || isSaidAlike(typed, soundOf(typed), e.getKey());
				if (!said && isTwoEdits(typed, e.getKey())) {
					// any correction one edit away that is common enough itself goes first
					c /= TWO_EDITS_MIN_OBJECTS;
					if (c == 0) {
						continue;
					}
				}
				// Mapsand: a letter left out is the commonest slip of a thumb, so a word that is the typed one with
				// one letter more counts OMITTED_WEIGHT times when the best is chosen: "towr" is "tower" before
				// it is "town". Whether the best is common enough is still asked of its own count. One that is said
				// the same counts as much: "voxhall" is Vauxhall before it is a Foxhall
				long w = isOmitted(typed, e.getKey()) || said ? (long) c * OMITTED_WEIGHT : c;
				boolean whole = isOneEdit(typed, e.getKey());
				if (best == null || w > bestWeight || (w == bestWeight && ((whole && !bestWhole)
						|| (whole == bestWhole && e.getKey().compareTo(best) < 0)))) {
					best = e.getKey();
					bestCount = c;
					bestWeight = w;
					bestWhole = whole;
					bestSaid = said;
				}
			}
			// Mapsand: a "Marleybone Green" that is misspelt on the map itself is no reason to doubt that Marylebone is meant
			if (best != null && (objects == 0 || bestCount >= (long) (bestSaid ? RATIO_SAID : RATIO) * objects)) {
				String replaced = replaceWord(corrected == null ? input : corrected, t.originalWord, best);
				if (replaced != null) {
					corrected = replaced;
				}
			}
		}
		return corrected;
	}

	// Mapsand: name is typed with one letter put in
	static boolean isOmitted(String typed, String name) {
		if (name.length() != typed.length() + 1) {
			return false;
		}
		int i = 0;
		while (i < typed.length() && typed.charAt(i) == name.charAt(i)) {
			i++;
		}
		return typed.regionMatches(i, name, i + 1, typed.length() - i);
	}

	// Mapsand: the names a word may be written as by one who has only heard them. England's towns on "-cester"
	// are said without it: "lester" is Leicester, "gloster" Gloucester, "bister" Bicester. They are three or four
	// letters away, which no count of edits reaches. Such a name counts as a letter left out does
	static List<String> saidAs(String typed) {
		if (typed.length() < 5 || !typed.endsWith("ster")) {
			return Collections.emptyList();
		}
		String stem = typed.substring(0, typed.length() - 4);
		return Arrays.asList(stem + "cester", stem + "icester", stem + "ucester", stem.replace("oo", "o") + "rcester");
	}

	// Mapsand: a word and a name with the same consonants one after the other: "holburn" and Holborn, "picadily" and
	// Piccadilly, "edinborough" and Edinburgh. Which vowels there are in a name, and whether a letter is there twice, is
	// what people who have only heard it are least sure of
	static boolean isSaidAlike(String typed, String sound, String name) {
		return sound.length() >= LEAST_SOUND && !name.isEmpty() && name.charAt(0) == typed.charAt(0) && Math.abs(name.length() - typed.length()) <= 2
				&& !name.equals(typed) && sound.equals(soundOf(name)) && isNearlyWritten(typed, name);
	}

	// Mapsand: most of the letters are the same all the same: Arnos Grove is no "auronzo", though both have an r, an n and an s
	private static boolean isNearlyWritten(String typed, String name) {
		int[] edits = new int[name.length() + 1];
		for (int j = 0; j <= name.length(); j++) {
			edits[j] = j;
		}
		for (int i = 1; i <= typed.length(); i++) {
			int before = edits[0];
			edits[0] = i;
			for (int j = 1; j <= name.length(); j++) {
				int put = Math.min(edits[j], edits[j - 1]) + 1;
				int changed = before + (typed.charAt(i - 1) == name.charAt(j - 1) ? 0 : 1);
				before = edits[j];
				edits[j] = Math.min(put, changed);
			}
		}
		return edits[name.length()] <= MOST_EDITS_SAID || edits[name.length()] * 2 < typed.length();
	}

	// Mapsand: the consonants, as they are said, and where the first vowel stands between them: Barkley is no Brockley
	public static String soundOf(String word) {
		StringBuilder b = new StringBuilder(word.length() + 1);
		boolean vowel = false;
		for (int i = 0; i < word.length(); i++) {
			char c = word.charAt(i);
			char next = i + 1 < word.length() ? word.charAt(i + 1) : ' ';
			char before = i > 0 ? word.charAt(i - 1) : ' ';
			char said = c;
			if ("aeiouy".indexOf(c) >= 0) {
				if (!vowel) {
					b.append('*');
					vowel = true;
				}
				continue;
			} else if (c == 'h' && i > 0) {
				// "Peckam": it is only said where it makes another letter of the one before
				if ("cst".indexOf(before) < 0) {
					continue;
				}
			} else if (c == 't' && next == 'c' && i + 2 < word.length() && word.charAt(i + 2) == 'h' || c == 'p' && before == 'm' && "st".indexOf(next) >= 0) {
				// "Shordich", "Hamsted"
				continue;
			} else if (c == 'w' && vowel && "aeiouy".indexOf(before) < 0 && (next == 'i' || word.startsWith("wark", i))) {
				// "Chisick", "Southark"
				continue;
			} else if (c == 'd' && next == 'g' && isSoft(word, i + 1)) {
				// "Gooch Street" is Goodge Street
				said = 'c';
			} else if (c == 'g' && before == 'd' && isSoft(word, i)) {
				said = 'h';
			} else if (c == 'c' && next != 'h') {
				said = "eiy".indexOf(next) >= 0 ? 's' : 'k';
			} else if (c == 'q') {
				said = 'k';
			} else if (c == 'z') {
				said = 's';
			} else if (c == 'x') {
				said = 'k';
			} else if (c == 'p' && next == 'h') {
				said = 'f';
			}
			if (b.length() == 0 || b.charAt(b.length() - 1) != said) {
				b.append(said);
			}
			if (c == 'x') {
				b.append('s');
			}
		}
		return b.toString();
	}

	private static boolean isSoft(String word, int g) {
		return g + 1 == word.length() || "eiy".indexOf(word.charAt(g + 1)) >= 0;
	}

	// the word replaced in the input; a capital letter of the word stays
	static String replaceWord(String input, String word, String replacement) {
		String text = stripIncompleteDot(input);
		word = stripIncompleteDot(word);
		int i = text.indexOf(word);
		if (i < 0) {
			i = text.toLowerCase().indexOf(word.toLowerCase());
		}
		if (i < 0) {
			return null;
		}
		if (Character.isUpperCase(text.charAt(i)) && !replacement.isEmpty()) {
			replacement = Character.toUpperCase(replacement.charAt(0)) + replacement.substring(1);
		}
		return text.substring(0, i) + replacement + text.substring(i + word.length());
	}

	private static String stripIncompleteDot(String s) {
		return s.endsWith(SpatialSearchToken.DOT_INCOMPLETE_STRING) ? s.substring(0, s.length() - 1) : s;
	}

	// the words one edit away from a word whose edit is in its first letters (the edits after them keep its index key)
	static Set<String> keyVariants(String w, int keyLetters) {
		Set<String> res = new HashSet<>();
		String alphabet = w.chars().anyMatch(c -> c >= 0x400 && c <= 0x4ff)
				? "абвгдеёжзийклмнопрстуфхцчшщъыьэюяіїєґ" : "abcdefghijklmnopqrstuvwxyz";
		int n = Math.min(keyLetters, w.length());
		for (int i = 0; i < n; i++) {
			res.add(w.substring(0, i) + w.substring(i + 1));
			if (i + 1 < w.length()) {
				res.add(w.substring(0, i) + w.charAt(i + 1) + w.charAt(i) + w.substring(i + 2));
			}
			for (char c : alphabet.toCharArray()) {
				res.add(w.substring(0, i) + c + w.substring(i + 1));
				res.add(w.substring(0, i) + c + w.substring(i));
			}
		}
		res.remove(w);
		return res;
	}

	// letters only, lower case, without accents: the form in which a typo and its correction are compared
	static String typoKey(String s) {
		boolean plain = true;
		for (int i = 0; i < s.length() && plain; i++) {
			char c = s.charAt(i);
			plain = (c >= 'a' && c <= 'z') || c == ' ';
		}
		if (plain) {
			return s;
		}
		String n = Normalizer.normalize(s.toLowerCase().replace("ß", "ss"), Normalizer.Form.NFD);
		StringBuilder b = new StringBuilder(n.length());
		for (int i = 0; i < n.length(); i++) {
			char c = n.charAt(i);
			if (Character.getType(c) != Character.NON_SPACING_MARK && Character.getType(c) != Character.ENCLOSING_MARK
					&& Character.getType(c) != Character.COMBINING_SPACING_MARK) {
				b.append(c);
			}
		}
		return b.toString();
	}

	// a word still being typed: the beginning of the name is one edit away from it
	static boolean isOneEditPrefix(String typed, String name) {
		if (name.startsWith(typed)) {
			return false; // a continuation of the typed letters, not a typo
		}
		int n = typed.length();
		for (int len = n - 1; len <= n + 1; len++) {
			if (len > 0 && len < name.length() && isOneEdit(typed, name.substring(0, len))) {
				return true;
			}
		}
		return false;
	}

	// a long word two edits away, the first letter being right
	static boolean isTwoEdits(String a, String b) {
		int la = a.length(), lb = b.length();
		if (la < TWO_EDITS_MIN_LETTERS || Math.abs(la - lb) > 2 || a.charAt(0) != b.charAt(0) || a.equals(b) || isOneEdit(a, b)) {
			return false;
		}
		// Levenshtein distance with swaps of neighbouring letters
		int[] prev2 = new int[lb + 1], prev = new int[lb + 1], cur = new int[lb + 1];
		for (int j = 0; j <= lb; j++) {
			prev[j] = j;
		}
		for (int i = 1; i <= la; i++) {
			cur[0] = i;
			int rowMin = i;
			for (int j = 1; j <= lb; j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
					cur[j] = Math.min(cur[j], prev2[j - 2] + 1);
				}
				rowMin = Math.min(rowMin, cur[j]);
			}
			if (rowMin > 2) {
				return false;
			}
			int[] t = prev2;
			prev2 = prev;
			prev = cur;
			cur = t;
		}
		return prev[lb] == 2;
	}

	// one insertion, deletion, substitution or swap of two neighbouring letters
	static boolean isOneEdit(String a, String b) {
		int la = a.length(), lb = b.length();
		if (Math.abs(la - lb) > 1 || a.equals(b)) {
			return false;
		}
		int i = 0;
		while (i < la && i < lb && a.charAt(i) == b.charAt(i)) {
			i++;
		}
		if (la == lb) {
			if (a.substring(i + 1).equals(b.substring(i + 1))) {
				return true;
			}
			return i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)
					&& a.substring(i + 2).equals(b.substring(i + 2));
		}
		return la > lb ? a.substring(i + 1).equals(b.substring(i)) : a.substring(i).equals(b.substring(i + 1));
	}
}
