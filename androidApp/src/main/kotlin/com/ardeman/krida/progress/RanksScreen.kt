package com.ardeman.krida.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Season
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.nearby.NearbyFrame
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.Segmented
import com.ardeman.krida.ui.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@Composable
fun RanksScreen(game: String, onBack: () -> Unit) {
    var scope by remember { mutableStateOf("global") }
    var period by remember { mutableStateOf("season") }
    var board by remember { mutableStateOf<JSONObject?>(null) }
    val signedIn = Account.user != null
    LaunchedEffect(game, scope, period, signedIn) {
        board = if (!signedIn) null else withContext(Dispatchers.IO) { loadBoard(game, scope, period) }
    }
    NearbyFrame(stringResource(R.string.ranks_title), game, true, stringResource(R.string.congklak_back), onBack) {
        Column(Modifier.weight(1f).card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Segmented(
                listOf("global" to stringResource(R.string.ranks_global), "friends" to stringResource(R.string.ranks_friends)),
                scope, stringResource(R.string.ranks_title), { scope = it }, fill = true,
            )
            Segmented(
                listOf("week" to stringResource(R.string.ranks_week), "season" to stringResource(R.string.ranks_season)),
                period, stringResource(R.string.ranks_season), { period = it }, fill = true,
            )
            if (!signedIn) {
                Text(stringResource(R.string.room_ranked_signin), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            } else {
                val rows = board?.optJSONArray("rows")
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (rows == null || rows.length() == 0) {
                        Text(
                            stringResource(if (scope == "friends") R.string.ranks_add_friends else R.string.ranks_empty),
                            style = Theme.font(14, FontWeight.Bold, Theme.muted),
                        )
                    } else {
                        for (i in 0 until rows.length()) {
                            val row = rows.getJSONObject(i)
                            RankRow(
                                row.optInt("place"), row.optString("name"), row.optInt("score"),
                                row.optBoolean("you"), row.optString("title"),
                            )
                        }
                    }
                }
                board?.optJSONObject("you")?.let { you ->
                    RankRow(
                        you.optInt("place"), stringResource(R.string.ranks_you), you.optInt("score"),
                        true, you.optString("title"),
                    )
                }
                if (period == "season") {
                    Text(
                        stringResource(R.string.ranks_season_note, Season.daysLeft(System.currentTimeMillis())),
                        style = Theme.font(12, FontWeight.Bold, Theme.muted),
                    )
                }
            }
        }
    }
}

@Composable
private fun RankRow(place: Int, name: String, score: Int, mine: Boolean, title: String = "") {
    val titleSuffix = if (title == Season.TITLE) " · ${stringResource(R.string.shop_item_title_top100)}" else ""
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            "${if (place > 0) place else "–"}  $name$titleSuffix",
            style = Theme.font(15, if (mine) FontWeight.ExtraBold else FontWeight.Bold, Theme.ink),
        )
        Text("$score", style = Theme.font(15, FontWeight.ExtraBold, if (mine) Theme.accent else Theme.muted))
    }
}

private fun loadBoard(game: String, scope: String, period: String): JSONObject? {
    val token = Account.sessionToken ?: return null
    val req = Request.Builder()
        .url("${Krida.RELAY_URL}/v1/ranked?game=$game&scope=$scope&period=$period")
        .header("Authorization", "Bearer $token")
        .build()
    return runCatching {
        OkHttpClient().newCall(req).execute().use { response ->
            if (!response.isSuccessful) null else JSONObject(response.body?.string().orEmpty())
        }
    }.getOrNull()
}
