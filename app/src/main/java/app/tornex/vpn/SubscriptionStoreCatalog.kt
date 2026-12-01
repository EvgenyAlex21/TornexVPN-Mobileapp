package app.tornex.vpn

/** Public subscription catalog. Every installable entry points directly to a text feed. */
internal data class StoreSubscriptionSource(
    val title: String,
    val url: String,
    val note: String = "",
    val unavailableReason: String? = null
)

internal data class StoreProfile(
    val handle: String,
    val repository: String,
    val description: String,
    val sources: List<StoreSubscriptionSource> = emptyList(),
    val informationOnly: String? = null,
    val relatedProjectUrl: String? = null
) {
    val profileUrl: String get() = "https://github.com/$handle"
    val repositoryUrl: String get() = "https://github.com/$repository"
}

internal data class StorePaidOffer(val title: String, val url: String, val note: String)

internal object SubscriptionStoreCatalog {
    val freeProfiles: List<StoreProfile> = listOf(
        StoreProfile(
            "whoahaow", "whoahaow/rjsxrd",
            "Подтверждённые VPN-фиды проекта rjsxrd. README также описывает дополнительные bypass-unsecure и Telegram-proxy наборы: первые помечены проектом как небезопасные/экспериментальные, вторые не являются обычными VPN-подписками; часть их Raw-ссылок сейчас возвращает 404 или не содержит конфигураций, поэтому они не показываются как доступные VPN-фиды.",
            listOf(
                StoreSubscriptionSource("Default · список 1", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/1.txt"),
                StoreSubscriptionSource("Default · список 6", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/6.txt"),
                StoreSubscriptionSource("Default · список 22", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/22.txt"),
                StoreSubscriptionSource("Default · список 23", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/23.txt"),
                StoreSubscriptionSource("Default · список 24", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/24.txt"),
                StoreSubscriptionSource("Default · список 25", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/25.txt"),
                StoreSubscriptionSource("All Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/default/all-secure.txt", "Объединённый защищённый список"),
                StoreSubscriptionSource("Bypass · полный список", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/bypass/bypass-all.txt", "476 конфигураций · последний заголовок Raw от 27.11.2026; мобильная версия README рекомендует отдельные части и проверку при добавлении"),
                StoreSubscriptionSource("VLESS · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/vless-secure.txt"),
                StoreSubscriptionSource("VMess · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/vmess-secure.txt"),
                StoreSubscriptionSource("Trojan · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/trojan-secure.txt"),
                StoreSubscriptionSource("Shadowsocks · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/ss-secure.txt"),
                StoreSubscriptionSource("ShadowsocksR · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/ssr-secure.txt"),
                StoreSubscriptionSource("TUIC · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/tuic-secure.txt"),
                StoreSubscriptionSource("Hysteria · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/hysteria-secure.txt"),
                StoreSubscriptionSource("Hysteria2 · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/hysteria2-secure.txt"),
                StoreSubscriptionSource("HY2 · Secure", "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/split-by-protocols/hy2-secure.txt"),
                *(1..15).map { index ->
                    StoreSubscriptionSource(
                        "Bypass · часть $index",
                        "https://raw.githubusercontent.com/whoahaow/rjsxrd/refs/heads/main/githubmirror/bypass/bypass-$index.txt",
                        note = if (index == 6) "Публичный сборщик ранее исключил файл как устаревший; повторно проверьте Raw перед добавлением" else "Отдельный файл: до 300 конфигураций",
                        unavailableReason = if (index == 6) "Публичный сборщик пометил файл как устаревший. Ссылка оставлена для просмотра Raw." else null
                    )
                }.toTypedArray()
            )
        ),
        StoreProfile(
            "igareck", "igareck/vpn-configs-for-russia",
            "Подборки конфигураций для разных сценариев сети и DPI.",
            listOf(
                StoreSubscriptionSource("BLACK · VLESS", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/BLACK_VLESS_RUS.txt", "Опубликовано более 2 000 строк", "В текущей версии лимит одного импорта Tornex — 2 000 конфигураций; используйте мобильную подборку ниже."),
                StoreSubscriptionSource("BLACK · VLESS Mobile", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/BLACK_VLESS_RUS_mobile.txt"),
                StoreSubscriptionSource("BLACK · Shadowsocks + All", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/BLACK_SS%2BAll_RUS.txt", "Список может содержать устаревшие/небезопасные параметры отдельных узлов"),
                StoreSubscriptionSource("BLACK · SS Weak DPI", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/BLACK_SS_WEAK_DPI_RUS.txt"),
                StoreSubscriptionSource("VLESS Reality · White Lists", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/Vless-Reality-White-Lists-Rus-Mobile.txt"),
                StoreSubscriptionSource("WHITE · CIDR (all)", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/WHITE-CIDR-RU-all.txt"),
                StoreSubscriptionSource("WHITE · CIDR (checked)", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/WHITE-CIDR-RU-checked.txt", "В опубликованной версии от 26.11.2026 список пустой", "На момент проверки файл содержал 0 конфигураций."),
                StoreSubscriptionSource("WHITE · SNI (all)", "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/main/WHITE-SNI-RU-all.txt")
            )
        ),
        StoreProfile(
            "FLAT447", "FLAT447/v2ray-lists",
            "Списки конфигураций, сгруппированные по типам и сценариям использования.",
            listOf(
                StoreSubscriptionSource("BLACK LTE", "https://raw.githubusercontent.com/FLAT447/v2ray-lists/main/BLACK_LTE.txt"),
                StoreSubscriptionSource("BLACK FULL", "https://raw.githubusercontent.com/FLAT447/v2ray-lists/main/BLACK_FULL.txt"),
                StoreSubscriptionSource("WHITE FULL", "https://raw.githubusercontent.com/FLAT447/v2ray-lists/main/WHITE_FULL.txt"),
                StoreSubscriptionSource("WHITE LITE", "https://raw.githubusercontent.com/FLAT447/v2ray-lists/main/WHITE_LITE.txt")
            )
        ),
        StoreProfile(
            "histeenn", "histeenn/VLESS-PO-GRIBI",
            "Большая коллекция раздельных подписок. Выберите конкретный список; все 25 файлов доступны отдельно.",
            (1..25).map { index ->
                StoreSubscriptionSource(
                    "Список №$index",
                    "https://raw.githubusercontent.com/hiztin/VLESS-PO-GRIBI/main/deploy/subscriptions/$index.txt",
                    note = if (index == 4) "Публичный сборщик исключил файл как устаревший; статус проверен 01.12.2026" else "",
                    unavailableReason = if (index == 4) "Публичный сборщик пометил этот Raw-файл как устаревший (21 день без обновления на 01.12.2026). Ссылка оставлена для просмотра." else null
                )
            }
        ),
        StoreProfile(
            "indelingDanil", "indelingDanil/MyAppVPN-subs",
            "Подписки публикуются в отдельной ветке output репозитория MyAppVPN-subs. Основной проект MyAppVPN указан отдельной ссылкой.",
            listOf(
                StoreSubscriptionSource("VLESS · основной список", "https://raw.githubusercontent.com/indelingDanil/MyAppVPN-subs/output/vless.txt"),
                StoreSubscriptionSource("REALITY", "https://raw.githubusercontent.com/indelingDanil/MyAppVPN-subs/output/reality.txt"),
                StoreSubscriptionSource("Mobile", "https://raw.githubusercontent.com/indelingDanil/MyAppVPN-subs/output/mobile.txt"),
                *(listOf(
                    "AE", "AM", "AT", "AU", "BE", "BG", "BR", "BY", "CA", "CH", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GB", "GE", "HK", "HU", "ID", "IE", "IL", "IN", "IR", "IT", "JP", "KR", "KZ", "LT", "LV", "MD", "MK", "MX", "NL", "NZ", "PL", "RO", "RS", "RU", "SC", "SE", "SG", "TH", "TR", "TW", "US", "VN"
                ).distinct().map { country ->
                    StoreSubscriptionSource(
                        "Страна · $country",
                        "https://raw.githubusercontent.com/indelingDanil/MyAppVPN-subs/output/by-country/$country.txt",
                        "Файл страны, опубликованный в meta.json на 01.12.2026; по README — до 500 серверов"
                    )
                }.toTypedArray()),
                StoreSubscriptionSource("All alive servers", "https://raw.githubusercontent.com/indelingDanil/MyAppVPN-subs/output/all.txt", "Большой архивный список", "Автор предупреждает, что all.txt может занимать несколько мегабайт и не рассчитан на это приложение. Используйте отдельные списки VLESS, REALITY или Mobile.")
            ),
            relatedProjectUrl = "https://github.com/indelingDanil/MyAppVPN"
        ),
        StoreProfile(
            "luxxuria", "luxxuria/harvester",
            "Подписки агрегатора с разными критериями отбора конфигураций.",
            listOf(
                StoreSubscriptionSource("Ping tested", "https://raw.githubusercontent.com/luxxuria/harvester/main/ping_tested.txt", "Узлы прошли проверку TCP-доступности"),
                StoreSubscriptionSource("Speed tested", "https://raw.githubusercontent.com/luxxuria/harvester/main/speed_tested.txt", "Отобраны по результатам проверки скорости"),
                StoreSubscriptionSource("Non-RU", "https://raw.githubusercontent.com/luxxuria/harvester/main/non_ru.txt", "Список без российских узлов")
            )
        ),
        StoreProfile(
            "VAL41K", "VAL41K/bypass-rkn-blocks",
            "GitHub-репозиторий перенаправляет к актуальному зеркалу Codeberg. Ссылки ниже ведут прямо на Raw-файлы зеркала.",
            listOf(
                StoreSubscriptionSource("Обход · White List", "https://codeberg.org/VALCHIK/bypass-rkn-blocks/raw/branch/main/configs/obhod_WL"),
                StoreSubscriptionSource("Обход · Black List", "https://codeberg.org/VALCHIK/bypass-rkn-blocks/raw/branch/main/configs/obhod_BL")
            )
        ),
        StoreProfile(
            "Subzio", "Subzio/subzio",
            "Коллекция публичных VLESS, XHTTP, Hysteria2 и Trojan-конфигураций без российских серверов.",
            listOf(
                StoreSubscriptionSource("Raw collection · bypass-all", "https://raw.githubusercontent.com/Subzio/subzio/main/WHITE_LIST_PROXY_COLLECTION.txt", "В заголовке Raw: 1 588 конфигураций · последнее обновление 01.12.2026 07:32; профиль внутри файла указывает на rjsxrd")
            )
        )
    )

    val paidOffers: List<StorePaidOffer> = listOf(
        StorePaidOffer("Dendi VPN", "https://t.me/VPNDendibot?start=partner_p1_WEnx_OQDYDzWP82WRAA", "Открыть Telegram-бота для оформления подписки"),
        StorePaidOffer("QuattroVPN", "https://telegram.me/QuattroVPN_BOT?start=r_ITb-zx41zpbS7kqm", "Открыть Telegram-бота для оформления подписки"),
        StorePaidOffer("Dure VPN", "https://telegram.me/DureVpnBot?start=j6DE5d2BD", "Открыть Telegram-бота для оформления подписки"),
        StorePaidOffer("Telegram · приглашение", "https://t.me/+I50SbCORLKU1YmEy", "Открыть приглашение в Telegram")
    )
}
