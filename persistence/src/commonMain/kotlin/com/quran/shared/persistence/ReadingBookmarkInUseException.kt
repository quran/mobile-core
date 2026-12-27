package com.quran.shared.persistence

import com.quran.shared.persistence.model.ReadingBookmarkSlot

/** Thrown when adding a reading bookmark to a slot that already has a name or a place, such as one a sync just filled. */
class ReadingBookmarkInUseException(val slot: ReadingBookmarkSlot) :
    IllegalArgumentException("The $slot reading bookmark is already in use.")
