# Search lab

Runs the search of the app on a computer: the same classes, the same offline maps, no phone. It tells for each text what
the list shows, what the search key does, and how long that takes.

- `texts.txt`: the texts, each with what a person expects of it. The format is explained at its top. A name alone is not enough
  where a stop, a car park or a plaque goes by it as well: the fifth field says what the thing is.
- `answers.json`: what Wikipedia and postcodes.io answer. The lab asks nobody. `answers.py` fetches what is missing, slowly.
- `Lab.kt`, `LabHost.kt`, `LabMaps.kt`: the lab. `LabHost` stands where the app has its search page (`PageSearch`).
- `stubs/`: the few classes of Android that the search needs.
- `build.sh`, `jars.init.gradle`: how it is compiled.

It runs on GitHub: the workflow "Search lab (private fork)", by hand or by a push to the branch `search-next`. The result is
in the summary of the run, and as a file (`results.txt`) with all rows. A line of `missing.txt` is a question that the app
would ask and `answers.json` does not know: `python3 answers.py < missing.txt`.

At the end of `search-1` stands how many places London has of each kind in `mine_kinds.txt`, up to where there are six of
them: a kind with none is one that OsmAnd knows by another of its types.

At the end of `search-4` stands how far off the houses of some streets are placed when the map is taken to not have them.

Names are never asked of OpenStreetMap's search here. Where the app would, the result says "online".
