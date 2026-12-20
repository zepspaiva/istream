package io.couchwire.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** The profiles and their ratings, with flows the screens follow. */
class TasteStore(db: CouchwireDatabase) {
    private val dao = db.taste()

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _ratingsVersion = MutableStateFlow(0)
    /** Goes up whenever a rating changes. */
    val ratingsVersion: StateFlow<Int> = _ratingsVersion.asStateFlow()

    suspend fun load() {
        _profiles.value = dao.profiles()
    }

    suspend fun addProfile(name: String): Profile {
        val list = dao.profiles()
        val used = list.map { it.color }.toSet()
        val color = PROFILE_COLORS.firstOrNull { it !in used } ?: PROFILE_COLORS[list.size % PROFILE_COLORS.size]
        val profile = Profile(UUID.randomUUID().toString(), name.trim(), color, list.size)
        dao.upsertProfiles(listOf(profile))
        load()
        return profile
    }

    suspend fun renameProfile(id: String, name: String) {
        val profile = dao.profiles().firstOrNull { it.id == id } ?: return
        dao.upsertProfiles(listOf(profile.copy(name = name.trim())))
        load()
    }

    suspend fun deleteProfile(id: String) {
        dao.deleteRatingsOf(id)
        dao.deleteProfile(id)
        load()
        _ratingsVersion.value++
    }

    suspend fun ratingsFor(contentId: String): Map<String, Rating> = dao.ratingsFor(contentId).associateBy { it.profileId }
    suspend fun ratingsOf(profileId: String): List<Rating> = dao.ratingsOf(profileId)
    suspend fun allRatings(): List<Rating> = dao.allRatings()

    suspend fun rate(ratings: List<Rating>) {
        if (ratings.isEmpty()) return
        dao.upsertRatings(ratings)
        _ratingsVersion.value++
    }

    suspend fun clearRating(profileId: String, contentId: String) {
        dao.deleteRating(profileId, contentId)
        _ratingsVersion.value++
    }

    suspend fun eraseAll() {
        dao.deleteAllRatings()
        dao.deleteAllProfiles()
        load()
        _ratingsVersion.value++
    }

    companion object {
        /** Distinct on the dark theme, one per profile before any repeats. */
        val PROFILE_COLORS = listOf(
            0xFFFF64A6, 0xFF5AC8FA, 0xFFFFCC00, 0xFF34C759, 0xFFAF52DE, 0xFFFF9500, 0xFF64D2FF, 0xFFFF453A,
        )
    }
}
