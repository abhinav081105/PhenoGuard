package com.phenoguard.app.domain.risk

/**
 * Coarse, explainable app categories. The classifier never inspects content —
 * it only combines the package name, the launcher label and, when available on
 * the child's own device, the OS app category.
 */
enum class AppCategory(val label: String) {
    ADULT("Adult"),
    SOCIAL("Social"),
    SHORT_VIDEO("Short video"),
    VIDEO("Video"),
    GAMING("Gaming"),
    DATING("Dating"),
    COMMUNICATION("Messaging"),
    EDUCATION("Learning"),
    BROWSER("Browser"),
    PRODUCTIVITY("Productivity"),
    OTHER("Other")
}

enum class RiskLevel(val label: String, val rank: Int) {
    LOW("Low", 0),
    MODERATE("Moderate", 1),
    HIGH("High", 2),
    CRITICAL("Critical", 3)
}

data class AppRisk(
    val packageName: String,
    val label: String,
    val minutes: Int,
    val nightMinutes: Int,
    val category: AppCategory,
    val level: RiskLevel,
    val reason: String,
    val launches: Int = 0,
    val midnightMinutes: Int = 0
)

/**
 * Turns usage amounts into parent-facing risk.
 *
 * Rules (agreed for the project):
 *  - Adult apps: always CRITICAL.
 *  - Social / short video: 15 min moderate, 30 min high, 60 min critical.
 *  - Gaming: 20 min moderate, 45 min high.
 *  - Video: moderate; late-night viewing is high; daytime YouTube is treated
 *    as "possible learning".
 *  - Browsers cannot reveal URLs, so a browser is flagged as possible adult
 *    browsing only for late-night or very long sessions.
 *  - Learning / productivity stay low.
 */
object AppRiskClassifier {

    private val ADULT_FRAGMENTS = listOf(
        "porn", "xvideos", "xhamster", "xnxx", "redtube", "youporn", "brazzers",
        "onlyfans", "spankbang", "eporner", "hqporner", "chaturbate", "livejasmin",
        "stripchat", "bongacams", "cam4", "hentai", "nsfw", "xxx", "adultfilm",
        "fetlife", "fansly", "manyvids", "clips4sale", "erotic", "sexvideo"
    )

    private val SOCIAL_FRAGMENTS = listOf(
        "instagram", "facebook", "snapchat", "twitter", "reddit", "pinterest",
        "tumblr", "threads", "weibo", "vk.com", "ok.ru", "likee", "kwai"
    )

    private val SHORT_VIDEO_FRAGMENTS = listOf(
        "tiktok", "musically", "sharechat", "snackvideo", "moj", "triller", "chingari", "josh"
    )

    private val VIDEO_FRAGMENTS = listOf(
        "youtube", "netflix", "primevideo", "hotstar", "disney", "sonyliv", "zee5",
        "mxplayer", "jiocinema", "voot", "altbalaji", "twitch", "plex", "vlc",
        "video.player", "videolan"
    )

    private val GAMING_FRAGMENTS = listOf(
        "freefire", "pubg", "bgmi", "callofduty", "clashofclans", "clashroyale",
        "minecraft", "candycrush", "subway", "templerun", "ludo", "8ball", "pool",
        "amongus", "roblox", "genshin", "pokemon", "rummy", "teenpatti", "gameloft",
        "supercell", "miniclip", "zynga", "game", "gaming", "chess"
    )

    private val DATING_FRAGMENTS = listOf(
        "tinder", "bumble", "hinge", "okcupid", "grindr", "badoo", "tantan", "dating", "match.com"
    )

    private val COMMUNICATION_FRAGMENTS = listOf(
        "whatsapp", "telegram", "messenger", "signal", "viber", "wechat", "line.",
        "discord", "skype", "zoom", "meet"
    )

    private val EDUCATION_FRAGMENTS = listOf(
        "coursera", "udemy", "khanacademy", "khan", "byjus", "vedantu", "unacademy",
        "toppr", "physicswallah", "classroom", "duolingo", "quizlet", "brainly",
        "chegg", "wikipedia", "edmodo", "moodle", "school", "learn", "study"
    )

    private val BROWSER_FRAGMENTS = listOf(
        "chrome", "firefox", "emmx", "opera", "brave", "sbrowser", "ucmobile",
        "uc.browser", "duckduckgo", "browser", "yandex", "vivaldi", "iron"
    )

    private val PRODUCTIVITY_FRAGMENTS = listOf(
        "gmail", "outlook", "drive", "docs", "sheets", "slides", "office", "notion",
        "evernote", "calendar", "keep", "slack", "teams", "trello", "asana"
    )

