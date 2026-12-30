# Search lab

Runs the search of the app on a computer: the same classes, the same offline maps, no phone. It tells for each text what
the list shows, what the search key does, and how long that takes.

- `texts.txt`: the texts, each with what a person expects of it. The format is explained at its top. A name alone is not enough
  where a stop, a car park or a plaque goes by it as well: the fifth field says what the thing is.
- `answers.json`: what Wikipedia, postcodes.io and Photon answer. The lab asks nobody. `answers.py` fetches what is missing, slowly.
- `Lab.kt`, `LabHost.kt`, `LabMaps.kt`: the lab. `LabHost` stands where the app has its search page (`PageSearch`).
- `stubs/`: the few classes of Android that the search needs.
- `build.sh`, `jars.init.gradle`: how it is compiled.

It runs on GitHub: the workflow "Search lab (private fork)", by hand or by a push to the branch `search-next`. The result is
in the summary of the run, and as a file (`results.txt`) with all rows. `why.txt` has what `SearchList` thinks of all that was
found for a text that comes out wrong, by the names that its code has for that. A run for only some texts tells it for each of
them. A line of `missing.txt` is a question that the app
would ask and `answers.json` does not know: `python3 answers.py < missing.txt`.

At the end of `search-1` stands how many places London has of each kind in `mine_kinds.txt`, up to where there are six of
them: a kind with none is one that OsmAnd knows by another of its types.

At the end of `search-4` stands how far off the houses of some streets are placed when the map is taken to not have them.

At the beginning of `search-1` stands what the well-known places in memory are (`KnownPlaces`): how many each map has, how long
reading them takes, how much memory they need, and which of them come first with each letter of the alphabet. Below each text
stands what the list has with the key, before the maps are asked. `fame.tsv` is a table of what the maps know on how well known
their places are.

The texts for London's lines ("victoria line", "bus 24", "tube status") are read from `mine_lines.txt` of the app, without the maps.
`-f only="Lines of public transport"` runs those alone; the pattern goes by the headings of `texts.txt` and by the texts.

The maps are those of the week, as the emulator (mine-shots.yml) and a phone have them.

The same workflow runs what else of the app is plain logic. Each part writes a file with what it found, and the run fails if one
of them is not as wanted:

- `mine-test/transit/`, in part 2: `trips.txt` (somebody is followed along a journey: late buses, tunnels, wrong fixes, midnight),
  `trains.txt` (National Rail's boards), `traffic.txt` (TomTom's answers), `ways.txt` (the ways of a line, in order), and
  `transit.txt`, which asks the real TfL some two hundred questions and runs only with `-f transit=true`.
- `mine-test/roads/`, in part 3: `roads.txt` (a line laid on the phone's roads, how long ways take on foot and by bicycle, what a
  stop costs, each against the router's own answer) and `hours.txt` (opening hours, with the bank holidays).

Names are never asked of OpenStreetMap's search here. Where the app would, the result says "online".
