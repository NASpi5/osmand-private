package net.osmand.plus.mine.search

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.osmand.plus.R

/** All that was looked for before, as in Google Maps: by the day, with a long press to forget one of them. */
@Composable
internal fun HistoryPage(page: SearchPage, days: List<PastDays>) {
	Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
		BackArrow(page)
		Text(stringResource(R.string.mine_history), Modifier.padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
	}
	LazyColumn(Modifier.fillMaxSize()) {
		days.forEach { part ->
			item { RowsHead(stringResource(part.title)) }
			items(part.all) { RecentRow(it, page) }
		}
	}
}
