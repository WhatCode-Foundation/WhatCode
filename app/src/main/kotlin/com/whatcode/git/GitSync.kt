package com.whatcode.git

/** What the one sync button of the Git panel does, from how the branch stands to its upstream. No Android here. */
class GitSync(val label: String, val kind: Kind) {
    enum class Kind { PUBLISH, FETCH, PULL, PUSH, BOTH }

    companion object {
        fun of(upstream: String?, ahead: Int, behind: Int): GitSync = when {
            upstream == null -> GitSync("Publish", Kind.PUBLISH)
            ahead > 0 && behind > 0 -> GitSync("Sync \u2193$behind \u2191$ahead", Kind.BOTH)
            behind > 0 -> GitSync("Pull \u2193$behind", Kind.PULL)
            ahead > 0 -> GitSync("Push \u2191$ahead", Kind.PUSH)
            else -> GitSync("Fetch", Kind.FETCH)
        }
    }
}
