package com.example.guardband.ui.alert

import android.content.Context
import com.example.guardband.R
import com.example.guardband.data.model.CircleMember
import com.example.guardband.utils.PersonNames

/**
 * "<name> is on it" (Batch C1): who acknowledged a panic.
 *
 * @param firstName the first to acknowledge, by first name; null when their
 *   name cannot be found (they left, or the members are not read yet), which
 *   reads "A guardian", never a blank.
 * @param others how many more acknowledged it.
 */
data class OnIt(val firstName: String?, val others: Int) {

    companion object {
        /**
         * From a panic's acknowledgements (uid to time) and the Circle's
         * members; null when nobody acknowledged it. The earliest first, ties
         * by uid so the line never flickers.
         */
        fun of(acks: Map<String, Long>, members: List<CircleMember>): OnIt? {
            if (acks.isEmpty()) return null
            val first = acks.entries.sortedWith(compareBy({ it.value }, { it.key })).first().key
            val name = members.firstOrNull { it.uid == first }?.displayName
            return OnIt(PersonNames.firstName(name).ifEmpty { null }, acks.size - 1)
        }
    }
}

/** [OnIt] as a line of text; here, because a ViewModel cannot reach a `plurals`. DESIGN: Jul */
object OnItText {
    fun of(context: Context, onIt: OnIt): String {
        val who = onIt.firstName ?: context.getString(R.string.label_on_it_someone)
        return if (onIt.others == 0) {
            context.getString(R.string.label_on_it_one, who)
        } else {
            context.resources.getQuantityString(R.plurals.label_on_it_more, onIt.others, who, onIt.others)
        }
    }
}
