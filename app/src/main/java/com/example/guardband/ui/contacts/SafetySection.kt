package com.example.guardband.ui.contacts

/**
 * The Safety tab's three pills (2026-12-11): **Circles** (the people who
 * watch over this wearer, and the invite), **Contacts** (the people the
 * band texts) and **Watching** (the Circles this account guards). One shows
 * at a time. UI state only: every section reads what the tab already read.
 */
enum class SafetySection {
    CIRCLES,
    CONTACTS,
    WATCHING;

    companion object {
        /** Where the tab opens when nothing asked for a section. */
        val DEFAULT = CIRCLES

        /**
         * The section that manages [circleId], for Track's Manage: the
         * account's own Circle is under Circles, any other it is in under
         * Watching.
         */
        fun forCircle(circleId: String, ownedCircleIds: Collection<String>): SafetySection =
            if (circleId in ownedCircleIds) CIRCLES else WATCHING

        /** [name] back to a section, for a saved state; anything else is [DEFAULT]. */
        fun fromName(name: String?): SafetySection = entries.find { it.name == name } ?: DEFAULT
    }
}

/** Which of the Safety tab's panels show, for [SafetyPanels.of]. */
data class SafetyPanels(
    /** "Not on a band yet" with Pair a band. */
    val noBand: Boolean,
    /** The Circle's guardians and the invite. */
    val watchers: Boolean,
    /** The contacts the band texts, with the add buttons. */
    val texted: Boolean,
    /** The Circles this account guards, each with Leave. */
    val guarding: Boolean,
    /** Watching with nothing to show: the empty line and Join Circle. */
    val watchingEmpty: Boolean
) {
    companion object {
        /**
         * The panels of [section]. [wearsNoBand] is the contacts read's
         * "no band" (null wearsBand counts as having one, as before);
         * [hasContacts] keeps an old list visible without a band, as the tab
         * always did; [ownCircle] and [guardsAny] come from the Circle read.
         */
        fun of(
            section: SafetySection,
            wearsNoBand: Boolean,
            hasContacts: Boolean,
            ownCircle: Boolean,
            guardsAny: Boolean
        ): SafetyPanels = when (section) {
            SafetySection.CIRCLES -> SafetyPanels(
                noBand = wearsNoBand,
                watchers = !wearsNoBand && ownCircle,
                texted = false,
                guarding = false,
                watchingEmpty = false
            )
            SafetySection.CONTACTS -> SafetyPanels(
                noBand = wearsNoBand,
                watchers = false,
                texted = !wearsNoBand || hasContacts,
                guarding = false,
                watchingEmpty = false
            )
            SafetySection.WATCHING -> SafetyPanels(
                noBand = false,
                watchers = false,
                texted = false,
                guarding = guardsAny,
                watchingEmpty = !guardsAny
            )
        }
    }
}
