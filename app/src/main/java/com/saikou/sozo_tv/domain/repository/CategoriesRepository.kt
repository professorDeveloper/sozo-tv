package com.saikou.sozo_tv.domain.repository

import com.saikou.sozo_tv.domain.model.CategoryChip
import com.saikou.sozo_tv.domain.model.SearchResults

interface CategoriesRepository {
    /** The page of [sr] it names, written into [sr] itself. */
    suspend fun loadByGenre(sr: SearchResults): Result<SearchResults>

    /**
     * Filter-row chips from the active provider's real catalog: genres() first, then
     * home() sections; empty list signals the screen to use its hardcoded fallback.
     */
    suspend fun loadGenres(): Result<List<CategoryChip>>
}