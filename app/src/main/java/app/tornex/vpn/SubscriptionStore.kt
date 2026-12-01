package app.tornex.vpn

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private enum class StoreSection { FREE, PAID }

@Composable
internal fun SubscriptionStoreScreen(
    onImport: suspend (StoreProfile, StoreSubscriptionSource) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val uiPreferences = remember(context) { context.getSharedPreferences("Tornex_ui_preferences", Context.MODE_PRIVATE) }
    var section by remember(uiPreferences) {
        mutableStateOf(runCatching { StoreSection.valueOf(uiPreferences.getString("store_section", StoreSection.FREE.name) ?: StoreSection.FREE.name) }.getOrDefault(StoreSection.FREE))
    }
    LaunchedEffect(section) { uiPreferences.edit().putString("store_section", section.name).apply() }
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            NxScreenTitle("Магазин подписок", "Бесплатные источники и платные предложения")
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = section == StoreSection.FREE,
                    onClick = { section = StoreSection.FREE },
                    label = { Text("Бесплатные · ${SubscriptionStoreCatalog.freeProfiles.size}") },
                    leadingIcon = if (section == StoreSection.FREE) ({ Icon(Icons.Default.CheckCircle, null) }) else null
                )
                FilterChip(
                    selected = section == StoreSection.PAID,
                    onClick = { section = StoreSection.PAID },
                    label = { Text("Платные · ${SubscriptionStoreCatalog.paidOffers.size}") },
                    leadingIcon = if (section == StoreSection.PAID) ({ Icon(Icons.Default.ShoppingBag, null) }) else null
                )
            }
        }
        item {
            NxCard(borderColor = Nx.Amber.copy(alpha = 0.45f), container = Nx.Amber.copy(alpha = 0.07f), padding = 13) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, null, tint = Nx.Amber, modifier = Modifier.padding(end = 8.dp))
                    Text("Важное предупреждение", color = Nx.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Text(
                    "Бесплатные подписки публикуются сторонними авторами. Tornex не владеет этими серверами, не контролирует их операторов и не гарантирует доступность, конфиденциальность или безопасность. Добавляйте только те источники, которым доверяете. Не передавайте через неизвестные узлы пароли, платёжные данные и другую чувствительную информацию; используйте HTTPS и сквозное шифрование. Ответственность за выбор и использование сторонней подписки несёт пользователь.",
                    color = Nx.Muted, fontSize = 11.sp
                )
                Text(
                    "Перед добавлением Tornex проверяет HTTPS-ссылку и наличие распознаваемых конфигураций. Если URL недоступен, сервер вернул ошибку, файл пустой или формат не поддерживается, подписка не будет добавлена.",
                    color = Nx.Muted, fontSize = 11.sp
                )
            }
        }
        if (section == StoreSection.FREE) {
            item { NxSectionLabel("Бесплатные подписки") }
            items(SubscriptionStoreCatalog.freeProfiles.groupBy { it.handle }.toList(), key = { "owner-${it.first}" }) { (handle, profiles) ->
                StoreOwnerCard(handle, profiles, uiPreferences, onImport, onOpenUrl)
            }
        } else {
            item { NxSectionLabel("Платные подписки") }
            items(SubscriptionStoreCatalog.paidOffers, key = { "paid-${it.title}" }) { offer ->
                NxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ShoppingBag, null, tint = Nx.Violet)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(offer.title, color = Nx.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(offer.note, color = Nx.Muted, fontSize = 11.sp)
                        }
                    }
                    NxPrimaryButton(
                        "Открыть в Telegram",
                        onClick = { onOpenUrl(offer.url) },
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Default.OpenInNew
                    )
                }
            }
            item {
                Text(
                    "Покупка и условия платной услуги оформляются у стороннего поставщика. Tornex не принимает оплату и не выступает продавцом.",
                    color = Nx.Muted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StoreOwnerCard(
    handle: String,
    profiles: List<StoreProfile>,
    preferences: android.content.SharedPreferences,
    onImport: suspend (StoreProfile, StoreSubscriptionSource) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    NxCard(padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(handle, color = Nx.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            NxPill("${profiles.size} репозитор." , Nx.Violet)
        }
        profiles.forEach { profile ->
            StoreProfileCard(profile, preferences, onImport, onOpenUrl)
        }
    }
}

@Composable
private fun StoreProfileCard(
    profile: StoreProfile,
    preferences: android.content.SharedPreferences,
    onImport: suspend (StoreProfile, StoreSubscriptionSource) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val expandedKey = "store_profile_expanded_${profile.repository.replace('/', '_')}"
    var expanded by remember(profile.repository) {
        mutableStateOf(preferences.getBoolean(expandedKey, profile.sources.size <= 4))
    }
    var importingUrl by remember(profile.repository) { mutableStateOf<String?>(null) }
    var importError by remember(profile.repository) { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()

    NxCard(modifier = Modifier.animateContentSize(tween(240, easing = FastOutSlowInEasing)), padding = 13) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FolderOpen, null, tint = Nx.Violet)
            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                Text(profile.repository.substringAfter('/'), color = Nx.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(profile.repository, color = Nx.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (profile.sources.isNotEmpty()) NxPill("${profile.sources.size}", Nx.Green)
        }
        Text(profile.description, color = Nx.Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onOpenUrl(profile.profileUrl) }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                Icon(Icons.Default.OpenInNew, null, tint = Nx.Cyan, modifier = Modifier.width(14.dp))
                Text("Профиль GitHub", color = Nx.Cyan, fontSize = 10.sp)
            }
            TextButton(onClick = { onOpenUrl(profile.repositoryUrl) }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                Icon(Icons.Default.OpenInNew, null, tint = Nx.Cyan, modifier = Modifier.width(14.dp))
                Text("Репозиторий", color = Nx.Cyan, fontSize = 10.sp)
            }
            profile.relatedProjectUrl?.let { projectUrl ->
                TextButton(onClick = { onOpenUrl(projectUrl) }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Icon(Icons.Default.OpenInNew, null, tint = Nx.Cyan, modifier = Modifier.width(14.dp))
                    Text("Проект", color = Nx.Cyan, fontSize = 10.sp)
                }
            }
        }
        profile.informationOnly?.let { note ->
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Info, null, tint = Nx.Amber, modifier = Modifier.padding(top = 1.dp, end = 6.dp))
                Text(note, color = Nx.Amber, fontSize = 11.sp)
            }
        }
        if (profile.sources.isNotEmpty()) {
            val visibleSources = if (expanded) profile.sources else profile.sources.take(3)
            Column(
                modifier = Modifier.animateContentSize(tween(220, easing = FastOutSlowInEasing)),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                    visibleSources.forEach { source ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(source.title, color = Nx.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                if (source.note.isNotBlank()) Text(source.note, color = Nx.Muted, fontSize = 9.sp)
                            if (source.unavailableReason != null) Text(source.unavailableReason, color = Nx.Amber, fontSize = 9.sp)
                            }
                            if (source.unavailableReason == null) {
                                NxGhostButton(
                                    text = if (importingUrl == source.url) "Проверяем…" else "Добавить",
                                    onClick = {
                                        if (importingUrl == null) {
                                            scope.launch {
                                                importingUrl = source.url
                                                importError = null
                                                try {
                                                    onImport(profile, source)
                                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    importError = source.url to (error.message ?: "неизвестная ошибка")
                                                } finally {
                                                    importingUrl = null
                                                }
                                            }
                                        }
                                    },
                                    enabled = importingUrl == null,
                                    icon = if (importingUrl == source.url) null else Icons.Default.CloudDownload,
                                    loading = importingUrl == source.url
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.End) {
                                    NxPill("Не импортируется", Nx.Amber)
                                    TextButton(onClick = { onOpenUrl(source.url) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text("Открыть Raw", color = Nx.Cyan, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        if (importError?.first == source.url) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Default.ErrorOutline, null, tint = Nx.Red, modifier = Modifier.padding(end = 5.dp))
                                Text("Подписка недоступна: ${importError?.second}", color = Nx.Red, fontSize = 10.sp)
                            }
                        }
                    }
                    if (profile.sources.size > 3) {
                        TextButton(onClick = {
                            expanded = !expanded
                            preferences.edit().putBoolean(expandedKey, expanded).apply()
                        }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text(if (expanded) "Свернуть список" else "Показать все подписки (${profile.sources.size})", color = Nx.Violet, fontSize = 11.sp)
                        }
                    }
            }
        }
    }
}
