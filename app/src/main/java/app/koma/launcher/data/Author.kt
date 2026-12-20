package app.koma.launcher.data

/** Who made Koma. Every place that names the author reads from here. */
object Author {
    const val HANDLE = "ha0"
    const val FIRST = "himanshu"
    const val LAST = "arora"
    const val NAME = HANDLE + FIRST + LAST
    const val EMAIL = "ha0himanshuarora@gmail.com"
    const val SITE = "ha0himanshuarora.com"
    const val GITHUB = "github.com/ha0himanshuarora"

    /** Other profiles as label to address, shown on the card when there are any. */
    val social: List<Pair<String, String>> = emptyList()

    val siteUrl get() = "https://$SITE"
    val githubUrl get() = "https://$GITHUB"
}
