package com.saikou.sozo_tv.presentation.viewmodel

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.data.local.dao.ChannelDao
import com.saikou.sozo_tv.data.model.Category
import com.saikou.sozo_tv.data.model.Channel
import com.saikou.sozo_tv.data.model.Country
import com.saikou.sozo_tv.parser.TvGarden
import com.saikou.sozo_tv.utils.Resource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class TvGardenViewModel(
    private val dao: ChannelDao
) : ViewModel() {
    private val tvGarden = TvGarden()
    val categories: MutableLiveData<Resource<List<Category>>> = MutableLiveData()
    val countries: MutableLiveData<Resource<List<Country>>> = MutableLiveData()
    val channels: MutableLiveData<List<Channel>> = MutableLiveData()
    var isCountrySelected = false
    var currentSort = ""
    var isOpened = false

    private var listJob: Job? = null
    private var channelsJob: Job? = null

    fun loadChannelCategories() {
        categories.value = Resource.Loading
        follow(categories) { tvGarden.getCategories() }
    }

    fun loadChannelCountries() {
        countries.value = Resource.Loading
        follow(countries) { tvGarden.loadChannelCountries() }
    }

    private fun <T : Any> follow(into: MutableLiveData<Resource<T>>, read: suspend () -> Flow<T>) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            read().catch { into.value = Resource.Error(it) }.collect { into.value = Resource.Success(it) }
        }
    }

    fun loadChannelsByCategory(category: Category) = followChannels { tvGarden.getChannelsByCategory(category) }

    fun loadChannelsByCountry(country: Country) = followChannels { tvGarden.getChannelsByCountry(country) }

    /** Only the choice made last may fill the grid. */
    private fun followChannels(read: suspend () -> Flow<List<Channel>>) {
        channelsJob?.cancel()
        channelsJob = viewModelScope.launch {
            read().catch { emit(emptyList()) }.collect { channels.value = it }
        }
    }

    /** Shows [list], which the app has at hand, in place of whatever is still on its way. */
    fun showChannels(list: List<Channel>) {
        listJob?.cancel()
        channelsJob?.cancel()
        channels.value = list
    }
}