    fun categoryOf(packageName: String, label: String = "", systemCategory: Int? = null): AppCategory {
        val haystack = (packageName + " " + label).lowercase()
        fun any(fragments: List<String>) = fragments.any { haystack.contains(it) }

        return when {
            any(ADULT_FRAGMENTS) -> AppCategory.ADULT
            any(SHORT_VIDEO_FRAGMENTS) -> AppCategory.SHORT_VIDEO
            any(SOCIAL_FRAGMENTS) -> AppCategory.SOCIAL
            any(VIDEO_FRAGMENTS) -> AppCategory.VIDEO
            any(DATING_FRAGMENTS) -> AppCategory.DATING
            any(GAMING_FRAGMENTS) -> AppCategory.GAMING
            any(COMMUNICATION_FRAGMENTS) -> AppCategory.COMMUNICATION
            any(BROWSER_FRAGMENTS) -> AppCategory.BROWSER
            any(EDUCATION_FRAGMENTS) -> AppCategory.EDUCATION
            any(PRODUCTIVITY_FRAGMENTS) -> AppCategory.PRODUCTIVITY
            systemCategory == 2 -> AppCategory.GAMING
            else -> AppCategory.OTHER
        }
    }

    fun assess(
        packageName: String,
        label: String,
        minutes: Int,
        nightMinutes: Int = 0,
        systemCategory: Int? = null,
        launches: Int = 0,
        restrictedPackages: Set<String> = emptySet(),
        midnightMinutes: Int = 0
    ): AppRisk {
        val category = categoryOf(packageName, label, systemCategory)
        val (level, reason) = when {
            packageName in restrictedPackages ->
                RiskLevel.CRITICAL to "Restricted app opened — blocked by parent"
            category == AppCategory.ADULT ->
                RiskLevel.CRITICAL to "Adult content app"
            else -> when (category) {
            AppCategory.ADULT ->
                RiskLevel.CRITICAL to "Adult content app"

            AppCategory.SOCIAL, AppCategory.SHORT_VIDEO -> when {
                minutes >= 60 -> RiskLevel.CRITICAL to
                    "${minutes} min on ${category.label.lowercase()} today"
                minutes >= 30 -> RiskLevel.HIGH to
                    "${minutes} min on ${category.label.lowercase()} today"
                minutes >= 15 -> RiskLevel.MODERATE to
                    "${minutes} min on ${category.label.lowercase()}"
                else -> RiskLevel.LOW to "${category.label} use is light"
            }

            AppCategory.DATING -> if (minutes >= 15) {
                RiskLevel.HIGH to "Dating app used for $minutes min"
            } else {
                RiskLevel.MODERATE to "Dating app installed"
            }

            AppCategory.GAMING -> when {
                minutes >= 45 -> RiskLevel.HIGH to "$minutes min of gaming today"
                minutes >= 20 -> RiskLevel.MODERATE to "$minutes min of gaming"
                else -> RiskLevel.LOW to "Short gaming session"
            }

            AppCategory.VIDEO -> when {
                nightMinutes >= 30 -> RiskLevel.HIGH to "Late-night video ($nightMinutes min)"
                isYouTube(packageName, label) ->
                    RiskLevel.MODERATE to "YouTube — possible learning in daytime"
                minutes >= 120 -> RiskLevel.MODERATE to "Long streaming session ($minutes min)"
                else -> RiskLevel.LOW to "Light streaming"
            }

            AppCategory.BROWSER -> when {
                nightMinutes >= 30 -> RiskLevel.HIGH to
                    "Possible adult browsing: $nightMinutes min late at night"
                minutes >= 180 -> RiskLevel.MODERATE to "Long browser session ($minutes min)"
                else -> RiskLevel.LOW to "Browsing"
            }

            AppCategory.COMMUNICATION -> if (minutes >= 120) {
                RiskLevel.MODERATE to "Messaging for $minutes min today"
            } else {
                RiskLevel.LOW to "Messaging"
            }

            AppCategory.EDUCATION -> RiskLevel.LOW to "Learning app"
            AppCategory.PRODUCTIVITY -> RiskLevel.LOW to "Productivity app"
                AppCategory.OTHER -> if (minutes >= 180) {
                    RiskLevel.MODERATE to "Very long session ($minutes min)"
                } else {
                    RiskLevel.LOW to "Regular use"
                }
            }
        }
        return AppRisk(
            packageName = packageName,
            label = label,
            minutes = minutes,
            nightMinutes = nightMinutes,
            category = category,
            level = level,
            reason = reason,
            launches = launches,
            midnightMinutes = midnightMinutes
        )
    }

    /** Everything worth surfacing to a parent, most serious first. */
    fun alerts(risks: List<AppRisk>, minLevel: RiskLevel = RiskLevel.HIGH): List<AppRisk> =
        risks.filter { it.level.rank >= minLevel.rank }
            .sortedWith(compareByDescending<AppRisk> { it.level.rank }.thenByDescending { it.minutes })

    fun overallLevel(risks: List<AppRisk>): RiskLevel =
        risks.maxByOrNull { it.level.rank }?.level ?: RiskLevel.LOW

    private fun isYouTube(packageName: String, label: String): Boolean {
        val haystack = (packageName + " " + label).lowercase()
        return haystack.contains("youtube") || haystack.contains("youtube music")
    }
}
